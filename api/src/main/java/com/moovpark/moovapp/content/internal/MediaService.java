package com.moovpark.moovapp.content.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.content.JrInspector;
import com.moovpark.moovapp.content.Sb3Inspector;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import com.moovpark.moovapp.storage.FileStorage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.SequenceInputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Thư viện media của trung tâm (plan mục 4.8): ảnh và audio dùng trong bài học. Thứ tự của một lần upload:
 * kiểm tra nhanh, ghi file vào storage NGOÀI transaction, rồi một transaction ngắn giữ chỗ dung lượng và ghi dòng.
 * File ghi trước, dòng ghi sau: lỗi ở bước sau thì file bị xoá lại, còn máy sập giữa hai bước chỉ để lại một file mồ
 * côi không tốn quota (rác, không phải lỗ hổng), thay vì một dòng giữ chỗ trỏ vào file không có.
 *
 * <p>Class này cố ý KHÔNG {@code @Transactional}: gọi storage (HTTP ở bản GCS) trong transaction sẽ giữ kết nối DB.</p>
 */
@Service
class MediaService {

    private static final Logger log = LoggerFactory.getLogger(MediaService.class);

    /** Plan mục 4.8: học sinh nhận URL ký hạn 1 giờ. */
    static final Duration URL_TTL = Duration.ofHours(1);
    // Lần tải lên chưa có dòng media sau ngần này thì coi là bỏ dở. Dài hơn hẳn mọi lần tải lên còn đang chạy (20MB), để job
    // dọn không bao giờ xoá file của một lần tải lên chậm sắp đăng ký xong.
    static final Duration UPLOAD_CHECK_AFTER = Duration.ofDays(1);

    private static final int NAME_MAX = 200;

    /**
     * @param usedInLessons số bài học đang dùng file trong bản nháp (0 là bản nháp không dùng)
     * @param inUse         đang dùng ở bản nháp hoặc bản xuất bản mới nhất: không xoá được (409 {@code MEDIA_IN_USE})
     */
    record MediaView(UUID id, String kind, String contentType, long sizeBytes, String originalName, Instant createdAt, String url,
                     int usedInLessons, boolean inUse, String source, Map<String, String> attribution, String title, List<String> tags, boolean shared) {
    }

    /** Kết quả nhập một ảnh từ nguồn ngoài hay kho chung: {@code created} false là ảnh đã nhập từ trước (trả ảnh cũ, không tốn thêm quota). */
    record Imported(MediaView media, boolean created) {
    }

    /** Một ảnh trong kho ảnh chung của Moov; {@code imported} là trung tâm này đã nhập ảnh đó rồi. */
    record SharedView(UUID id, String title, List<String> tags, String contentType, long sizeBytes, String url, boolean imported) {
    }

    record StockHitView(long id, String preview, int width, int height, String tags, String user, String pageUrl, boolean imported) {
    }

    record StockPage(List<StockHitView> hits, long total, int page) {
    }

    /** @param quotaBytes trần của trung tâm (miễn phí {@code storage.quota_bytes} cộng gói đã mua); các trần còn lại là theo từng file */
    record Usage(long usedBytes, long quotaBytes, long maxImageBytes, long maxAudioBytes, long maxVideoBytes, boolean stockAvailable) {
    }

    private final MediaStore store;
    private final FileStorage storage;
    private final CenterLookup centers;
    private final StockPhotos stock;
    private final ObjectMapper json = new ObjectMapper();

    MediaService(MediaStore store, FileStorage storage, CenterLookup centers, StockPhotos stock) {
        this.store = store;
        this.storage = storage;
        this.centers = centers;
        this.stock = stock;
    }

    Usage usage(UUID centerId) {
        return new Usage(store.usedBytes(centerId), store.quotaBytes(centerId), store.maxBytes(MediaSniffer.IMAGE), store.maxBytes(MediaSniffer.AUDIO), store.maxBytes(MediaSniffer.VIDEO), stock.available());
    }

    PageResponse<MediaView> list(UUID centerId, String kind, String query, Paging paging) {
        PageResponse<MediaStore.Listed> page = store.list(centerId, kind, query, paging);
        return new PageResponse<>(page.items().stream().map(row -> view(row.asset(), row.usedInLessons(), row.inUse())).toList(),
                page.page(), page.size(), page.total());
    }

    /**
     * @param size kích thước thật của file (đã nằm trên đĩa, do Spring đo), không phải số client khai
     * @throws ApiException 400 {@code MEDIA_EMPTY}, 415 {@code MEDIA_UNSUPPORTED}, 413 {@code MEDIA_TOO_LARGE},
     *                      409 {@code QUOTA_EXCEEDED}, 409 {@code CENTER_NOT_EDITABLE}
     */
    MediaView upload(UUID centerId, UUID staffId, String originalName, long size, InputStream stream) {
        return upload(centerId, staffId, originalName, size, stream, MediaStore.Origin.UPLOAD, false).media();
    }

