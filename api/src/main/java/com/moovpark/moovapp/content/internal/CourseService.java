package com.moovpark.moovapp.content.internal;

import com.moovpark.moovapp.center.CenterStatusGuard;
import com.moovpark.moovapp.content.CourseCatalog;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Service
class CourseService {

    record CourseView(UUID id, String title, String source, Instant createdAt) {
    }

    private final JdbcClient jdbc;
    private final CenterStatusGuard centerStatus;

    CourseService(JdbcClient jdbc, CenterStatusGuard centerStatus) {
        this.jdbc = jdbc;
        this.centerStatus = centerStatus;
    }

    /**
     * Khoá của chính trung tâm (mặc định): đây là danh sách Studio, và mọi khoá ở đây mở được cây nháp.
     * {@code includeLibrary}: thêm khoá kho Moov đã "Thêm vào app" và chưa gỡ (nguồn LIBRARY, plan mục 4.8), cho form tạo
     * lô mã. Khoá kho KHÔNG mở được ở Studio ({@code /api/admin/courses/{id}} lọc theo {@code center_id}: 404); xem chúng ở
     * {@code /api/admin/library/{id}}. {@code createdAt} của khoá kho là lúc trung tâm thêm nó.
     */
    @Transactional(readOnly = true)
    PageResponse<CourseView> list(UUID centerId, boolean includeLibrary, Paging paging) {
        long total = jdbc.sql("""
                        SELECT (SELECT count(*) FROM courses WHERE center_id = :center AND removed_at IS NULL)
                             + (SELECT CASE WHEN :library THEN count(*) ELSE 0 END
                                  FROM center_courses cc JOIN courses c ON c.id = cc.course_id
                                 WHERE cc.center_id = :center AND cc.removed_at IS NULL AND c.removed_at IS NULL)""")
                .param("center", centerId).param("library", includeLibrary).query(Long.class).single();
        List<CourseView> items = jdbc.sql("""
                        SELECT id, title, 'OWN' AS source, created_at FROM courses WHERE center_id = :center AND removed_at IS NULL
                        UNION ALL
                        SELECT c.id, c.title, 'LIBRARY', cc.added_at
                          FROM center_courses cc JOIN courses c ON c.id = cc.course_id
                         WHERE :library AND cc.center_id = :center AND cc.removed_at IS NULL AND c.removed_at IS NULL
                         ORDER BY created_at DESC, id LIMIT :limit OFFSET :offset""")
                .param("center", centerId).param("library", includeLibrary).param("limit", paging.size()).param("offset", paging.offset())
                .query((rs, i) -> new CourseView(rs.getObject("id", UUID.class), rs.getString("title"), rs.getString("source"),
                        rs.getObject("created_at", OffsetDateTime.class).toInstant()))
                .list();
        return new PageResponse<>(items, paging.page(), paging.size(), total);
    }

    /**
     * Khoá của một trung tâm cho Moov admin gỡ nội dung (A5), kể cả khoá đã gỡ (để biết đã gỡ). Khoá đang có trước, mới
     * trước. {@code centersUsing}: số trung tâm đang dạy khoá kho này, tức số trung tâm bị ảnh hưởng nếu gỡ. Hai câu SELECT.
     */
    @Transactional(readOnly = true)
    public PageResponse<ModeratedCourse> moderationList(UUID centerId, Paging paging) {
        long total = jdbc.sql("SELECT count(*) FROM courses WHERE center_id = :center")
                .param("center", centerId).query(Long.class).single();
        List<ModeratedCourse> items = jdbc.sql("""
                        SELECT c.id, c.title, c.created_at, c.published_at, c.is_library, c.removed_at,
                               (SELECT count(*) FROM center_courses cc
                                 WHERE cc.course_id = c.id AND cc.removed_at IS NULL) AS centers_using
                          FROM courses c
                         WHERE c.center_id = :center
                         ORDER BY c.removed_at IS NOT NULL, c.created_at DESC, c.id
                         LIMIT :limit OFFSET :offset""")
                .param("center", centerId).param("limit", paging.size()).param("offset", paging.offset())
                .query((rs, i) -> new ModeratedCourse(rs.getObject("id", UUID.class), rs.getString("title"),
                        instant(rs.getObject("created_at", OffsetDateTime.class)),
                        instant(rs.getObject("published_at", OffsetDateTime.class)), rs.getBoolean("is_library"),
                        rs.getLong("centers_using"), instant(rs.getObject("removed_at", OffsetDateTime.class))))
                .list();
        return new PageResponse<>(items, paging.page(), paging.size(), total);
    }

    /** @param library đang nằm trong kho giáo trình Moov (chỉ khoá của trung tâm MOOV) */
    record ModeratedCourse(UUID id, String title, Instant createdAt, Instant publishedAt, boolean library, long centersUsing,
                           Instant removedAt) {
    }

    private static Instant instant(OffsetDateTime value) {
        return value == null ? null : value.toInstant();
    }

    @Transactional
    CourseView create(UUID centerId, String title, UUID actorStaffId) {
        centerStatus.lockEditable(centerId);
        return jdbc.sql("""
                        INSERT INTO courses (center_id, title, created_by) VALUES (:center, :title, :actor)
                        RETURNING id, title, created_at""")
                .param("center", centerId).param("title", title).param("actor", actorStaffId)
                .query(CourseService::map)
                .single();
    }

    private static CourseView map(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        return new CourseView(rs.getObject("id", UUID.class), rs.getString("title"), CourseCatalog.SOURCE_OWN,
                rs.getObject("created_at", OffsetDateTime.class).toInstant());
    }
}
