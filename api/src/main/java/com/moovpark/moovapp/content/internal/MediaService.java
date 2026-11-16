package com.moovpark.moovapp.content.internal;

import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import com.moovpark.moovapp.storage.FileStorage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.time.Instant;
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

    record MediaView(UUID id, String kind, String contentType, long sizeBytes, String originalName, Instant createdAt, String url) {
    }

    /** @param quotaBytes trần của trung tâm (setting {@code storage.quota_bytes}); các trần còn lại là theo từng file */
    record Usage(long usedBytes, long quotaBytes, long maxImageBytes, long maxAudioBytes) {
    }

    private final MediaStore store;
    private final FileStorage storage;

    MediaService(MediaStore store, FileStorage storage) {
        this.store = store;
        this.storage = storage;
    }

    Usage usage(UUID centerId) {
        return new Usage(store.usedBytes(centerId), store.quotaBytes(), store.maxBytes(MediaSniffer.IMAGE), store.maxBytes(MediaSniffer.AUDIO));
    }

    PageResponse<MediaView> list(UUID centerId, String kind, Paging paging) {
        PageResponse<MediaStore.Asset> page = store.list(centerId, kind, paging);
        return new PageResponse<>(page.items().stream().map(this::view).toList(), page.page(), page.size(), page.total());
    }

    /**
     * @param size kích thước thật của file (đã nằm trên đĩa, do Spring đo), không phải số client khai
     * @throws ApiException 400 {@code MEDIA_EMPTY}, 415 {@code MEDIA_UNSUPPORTED}, 413 {@code MEDIA_TOO_LARGE},
     *                      409 {@code QUOTA_EXCEEDED}, 409 {@code CENTER_NOT_EDITABLE}
     */
    MediaView upload(UUID centerId, UUID staffId, String originalName, long size, InputStream stream) {
        if (size <= 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "MEDIA_EMPTY", "File rỗng.");
        }
        store.requireEditable(centerId);

        BufferedInputStream in = new BufferedInputStream(stream, MediaSniffer.HEAD_BYTES * 2);
        MediaSniffer.Detected type = sniff(in);
        long max = store.maxBytes(type.kind());
        if (size > max) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "MEDIA_TOO_LARGE",
                    (MediaSniffer.IMAGE.equals(type.kind()) ? "Ảnh" : "Audio") + " tối đa " + max / (1024 * 1024) + " MB.");
        }
        // Từ chối sớm khi chắc chắn hết chỗ, để không ghi 20MB rồi mới báo. Câu giữ chỗ ở register mới là bản quyết định.
        if (store.usedBytes(centerId) + size > store.quotaBytes()) {
            throw quotaExceeded();
        }

        UUID assetId = UUID.randomUUID();
        String key = "centers/" + centerId + "/media/" + assetId + "." + type.extension();
        // Dấu "file có thể mồ côi" ghi TRƯỚC khi có file: máy sập ở bất kỳ bước nào sau đây thì MediaFileJanitor vẫn biết key.
        store.expectUpload(key, UPLOAD_CHECK_AFTER);
        storage.putPrivate(key, in, size, type.contentType());
        try {
            MediaStore.Asset asset = store.register(centerId, staffId, assetId, type, size, cleanName(originalName), key);
            return view(asset);
        } catch (ApiException e) {
            // Bị từ chối rõ ràng (hết chỗ, trung tâm bị khoá): transaction đã rollback, không có dòng nào, xoá file đi.
            deleteFile(key);
            throw e;
        }
        // Lỗi khác (đứt kết nối lúc commit...) KHÔNG xoá file: không biết dòng đã commit chưa. Nếu đã commit mà xoá file thì
        // còn lại một dòng trỏ vào file không có (hỏng thật). Dấu vẫn còn: một ngày sau MediaFileJanitor xem key có dòng
        // media không rồi mới xoá.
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

    private MediaSniffer.Detected sniff(BufferedInputStream in) {
        byte[] head = new byte[MediaSniffer.HEAD_BYTES];
        int read;
        try {
            in.mark(MediaSniffer.HEAD_BYTES);
            read = in.readNBytes(head, 0, head.length);
            in.reset();
        } catch (IOException e) {
            throw new UncheckedIOException("Không đọc được file tải lên", e);
        }
        return MediaSniffer.detect(head, read).orElseThrow(() -> new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "MEDIA_UNSUPPORTED",
                "Chỉ nhận ảnh PNG, JPEG, WebP và audio MP3, M4A, WAV."));
    }

    private MediaView view(MediaStore.Asset asset) {
        return new MediaView(asset.id(), asset.kind(), asset.contentType(), asset.sizeBytes(), asset.originalName(), asset.createdAt(),
                storage.signedUrl(asset.storageKey(), URL_TTL));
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
        return new ApiException(HttpStatus.CONFLICT, "QUOTA_EXCEEDED", "Thư viện media đã đầy. Xoá bớt file hoặc liên hệ Moov.");
    }
}
