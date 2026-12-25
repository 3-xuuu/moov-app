package com.moovpark.moovapp.content.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.center.CenterStatusGuard;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Phần của {@code content} cho đọc to (K8): đọc snapshot để biết cần đọc chữ nào, lưu audio TTS thành media của trung tâm chủ khoá, và tra audio theo chữ. Module {@code ai} đi qua
 * {@link com.moovpark.moovapp.content.ReadAloudAudio} (mặt tiền công khai), không dùng class này trực tiếp. Cố ý KHÔNG {@code @Transactional} ở mức lớp: {@link #save} ghi file vào storage.
 *
 * <p>Snapshot bất biến ({@code course_versions}) nên không thể ghi id audio vào đó sau khi dựng xong (xuất bản đi trước, audio điền sau). Snapshot schema 16 chỉ ghi {@code readAloud: true}
 * (khoá cho em nhỏ: Sân khấu Bé, có dẫn chuyện); khoá khác đọc to khi trung tâm bật Giọng đọc AI ({@code courses.read_aloud_enabled}, V147). Audio được tra LÚC PHÁT theo chữ ({@link ReadAloudText#sourceRef}), nên bản xuất bản cũ không có cờ vẫn chạy y như trước.</p>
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
     * Khoá của trung tâm nhìn từ Giọng đọc AI, theo bản xuất bản mới nhất.
     *
     * @param narrated  snapshot có {@code readAloud} (đọc to kể cả khi chưa bật); @param enabled trung tâm đã bật Giọng đọc AI; @param chosen ngôn ngữ trung tâm chọn tạo giọng
     * @param languages ngôn ngữ của bản xuất bản, ngôn ngữ gốc đầu tiên (rỗng ở bản rất cũ: xuất bản lại mới tạo giọng được); @param texts các chữ đọc được, xem {@link #texts(UUID, UUID)}
     */
    public record Course(UUID versionId, boolean narrated, boolean enabled, List<String> chosen, List<String> languages, List<Text> texts) {
    }

    /** Audio của một chữ: {@code recorded} giọng thu thật; {@code voice} giọng TTS (null: dựng trước V147). */
    public record Voiced(boolean recorded, String voice) {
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
    private final CenterStatusGuard centerStatus;

    ReadAloudService(JdbcClient jdbc, ObjectMapper json, MediaService media, MediaStore store, CenterStatusGuard centerStatus) {
        this.centerStatus = centerStatus;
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

    /** Khoá CỦA CHÍNH trung tâm, bản xuất bản mới nhất; rỗng nếu chưa xuất bản, đã bị gỡ hay của trung tâm khác. Hai câu SELECT, đọc snapshot MỘT lần (Studio hỏi lại 5 giây một lần). */
    public Optional<Course> course(UUID centerId, UUID courseId) {
        record Row(UUID versionId, boolean enabled, List<String> chosen) {
        }
        return jdbc.sql("""
                        SELECT v.id, c.read_aloud_enabled, c.read_aloud_languages
                          FROM courses c JOIN course_versions v ON v.course_id = c.id AND v.center_id = c.center_id
                         WHERE c.id = :course AND c.center_id = :center AND c.removed_at IS NULL
                         ORDER BY v.version DESC LIMIT 1""")
                .param("course", courseId).param("center", centerId)
                .query((rs, i) -> new Row(rs.getObject("id", UUID.class), rs.getBoolean("read_aloud_enabled"), List.of((String[]) rs.getArray("read_aloud_languages").getArray()))).optional()
                .flatMap(row -> snapshot(centerId, row.versionId()).map(root -> new Course(row.versionId(), narrated(root), row.enabled(), row.chosen(), languages(root), texts(root))));
    }

    /** Trung tâm bật Giọng đọc AI cho khoá chưa (theo dòng khoá, không theo snapshot): hỏi lúc phát bài của khoá không có cờ trong snapshot. */
    public boolean enabled(UUID courseId) {
        return jdbc.sql("SELECT read_aloud_enabled FROM courses WHERE id = :course").param("course", courseId).query(Boolean.class).optional().orElse(false);
    }

    /**
     * Bật, tắt và chọn ngôn ngữ. Không đụng {@code updated_at}: đây không phải thay đổi nội dung nên khoá không thành "có thay đổi chưa xuất bản".
     *
     * @return false nếu trung tâm không có khoá này
     * @throws com.moovpark.moovapp.shared.error.ApiException 409 {@code CENTER_NOT_EDITABLE}
     */
    @Transactional
    public boolean configure(UUID centerId, UUID courseId, boolean enabled, List<String> chosen) {
        centerStatus.lockEditable(centerId);
        return jdbc.sql("UPDATE courses SET read_aloud_enabled = :enabled, read_aloud_languages = CAST(:chosen AS varchar[]) WHERE id = :course AND center_id = :center AND removed_at IS NULL")
                .param("enabled", enabled).param("chosen", "{" + String.join(",", chosen) + "}").param("course", courseId).param("center", centerId).update() == 1;
    }

    /**
     * Các chữ cần đọc của bản xuất bản, theo từng ngôn ngữ của khoá, bỏ trùng (cùng ngôn ngữ, cùng chữ thuần một lần). Ngôn ngữ thêm chỉ lấy bài ĐÃ có bản dịch trong snapshot (bài chưa dịch
     * em thấy chữ gốc, nên audio của chữ gốc ở ngôn ngữ gốc là đủ). Bỏ bài học EXAM (đọc to đề làm lộ phần cần đọc hiểu), trừ khoá có cờ trong snapshot: các khoá đó vốn đọc cả đề.
     */
    public List<Text> texts(UUID centerId, UUID versionId) {
        return snapshot(centerId, versionId).map(ReadAloudService::texts).orElse(List.of());
    }

    private static boolean narrated(JsonNode root) {
        return root.path("readAloud").asBoolean(false);
    }

    private static List<String> languages(JsonNode root) {
        List<String> languages = new ArrayList<>();
        root.path("languages").forEach(node -> languages.add(node.asText()));
        return languages;
    }

    private static List<Text> texts(JsonNode root) {
        boolean exams = narrated(root);
        List<String> languages = languages(root);
        Map<String, Text> out = new LinkedHashMap<>();
        for (int i = 0; i < languages.size(); i++) {
            String language = languages.get(i);
            if (!ReadAloudText.validLanguage(language)) {
                continue;
            }
            for (JsonNode module : root.path("modules")) {
                for (JsonNode lesson : module.path("lessons")) {
                    if (!exams && "EXAM".equals(lesson.path("kind").asText())) {
                        continue;
                    }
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
            if (!plain.isEmpty() && !ReadAloudText.deviceOnly(markdown)) {
                String hash = ReadAloudText.hash(plain);
                out.putIfAbsent(language + ":" + hash, new Text(language, hash, plain));
            }
        }
    }

    /** Trong {@code texts} (mọi ngôn ngữ), những chữ đã có audio theo {@link Text#key()}: MỘT câu SELECT cho tất cả. */
    public Map<String, Voiced> voiced(UUID centerId, Collection<Text> texts) {
        Map<String, String> keyByRef = new HashMap<>();
        texts.forEach(text -> keyByRef.put(ReadAloudText.sourceRef(text.language(), text.hash()), text.key()));
        Map<String, Voiced> out = new HashMap<>();
        store.speechInfo(centerId, keyByRef.keySet()).forEach((ref, info) -> out.put(keyByRef.get(ref), new Voiced(info.recorded(), info.voice())));
        return out;
    }

    /**
     * Lưu audio của một chữ (từ TTS). Gọi lại với cùng chữ thì không ghi thêm (media đã có trả về {@code false}), trừ khi {@code renew} và bản cũ khác giọng: khi đó bản mới thay bản cũ.
     *
     * @return true nếu vừa tạo mới, false nếu đã có
     * @throws com.moovpark.moovapp.shared.error.ApiException 415 {@code MEDIA_UNSUPPORTED}, 413 {@code MEDIA_TOO_LARGE}, 409 {@code CENTER_NOT_EDITABLE}
     */
    public boolean save(UUID centerId, UUID staffId, String language, String hash, byte[] bytes, String voice, boolean renew) {
        return media.storeSpeech(centerId, staffId, language, hash, bytes, voice, renew).created();
    }

    /**
     * Câu mẫu của bài luyện nói (moov-ai-be#11): audio nằm ở trung tâm CHỦ khoá, cùng kho và cùng khoá tra với audio đọc to, nên cả trung tâm chỉ tốn một lượt TTS cho mỗi câu.
     *
     * @param staffId người xuất bản khoá, đứng tên dòng media; @param audioId audio đã có, null là chưa dựng
     */
    public record Sample(UUID centerId, UUID staffId, String language, String hash, String plain, UUID audioId) {
    }

    /** Rỗng nếu khoá chưa xuất bản hay câu không có chữ nào để đọc. */
    public Optional<Sample> sample(UUID courseId, String language, String sentence) {
        String plain = ReadAloudText.plain(sentence);
        if (plain.isEmpty()) {
            return Optional.empty();
        }
        String hash = ReadAloudText.hash(plain);
        return jdbc.sql("SELECT center_id, published_by FROM course_versions WHERE course_id = :course ORDER BY version DESC LIMIT 1").param("course", courseId)
                .query((rs, i) -> new Sample(rs.getObject("center_id", UUID.class), rs.getObject("published_by", UUID.class), language, hash, plain, null)).optional()
                .map(s -> new Sample(s.centerId(), s.staffId(), language, hash, plain, audioIds(s.centerId(), language, List.of(hash)).get(hash)));
    }

    /** Trung tâm bị khoá thì không lưu được audio: hỏi TRƯỚC khi gọi TTS, để không trả tiền cho file sẽ bị bỏ. */
    public void requireEditable(UUID centerId) {
        centerStatus.checkEditable(centerId);
    }

    /** Lưu audio của câu mẫu; hai em bấm cùng lúc thì cả hai nhận cùng một file. */
    public UUID saveSample(Sample sample, byte[] bytes, String voice) {
        return media.storeSpeech(sample.centerId(), sample.staffId(), sample.language(), sample.hash(), bytes, voice, false).media().id();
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
