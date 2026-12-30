package com.moovpark.moovapp.content;

import com.moovpark.moovapp.content.internal.CourseSourceStore;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.util.Optional;
import java.util.UUID;

/** API công khai của {@code content} cho ảnh trong file giáo án (T6, T7): module {@code ai} giữ tạm file để job nền đọc lại kèm ảnh, rồi lưu ảnh vào thư viện của trung tâm. */
@Service
public class CourseSources {

    private final CourseSourceStore store;

    CourseSources(CourseSourceStore store) {
        this.store = store;
    }

    /** Giữ tạm file trong bucket riêng tư (tự xoá sau một ngày). Trả key. Đóng luồng {@code content}. */
    public String stash(UUID centerId, InputStream content, long length, String contentType) {
        return store.stash(centerId, content, length, contentType);
    }

    /** Người gọi PHẢI đóng luồng. Rỗng nếu file đã bị dọn. */
    public Optional<InputStream> open(String key) {
        return store.open(key);
    }

    public void discard(String key) {
        store.discard(key);
    }

    /**
     * Lưu một ảnh vào thư viện (tính dung lượng, nguồn AI, cùng nội dung thì trả dòng cũ).
     *
     * @throws com.moovpark.moovapp.shared.error.ApiException ảnh không nhận được hay trung tâm hết chỗ
     */
    public UUID saveImage(UUID centerId, UUID staffId, byte[] bytes) {
        return store.saveImage(centerId, staffId, bytes);
    }
}
