package com.moovpark.moovapp.content;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * API công khai của module {@code content} cho module khác: khoá nào trung tâm được gắn mã, tên khoá để hiển thị.
 * Module khác không đọc bảng {@code courses} trực tiếp.
 */
@Service
public class CourseCatalog {

    /** Khoá của chính trung tâm. Khoá kho Moov ("Thêm vào app", plan mục 4.8) sẽ có nguồn {@code LIBRARY}. */
    public static final String SOURCE_OWN = "OWN";

    /** @param source {@link #SOURCE_OWN} hoặc {@code LIBRARY}: giá credit mỗi mã theo nguồn (setting {@code code.credit_cost}) */
    public record Course(UUID id, String title, String source) {
    }

    private final JdbcClient jdbc;

    CourseCatalog(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Khoá mà trung tâm này được phát mã. Khoá của trung tâm khác trả rỗng, như không tồn tại. */
    @Transactional(readOnly = true)
    public Optional<Course> findUsable(UUID centerId, UUID courseId) {
        return jdbc.sql("SELECT id, title FROM courses WHERE id = :id AND center_id = :center")
                .param("id", courseId).param("center", centerId)
                .query((rs, i) -> new Course(rs.getObject("id", UUID.class), rs.getString("title"), SOURCE_OWN))
                .optional();
    }

    /** Tên khoá, một câu SELECT cho cả danh sách. Id không tồn tại thì vắng trong kết quả. */
    @Transactional(readOnly = true)
    public Map<UUID, String> titles(Collection<UUID> courseIds) {
        Map<UUID, String> titles = new HashMap<>();
        if (courseIds.isEmpty()) {
            return titles;
        }
        jdbc.sql("SELECT id, title FROM courses WHERE id IN (:ids)")
                .param("ids", courseIds)
                .query((rs, i) -> titles.put(rs.getObject("id", UUID.class), rs.getString("title")))
                .list();
        return titles;
    }
}
