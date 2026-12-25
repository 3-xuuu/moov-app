package com.moovpark.moovapp.content;

import com.moovpark.moovapp.content.internal.ActivityDelivery;
import com.moovpark.moovapp.content.internal.ReadAloudService;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * API công khai của module {@code content} cho audio đọc to (K8; plan Nhóm 11 mục 3.6): module {@code ai} hỏi cần đọc chữ nào và ghi audio TTS về đây, không đọc snapshot hay bảng
 * {@code media_assets} trực tiếp. Chữ đọc, chữ thuần và khoá tra audio do {@code ReadAloudText} quyết định (một nơi, cho cả dựng lẫn phát).
 */
@Service
public class ReadAloudAudio {

    /** Một chữ cần audio: {@code language} của khoá, {@code hash} là khoá tra, {@code plain} là chữ thuần gửi TTS. */
    public record Text(String language, String hash, String plain) {

        /** Khoá duy nhất của chữ trong một khoá học: ngôn ngữ và hash (không chứa chữ). */
        public String key() {
            return language + ":" + hash;
        }
    }

    /**
     * Khoá của trung tâm nhìn từ Giọng đọc AI, theo bản xuất bản mới nhất.
     *
     * @param narrated  khoá cho em nhỏ (Sân khấu Bé, có dẫn chuyện): đọc to và tự đọc kể cả khi chưa bật; @param enabled trung tâm đã bật Giọng đọc AI
     * @param chosen    ngôn ngữ trung tâm chọn tạo giọng; @param languages ngôn ngữ của bản xuất bản, ngôn ngữ gốc đầu tiên; @param texts các chữ đọc được
     */
    public record Course(UUID versionId, boolean narrated, boolean enabled, List<String> chosen, List<String> languages, List<Text> texts) {
    }

    /** Audio đã có của một chữ: {@code recorded} giọng thu thật; {@code voice} giọng TTS (null: dựng trước V147). */
    public record Voiced(boolean recorded, String voice) {
    }

    private final ReadAloudService service;

    ReadAloudAudio(ReadAloudService service) {
        this.service = service;
    }

    /** Bản xuất bản mới nhất của khoá của chính trung tâm. */
    public Optional<UUID> latestVersion(UUID centerId, UUID courseId) {
        return service.latestVersion(centerId, courseId);
    }

    /** Rỗng nếu trung tâm không có khoá này hoặc khoá chưa xuất bản (khoá kho Moov không phải của trung tâm nên cũng rỗng). */
    public Optional<Course> course(UUID centerId, UUID courseId) {
        return service.course(centerId, courseId).map(c -> new Course(c.versionId(), c.narrated(), c.enabled(), c.chosen(), c.languages(), c.texts().stream().map(ReadAloudAudio::text).toList()));
    }

    /**
     * Bật, tắt Giọng đọc AI và chọn ngôn ngữ cho khoá của trung tâm. Có tác dụng ngay với bản đã xuất bản.
     *
     * @return false nếu trung tâm không có khoá này
     * @throws com.moovpark.moovapp.shared.error.ApiException 409 {@code CENTER_NOT_EDITABLE}
     */
    public boolean configure(UUID centerId, UUID courseId, boolean enabled, List<String> chosen) {
        return service.configure(centerId, courseId, enabled, chosen);
    }

    /** Các chữ đọc được của bản xuất bản (rỗng nếu không thuộc trung tâm); bỏ bài thi trừ khoá cho em nhỏ. */
    public List<Text> texts(UUID centerId, UUID versionId) {
        return service.texts(centerId, versionId).stream().map(ReadAloudAudio::text).toList();
    }

    private static Text text(ReadAloudService.Text t) {
        return new Text(t.language(), t.hash(), t.plain());
    }

    /** Trong {@code texts} (mọi ngôn ngữ), những chữ đã có audio, theo {@link Text#key()}: MỘT câu SELECT. */
    public Map<String, Voiced> voiced(UUID centerId, Collection<Text> texts) {
        Map<String, Voiced> out = new HashMap<>();
        service.voiced(centerId, texts.stream().map(t -> new ReadAloudService.Text(t.language(), t.hash(), t.plain())).toList())
                .forEach((key, voiced) -> out.put(key, new Voiced(voiced.recorded(), voiced.voice())));
        return out;
    }

    /**
     * Lưu audio TTS của một chữ thành media của trung tâm (loại nhận từ nội dung, trần byte như mọi media; KHÔNG tính quota của trung tâm). Đã có thì không ghi thêm;
     * {@code renew} thì bản TTS cũ khác giọng {@code voice} được thay, và chỉ mất khi bản mới đã lưu xong.
     *
     * @return true nếu vừa tạo
     * @throws com.moovpark.moovapp.shared.error.ApiException 415 {@code MEDIA_UNSUPPORTED}, 413 {@code MEDIA_TOO_LARGE}, 409 {@code CENTER_NOT_EDITABLE}
     */
    public boolean save(UUID centerId, UUID staffId, String language, String hash, byte[] bytes, String voice, boolean renew) {
        return service.save(centerId, staffId, language, hash, bytes, voice, renew);
    }

    /**
     * Câu mẫu của bài luyện nói (moov-ai-be#11).
     *
     * @param centerId trung tâm chủ khoá, nơi giữ audio; @param staffId người đứng tên dòng media; @param hash khoá tra; @param plain chữ thuần gửi TTS
     * @param audioUrl đường phát nếu đã có audio, null là chưa dựng
     */
    public record Sample(UUID centerId, UUID staffId, String language, String hash, String plain, String audioUrl) {
    }

    /** Câu mẫu của khoá đã xuất bản, kèm audio nếu có. Rỗng nếu khoá chưa xuất bản hay câu không có chữ nào để đọc. */
    public Optional<Sample> sample(UUID courseId, String language, String sentence) {
        return service.sample(courseId, language, sentence)
                .map(s -> new Sample(s.centerId(), s.staffId(), s.language(), s.hash(), s.plain(), s.audioId() == null ? null : ActivityDelivery.AUDIO_PATH + s.audioId()));
    }

    /**
     * Hỏi TRƯỚC khi gọi TTS: trung tâm bị khoá thì không lưu được audio, gọi là trả tiền cho file sẽ bị bỏ.
     *
     * @throws com.moovpark.moovapp.shared.error.ApiException 409 {@code CENTER_NOT_EDITABLE}
     */
    public void requireSavable(Sample sample) {
        service.requireEditable(sample.centerId());
    }

    /**
     * Lưu audio của câu mẫu (cùng luật với {@link #save}); hai em bấm cùng lúc thì cả hai nhận cùng một file.
     *
     * @return đường phát
     * @throws com.moovpark.moovapp.shared.error.ApiException như {@link #save}
     */
    public String saveSample(Sample sample, byte[] bytes, String voice) {
        return ActivityDelivery.AUDIO_PATH + service.saveSample(new ReadAloudService.Sample(sample.centerId(), sample.staffId(), sample.language(), sample.hash(), sample.plain(), null), bytes, voice);
    }
}
