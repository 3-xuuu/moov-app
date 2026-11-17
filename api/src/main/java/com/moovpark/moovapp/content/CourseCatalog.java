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

    /** Khoá của chính trung tâm. */
    public static final String SOURCE_OWN = "OWN";

    /** Khoá kho Moov trung tâm đã "Thêm vào app" (plan mục 4.8). */
    public static final String SOURCE_LIBRARY = "LIBRARY";

    /** @param source {@link #SOURCE_OWN} hoặc {@link #SOURCE_LIBRARY}: giá credit mỗi mã theo nguồn (setting {@code code.credit_cost}) */
    public record Course(UUID id, String title, String source) {
    }

    private final JdbcClient jdbc;

    CourseCatalog(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Khoá mà trung tâm này được phát mã: khoá của chính nó, hoặc khoá kho đã thêm vào app và chưa gỡ. Khoá của trung tâm
     * khác (kể cả khoá kho chưa thêm) trả rỗng, như không tồn tại.
     */
    @Transactional(readOnly = true)
    public Optional<Course> findUsable(UUID centerId, UUID courseId) {
        return jdbc.sql("""
                        SELECT c.id, c.title, CASE WHEN c.center_id = :center THEN 'OWN' ELSE 'LIBRARY' END AS source
                          FROM courses c
                         WHERE c.id = :id AND c.removed_at IS NULL
                           AND (c.center_id = :center
                                OR EXISTS (SELECT 1 FROM center_courses cc
                                            WHERE cc.center_id = :center AND cc.course_id = c.id AND cc.removed_at IS NULL))""")
                .param("id", courseId).param("center", centerId)
                .query((rs, i) -> new Course(rs.getObject("id", UUID.class), rs.getString("title"), rs.getString("source")))
                .optional();
    }

    /**
     * Khoá còn sống (chưa bị Moov admin gỡ vì khiếu nại), KHÔNG xét việc trung tâm đã gỡ khoá khỏi app. Dùng cho mã đã
     * phát: trung tâm gỡ khoá khỏi app thì không tạo lô mới, nhưng mã đã bán vẫn kích hoạt được (plan mục 4.8, B1).
     */
    @Transactional(readOnly = true)
    public boolean isLive(UUID courseId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM courses WHERE id = :id AND removed_at IS NULL)")
                .param("id", courseId).query(Boolean.class).single();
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

    /**
     * Thế giới của các khoá, KỂ CẢ khoá đã bị gỡ (danh sách lô mã vẫn phải hiện ảnh khoá của lô cũ). Khoá chưa chọn thế giới hay không
     * có thì vắng trong kết quả.
     */
    @Transactional(readOnly = true)
    public Map<UUID, String> worlds(Collection<UUID> courseIds) {
        Map<UUID, String> worlds = new HashMap<>();
        if (courseIds.isEmpty()) {
            return worlds;
        }
        jdbc.sql("SELECT id, world FROM courses WHERE id IN (:ids) AND world IS NOT NULL")
                .param("ids", courseIds)
                .query((rs, i) -> worlds.put(rs.getObject("id", UUID.class), rs.getString("world")))
                .list();
        return worlds;
    }

    /** @param world thế giới trung tâm chọn ở Studio; null nếu chưa chọn (app tự chọn theo id khoá) */
    public record Summary(String title, String world) {
    }

    /** Tên và thế giới của các khoá CÒN SỐNG (chưa bị Moov admin gỡ), một câu SELECT. Id không tồn tại hay đã gỡ thì vắng trong kết quả. */
    @Transactional(readOnly = true)
    public Map<UUID, Summary> summaries(Collection<UUID> courseIds) {
        Map<UUID, Summary> summaries = new HashMap<>();
        if (courseIds.isEmpty()) {
            return summaries;
        }
        jdbc.sql("SELECT id, title, world FROM courses WHERE id IN (:ids) AND removed_at IS NULL")
                .param("ids", courseIds)
                .query((rs, i) -> summaries.put(rs.getObject("id", UUID.class), new Summary(rs.getString("title"), rs.getString("world"))))
                .list();
        return summaries;
    }

    /**
     * Số khoá của chính trung tâm có thay đổi chưa xuất bản (chưa từng xuất bản, hoặc sửa sau lần xuất bản gần nhất).
     * Khoá đã bị gỡ không tính.
     */
    @Transactional(readOnly = true)
    public long countUnpublished(UUID centerId) {
        return jdbc.sql("""
                        SELECT count(*) FROM courses
                         WHERE center_id = :center AND removed_at IS NULL AND (published_at IS NULL OR updated_at > published_at)""")
                .param("center", centerId).query(Long.class).single();
    }
}
