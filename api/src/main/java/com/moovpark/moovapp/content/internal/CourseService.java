package com.moovpark.moovapp.content.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.center.CenterStatusGuard;
import com.moovpark.moovapp.content.CourseCatalog;
import com.moovpark.moovapp.content.CourseSubjects;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
class CourseService {

    /**
     * @param world                 thế giới đã chọn ở Studio (khoá kho: của bản xuất bản mới nhất); null nếu chưa chọn
     * @param publishedAt           lần xuất bản gần nhất (khoá kho: lần Moov xuất bản bản mới nhất); null nếu chưa xuất bản
     * @param hasUnpublishedChanges khoá riêng có sửa sau lần xuất bản gần nhất, hoặc chưa từng xuất bản; luôn false với khoá kho
     * @param modules               số chặng, bài và bài tập (cây nháp của khoá riêng, bản xuất bản của khoá kho); null khi không xin {@code details}
     * @param archivedAt            lúc trung tâm lưu trữ khoá (V85); null với khoá đang dùng và khoá kho
     * @param subject               môn (V82): quyết định phân hệ trên trang tìm khoá
     */
    record CourseView(UUID id, String title, String source, Instant createdAt, String world, Instant publishedAt,
                      Boolean hasUnpublishedChanges, Long modules, Long lessons, Long activities, Instant archivedAt, String subject) {
    }

    private final JdbcClient jdbc;
    private final CenterStatusGuard centerStatus;
    private final AuditLog audit;
    private final CenterLookup centers;

    CourseService(JdbcClient jdbc, CenterStatusGuard centerStatus, AuditLog audit, CenterLookup centers) {
        this.jdbc = jdbc;
        this.centerStatus = centerStatus;
        this.centers = centers;
        this.audit = audit;
    }

