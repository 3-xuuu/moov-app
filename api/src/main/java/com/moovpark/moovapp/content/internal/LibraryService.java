package com.moovpark.moovapp.content.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.center.CenterStatusGuard;
import com.moovpark.moovapp.content.PublishedCourses;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Kho giáo trình Moov và "Thêm vào app" (plan mục 4.8, tuần 5, lát B1).
 *
 * <p>Trung tâm MOOV soạn khoá bằng Studio như mọi trung tâm, rồi bật {@code is_library} cho khoá đã xuất bản. Trung tâm
 * khác xem kho (chỉ bản đã xuất bản, bài đã bỏ đáp án như học sinh thấy), thêm khoá vào app ({@code center_courses}), từ
 * đó phát mã và học sinh học được ({@code CourseCatalog.findUsable}, {@code PublishedCourses}).</p>
 *
 * <p>Xem trước dùng {@link PublishedCourses} với id trung tâm MOOV (chủ của bản xuất bản), nên trung tâm xem được khoá kho
 * trước khi thêm mà {@code PublishedCourses} vẫn giữ luật chặt cho học sinh: chỉ khoá của trung tâm hoặc khoá đã thêm.</p>
 */
@Service
class LibraryService {

    /**
     * Một khoá trong kho, nhìn từ trung tâm đang xem.
     *
     * @param version bản xuất bản mới nhất
     * @param added trung tâm này đã thêm vào app và chưa gỡ
     * @param listed khoá đang trong kho; false khi Moov đã rút (trung tâm từng thêm vẫn xem được, nhưng không thêm lại được)
     * @param world thế giới của bản xuất bản mới nhất (null: bản cũ hoặc chưa chọn; web tự chọn theo id như app học sinh)
     * @param lessons số bài học thường của bản đó (KHÔNG gồm đề thi); {@code exams} là số đề thi
     */
    record LibraryCourse(UUID id, String title, String description, int version, Instant publishedAt, boolean added, boolean listed,
                         String world, int lessons, int exams) {
    }

    record LibraryCourseDetail(LibraryCourse course, PublishedCourses.Outline outline) {
    }

    private final JdbcClient jdbc;
    private final CenterLookup centers;
    private final CenterStatusGuard centerStatus;
    private final CourseTreeService tree;
    private final PublishedCourses published;
    private final AuditLog audit;

    LibraryService(JdbcClient jdbc, CenterLookup centers, CenterStatusGuard centerStatus, CourseTreeService tree,
                   PublishedCourses published, AuditLog audit) {
        this.jdbc = jdbc;
        this.centers = centers;
        this.centerStatus = centerStatus;
        this.tree = tree;
        this.published = published;
        this.audit = audit;
    }

    // ── Phía trung tâm MOOV: đưa khoá vào kho ─────────────────────────────────

    /**
     * Bật hoặc tắt {@code is_library}. Tắt không đụng trung tâm đã thêm (xem V12): chỉ trung tâm chưa thêm không thấy nữa.
     *
     * @throws ApiException 409 {@code LIBRARY_MOOV_ONLY} (không phải trung tâm MOOV), 409 {@code COURSE_NOT_PUBLISHED}
     *                      (bật khi chưa xuất bản lần nào: kho chỉ phát bản đã xuất bản), 404 {@code COURSE_NOT_FOUND}
     */
    @Transactional
    CourseTreeService.CourseTree setListed(UUID centerId, UUID courseId, boolean listed, UUID actorStaffId) {
        if (!centers.isMoov(centerId)) {
            throw new ApiException(HttpStatus.CONFLICT, "LIBRARY_MOOV_ONLY", "Chỉ trung tâm Moov được đưa khoá vào kho.");
        }
        // Cùng khoá với sửa cây và xuất bản: không đổi cờ giữa lúc đang xuất bản.
        tree.lockCourse(centerId, courseId);
        boolean hasVersion = jdbc.sql("SELECT EXISTS (SELECT 1 FROM course_versions WHERE course_id = :course)")
                .param("course", courseId).query(Boolean.class).single();
        if (listed && !hasVersion) {
            throw new ApiException(HttpStatus.CONFLICT, "COURSE_NOT_PUBLISHED", "Xuất bản khoá trước khi đưa vào kho.");
        }
        int changed = jdbc.sql("UPDATE courses SET is_library = :listed WHERE id = :id AND is_library <> :listed")
                .param("listed", listed).param("id", courseId).update();
        if (changed > 0) {
            audit.record(AuditLog.ACTOR_STAFF, actorStaffId, centerId, listed ? "content.library_list" : "content.library_unlist",
                    "course", courseId.toString(), Map.of());
        }
        return tree.load(centerId, courseId);
    }

