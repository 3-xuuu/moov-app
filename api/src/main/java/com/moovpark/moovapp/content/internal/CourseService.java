package com.moovpark.moovapp.content.internal;

import com.moovpark.moovapp.center.CenterStatusGuard;
import com.moovpark.moovapp.content.CourseCatalog;
import com.moovpark.moovapp.content.CourseSubjects;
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

    /**
     * @param world                 thế giới đã chọn ở Studio (khoá kho: của bản xuất bản mới nhất); null nếu chưa chọn
     * @param publishedAt           lần xuất bản gần nhất (khoá kho: lần Moov xuất bản bản mới nhất); null nếu chưa xuất bản
     * @param hasUnpublishedChanges khoá riêng có sửa sau lần xuất bản gần nhất, hoặc chưa từng xuất bản; luôn false với khoá kho
     * @param modules               số chặng, bài và bài tập (cây nháp của khoá riêng, bản xuất bản của khoá kho); null khi không xin {@code details}
     */
    record CourseView(UUID id, String title, String source, Instant createdAt, String world, Instant publishedAt,
                      Boolean hasUnpublishedChanges, Long modules, Long lessons, Long activities) {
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
    PageResponse<CourseView> list(UUID centerId, boolean includeLibrary, boolean details, Paging paging) {
        long total = jdbc.sql("""
                        SELECT (SELECT count(*) FROM courses WHERE center_id = :center AND removed_at IS NULL)
                             + (SELECT CASE WHEN :library THEN count(*) ELSE 0 END
                                  FROM center_courses cc JOIN courses c ON c.id = cc.course_id
                                 WHERE cc.center_id = :center AND cc.removed_at IS NULL AND c.removed_at IS NULL)""")
                .param("center", centerId).param("library", includeLibrary).query(Long.class).single();
        // Số chặng, bài, bài tập chỉ tính khi xin `details` (màn Khoá học): khoá kho phải đọc JSON của bản xuất bản, không làm ở
        // form chọn khoá. CASE chỉ chạy nhánh được chọn nên không tốn gì khi tắt.
        List<CourseView> items = jdbc.sql("""
                        SELECT c.id, c.title, 'OWN' AS source, c.created_at, c.world, c.published_at,
                               (c.published_at IS NULL OR c.updated_at > c.published_at) AS unpublished,
                               CASE WHEN :details THEN (SELECT count(*) FROM course_modules m WHERE m.course_id = c.id) END AS modules,
                               CASE WHEN :details THEN (SELECT count(*) FROM lessons l WHERE l.course_id = c.id) END AS lessons,
                               CASE WHEN :details THEN (SELECT count(*) FROM activities a WHERE a.course_id = c.id) END AS activities
                          FROM courses c WHERE c.center_id = :center AND c.removed_at IS NULL
                        UNION ALL
                        SELECT c.id, c.title, 'LIBRARY', cc.added_at, v.world, v.published_at, false,
                               CASE WHEN :details AND jsonb_typeof(v.snapshot->'modules') = 'array' THEN jsonb_array_length(v.snapshot->'modules') END,
                               CASE WHEN :details THEN jsonb_array_length(jsonb_path_query_array(v.snapshot, '$.modules[*].lessons[*]')) END,
                               CASE WHEN :details THEN jsonb_array_length(jsonb_path_query_array(v.snapshot, '$.modules[*].lessons[*].activities[*]')) END
                          FROM center_courses cc JOIN courses c ON c.id = cc.course_id
                          LEFT JOIN LATERAL (SELECT published_at, snapshot->>'world' AS world, CASE WHEN :details THEN snapshot END AS snapshot
                                               FROM course_versions WHERE course_id = c.id ORDER BY version DESC LIMIT 1) v ON true
                         WHERE :library AND cc.center_id = :center AND cc.removed_at IS NULL AND c.removed_at IS NULL
                         ORDER BY created_at DESC, id LIMIT :limit OFFSET :offset""")
                .param("center", centerId).param("library", includeLibrary).param("details", details)
                .param("limit", paging.size()).param("offset", paging.offset())
                .query((rs, i) -> new CourseView(rs.getObject("id", UUID.class), rs.getString("title"), rs.getString("source"),
                        rs.getObject("created_at", OffsetDateTime.class).toInstant(), rs.getString("world"),
                        instant(rs.getObject("published_at", OffsetDateTime.class)), rs.getBoolean("unpublished"),
                        count(rs, "modules"), count(rs, "lessons"), count(rs, "activities")))
                .list();
        return new PageResponse<>(items, paging.page(), paging.size(), total);
    }

    private static Long count(java.sql.ResultSet rs, String column) throws java.sql.SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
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

    /**
     * @param subject môn (V82), null là GENERAL; môn có thế giới mặc định thì khoá nhận luôn thế giới đó (nếu đang hiện)
     * @param teachingLanguage {@code en} hoặc {@code vi}; null là mặc định của DB
     */
    @Transactional
    CourseView create(UUID centerId, String title, UUID actorStaffId, String subject, String teachingLanguage) {
        centerStatus.lockEditable(centerId);
        String chosen = CourseSubjects.of(subject);
        return jdbc.sql("""
                        INSERT INTO courses (center_id, title, created_by, subject, teaching_language, world)
                        VALUES (:center, :title, :actor, :subject, COALESCE(:language, 'en'),
                                (SELECT slug FROM worlds WHERE slug = :world AND active))
                        RETURNING id, title, created_at""")
                .param("center", centerId).param("title", title).param("actor", actorStaffId).param("subject", chosen).param("language", teachingLanguage)
                .param("world", CourseSubjects.defaultWorld(chosen))
                .query(CourseService::map)
                .single();
    }

    /** Chỉ dùng cho khoá VỪA TẠO (RETURNING của `create`): nháp, chưa xuất bản, chưa có chặng nào. */
    private static CourseView map(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        return new CourseView(rs.getObject("id", UUID.class), rs.getString("title"), CourseCatalog.SOURCE_OWN,
                rs.getObject("created_at", OffsetDateTime.class).toInstant(), null, null, true, null, null, null);
    }
}
