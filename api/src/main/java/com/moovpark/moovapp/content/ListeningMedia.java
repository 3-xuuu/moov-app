package com.moovpark.moovapp.content;

import com.moovpark.moovapp.content.internal.ListeningMediaStore;
import org.springframework.stereotype.Service;

import java.util.Optional;
import java.util.UUID;

/** API công khai của {@code content} cho file bài nghe: module {@code ai} đọc thành âm thanh rồi gửi byte về đây, không đụng bảng {@code media_assets}. */
@Service
public class ListeningMedia {

    private final ListeningMediaStore store;

    ListeningMedia(ListeningMediaStore store) {
        this.store = store;
    }

    /** Trung tâm còn nhận thêm file được không (hỏi trước khi trả tiền máy đọc). */
    public void requireRoom(UUID centerId) {
        store.requireRoom(centerId);
    }

    /** Lưu vào thư viện của trung tâm (tính dung lượng, nguồn AI). Cùng nội dung file đã có thì trả dòng cũ. */
    public UUID save(UUID centerId, UUID staffId, byte[] bytes) {
        return store.save(centerId, staffId, bytes);
    }

    /** URL ký của file; rỗng nếu không còn trong thư viện của trung tâm. */
    public Optional<String> url(UUID centerId, UUID mediaId) {
        return store.url(centerId, mediaId);
    }
}