    // ── Phía trung tâm: xem kho, thêm, gỡ ─────────────────────────────────────

    /** Khoá đang trong kho và đã có bản xuất bản, mới nhất trước. Một câu SELECT cho cả trang. */
    @Transactional(readOnly = true)
    PageResponse<LibraryCourse> list(UUID centerId, Paging paging) {
        // Cùng một điều kiện cho đếm và lấy trang (LISTED), để `total` không lệch `items` khi luật "trong kho" đổi.
        long total = jdbc.sql("SELECT count(*) FROM courses c LEFT JOIN LATERAL " + LATEST_VERSION + " ON true WHERE " + LISTED)
                .query(Long.class).single();
        List<LibraryCourse> items = jdbc.sql(SELECT_LIBRARY_COURSE + " WHERE " + LISTED
                        + " ORDER BY v.published_at DESC, c.id LIMIT :limit OFFSET :offset")
                .param("center", centerId).param("limit", paging.size()).param("offset", paging.offset())
                .query((rs, i) -> visible(rs, i).course())
                .list();
        return new PageResponse<>(items, paging.page(), paging.size(), total);
    }

    /**
     * Sườn bản xuất bản mới nhất. Trung tâm xem được khoá đang trong kho, và khoá mình từng thêm (kể cả Moov đã rút khỏi
     * kho hay trung tâm đã gỡ khỏi app): học sinh của trung tâm có thể vẫn đang học khoá đó.
     *
     * @throws ApiException 404 {@code COURSE_NOT_FOUND}
     */
    LibraryCourseDetail detail(UUID centerId, UUID courseId) {
        Visible visible = requireVisible(centerId, courseId);
        PublishedCourses.Outline outline = published.outline(visible.ownerCenterId(), courseId).orElseThrow(CourseTreeService::courseNotFound);
        return new LibraryCourseDetail(visible.course(), outline);
    }