    /**
     * Dự án mẫu {@code .sb3} của bài Sân khấu Khối (S1): kind {@code PROJECT}, chỉ vào qua đây. File được ĐỌC HẾT vào bộ nhớ (tối đa {@code stage.max_project_bytes}) rồi qua
     * {@link Sb3Inspector} (zip bomb, tên mục, extension, costume thiếu) trước khi ghi: file hỏng không bao giờ nằm trong thư viện. Loại phát lại là {@code application/octet-stream}.
     *
     * @throws ApiException 400 {@code MEDIA_EMPTY}, {@code STAGE_PROJECT_INVALID}, 413 {@code MEDIA_TOO_LARGE}, 409 {@code QUOTA_EXCEEDED}, 409 {@code CENTER_NOT_EDITABLE}
     */
    MediaView uploadProject(UUID centerId, UUID staffId, String originalName, long size, InputStream stream) {
        return uploadProject(centerId, staffId, originalName, size, stream, MediaStore.Origin.UPLOAD).media();
    }

    private Imported uploadProject(UUID centerId, UUID staffId, String originalName, long size, InputStream stream, MediaStore.Origin origin) {
        if (size <= 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "MEDIA_EMPTY", "File rỗng.");
        }
        store.requireEditable(centerId);
        long max = store.maxProjectBytes();
        if (size > max) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "MEDIA_TOO_LARGE", "Dự án tối đa " + max / (1024 * 1024) + " MB.");
        }
        byte[] bytes;
        try {
            // Đọc tối đa max + 1 byte: số byte thật có thể lớn hơn `size` do client khai (Spring đã đo, nhưng không tin hai lần).
            bytes = stream.readNBytes((int) max + 1);
        } catch (IOException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "MEDIA_UNREADABLE", "Không đọc được file tải lên.");
        }
        if (bytes.length > max) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "MEDIA_TOO_LARGE", "Dự án tối đa " + max / (1024 * 1024) + " MB.");
        }
        try {
            Sb3Inspector.inspect(new ByteArrayInputStream(bytes), bytes.length);
        } catch (Sb3Inspector.Invalid e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "STAGE_PROJECT_INVALID", e.getMessage());
        }
        MediaSniffer.Detected type = new MediaSniffer.Detected(MediaSniffer.PROJECT, "application/octet-stream", "sb3");
        return persist(centerId, staffId, originalName, bytes.length, new ByteArrayInputStream(bytes), type, origin);
    }

    /**
     * Dự án mẫu của bài Sân khấu Bé (J1): kind {@code JR_PROJECT}, chỉ vào qua đây. Cùng đường với {@link #uploadProject}: đọc hết vào bộ nhớ (tối đa {@code jr.max_project_bytes}) rồi qua
     * {@link JrInspector} trước khi ghi. Loại phát lại là {@code application/octet-stream}, đuôi {@code json}.
     *
     * @throws ApiException 400 {@code MEDIA_EMPTY}, {@code JR_PROJECT_INVALID}, 413 {@code MEDIA_TOO_LARGE}, 409 {@code QUOTA_EXCEEDED}, 409 {@code CENTER_NOT_EDITABLE}
     */
    MediaView uploadJrProject(UUID centerId, UUID staffId, String originalName, long size, InputStream stream) {
        return uploadJrProject(centerId, staffId, originalName, size, stream, MediaStore.Origin.UPLOAD).media();
    }

    private Imported uploadJrProject(UUID centerId, UUID staffId, String originalName, long size, InputStream stream, MediaStore.Origin origin) {
        if (size <= 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "MEDIA_EMPTY", "File rỗng.");
        }
        store.requireEditable(centerId);
        long max = Math.min(store.maxJrProjectBytes(), JrInspector.MAX_BYTES);
        if (size > max) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "MEDIA_TOO_LARGE", "Dự án tối đa " + max / (1024 * 1024) + " MB.");
        }
        byte[] bytes;
        try {
            bytes = stream.readNBytes((int) max + 1);
        } catch (IOException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "MEDIA_UNREADABLE", "Không đọc được file tải lên.");
        }
        if (bytes.length > max) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "MEDIA_TOO_LARGE", "Dự án tối đa " + max / (1024 * 1024) + " MB.");
        }
        try {
            JrInspector.inspect(bytes);
        } catch (JrInspector.Invalid e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "JR_PROJECT_INVALID", e.getMessage());
        }
        MediaSniffer.Detected type = new MediaSniffer.Detected(MediaSniffer.JR_PROJECT, "application/octet-stream", "json");
        return persist(centerId, staffId, originalName, bytes.length, new ByteArrayInputStream(bytes), type, origin);
    }

    /**
     * Đường duy nhất ghi một file mới vào thư viện (tải lên, nhập từ Pixabay): nhận diện loại, trần byte, trần điểm ảnh, quota, dấu file mồ côi đều đi qua đây.
     *
     * @param imageOnly chỉ nhận ảnh (nhập từ kho ảnh: audio lọt vào cũng bị từ chối)
     */
    private Imported upload(UUID centerId, UUID staffId, String originalName, long size, InputStream stream, MediaStore.Origin origin, boolean imageOnly) {
        if (size <= 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "MEDIA_EMPTY", "File rỗng.");
        }
        store.requireEditable(centerId);

        // Đọc phần đầu MỘT lần: 16 byte để nhận diện, ảnh thì đọc thêm tới 256KB để thấy kích thước. Rồi nối lại với phần còn lại của
        // luồng khi ghi file (không đọc hai lần, không giữ buffer 256KB cho audio).
        byte[] head = readHead(stream, MediaSniffer.HEAD_BYTES);
        MediaSniffer.Detected type = MediaSniffer.detect(head, head.length, originalName).orElseThrow(() -> new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                "MEDIA_UNSUPPORTED", "Chỉ nhận ảnh PNG, JPEG, WebP, audio MP3, M4A, WAV và video MP4, WebM."));
        if (imageOnly && !MediaSniffer.IMAGE.equals(type.kind())) {
            throw new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "MEDIA_UNSUPPORTED", "Chỉ nhận ảnh PNG, JPEG và WebP.");
        }
        long max = store.maxBytes(type.kind());
        if (size > max) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "MEDIA_TOO_LARGE",
                    (MediaSniffer.IMAGE.equals(type.kind()) ? "Ảnh" : MediaSniffer.VIDEO.equals(type.kind()) ? "Video" : "Audio") + " tối đa " + max / (1024 * 1024) + " MB.");
        }
        if (MediaSniffer.IMAGE.equals(type.kind())) {
            head = readMore(stream, head, ImageDimensions.HEAD_BYTES);
            checkImageSize(head, type, store.maxImagePixels());
        }
        InputStream content = new SequenceInputStream(new ByteArrayInputStream(head), stream);
        return persist(centerId, staffId, originalName, size, content, type, origin);
    }

    /**
     * Ghi một file đã nhận diện và kiểm xong vào thư viện: quota, dấu file mồ côi, dòng media. Dùng chung cho ảnh, audio và dự án mẫu {@code .sb3}.
     */
    private Imported persist(UUID centerId, UUID staffId, String originalName, long size, InputStream content, MediaSniffer.Detected type, MediaStore.Origin origin) {
        // Từ chối sớm khi chắc chắn hết chỗ, để không ghi 20MB rồi mới báo. Câu giữ chỗ ở register mới là bản quyết định. Audio TTS không tính quota (xem MediaStore.register).
        if (!"TTS".equals(origin.source()) && store.usedBytes(centerId) + size > store.quotaBytes(centerId)) {
            throw quotaExceeded();
        }

        UUID assetId = UUID.randomUUID();
        String key = "centers/" + centerId + "/media/" + assetId + "." + type.extension();
        // Dấu "file có thể mồ côi" ghi TRƯỚC khi có file: máy sập ở bất kỳ bước nào sau đây thì MediaFileJanitor vẫn biết key.
        store.expectUpload(key, UPLOAD_CHECK_AFTER);
        storage.putPrivate(key, content, size, type.contentType());
        try {
            MediaStore.Asset asset = store.register(centerId, staffId, assetId, type, size, cleanName(originalName), key, origin);
            return new Imported(view(asset), true);
        } catch (DataIntegrityViolationException e) {
            // Hai lần nhập CÙNG một ảnh nguồn chạy song song: chỉ một bên lọt qua ux_media_assets_source, bên kia (đã rollback cả quota) xoá file thừa và trả ảnh của bên thắng.
            deleteFile(key);
            MediaStore.Asset existing = origin.ref() == null ? null : store.findBySource(centerId, origin.source(), origin.ref()).orElse(null);
            if (existing == null) {
                throw e;
            }
            return new Imported(view(existing), false);
        } catch (ApiException e) {
            // Bị từ chối rõ ràng (hết chỗ, trung tâm bị khoá): transaction đã rollback, không có dòng nào, xoá file đi.
            deleteFile(key);
            throw e;
        }
        // Lỗi khác (đứt kết nối lúc commit...) KHÔNG xoá file: không biết dòng đã commit chưa. Nếu đã commit mà xoá file thì
        // còn lại một dòng trỏ vào file không có (hỏng thật). Dấu vẫn còn: một ngày sau MediaFileJanitor xem key có dòng
        // media không rồi mới xoá.
    }

    /**
     * Ghi audio đọc to do TTS dựng (K8) vào thư viện của trung tâm chủ khoá, qua cùng đường {@link #persist} với mọi media: loại nhận từ NỘI DUNG (phải là audio: wav, mp3, m4a),
     * trần byte (nhỏ hơn trong {@code read_aloud.max_audio_bytes} và {@code media.max_audio_bytes}), dấu file mồ côi. KHÔNG tính vào quota của trung tâm (Moov trả tiền và giới hạn bằng các trần {@code read_aloud.*}; xem {@link MediaStore#register}). Nguồn {@code TTS}, ref theo chữ
     * ({@link ReadAloudText#sourceRef}): đã có thì trả bản cũ ({@code created = false}), hai job chạy song song không tạo hai bản. {@code renew}: bản cũ khác giọng {@code voice} thì được thay
     * bằng bản mới (trung tâm trả tiền "Tạo lại toàn bộ bằng giọng mới"); giọng thu thật không bao giờ bị thay.
     *
     * <p>Bytes là thứ ai-service trả về: dữ liệu KHÔNG tin cậy, nên không tin Content-Type của nó.</p>
     *
     * @throws ApiException 400 {@code MEDIA_EMPTY}, 415 {@code MEDIA_UNSUPPORTED} (không phải audio), 413 {@code MEDIA_TOO_LARGE}, 409 {@code CENTER_NOT_EDITABLE}
     */
    Imported storeSpeech(UUID centerId, UUID staffId, String language, String textHash, byte[] bytes, String voice, boolean renew) {
        String ref = ReadAloudText.sourceRef(language, textHash);
        if (bytes == null || bytes.length == 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "MEDIA_EMPTY", "File rỗng.");
        }
        MediaStore.Asset existing = store.findBySource(centerId, "TTS", ref).orElse(null);
        if (existing != null) {
            MediaStore.SpeechInfo info = store.speechInfo(centerId, List.of(ref)).get(ref);
            if (!renew || info == null || info.recorded() || java.util.Objects.equals(info.voice(), voice)) {
                return new Imported(view(existing), false);
            }
        }
        store.requireEditable(centerId);
        MediaSniffer.Detected type = MediaSniffer.detect(java.util.Arrays.copyOf(bytes, Math.min(bytes.length, MediaSniffer.HEAD_BYTES)), Math.min(bytes.length, MediaSniffer.HEAD_BYTES))
                .filter(detected -> MediaSniffer.AUDIO.equals(detected.kind()))
                .orElseThrow(() -> new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "MEDIA_UNSUPPORTED", "Audio đọc to phải là MP3, M4A hoặc WAV."));
        long max = store.maxSpeechBytes();
        if (bytes.length > max) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "MEDIA_TOO_LARGE", "Audio đọc to tối đa " + max + " byte.");
        }
        return persist(centerId, staffId, "read-aloud." + type.extension(), bytes.length, new ByteArrayInputStream(bytes), type,
                MediaStore.Origin.speech(ref, voice, existing == null ? null : existing.id()));
    }

    /** Chỗ trống cho một file audio nữa của bài nghe, hỏi TRƯỚC khi trả tiền máy đọc (câu quyết định vẫn là ở {@code register}). */
    void requireRoom(UUID centerId) {
        store.requireEditable(centerId);
        if (store.usedBytes(centerId) >= store.quotaBytes(centerId)) {
            throw quotaExceeded();
        }
    }

    /**
     * File bài nghe do AI đọc: media thường của trung tâm ({@code source = AI}, {@code source_ref} là sha256 của file), TÍNH vào dung lượng và xoá được ở thư viện.
     *
     * @throws ApiException 400 {@code MEDIA_EMPTY}, 415 {@code MEDIA_UNSUPPORTED} (không phải audio), 413, 409 {@code QUOTA_EXCEEDED}, {@code CENTER_NOT_EDITABLE}
     */
    UUID storeListening(UUID centerId, UUID staffId, byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "MEDIA_EMPTY", "File rỗng.");
        }
        String sha = sha256(bytes);
        MediaStore.Asset existing = store.findBySource(centerId, "AI", sha).orElse(null);
        if (existing != null) {
            return existing.id();
        }
        store.requireEditable(centerId);
        int head = Math.min(bytes.length, MediaSniffer.HEAD_BYTES);
        MediaSniffer.Detected type = MediaSniffer.detect(java.util.Arrays.copyOf(bytes, head), head).filter(detected -> MediaSniffer.AUDIO.equals(detected.kind()))
                .orElseThrow(() -> new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "MEDIA_UNSUPPORTED", "Máy đọc không trả về file âm thanh."));
        long max = store.maxBytes(type.kind());
        if (bytes.length > max) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "MEDIA_TOO_LARGE", "Audio tối đa " + max / (1024 * 1024) + " MB.");
        }
        return persist(centerId, staffId, "bai-nghe-" + sha.substring(0, 8) + "." + type.extension(), bytes.length, new ByteArrayInputStream(bytes), type,
                new MediaStore.Origin("AI", sha, null)).media().id();
    }

    /** Kết quả của {@link #storeAi}: dòng media và có phải vừa tạo không. */
    record AiStored(UUID id, boolean created) {
    }

    /**
     * Có sẵn dòng media AI cùng sha256 ở trung tâm thì trả luôn (không cần kéo file). Khác locale hay render_spec với bản nháp là xung đột: dòng nhập trước giữ spec của nó, không lặng lẽ dùng spec cũ.
     *
     * @return null khi chưa có dòng nào (cần kéo file)
     * @throws ApiException 409 {@code MEDIA_CONFLICT}
     */
    AiStored findAi(UUID centerId, String sha256, String locale, String renderSpecJson) {
        Boolean same = store.aiRowMatches(centerId, sha256, locale, renderSpecJson);
        if (same == null) {
            return null;
        }
        if (!same) {
            throw new ApiException(HttpStatus.CONFLICT, "MEDIA_CONFLICT", "Đã có media cùng sha256 ở thư viện của trung tâm nhưng khác ngôn ngữ hoặc mô tả dựng ảnh.");
        }
        return new AiStored(store.findBySource(centerId, "AI", sha256).orElseThrow().id(), false);
    }

    /**
     * Ghi một file do ai-service dựng (lát I3) vào thư viện: CÙNG đường kiểm với tải lên tay (nhận diện loại từ nội dung, trần byte, trần điểm ảnh, {@link Sb3Inspector}, {@link JrInspector}, quota, dấu file
     * mồ côi) nhưng không qua {@code MediaController} nên không dính hạn mức tải lên. {@code source = 'AI'}, {@code source_ref = sha256}: nhập lại cùng file không tạo bản trùng.
     * Byte là thứ ai-service gửi, tức dữ liệu KHÔNG tin cậy: sha256 và độ dài phải khớp bản nháp, loại phải đúng {@code kind} đã khai.
     *
     * @param kind {@code IMAGE}, {@code PROJECT} hay {@code JR_PROJECT}
     * @throws ApiException 400 {@code MEDIA_SHA_MISMATCH}, {@code MEDIA_BYTES_MISMATCH}, 415 {@code MEDIA_UNSUPPORTED}, 400 {@code STAGE_PROJECT_INVALID}, {@code JR_PROJECT_INVALID}, 413, 409 {@code QUOTA_EXCEEDED},
     *                      {@code CENTER_NOT_EDITABLE}, {@code MEDIA_CONFLICT}
     */
    AiStored storeAi(UUID centerId, UUID staffId, String kind, String sha256, long declaredBytes, String locale, String renderSpecJson, byte[] bytes) {
        if (bytes == null || bytes.length != declaredBytes) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "MEDIA_BYTES_MISMATCH", "File nhận về dài " + (bytes == null ? 0 : bytes.length) + " byte, bản nháp khai " + declaredBytes + ".");
        }
        if (!sha256(bytes).equals(sha256)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "MEDIA_SHA_MISMATCH", "sha256 của file nhận về không khớp bản nháp.");
        }
        AiStored existing = findAi(centerId, sha256, locale, renderSpecJson);
        if (existing != null) {
            return existing;
        }
        MediaStore.Origin origin = new MediaStore.Origin("AI", sha256, null, renderSpecJson, locale);
        String name = "ai-" + sha256.substring(0, 12);
        Imported done = switch (kind) {
            case "IMAGE" -> upload(centerId, staffId, name, bytes.length, new ByteArrayInputStream(bytes), origin, true);
            case "PROJECT" -> uploadProject(centerId, staffId, name + ".sb3", bytes.length, new ByteArrayInputStream(bytes), origin);
            case "JR_PROJECT" -> uploadJrProject(centerId, staffId, name + ".json", bytes.length, new ByteArrayInputStream(bytes), origin);
            default -> throw new ApiException(HttpStatus.BAD_REQUEST, "MEDIA_UNSUPPORTED", "Loại media không nhận: " + kind);
        };
        return new AiStored(done.media().id(), done.created());
    }

    private static String sha256(byte[] bytes) {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Audio đọc to để phát lại (đường công khai): chỉ thông tin, CHƯA mở file; {@link #openSpeechFile} mở khi thật sự phát. */
    record Speech(String contentType, long sizeBytes, String storageKey) {
    }

    /** Thông tin audio đọc to theo id media; rỗng nếu id không phải audio đọc to (TTS hay RECORDED). Không mở file. */
    java.util.Optional<Speech> findSpeech(UUID mediaId) {
        return store.findSpeech(mediaId).map(asset -> new Speech(asset.contentType(), asset.sizeBytes(), asset.storageKey()));
    }

    /** Mở file của {@link #findSpeech}; người gọi PHẢI đóng luồng. Rỗng nếu file không còn trong storage. */
    java.util.Optional<InputStream> openSpeechFile(String storageKey) {
        return storage.openPrivate(storageKey);
    }

    // ── Kho ảnh chung của Moov và Pixabay (C3) ────────────────────────────────

    /** Kho ảnh chung: ảnh trung tâm MOOV đã chia sẻ (chỉ ảnh), tìm theo tên, thẻ và tên file. URL ký theo file của trung tâm MOOV. */
    PageResponse<SharedView> listShared(UUID centerId, String query, Paging paging) {
        UUID moov = centers.moovCenterId().orElse(null);
        if (moov == null) {
            return new PageResponse<>(List.of(), paging.page(), paging.size(), 0);
        }
        PageResponse<MediaStore.Asset> page = store.listShared(moov, query, paging);
        Set<String> imported = store.importedRefs(centerId, "MOOV", page.items().stream().map(a -> a.id().toString()).toList());
        return new PageResponse<>(page.items().stream().map(a -> new SharedView(a.id(), a.title() == null ? a.originalName() : a.title(), a.tags(), a.contentType(), a.sizeBytes(),
                storage.signedUrl(a.storageKey(), URL_TTL), imported.contains(a.id().toString()))).toList(), page.page(), page.size(), page.total());
    }

    /**
     * Chép một ảnh của kho ảnh chung vào thư viện của trung tâm (file RIÊNG của trung tâm: xoá hay thôi chia sẻ ở bên Moov không ảnh hưởng): tính quota, ghi dấu file mồ côi như tải lên.
     * Nhập lại cùng ảnh thì trả ảnh cũ.
     *
     * @throws ApiException 404 {@code MEDIA_NOT_FOUND} (ảnh không có hay chưa chia sẻ), 409 {@code MEDIA_SHARED_OWN} (trung tâm MOOV tự nhập), 409 {@code QUOTA_EXCEEDED},
     *                      409 {@code CENTER_NOT_EDITABLE}
     */
    Imported importShared(UUID centerId, UUID staffId, UUID sharedId) {
        UUID moov = centers.moovCenterId().orElseThrow(MediaService::notFound);
        MediaStore.Asset source = store.findShared(moov, sharedId).orElseThrow(MediaService::notFound);
        if (centerId.equals(moov)) {
            throw new ApiException(HttpStatus.CONFLICT, "MEDIA_SHARED_OWN", "Đây là ảnh của chính trung tâm MOOV.");
        }
        MediaStore.Asset existing = store.findBySource(centerId, "MOOV", sharedId.toString()).orElse(null);
        if (existing != null) {
            return new Imported(view(existing), false);
        }
        store.requireEditable(centerId);
        if (store.usedBytes(centerId) + source.sizeBytes() > store.quotaBytes(centerId)) {
            throw quotaExceeded();
        }
        UUID assetId = UUID.randomUUID();
        String key = "centers/" + centerId + "/media/" + assetId + "." + extensionOf(source.storageKey());
        MediaSniffer.Detected type = new MediaSniffer.Detected(source.kind(), source.contentType(), extensionOf(source.storageKey()));
        store.expectUpload(key, UPLOAD_CHECK_AFTER);
        try {
            storage.copyPrivate(source.storageKey(), key);
        } catch (IllegalArgumentException e) {
            // Moov xoá ảnh gốc đúng lúc đang nhập (đã qua findShared nhưng file không còn): như ảnh không tồn tại, không phải lỗi 500.
            store.settled(key);
            throw notFound();
        }
        try {
            // Ghi nguồn đi theo ảnh: ảnh Pixabay mà Moov chia sẻ vẫn phải ghi "Ảnh từ Pixabay" ở bản chép của trung tâm khác (điều khoản Pixabay).
            MediaStore.Asset asset = store.register(centerId, staffId, assetId, type, source.sizeBytes(), cleanName(source.title() == null ? source.originalName() : source.title()), key,
                    new MediaStore.Origin("MOOV", sharedId.toString(), source.attribution()));
            return new Imported(view(asset), true);
        } catch (DataIntegrityViolationException e) {
            deleteFile(key);
            return new Imported(view(store.findBySource(centerId, "MOOV", sharedId.toString()).orElseThrow(() -> e)), false);
        } catch (ApiException e) {
            deleteFile(key);
            throw e;
        }
    }

    /**
     * Chia sẻ hay thôi chia sẻ một ảnh của trung tâm MOOV vào kho ảnh chung.
     *
     * @throws ApiException 404 {@code MEDIA_NOT_FOUND}, 403 {@code MEDIA_SHARE_MOOV_ONLY} (chỉ trung tâm MOOV chia sẻ được), 409 {@code CENTER_NOT_EDITABLE}
     */
    MediaView setShared(UUID centerId, UUID staffId, UUID assetId, boolean shared, String title, List<String> tags) {
        if (!centers.isMoov(centerId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "MEDIA_SHARE_MOOV_ONLY", "Chỉ trung tâm MOOV chia sẻ ảnh vào kho ảnh chung.");
        }
        return view(store.setShared(centerId, staffId, assetId, shared, title, tags));
    }

    /** Tìm ảnh Pixabay (proxy: khoá chỉ ở server). @throws ApiException 503 {@code STOCK_OFF}, 502 {@code STOCK_UNAVAILABLE} */
    StockPage stockSearch(UUID centerId, String query, String lang, int page) {
        requireStock();
        StockPhotos.Results results;
        try {
            results = stock.search(query, lang, page);
        } catch (StockPhotos.StockException e) {
            throw stockError(e);
        }
        Set<String> imported = store.importedRefs(centerId, "PIXABAY", results.hits().stream().map(h -> Long.toString(h.id())).toList());
        return new StockPage(results.hits().stream().map(h -> new StockHitView(h.id(), h.preview(), h.width(), h.height(), h.tags(), h.user(), h.pageUrl(), imported.contains(Long.toString(h.id())))).toList(),
                results.total(), page);
    }

    /**
     * Nhập một ảnh Pixabay: server tra ảnh theo id rồi tải về (người dùng không đưa URL), qua cùng đường với tải lên (nhận diện loại, trần byte và điểm ảnh, quota). Ghi nguồn (tên tác giả,
     * trang gốc) theo điều khoản Pixabay. Nhập lại thì trả ảnh cũ.
     *
     * @throws ApiException 503 {@code STOCK_OFF}, 404 {@code STOCK_NOT_FOUND}, 502 {@code STOCK_UNAVAILABLE}, 413 {@code MEDIA_TOO_LARGE}, 415 {@code MEDIA_UNSUPPORTED}, 409 {@code QUOTA_EXCEEDED}
     */
    Imported importStock(UUID centerId, UUID staffId, long stockId) {
        requireStock();
        MediaStore.Asset existing = store.findBySource(centerId, "PIXABAY", Long.toString(stockId)).orElse(null);
        if (existing != null) {
            return new Imported(view(existing), false);
        }
        store.requireEditable(centerId);
        // Hết chỗ rồi thì khỏi gọi Pixabay: mỗi lượt gọi tốn một phần ngân sách chung của khoá (trần chung mỗi phút) và băng thông, mà kết quả vẫn là hết quota.
        if (store.usedBytes(centerId) >= store.quotaBytes(centerId)) {
            throw quotaExceeded();
        }
        StockPhotos.Photo photo;
        try {
            photo = stock.fetch(stockId, store.maxBytes(MediaSniffer.IMAGE));
        } catch (StockPhotos.StockException e) {
            throw stockError(e);
        }
        if (photo == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "STOCK_NOT_FOUND", "Không tìm thấy ảnh này ở Pixabay.");
        }
        Map<String, String> attribution = new LinkedHashMap<>();
        attribution.put("provider", "Pixabay");
        attribution.put("user", photo.user());
        attribution.put("pageUrl", photo.pageUrl());
        String attributionJson;
        try {
            attributionJson = json.writeValueAsString(attribution);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
        return upload(centerId, staffId, "pixabay-" + stockId, photo.bytes().length, new ByteArrayInputStream(photo.bytes()), new MediaStore.Origin("PIXABAY", Long.toString(stockId), attributionJson), true);
    }

    /** Đã nhập ảnh nguồn này (kho chung hay Pixabay) vào thư viện của trung tâm chưa: nhập lại không ghi file nên controller không tính vào hạn mức tải lên. */
    boolean alreadyImported(UUID centerId, String source, String ref) {
        return store.findBySource(centerId, source, ref).isPresent();
    }

    /** @throws ApiException 503 {@code STOCK_OFF} khi kho Pixabay tắt. Controller gọi TRƯỚC hạn mức: kho tắt thì lượt tìm hay nhập không làm gì nên không đáng tính. */
    void requireStock() {
        if (!stock.available()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "STOCK_OFF", "Kho ảnh Pixabay đang tắt.");
        }
    }

    private static ApiException stockError(StockPhotos.StockException e) {
        // Người dùng chỉ thấy "thử lại sau": lý do thật phải nằm trong log. Che khoá API phòng thông báo của thư viện HTTP kèm địa chỉ.
        String cause = e.getCause() == null ? "" : " | " + e.getCause().getClass().getSimpleName() + ": " + String.valueOf(e.getCause().getMessage()).replaceAll("key=[^&\\s]+", "key=***");
        log.warn("Kho ảnh Pixabay lỗi {}: {}{}", e.code(), e.getMessage(), cause);
        return switch (e.code()) {
            case "STOCK_OFF" -> new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "STOCK_OFF", "Kho ảnh Pixabay đang tắt.");
            case "STOCK_BUSY" -> new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "STOCK_BUSY", "Kho ảnh Pixabay đang bận. Thử lại sau một phút.");
            case "MEDIA_TOO_LARGE" -> new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "MEDIA_TOO_LARGE", "Ảnh quá lớn.");
            default -> new ApiException(HttpStatus.BAD_GATEWAY, "STOCK_UNAVAILABLE", "Không lấy được ảnh từ Pixabay. Thử lại sau ít phút.");
        };
    }

    private static String extensionOf(String storageKey) {
        return storageKey.substring(storageKey.lastIndexOf('.') + 1);
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "MEDIA_NOT_FOUND", "Không tìm thấy ảnh.");
    }

    /** File dự án mẫu đang mở để phát lại; {@code kind} là {@code PROJECT} hay {@code JR_PROJECT}. */
    record ProjectFile(String kind, long sizeBytes, InputStream stream) {
    }

    /**
     * Mở file dự án mẫu của trung tâm để giáo viên sửa tiếp ở Studio (J3: dự án mẫu Sân khấu Bé chỉ soạn được bằng chính trình soạn, nên phải tải lại được). URL ký của
     * {@link MediaView#url} là của bucket khác origin, trình duyệt cần CORS mới đọc được; api tự phát thì không cần, như file dự án của em.
     *
     * @throws ApiException 404 {@code MEDIA_NOT_FOUND} (không có, của trung tâm khác, không phải dự án, hay file đã mất)
     */
    ProjectFile openProject(UUID centerId, UUID assetId) {
        MediaStore.Asset asset = store.findProject(centerId, assetId).orElseThrow(MediaService::notFound);
        InputStream stream = storage.openPrivate(asset.storageKey()).orElseThrow(MediaService::notFound);
        return new ProjectFile(asset.kind(), asset.sizeBytes(), stream);
    }

    /** @throws ApiException 404 {@code MEDIA_NOT_FOUND} */
    void delete(UUID centerId, UUID staffId, UUID assetId) {
        MediaStore.Asset asset = store.remove(centerId, staffId, assetId);
        // Sau khi commit. Xoá file hỏng không làm hỏng yêu cầu (đã không còn dòng, không tốn quota): dấu ghi trong transaction
        // xoá dòng còn đó, MediaFileJanitor thử lại.
        deleteFile(asset.storageKey());
    }

    /**
     * Moov admin gỡ media vì khiếu nại (B10), kể cả khi đang dùng trong bài. Dòng và quota đã xoá trong transaction của
     * {@link MediaStore#removeForModeration}; file xoá sau khi commit.
     *
     * @throws ApiException 404 {@code MEDIA_NOT_FOUND}
     */
    void removeForModeration(UUID assetId, String reason, UUID actorStaffId) {
        MediaStore.RemovedMedia removed = store.removeForModeration(assetId, reason, actorStaffId);
        deleteFile(removed.asset().storageKey());
    }


    private static byte[] readHead(InputStream stream, int limit) {
        try {
            return stream.readNBytes(limit);
        } catch (IOException e) {
            throw new UncheckedIOException("Không đọc được file tải lên", e);
        }
    }

    /** Đọc thêm cho tới tổng {@code limit} byte (file ngắn hơn thì ít hơn). */
    private static byte[] readMore(InputStream stream, byte[] head, int limit) {
        if (head.length >= limit) {
            return head;
        }
        try {
            byte[] more = stream.readNBytes(limit - head.length);
            byte[] all = Arrays.copyOf(head, head.length + more.length);
            System.arraycopy(more, 0, all, head.length, more.length);
            return all;
        } catch (IOException e) {
            throw new UncheckedIOException("Không đọc được file tải lên", e);
        }
    }

    /**
     * Từ chối ảnh quá nhiều điểm ảnh hoặc không đọc được kích thước, TRƯỚC khi ghi file. Đọc từ phần đầu file, không giải mã:
     * ảnh khai 60.000×60.000 điểm nhưng nén còn vài MB làm trình duyệt của học sinh hết RAM khi hiện bài.
     *
     * @throws ApiException 400 {@code MEDIA_DIMENSIONS_TOO_LARGE}, 415 {@code MEDIA_DIMENSIONS_UNREADABLE} (mã riêng: web không được
     *                      nói "chỉ nhận PNG, JPEG, WebP" với một ảnh JPEG thật có metadata quá lớn ở đầu file)
     */
    private static void checkImageSize(byte[] head, MediaSniffer.Detected type, long maxPixels) {
        ImageDimensions.Size size = ImageDimensions.read(head, head.length, type.contentType()).orElseThrow(() ->
                new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "MEDIA_DIMENSIONS_UNREADABLE",
                        "Không đọc được kích thước ảnh. Hãy xuất lại ảnh thành PNG, JPEG hoặc WebP thông thường."));
        if (size.pixels() > maxPixels) {
            String limit = BigDecimal.valueOf(maxPixels).movePointLeft(6).stripTrailingZeros().toPlainString();
            throw new ApiException(HttpStatus.BAD_REQUEST, "MEDIA_DIMENSIONS_TOO_LARGE",
                    "Ảnh quá lớn (" + size.width() + "×" + size.height() + " điểm ảnh). Hãy thu nhỏ xuống tối đa " + limit + " triệu điểm ảnh.");
        }
    }

    /** File vừa tải lên chưa nằm trong bài nào. */
    private MediaView view(MediaStore.Asset asset) {
        return view(asset, 0, false);
    }

    private MediaView view(MediaStore.Asset asset, int usedInLessons, boolean inUse) {
        return new MediaView(asset.id(), asset.kind(), asset.contentType(), asset.sizeBytes(), asset.originalName(), asset.createdAt(),
                storage.signedUrl(asset.storageKey(), URL_TTL), usedInLessons, inUse, asset.source(), attribution(asset.attribution()), asset.title(), asset.tags(), asset.sharedAt() != null);
    }

    /** Ghi nguồn đã lưu ({@code {provider, user, pageUrl}}); không có hay hỏng thì null. */
    private Map<String, String> attribution(String text) {
        if (text == null) {
            return null;
        }
        try {
            Map<String, String> out = new LinkedHashMap<>();
            json.readTree(text).fields().forEachRemaining(e -> out.put(e.getKey(), e.getValue().asText()));
            return out;
        } catch (JsonProcessingException e) {
            return null;
        }
    }

    /** Xoá file rồi bỏ dấu. Lỗi chỉ ghi log: dấu còn đó, MediaFileJanitor thử lại. */
    void deleteFile(String key) {
        try {
            storage.deletePrivate(key);
            store.settled(key);
        } catch (RuntimeException e) {
            // Chỉ ghi key, không có dữ liệu người dùng.
            log.warn("Chưa xoá được file media {}, job dọn sẽ thử lại: {}", key, e.getClass().getSimpleName());
        }
    }

    /** Tên chỉ để hiển thị: bỏ phần thư mục và ký tự điều khiển, cắt độ dài. Không dùng làm tên file hay key. */
    static String cleanName(String raw) {
        String name = raw == null ? "" : raw;
        name = name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\')) + 1);
        // Cf: ký tự định dạng như U+202E (đảo chiều chữ), có thể làm "gpj.exe" hiện thành "exe.jpg" trong nhãn.
        name = name.replaceAll("[\\p{Cntrl}\\p{Cf}]", "").trim();
        if (name.length() > NAME_MAX) {
            name = name.substring(0, NAME_MAX);
        }
        return name.isEmpty() ? "file" : name;
    }

    private static ApiException quotaExceeded() {
        return new ApiException(HttpStatus.CONFLICT, "QUOTA_EXCEEDED", "Thư viện media đã đầy. Xoá bớt file hoặc mua thêm dung lượng ở Ví & Thanh toán.");
    }
}