    /**
     * Khoá của chính trung tâm (mặc định): đây là danh sách Studio, và mọi khoá ở đây mở được cây nháp.
     * {@code includeLibrary}: thêm khoá kho Moov đã "Thêm vào app" và chưa gỡ (nguồn LIBRARY, plan mục 4.8), cho form tạo
     * lô mã. Khoá kho KHÔNG mở được ở Studio ({@code /api/admin/courses/{id}} lọc theo {@code center_id}: 404); xem chúng ở
     * {@code /api/admin/library/{id}}. {@code createdAt} của khoá kho là lúc trung tâm thêm nó.
     * {@code archived}: chỉ khoá đã lưu trữ (V85, mục "Khoá đã lưu trữ"); mặc định danh sách KHÔNG có khoá lưu trữ, và khoá kho
     * không bao giờ nằm trong danh sách lưu trữ (trung tâm không lưu trữ khoá kho, chỉ gỡ khỏi app).
     */
    @Transactional(readOnly = true)
    PageResponse<CourseView> list(UUID centerId, boolean includeLibrary, boolean details, boolean archived, Paging paging) {
        boolean library = includeLibrary && !archived;
        long total = jdbc.sql("""
                        SELECT (SELECT count(*) FROM courses WHERE center_id = :center AND removed_at IS NULL AND (archived_at IS NOT NULL) = :archived)
                             + (SELECT CASE WHEN :library THEN count(*) ELSE 0 END
                                  FROM center_courses cc JOIN courses c ON c.id = cc.course_id
                                 WHERE cc.center_id = :center AND cc.removed_at IS NULL AND c.removed_at IS NULL)""")
                .param("center", centerId).param("library", library).param("archived", archived).query(Long.class).single();
        // Số chặng, bài, bài tập chỉ tính khi xin `details` (màn Khoá học): khoá kho phải đọc JSON của bản xuất bản, không làm ở
        // form chọn khoá. CASE chỉ chạy nhánh được chọn nên không tốn gì khi tắt.
        List<CourseView> items = jdbc.sql("""
                        SELECT c.id, c.title, 'OWN' AS source, c.created_at, c.world, c.published_at, c.archived_at, c.subject,
                               (c.published_at IS NULL OR c.updated_at > c.published_at) AS unpublished,
                               CASE WHEN :details THEN (SELECT count(*) FROM course_modules m WHERE m.course_id = c.id) END AS modules,
                               CASE WHEN :details THEN (SELECT count(*) FROM lessons l WHERE l.course_id = c.id) END AS lessons,
                               CASE WHEN :details THEN (SELECT count(*) FROM activities a WHERE a.course_id = c.id) END AS activities
                          FROM courses c WHERE c.center_id = :center AND c.removed_at IS NULL AND (c.archived_at IS NOT NULL) = :archived
                        UNION ALL
                        SELECT c.id, c.title, 'LIBRARY', cc.added_at, v.world, v.published_at, NULL::timestamptz, c.subject, false,
                               CASE WHEN :details AND jsonb_typeof(v.snapshot->'modules') = 'array' THEN jsonb_array_length(v.snapshot->'modules') END,
                               CASE WHEN :details THEN jsonb_array_length(jsonb_path_query_array(v.snapshot, '$.modules[*].lessons[*]')) END,
                               CASE WHEN :details THEN jsonb_array_length(jsonb_path_query_array(v.snapshot, '$.modules[*].lessons[*].activities[*]')) END
                          FROM center_courses cc JOIN courses c ON c.id = cc.course_id
                          LEFT JOIN LATERAL (SELECT published_at, snapshot->>'world' AS world, CASE WHEN :details THEN snapshot END AS snapshot
                                               FROM course_versions WHERE course_id = c.id ORDER BY version DESC LIMIT 1) v ON true
                         WHERE :library AND cc.center_id = :center AND cc.removed_at IS NULL AND c.removed_at IS NULL
                         ORDER BY created_at DESC, id LIMIT :limit OFFSET :offset""")
                .param("center", centerId).param("library", library).param("details", details).param("archived", archived)
                .param("limit", paging.size()).param("offset", paging.offset())
                .query((rs, i) -> new CourseView(rs.getObject("id", UUID.class), rs.getString("title"), rs.getString("source"),
                        rs.getObject("created_at", OffsetDateTime.class).toInstant(), rs.getString("world"),
                        instant(rs.getObject("published_at", OffsetDateTime.class)), rs.getBoolean("unpublished"),
                        count(rs, "modules"), count(rs, "lessons"), count(rs, "activities"),
                        instant(rs.getObject("archived_at", OffsetDateTime.class)), rs.getString("subject")))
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
     * @param countries        nước hiện và bán (V160); null là mặc định: nước thanh toán của trung tâm, riêng kho MOOV là mọi nước
     */
    @Transactional
    CourseView create(UUID centerId, String title, UUID actorStaffId, String subject, String teachingLanguage, CourseSaleCountries countries) {
        centerStatus.lockEditable(centerId);
        String[] sale = countries != null ? countries.column() : defaultCountries(centerId);
        String chosen = CourseSubjects.of(subject);
        return jdbc.sql("""
                        INSERT INTO courses (center_id, title, created_by, subject, teaching_language, world, sale_countries)
                        VALUES (:center, :title, :actor, :subject, COALESCE(:language, 'en'),
                                (SELECT slug FROM worlds WHERE slug = :world AND active), CAST(:countries AS text[]))
                        RETURNING id, title, created_at, subject""")
                .param("center", centerId).param("title", title).param("actor", actorStaffId).param("subject", chosen).param("language", teachingLanguage)
                .param("world", CourseSubjects.defaultWorld(chosen)).param("countries", sale)
                .query(CourseService::map)
                .single();
    }

    /** Như trên, nước theo mặc định (khoá dựng từ mẫu, từ AI hay nhập vào). */
    @Transactional
    CourseView create(UUID centerId, String title, UUID actorStaffId, String subject, String teachingLanguage) {
        return create(centerId, title, actorStaffId, subject, teachingLanguage, null);
    }

    private String[] defaultCountries(UUID centerId) {
        if (centers.isMoov(centerId)) {
            return null;
        }
        return centers.billingCountry(centerId).map(country -> new String[]{country}).orElse(null);
    }

    // ── Lưu trữ và xoá (V85) ──────────────────────────────────────────────────

    /**
     * Lưu trữ khoá của trung tâm: biến khỏi danh sách và form tạo lô mã, không sửa được. Mã đã phát và học sinh đã kích hoạt không
     * bị ảnh hưởng (xem V85). Lưu trữ lại khoá đã lưu trữ là không làm gì. Khoá dòng {@code centers} (SHARE) rồi dòng khoá, như
     * mọi lần ghi: tạo lô mã giữ khoá {@code centers} dạng ghi nên không lọt qua giữa chừng.
     */
    @Transactional
    void archive(UUID centerId, UUID courseId, UUID actorStaffId) {
        lockOwn(centerId, courseId);
        int changed = jdbc.sql("UPDATE courses SET archived_at = now() WHERE id = :id AND archived_at IS NULL")
                .param("id", courseId).update();
        if (changed > 0) {
            audit.record(AuditLog.ACTOR_STAFF, actorStaffId, centerId, "content.course_archive", "course", courseId.toString(), Map.of());
        }
    }

    /** Khôi phục khoá đã lưu trữ về danh sách; khôi phục khoá đang dùng là không làm gì. */
    @Transactional
    void restore(UUID centerId, UUID courseId, UUID actorStaffId) {
        lockOwn(centerId, courseId);
        int changed = jdbc.sql("UPDATE courses SET archived_at = NULL WHERE id = :id AND archived_at IS NOT NULL")
                .param("id", courseId).update();
        if (changed > 0) {
            audit.record(AuditLog.ACTOR_STAFF, actorStaffId, centerId, "content.course_restore", "course", courseId.toString(), Map.of());
        }
    }

    /**
     * Xoá HẲN khoá chưa ai dùng: chưa từng xuất bản (bản xuất bản không bao giờ xoá và tiến độ học trỏ vào nó), chưa có lô mã, không
     * nằm trong kho Moov. Khoá đã xuất bản hay đã phát mã chỉ lưu trữ được. Xoá cả cây nháp, bản dịch, media gắn với bài
     * (media trở lại "không dùng", xoá riêng ở Thư viện media) và các việc AI đã xong của khoá; việc AI còn chạy thì từ chối.
     */
    @Transactional
    void delete(UUID centerId, UUID courseId, UUID actorStaffId) {
        lockOwn(centerId, courseId);
        if (jdbc.sql("SELECT EXISTS (SELECT 1 FROM course_versions WHERE course_id = :id)").param("id", courseId).query(Boolean.class).single()) {
            throw new ApiException(HttpStatus.CONFLICT, "COURSE_PUBLISHED", "Khoá đã từng xuất bản nên không xoá hẳn được. Hãy lưu trữ khoá.");
        }
        if (jdbc.sql("SELECT EXISTS (SELECT 1 FROM code_batches WHERE course_id = :id)").param("id", courseId).query(Boolean.class).single()) {
            throw new ApiException(HttpStatus.CONFLICT, "COURSE_HAS_CODES", "Khoá đã có lô mã nên không xoá hẳn được. Hãy lưu trữ khoá.");
        }
        // Khoá phụ của lô nhiều khoá (Combo) và khoá trong sản phẩm cửa hàng (V95) có khoá ngoại tới courses: xoá hẳn sẽ lỗi 500.
        if (jdbc.sql("SELECT EXISTS (SELECT 1 FROM code_batch_extra_courses WHERE course_id = :id)").param("id", courseId).query(Boolean.class).single()) {
            throw new ApiException(HttpStatus.CONFLICT, "COURSE_HAS_CODES", "Khoá đã có lô mã nên không xoá hẳn được. Hãy lưu trữ khoá.");
        }
        if (jdbc.sql("SELECT EXISTS (SELECT 1 FROM course_product_items WHERE course_id = :id)").param("id", courseId).query(Boolean.class).single()) {
            throw new ApiException(HttpStatus.CONFLICT, "COURSE_IN_SHOP", "Khoá đang nằm trong sản phẩm của cửa hàng nên không xoá hẳn được. Hãy lưu trữ khoá.");
        }
        if (jdbc.sql("SELECT EXISTS (SELECT 1 FROM center_courses WHERE course_id = :id)").param("id", courseId).query(Boolean.class).single()) {
            throw new ApiException(HttpStatus.CONFLICT, "COURSE_IN_LIBRARY", "Khoá đang nằm trong kho Moov nên không xoá hẳn được.");
        }
        if (jdbc.sql("SELECT EXISTS (SELECT 1 FROM ai_studio_jobs WHERE course_id = :id AND status IN ('PENDING', 'RUNNING'))").param("id", courseId).query(Boolean.class).single()) {
            throw new ApiException(HttpStatus.CONFLICT, "COURSE_JOB_RUNNING", "AI đang làm việc với khoá này. Đợi xong hoặc dừng việc đó trước.");
        }
        // Cây nháp từ lá lên gốc. activity_media, activity_texts, lesson_texts, module_texts, course_texts xoá theo (ON DELETE CASCADE);
        // ai_studio_jobs.course_id không có CASCADE nên xoá việc cũ của khoá trước.
        jdbc.sql("DELETE FROM ai_studio_jobs WHERE course_id = :id").param("id", courseId).update();
        jdbc.sql("DELETE FROM activities WHERE course_id = :id").param("id", courseId).update();
        jdbc.sql("DELETE FROM lessons WHERE course_id = :id").param("id", courseId).update();
        jdbc.sql("DELETE FROM course_modules WHERE course_id = :id").param("id", courseId).update();
        jdbc.sql("DELETE FROM courses WHERE id = :id").param("id", courseId).update();
        audit.record(AuditLog.ACTOR_STAFF, actorStaffId, centerId, "content.course_delete", "course", courseId.toString(), Map.of());
    }

    /** Khoá dòng khoá của CHÍNH trung tâm (không phải khoá kho, không phải khoá Moov đã gỡ); lỗi 404 như không tồn tại. */
    private void lockOwn(UUID centerId, UUID courseId) {
        centerStatus.lockEditable(centerId);
        jdbc.sql("SELECT id FROM courses WHERE id = :id AND center_id = :center AND removed_at IS NULL FOR UPDATE")
                .param("id", courseId).param("center", centerId)
                .query(UUID.class).optional()
                .orElseThrow(CourseTreeService::courseNotFound);
    }

    /** Chỉ dùng cho khoá VỪA TẠO (RETURNING của `create`): nháp, chưa xuất bản, chưa có chặng nào. */
    private static CourseView map(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        return new CourseView(rs.getObject("id", UUID.class), rs.getString("title"), CourseCatalog.SOURCE_OWN,
                rs.getObject("created_at", OffsetDateTime.class).toInstant(), null, null, true, null, null, null, null, rs.getString("subject"));
    }
}