    /**
     * Xem trước một bài học như học sinh thấy: ĐÃ BỎ ĐÁP ÁN (quy tắc bất biến 6). Giáo viên trung tâm khác không cần đáp án
     * của kho để chọn khoá, và bản có đáp án chỉ dành cho người soạn.
     *
     * @throws ApiException 404 {@code COURSE_NOT_FOUND}, 404 {@code LESSON_NOT_FOUND}
     */
    PublishedCourses.DeliveredLesson previewLesson(UUID centerId, UUID courseId, UUID lessonId) {
        Visible visible = requireVisible(centerId, courseId);
        return published.deliver(visible.ownerCenterId(), courseId, lessonId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "LESSON_NOT_FOUND", "Không tìm thấy bài học."));
    }

    /**
     * "Thêm vào app". Thêm lần hai trả kết quả như cũ, không ghi nhật ký lần nữa. Khoá đã gỡ thì thêm lại.
     *
     * @throws ApiException 409 {@code LIBRARY_OWN_CENTER} (trung tâm MOOV không có app học sinh), 409 {@code CENTER_NOT_EDITABLE},
     *                      404 {@code COURSE_NOT_FOUND} (không có trong kho)
     */
    @Transactional
    LibraryCourse add(UUID centerId, UUID courseId, UUID actorStaffId) {
        if (centers.isMoov(centerId)) {
            throw new ApiException(HttpStatus.CONFLICT, "LIBRARY_OWN_CENTER", "Trung tâm Moov là chủ kho, không thêm khoá kho vào app.");
        }
        // Khoá dòng centers (SHARE, đòi ACTIVE): trung tâm bị khoá không thêm nội dung mới, như Studio.
        centerStatus.lockEditable(centerId);
        // Khoá dòng khoá học (SHARE): Moov rút khoá khỏi kho cùng lúc thì một bên chờ bên kia, không thêm được khoá vừa rút.
        jdbc.sql("""
                        SELECT c.id FROM courses c
                         WHERE c.id = :course AND c.is_library AND c.removed_at IS NULL
                           AND EXISTS (SELECT 1 FROM course_versions v WHERE v.course_id = c.id)
                           FOR SHARE""")
                .param("course", courseId).query(UUID.class).optional()
                .orElseThrow(CourseTreeService::courseNotFound);
        int changed = jdbc.sql("""
                        INSERT INTO center_courses (center_id, course_id, added_by) VALUES (:center, :course, :actor)
                        ON CONFLICT (center_id, course_id) DO UPDATE
                           SET removed_at = NULL, added_by = EXCLUDED.added_by, added_at = now()
                         WHERE center_courses.removed_at IS NOT NULL""")
                .param("center", centerId).param("course", courseId).param("actor", actorStaffId).update();
        if (changed > 0) {
            audit.record(AuditLog.ACTOR_STAFF, actorStaffId, centerId, "content.library_add", "course", courseId.toString(), Map.of());
        }
        return find(centerId, courseId).map(Visible::course).orElseThrow(CourseTreeService::courseNotFound);
    }

    /**
     * Gỡ khỏi app (xoá mềm, xem V12): không phát mã mới, học sinh đã kích hoạt vẫn học tới hết hạn. Gỡ lần hai vẫn 204.
     *
     * @throws ApiException 404 {@code COURSE_NOT_FOUND} (trung tâm chưa từng thêm khoá này)
     */
    @Transactional
    void remove(UUID centerId, UUID courseId, UUID actorStaffId) {
        centerStatus.lockEditable(centerId);
        boolean exists = jdbc.sql("SELECT EXISTS (SELECT 1 FROM center_courses WHERE center_id = :center AND course_id = :course)")
                .param("center", centerId).param("course", courseId).query(Boolean.class).single();
        if (!exists) {
            throw CourseTreeService.courseNotFound();
        }
        int changed = jdbc.sql("UPDATE center_courses SET removed_at = now() WHERE center_id = :center AND course_id = :course AND removed_at IS NULL")
                .param("center", centerId).param("course", courseId).update();
        if (changed > 0) {
            audit.record(AuditLog.ACTOR_STAFF, actorStaffId, centerId, "content.library_remove", "course", courseId.toString(), Map.of());
        }
    }

    /**
     * Gỡ hẳn một khoá khỏi mọi trung tâm vì khiếu nại (Moov admin, B10). Xoá mềm: giữ bản xuất bản, mã đã phát, báo cáo cũ.
     * Khoá bị gỡ không còn trong kho, không phát mã mới, không mở được ở Studio và học sinh không tải được nữa. Học sinh
     * đang làm đề thi dở vẫn nộp được vì lần thi giữ id bản xuất bản.
     *
     * @throws ApiException 404 {@code COURSE_NOT_FOUND}
     */
    @Transactional
    void removeCourseForModeration(UUID courseId, String reason, UUID actorStaffId) {
        record Row(UUID centerId, Instant removedAt) {
        }
        Row row = jdbc.sql("SELECT center_id, removed_at FROM courses WHERE id = :id FOR UPDATE")
                .param("id", courseId)
                .query((rs, i) -> new Row(rs.getObject("center_id", UUID.class),
                        rs.getObject("removed_at", OffsetDateTime.class) == null ? null
                                : rs.getObject("removed_at", OffsetDateTime.class).toInstant()))
                .optional()
                .orElseThrow(CourseTreeService::courseNotFound);
        if (row.removedAt() != null) {
            return;
        }
        jdbc.sql("""
                        UPDATE courses SET removed_at = now(), is_library = false, updated_at = clock_timestamp()
                         WHERE id = :id AND removed_at IS NULL""")
                .param("id", courseId).update();
        // Mọi trung tâm đã thêm cũng dừng phát mã mới; học sinh không tải được vì các truy vấn phát khoá lọc removed_at.
        jdbc.sql("UPDATE center_courses SET removed_at = now() WHERE course_id = :course AND removed_at IS NULL")
                .param("course", courseId).update();
        audit.record(AuditLog.ACTOR_STAFF, actorStaffId, row.centerId(), "content.course_removal", "course",
                courseId.toString(), Map.of("reason", reason));
    }

    // ── Hỗ trợ ────────────────────────────────────────────────────────────────

    /**
     * Bản xuất bản mới nhất của khoá {@code c}, nối bằng {@code LEFT JOIN LATERAL ... v ON true}, kèm thế giới, tổng số bài và
     * số đề thi đọc thẳng từ JSON của snapshot trong CÙNG câu (cùng một bản với {@code version}). Không parse snapshot ở Java:
     * cache snapshot của {@code PublishedCourses} (LRU 32) phục vụ học sinh, xem kho mà nạp cả khoá vào đó thì đẩy bài của
     * học sinh ra. Bài của snapshot cũ không có {@code kind} là bài thường. Câu đếm chỉ dùng {@code v.version}: planner bỏ
     * các cột không dùng của subquery.
     */
    private static final String LATEST_VERSION = """
            (SELECT version, published_at, snapshot->>'world' AS world,
                    jsonb_array_length(jsonb_path_query_array(snapshot, '$.modules[*].lessons[*]')) AS lessons_total,
                    jsonb_array_length(jsonb_path_query_array(snapshot, '$.modules[*].lessons[*] ? (@.kind == "EXAM")')) AS exams
               FROM course_versions WHERE course_id = c.id ORDER BY version DESC LIMIT 1) v""";

    /** Khoá đang trong kho: bật cờ, chưa bị gỡ vì khiếu nại và đã có bản xuất bản. MỘT chỗ cho cả đếm và lấy trang. */
    private static final String LISTED = "c.is_library AND c.removed_at IS NULL AND v.version IS NOT NULL";

    private static final String SELECT_LIBRARY_COURSE = """
            SELECT c.id, c.center_id AS owner_center_id, c.title, c.description, c.is_library AS listed, v.version, v.published_at,
                   v.world, v.lessons_total, v.exams,
                   EXISTS (SELECT 1 FROM center_courses cc
                            WHERE cc.center_id = :center AND cc.course_id = c.id AND cc.removed_at IS NULL) AS added
              FROM courses c
              LEFT JOIN LATERAL\s""" + LATEST_VERSION + " ON true ";

    private record Visible(LibraryCourse course, UUID ownerCenterId) {
    }

    private Visible requireVisible(UUID centerId, UUID courseId) {
        return jdbc.sql(SELECT_LIBRARY_COURSE + """
                         WHERE c.id = :course AND c.removed_at IS NULL AND v.version IS NOT NULL
                           AND (c.is_library OR EXISTS (SELECT 1 FROM center_courses cc2 WHERE cc2.center_id = :center AND cc2.course_id = c.id))""")
                .param("center", centerId).param("course", courseId)
                .query(LibraryService::visible)
                .optional()
                .orElseThrow(CourseTreeService::courseNotFound);
    }

    private Optional<Visible> find(UUID centerId, UUID courseId) {
        return jdbc.sql(SELECT_LIBRARY_COURSE + " WHERE c.id = :course AND c.removed_at IS NULL AND v.version IS NOT NULL")
                .param("center", centerId).param("course", courseId)
                .query(LibraryService::visible)
                .optional();
    }

    private static Visible visible(ResultSet rs, int row) throws SQLException {
        int total = rs.getInt("lessons_total");
        int exams = rs.getInt("exams");
        LibraryCourse course = new LibraryCourse(rs.getObject("id", UUID.class), rs.getString("title"), rs.getString("description"),
                rs.getInt("version"), rs.getObject("published_at", OffsetDateTime.class).toInstant(), rs.getBoolean("added"),
                rs.getBoolean("listed"), rs.getString("world"), total - exams, exams);
        return new Visible(course, rs.getObject("owner_center_id", UUID.class));
    }
}
