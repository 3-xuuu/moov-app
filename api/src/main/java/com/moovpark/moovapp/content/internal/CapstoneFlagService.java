package com.moovpark.moovapp.content.internal;

import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/** Cờ "dự án tốt nghiệp" của bài học (K5c). Mỗi khoá tối đa một bài (chỉ mục duy nhất), không áp cho đề thi. Đổi cờ là thay đổi chưa xuất bản của khoá. */
@Service
class CapstoneFlagService {

    private final JdbcClient jdbc;
    private final CourseTreeService tree;

    CapstoneFlagService(JdbcClient jdbc, CourseTreeService tree) {
        this.jdbc = jdbc;
        this.tree = tree;
    }

    @Transactional(readOnly = true)
    boolean get(UUID centerId, UUID courseId, UUID lessonId) {
        return jdbc.sql("SELECT capstone FROM lessons WHERE id = :id AND course_id = :course AND center_id = :center").param("id", lessonId).param("course", courseId).param("center", centerId)
                .query(Boolean.class).optional().orElseThrow(CapstoneFlagService::notFound);
    }

    /**
     * @throws ApiException 404 {@code LESSON_NOT_FOUND}, 409 {@code CAPSTONE_NOT_FOR_EXAM}, 409 {@code CAPSTONE_EXISTS} (khoá đã có bài học dự án tốt nghiệp khác)
     */
    @Transactional
    boolean set(UUID centerId, UUID courseId, UUID lessonId, boolean capstone) {
        tree.lockCourse(centerId, courseId);
        tree.requireLesson(courseId, lessonId);
        String kind = jdbc.sql("SELECT kind FROM lessons WHERE id = :id").param("id", lessonId).query(String.class).single();
        if (capstone && "EXAM".equals(kind)) {
            throw new ApiException(HttpStatus.CONFLICT, "CAPSTONE_NOT_FOR_EXAM", "Đề thi không thể là dự án tốt nghiệp: dùng một bài học thường chứa bài dự án.");
        }
        try {
            jdbc.sql("UPDATE lessons SET capstone = :capstone, updated_at = clock_timestamp() WHERE id = :id").param("capstone", capstone).param("id", lessonId).update();
        } catch (DuplicateKeyException e) {
            throw new ApiException(HttpStatus.CONFLICT, "CAPSTONE_EXISTS", "Khoá này đã có một bài học dự án tốt nghiệp. Bỏ đánh dấu bài kia trước.");
        }
        tree.touch(courseId);
        return capstone;
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "LESSON_NOT_FOUND", "Không tìm thấy bài học.");
    }
}
