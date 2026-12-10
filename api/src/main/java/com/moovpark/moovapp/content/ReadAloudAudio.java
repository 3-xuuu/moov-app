package com.moovpark.moovapp.content;

import com.moovpark.moovapp.content.internal.ReadAloudService;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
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

    private final ReadAloudService service;

    ReadAloudAudio(ReadAloudService service) {
        this.service = service;
    }

    /** Bản xuất bản mới nhất của khoá của chính trung tâm. */
    public Optional<UUID> latestVersion(UUID centerId, UUID courseId) {
        return service.latestVersion(centerId, courseId);
    }

    public boolean readAloud(UUID centerId, UUID versionId) {
        return service.readAloud(centerId, versionId);
    }

    /** Các chữ cần đọc của bản xuất bản (rỗng nếu bản không đọc to hoặc không thuộc trung tâm). */
    public List<Text> texts(UUID centerId, UUID versionId) {
        return service.texts(centerId, versionId).stream().map(t -> new Text(t.language(), t.hash(), t.plain())).toList();
    }

    /**
     * Các chữ cần đọc của bản xuất bản, đọc snapshot MỘT lần; rỗng nếu bản không có hay không đọc to (khác với "đọc to nhưng không có chữ nào": danh sách rỗng).
     */
    public Optional<List<Text>> textsIfReadAloud(UUID centerId, UUID versionId) {
        return service.textsIfReadAloud(centerId, versionId).map(list -> list.stream().map(t -> new Text(t.language(), t.hash(), t.plain())).toList());
    }

    /** Trong {@code texts} (mọi ngôn ngữ), {@link Text#key()} của những chữ đã có audio: MỘT câu SELECT. */
    public Set<String> voicedKeys(UUID centerId, Collection<Text> texts) {
        return service.voicedKeys(centerId, texts.stream().map(t -> new ReadAloudService.Text(t.language(), t.hash(), t.plain())).toList());
    }

    /** Trong {@code hashes}, những chữ đã có audio ở ngôn ngữ {@code language}. */
    public Set<String> voiced(UUID centerId, String language, Collection<String> hashes) {
        return service.voiced(centerId, language, hashes);
    }

    /**
     * Lưu audio TTS của một chữ thành media của trung tâm (loại nhận từ nội dung, trần byte như mọi media; KHÔNG tính quota của trung tâm). Đã có thì không ghi thêm.
     *
     * @return true nếu vừa tạo
     * @throws com.moovpark.moovapp.shared.error.ApiException 415 {@code MEDIA_UNSUPPORTED}, 413 {@code MEDIA_TOO_LARGE}, 409 {@code CENTER_NOT_EDITABLE}
     */
    public boolean save(UUID centerId, UUID staffId, String language, String hash, byte[] bytes) {
        return service.save(centerId, staffId, language, hash, bytes);
    }
}
