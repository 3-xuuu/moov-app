package com.moovpark.moovapp.content.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Phần của {@code content} cho đọc to (K8): đọc snapshot để biết cần đọc chữ nào, lưu audio TTS thành media của trung tâm chủ khoá, và tra audio theo chữ. Module {@code ai} đi qua
 * {@link com.moovpark.moovapp.content.ReadAloudAudio} (mặt tiền công khai), không dùng class này trực tiếp. Cố ý KHÔNG {@code @Transactional}: {@link #save} ghi file vào storage.
 *
 * <p>Snapshot bất biến ({@code course_versions}) nên không thể ghi id audio vào đó sau khi dựng xong (xuất bản đi trước, audio điền sau). Snapshot schema 16 chỉ ghi {@code readAloud: true}
 * (khoá này đọc to); audio được tra LÚC PHÁT theo chữ ({@link ReadAloudText#sourceRef}), nên bản xuất bản cũ không có cờ vẫn chạy y như trước.</p>
 */
@Service
public class ReadAloudService {

    /** @param language ngôn ngữ của khoá; @param hash khoá tra audio; @param plain chữ thuần gửi TTS */
    public record Text(String language, String hash, String plain) {

        /** Khoá duy nhất của chữ trong một khoá học: ngôn ngữ và hash (không chứa chữ). */
        public String key() {
            return language + ":" + hash;
        }
    }

    /**
     * File audio để phát lại. CHƯA mở file: {@link #open} mở luồng khi thật sự ghi phản hồi, để request bị huỷ trước đó không làm rò tay cầm file.
     */
    public record Audio(String contentType, long sizeBytes, String storageKey) {
    }

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final MediaService media;
    private final MediaStore store;

    ReadAloudService(JdbcClient jdbc, ObjectMapper json, MediaService media, MediaStore store) {
        this.jdbc = jdbc;
        this.json = json;
        this.media = media;
        this.store = store;
    }

    /** Bản xuất bản mới nhất của khoá CỦA CHÍNH trung tâm (khoá kho Moov không phải của họ). */
    public Optional<UUID> latestVersion(UUID centerId, UUID courseId) {
        return jdbc.sql("SELECT id FROM course_versions WHERE course_id = :course AND center_id = :center ORDER BY version DESC LIMIT 1")
                .param("course", courseId).param("center", centerId).query(UUID.class).optional();
    }

    /** Snapshot của bản {@code versionId} thuộc {@code centerId}; rỗng nếu không có hay của trung tâm khác (tin id từ job, nhưng vẫn kiểm chủ). */
    private Optional<JsonNode> snapshot(UUID centerId, UUID versionId) {
        return jdbc.sql("SELECT snapshot::text FROM course_versions WHERE id = :id AND center_id = :center").param("id", versionId).param("center", centerId).query(String.class).optional()
                .map(text -> {
                    try {
                        return json.readTree(text);
                    } catch (JsonProcessingException e) {
                        throw new IllegalStateException("Snapshot của bản " + versionId + " không phải JSON", e);
                    }
                });
    }

    /** Bản này có đọc to không (snapshot schema 16 có {@code readAloud: true}; bản cũ không có thì không). */
    public boolean readAloud(UUID centerId, UUID versionId) {
        return snapshot(centerId, versionId).map(root -> root.path("readAloud").asBoolean(false)).orElse(false);
    }

    /**
     * Các chữ cần đọc của bản xuất bản, theo từng ngôn ngữ của khoá, bỏ trùng (cùng ngôn ngữ, cùng chữ thuần một lần). Ngôn ngữ thêm chỉ lấy bài ĐÃ có bản dịch trong snapshot (bài chưa dịch
     * em thấy chữ gốc, nên audio của chữ gốc ở ngôn ngữ gốc là đủ). Rỗng nếu bản không đọc to.
     */
    public List<Text> texts(UUID centerId, UUID versionId) {
        return snapshot(centerId, versionId).map(ReadAloudService::texts).orElse(List.of());
    }

    /**
     * Như {@link #texts} nhưng đọc snapshot MỘT lần và phân biệt "bản không đọc to" (rỗng) với "đọc to nhưng không có chữ" (danh sách rỗng): dòng trạng thái ở Studio hỏi lại 5 giây một lần
     * nên không được đọc snapshot hai lần cho mỗi lượt.
     */
    public Optional<List<Text>> textsIfReadAloud(UUID centerId, UUID versionId) {
        return snapshot(centerId, versionId).filter(root -> root.path("readAloud").asBoolean(false)).map(ReadAloudService::texts);
    }

    private static List<Text> texts(JsonNode root) {
        if (!root.path("readAloud").asBoolean(false)) {
            return List.of();
        }
        List<String> languages = new ArrayList<>();
        root.path("languages").forEach(node -> languages.add(node.asText()));
        Map<String, Text> out = new LinkedHashMap<>();
        for (int i = 0; i < languages.size(); i++) {
            String language = languages.get(i);
            if (!ReadAloudText.validLanguage(language)) {
                continue;
            }
            for (JsonNode module : root.path("modules")) {
                for (JsonNode lesson : module.path("lessons")) {
                    for (JsonNode activity : lesson.path("activities")) {
                        JsonNode content = i == 0 ? activity.path("content") : activity.path("texts").path(language).path("content");
                        if (!content.isObject()) {
                            continue;
                        }
                        add(out, language, ReadAloudText.texts(activity.path("type").asText(), content));
                    }
                }
            }
            // Lời mở đầu của khoá (Nhóm 13): bản gốc ở gốc snapshot, bản dịch ở texts.<ngôn ngữ>.intro (chỉ khi cùng số khung với bản gốc, như lúc phát).
            JsonNode baseIntro = root.path("intro");
            JsonNode translated = root.path("texts").path(language).path("intro");
            if (i == 0) {
                add(out, language, ReadAloudText.introTexts(baseIntro));
            } else if (translated.isArray() && translated.size() == baseIntro.size()) {
                add(out, language, ReadAloudText.introTexts(translated));
            }
        }
        return List.copyOf(out.values());
    }

    private static void add(Map<String, Text> out, String language, List<String> markdowns) {
        for (String markdown : markdowns) {
            String plain = ReadAloudText.plain(markdown);
            if (!plain.isEmpty()) {
                String hash = ReadAloudText.hash(plain);
                out.putIfAbsent(language + ":" + hash, new Text(language, hash, plain));
            }
        }
    }

    /** Trong {@code texts} (mọi ngôn ngữ), khoá {@link Text#key()} của những chữ đã có audio (TTS hay giọng thu): MỘT câu SELECT cho tất cả. */
    public Set<String> voicedKeys(UUID centerId, Collection<Text> texts) {
        if (texts.isEmpty()) {
            return Set.of();
        }
        Map<String, String> keyByRef = new HashMap<>();
        texts.forEach(text -> keyByRef.put(ReadAloudText.sourceRef(text.language(), text.hash()), text.key()));
        Set<String> out = new HashSet<>();
        store.speechIds(centerId, keyByRef.keySet()).keySet().forEach(ref -> out.add(keyByRef.get(ref)));
        return out;
    }

    /** Trong {@code hashes}, những chữ đã có audio (TTS hay giọng thu) ở ngôn ngữ {@code language}. */
    public Set<String> voiced(UUID centerId, String language, Collection<String> hashes) {
        if (hashes.isEmpty()) {
            return Set.of();
        }
        Map<String, String> byRef = new HashMap<>();
        hashes.forEach(hash -> byRef.put(ReadAloudText.sourceRef(language, hash), hash));
        Set<String> out = new HashSet<>();
        store.speechIds(centerId, byRef.keySet()).keySet().forEach(ref -> out.add(byRef.get(ref)));
        return out;
    }

    /**
     * Lưu audio của một chữ (từ TTS). Gọi lại với cùng chữ thì không ghi thêm (media đã có trả về {@code false}).
     *
     * @return true nếu vừa tạo mới, false nếu đã có
     * @throws com.moovpark.moovapp.shared.error.ApiException 415 {@code MEDIA_UNSUPPORTED}, 413 {@code MEDIA_TOO_LARGE}, 409 {@code CENTER_NOT_EDITABLE}
     */
    public boolean save(UUID centerId, UUID staffId, String language, String hash, byte[] bytes) {
        return media.storeSpeech(centerId, staffId, language, hash, bytes).created();
    }

    /** Id media audio theo hash chữ ở ngôn ngữ {@code language}, cho {@link ActivityDelivery}; chữ chưa có audio vắng. */
    Map<String, UUID> audioIds(UUID centerId, String language, Collection<String> hashes) {
        Map<String, String> byRef = new HashMap<>();
        hashes.forEach(hash -> byRef.put(ReadAloudText.sourceRef(language, hash), hash));
        Map<String, UUID> out = new HashMap<>();
        store.speechIds(centerId, byRef.keySet()).forEach((ref, id) -> out.put(byRef.get(ref), id));
        return out;
    }

    /** Thông tin audio đọc to theo id media (đường công khai); chưa mở file. */
    public Optional<Audio> find(UUID mediaId) {
        return media.findSpeech(mediaId).map(speech -> new Audio(speech.contentType(), speech.sizeBytes(), speech.storageKey()));
    }

    /** Mở luồng của {@code audio}; người gọi PHẢI đóng. Rỗng nếu file không còn trong storage. */
    public Optional<InputStream> open(Audio audio) {
        return media.openSpeechFile(audio.storageKey());
    }
}
