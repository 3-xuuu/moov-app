package com.moovpark.moovapp.learning.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.content.PublishedCourses;
import com.moovpark.moovapp.learning.Capstones;
import com.moovpark.moovapp.learning.CourseResultChanged;
import com.moovpark.moovapp.learning.FamilyNotices;
import com.moovpark.moovapp.notification.InAppNotifications;
import org.springframework.context.ApplicationEventPublisher;
import com.moovpark.moovapp.learning.StudentCards;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.web.PageResponse;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Dự án tốt nghiệp (K5c, V102). Hạn trả kết quả tính theo ngày làm việc ở múi giờ Việt Nam ({@link #ZONE}; chưa có múi giờ theo trung tâm). Mỗi (học sinh, trung tâm, khoá) một dòng:
 * nộp lại sau khi bị trả về là cập nhật dòng đó (revision tăng, điểm cũ bị xoá); lịch sử chấm nằm ở {@code audit_log}.
 */
@Service
class CapstoneService implements Capstones {

    static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    static final List<String> CRITERIA = List.of("idea", "technique", "creativity", "presentation");
    private static final int MIN_DESCRIPTION = 10;
    private static final int MAX_DESCRIPTION = 600;
    private static final int MAX_COMMENT = 2000;

    /** Một dòng của hàng chờ chấm. {@code student} là biệt danh (null nếu em chưa đặt); {@code overdue}: quá hạn mà chưa chấm. */
    record CapstoneQueueItem(UUID id, UUID courseId, String courseTitle, UUID lessonId, UUID activityId, String activityType, UUID studentId, String student, String status, String description,
                     int projectVersion, int revision, Instant submittedAt, Instant dueAt, boolean overdue, Instant gradedAt, Map<String, Integer> scores, Integer total, String comment,
                     int similarCount, int passTotal) {
    }

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final PlatformSettings settings;
    private final RateLimiter limiter;
    private final AuditLog audit;
    private final StudentCards cards;
    private final PublishedCourses published;
    private final LearningService learning;
    private final FamilyNotices notices;
    private final ApplicationEventPublisher events;

    CapstoneService(JdbcClient jdbc, ObjectMapper json, PlatformSettings settings, RateLimiter limiter, AuditLog audit, StudentCards cards, PublishedCourses published, LearningService learning,
                    FamilyNotices notices, ApplicationEventPublisher events) {
        this.learning = learning;
        this.notices = notices;
        this.events = events;
        this.jdbc = jdbc;
        this.json = json;
        this.settings = settings;
        this.limiter = limiter;
        this.audit = audit;
        this.cards = cards;
        this.published = published;
    }

    private static final String COLUMNS = "id, student_id, course_id, lesson_id, activity_id, activity_type, description, project_version, status, revision, submitted_at, due_at, graded_at, scores::text AS scores, comment";

    private record Row(UUID id, UUID studentId, UUID courseId, UUID lessonId, UUID activityId, String activityType, String description, int projectVersion, String status, int revision,
                       Instant submittedAt, Instant dueAt, Instant gradedAt, Map<String, Integer> scores, String comment) {
    }

    @Override
    @Transactional
    public CapstoneSubmission submit(UUID studentId, UUID centerId, UUID courseId, UUID lessonId, UUID activityId, String activityType, String description, int projectVersion, String fingerprint) {
        String text = description(description);
        // Giờ của DB (đầu giao dịch), cùng giờ ghi vào submitted_at: hạn đúng bằng giờ nộp cộng số ngày làm việc.
        Instant now = jdbc.sql("SELECT now()").query((rs, i) -> rs.getObject(1, OffsetDateTime.class).toInstant()).single();
        Instant due = WorkingDays.add(now, settings.getInt("capstone.working_days"), ZONE);
        // Dòng khoá FOR UPDATE: hai lần nộp song song của một em đi lần lượt.
        Optional<Row> existing = jdbc.sql("SELECT " + COLUMNS + " FROM capstone_submissions WHERE student_id = :student AND center_id = :center AND course_id = :course FOR UPDATE")
                .param("student", studentId).param("center", centerId).param("course", courseId).query(this::row).optional();
        if (existing.isEmpty()) {
            if (lessonsNeeded(studentId, centerId, courseId) > 0) {
                throw locked();
            }
            int inserted = jdbc.sql("""
                            INSERT INTO capstone_submissions (student_id, center_id, course_id, lesson_id, activity_id, activity_type, description, project_version, due_at)
                            VALUES (:student, :center, :course, :lesson, :activity, :type, :description, :version, :due)
                            ON CONFLICT (student_id, center_id, course_id) DO NOTHING""")
                    .param("student", studentId).param("center", centerId).param("course", courseId).param("lesson", lessonId).param("activity", activityId).param("type", activityType)
                    .param("description", text).param("version", projectVersion).param("due", OffsetDateTime.ofInstant(due, java.time.ZoneOffset.UTC)).update();
            if (inserted == 0) {
                // Hai lần nộp đầu của một em chạy song song: dòng chưa có nên FOR UPDATE không khoá được, lần thua không được lặng lẽ mất mô tả.
                throw new ApiException(HttpStatus.CONFLICT, "CAPSTONE_BUSY", "Dự án đang được nộp ở một cửa sổ khác. Thử lại sau giây lát.");
            }
        } else if ("APPROVED".equals(existing.get().status())) {
            throw approvedAlready();
        } else if ("REVISION".equals(existing.get().status())) {
            jdbc.sql("""
                            UPDATE capstone_submissions SET status = 'SUBMITTED', revision = revision + 1, description = :description, project_version = :version, lesson_id = :lesson, activity_id = :activity,
                                   activity_type = :type, submitted_at = now(), due_at = :due, graded_at = NULL, graded_by = NULL, scores = NULL, comment = NULL, staff_notified_at = NULL
                             WHERE id = :id AND status = 'REVISION'""")
                    .param("description", text).param("version", projectVersion).param("lesson", lessonId).param("activity", activityId).param("type", activityType)
                    .param("due", OffsetDateTime.ofInstant(due, java.time.ZoneOffset.UTC)).param("id", existing.get().id()).update();
        } else {
            // Đang chờ chấm: sửa mô tả và version, giữ nguyên hạn (nộp lại không kéo dài thời gian chờ của em). Bài dự án theo bản xuất bản mới nhất nên lesson, activity và loại cũng đi theo
            // version: không thì giáo viên mở nhầm dự án của bài cũ.
            jdbc.sql("UPDATE capstone_submissions SET description = :description, project_version = :version, lesson_id = :lesson, activity_id = :activity, activity_type = :type WHERE id = :id AND status = 'SUBMITTED'")
                    .param("description", text).param("version", projectVersion).param("lesson", lessonId).param("activity", activityId).param("type", activityType).param("id", existing.get().id()).update();
        }
        // Dấu vân tay của bản nộp lần này (mọi nhánh trên đều đã chắc chắn có dòng và chưa duyệt).
        jdbc.sql("UPDATE capstone_submissions SET fingerprint = :fingerprint WHERE student_id = :student AND center_id = :center AND course_id = :course")
                .param("fingerprint", fingerprint).param("student", studentId).param("center", centerId).param("course", courseId).update();
        CapstoneSubmission saved = find(studentId, centerId, courseId).orElseThrow();
        notices.tell(studentId, centerId, courseId, title(centerId, courseId), InAppNotifications.Kind.CAPSTONE_SUBMITTED, "capstone:" + saved.id() + ":" + saved.revision() + ":submitted", false);
        return saved;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<CapstoneSubmission> find(UUID studentId, UUID centerId, UUID courseId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM capstone_submissions WHERE student_id = :student AND center_id = :center AND course_id = :course")
                .param("student", studentId).param("center", centerId).param("course", courseId).query(this::row).optional().map(CapstoneService::submission);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean approved(UUID studentId, UUID centerId, UUID courseId) {
        return Boolean.TRUE.equals(jdbc.sql("SELECT EXISTS (SELECT 1 FROM capstone_submissions WHERE student_id = :student AND center_id = :center AND course_id = :course AND status = 'APPROVED')")
                .param("student", studentId).param("center", centerId).param("course", courseId).query(Boolean.class).single());
    }

    @Override
    @Transactional(readOnly = true)
    public int lessonsNeeded(UUID studentId, UUID centerId, UUID courseId) {
        if (find(studentId, centerId, courseId).isPresent()) {
            return 0;
        }
        PublishedCourses.Outline outline = published.outline(centerId, courseId).orElse(null);
        if (outline == null) {
            return 0;
        }
        int lessons = (int) outline.modules().stream().flatMap(m -> m.lessons().stream())
                .filter(l -> !"EXAM".equals(l.kind()) && !l.capstone() && !l.activities().isEmpty()).count();
        if (lessons == 0) {
            return 0;
        }
        // Làm tròn xuống (80% của 24 bài là 19 bài), ít nhất 1 bài khi tỉ lệ khác 0.
        int percent = settings.getInt("capstone.unlock_percent");
        int required = percent == 0 ? 0 : Math.max(1, lessons * percent / 100);
        return Math.max(0, required - learning.lessonsDone(studentId, centerId, outline, false));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<SubmittedProject> submittedProject(UUID centerId, UUID submissionId) {
        return jdbc.sql("SELECT student_id, activity_id, activity_type, project_version FROM capstone_submissions WHERE id = :id AND center_id = :center")
                .param("id", submissionId).param("center", centerId)
                .query((rs, i) -> new SubmittedProject(rs.getObject("student_id", UUID.class), rs.getObject("activity_id", UUID.class), rs.getString("activity_type"), rs.getInt("project_version")))
                .optional();
    }

    @Override
    @Transactional
    public Map<UUID, Integer> claimUnannounced() {
        Map<UUID, Integer> counts = new HashMap<>();
        jdbc.sql("UPDATE capstone_submissions SET staff_notified_at = now() WHERE status = 'SUBMITTED' AND staff_notified_at IS NULL RETURNING center_id")
                .query((rs, i) -> rs.getObject("center_id", UUID.class)).list().forEach(center -> counts.merge(center, 1, Integer::sum));
        return counts;
    }

    private String title(UUID centerId, UUID courseId) {
        return published.outline(centerId, courseId).map(PublishedCourses.Outline::title).orElse("");
    }

    @Override
    public void checkSubmit(UUID studentId, UUID centerId, UUID courseId, String description) {
        description(description);
        Optional<CapstoneSubmission> existing = find(studentId, centerId, courseId);
        if (existing.filter(s -> "APPROVED".equals(s.status())).isPresent()) {
            throw approvedAlready();
        }
        if (existing.isEmpty() && lessonsNeeded(studentId, centerId, courseId) > 0) {
            throw locked();
        }
        // Hạn mức tính SAU các kiểm tra trên: lượt bị từ chối vì mô tả hay trạng thái không đốt lượt nộp trong giờ.
        limiter.check(RateLimiter.key("capstone-submit:student", studentId.toString()), settings.getInt("capstone.submits_per_hour"), Duration.ofHours(1));
    }

    private static String description(String description) {
        String text = description == null ? "" : description.strip();
        if (text.length() < MIN_DESCRIPTION || text.length() > MAX_DESCRIPTION) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "CAPSTONE_DESCRIPTION_INVALID", "Mô tả dự án từ " + MIN_DESCRIPTION + " đến " + MAX_DESCRIPTION + " ký tự.");
        }
        return text;
    }

    private static ApiException approvedAlready() {
        return new ApiException(HttpStatus.CONFLICT, "CAPSTONE_APPROVED", "Dự án tốt nghiệp của bạn đã được duyệt.");
    }

    private static ApiException locked() {
        return new ApiException(HttpStatus.CONFLICT, "CAPSTONE_LOCKED", "Học thêm vài bài nữa rồi mới nộp được dự án tốt nghiệp.");
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, CapstoneSubmission> findAll(Collection<UUID> studentIds, UUID centerId, UUID courseId) {
        Map<UUID, CapstoneSubmission> out = new HashMap<>();
        if (!studentIds.isEmpty()) {
            jdbc.sql("SELECT " + COLUMNS + " FROM capstone_submissions WHERE center_id = :center AND course_id = :course AND student_id IN (:students)")
                    .param("center", centerId).param("course", courseId).param("students", studentIds).query(this::row).list()
                    .forEach(row -> out.put(row.studentId(), submission(row)));
        }
        return out;
    }

    /** Hàng chờ của trung tâm: {@code status} PENDING (chờ chấm, hạn gần nhất trước), GRADED (đã chấm, mới nhất trước) hoặc ALL. Hai câu SELECT cố định và một câu thẻ học sinh. */
    @Transactional(readOnly = true)
    PageResponse<CapstoneQueueItem> list(UUID centerId, String status, int page, int size) {
        String where = "WHERE center_id = :center AND (:status = 'ALL' OR (:status = 'PENDING' AND status = 'SUBMITTED') OR (:status = 'GRADED' AND status <> 'SUBMITTED'))";
        long total = jdbc.sql("SELECT count(*) FROM capstone_submissions " + where).param("center", centerId).param("status", status).query(Long.class).single();
        List<Row> rows = jdbc.sql("SELECT " + COLUMNS + " FROM capstone_submissions " + where + " ORDER BY CASE WHEN status = 'SUBMITTED' THEN 0 ELSE 1 END, "
                        + "CASE WHEN status = 'SUBMITTED' THEN due_at END ASC, graded_at DESC NULLS LAST, id LIMIT :size OFFSET :offset")
                .param("center", centerId).param("status", status).param("size", size).param("offset", (long) page * size).query(this::row).list();
        return new PageResponse<>(items(centerId, rows), page, size, total);
    }

    /**
     * Chấm hoặc chấm lại. {@code approve}: duyệt (chứng chỉ có thể cấp); không thì trả về sửa, bắt buộc có nhận xét để em biết sửa gì. Chấm lại bài đã duyệt hay đã trả về được (ghi đè).
     *
     * @throws ApiException 404 {@code CAPSTONE_NOT_FOUND} (bài của trung tâm khác hay không có), 400 {@code GRADE_INVALID}, 400 {@code GRADE_BELOW_PASS} (duyệt khi tổng điểm chưa tới mức đạt)
     */
    @Transactional
    CapstoneQueueItem grade(UUID centerId, UUID staffId, UUID id, Map<String, Integer> scores, String comment, boolean approve) {
        Row row = jdbc.sql("SELECT " + COLUMNS + " FROM capstone_submissions WHERE id = :id AND center_id = :center FOR UPDATE").param("id", id).param("center", centerId).query(this::row).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CAPSTONE_NOT_FOUND", "Không tìm thấy bài dự án tốt nghiệp."));
        Map<String, Integer> clean = new LinkedHashMap<>();
        for (String criterion : CRITERIA) {
            Integer value = scores == null ? null : scores.get(criterion);
            if (value == null || value < 1 || value > 5) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "GRADE_INVALID", "Mỗi tiêu chí chấm từ 1 đến 5 điểm.");
            }
            clean.put(criterion, value);
        }
        String note = comment == null || comment.isBlank() ? null : comment.strip();
        if (note != null && note.length() > MAX_COMMENT) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "GRADE_INVALID", "Nhận xét tối đa " + MAX_COMMENT + " ký tự.");
        }
        if (!approve && note == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "GRADE_INVALID", "Trả về sửa thì cần ghi nhận xét để em biết sửa gì.");
        }
        int passTotal = settings.getInt("capstone.pass_total");
        if (approve && clean.values().stream().mapToInt(Integer::intValue).sum() < passTotal) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "GRADE_BELOW_PASS", "Cần tổng từ " + passTotal + "/20 mới duyệt được. Dưới mức đó thì trả về sửa.");
        }
        jdbc.sql("UPDATE capstone_submissions SET status = :status, graded_at = now(), graded_by = :staff, scores = CAST(:scores AS jsonb), comment = :comment WHERE id = :id")
                .param("status", approve ? "APPROVED" : "REVISION").param("staff", staffId).param("scores", write(clean)).param("comment", note).param("id", id).update();
        audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, approve ? "capstone.approve" : "capstone.revision", "capstone_submission", id.toString(),
                Map.of("revision", row.revision(), "total", clean.values().stream().mapToInt(Integer::intValue).sum()));
        // Chỉ báo khi kết quả ĐỔI (chấm lại cùng kết quả thì thôi); duyệt, trả, rồi duyệt lại cùng một lần nộp vẫn phải báo lần cuối.
        if (!(approve ? "APPROVED" : "REVISION").equals(row.status())) {
            notices.tell(row.studentId(), centerId, row.courseId(), title(centerId, row.courseId()), approve ? InAppNotifications.Kind.CAPSTONE_APPROVED : InAppNotifications.Kind.CAPSTONE_RETURNED,
                    "capstone:" + id + ":" + row.revision() + ":" + (approve ? "approved" : "returned") + ":" + System.currentTimeMillis(), true);
        }
        if (approve) {
            events.publishEvent(new CourseResultChanged(row.studentId(), centerId, row.courseId()));
        }
        Row graded = jdbc.sql("SELECT " + COLUMNS + " FROM capstone_submissions WHERE id = :id").param("id", id).query(this::row).single();
        return items(centerId, List.of(graded)).get(0);
    }

    private List<CapstoneQueueItem> items(UUID centerId, List<Row> rows) {
        Set<UUID> students = new HashSet<>();
        rows.forEach(row -> students.add(row.studentId()));
        Map<UUID, StudentCards.Card> nicknames = cards.cards(centerId, students);
        int passTotal = settings.getInt("capstone.pass_total");
        Map<UUID, String> titles = new HashMap<>();
        // Số bài của em KHÁC trùng dấu vân tay (cùng trung tâm và khoá): MỘT câu SELECT cho cả trang, không theo từng dòng.
        Map<UUID, Integer> similar = new HashMap<>();
        if (!rows.isEmpty()) {
            jdbc.sql("""
                            SELECT a.id, count(b.id) AS n FROM capstone_submissions a
                              JOIN capstone_submissions b ON b.center_id = a.center_id AND b.course_id = a.course_id AND b.fingerprint = a.fingerprint AND b.student_id <> a.student_id
                             WHERE a.id IN (:ids) AND a.fingerprint IS NOT NULL GROUP BY a.id""").param("ids", rows.stream().map(Row::id).toList())
                    .query((rs, i) -> similar.put(rs.getObject("id", UUID.class), rs.getInt("n"))).list();
        }
        Instant now = Instant.now();
        return rows.stream().map(row -> {
            StudentCards.Card card = nicknames.get(row.studentId());
            String course = titles.computeIfAbsent(row.courseId(), id -> published.outline(centerId, id).map(PublishedCourses.Outline::title).orElse(null));
            CapstoneSubmission s = submission(row);
            return new CapstoneQueueItem(row.id(), row.courseId(), course, row.lessonId(), row.activityId(), row.activityType(), row.studentId(), card == null ? null : card.nickname(), row.status(),
                    row.description(), row.projectVersion(), row.revision(), row.submittedAt(), row.dueAt(), "SUBMITTED".equals(row.status()) && now.isAfter(row.dueAt()), row.gradedAt(), s.scores(), s.total(),
                    row.comment(), similar.getOrDefault(row.id(), 0), passTotal);
        }).toList();
    }

    private static CapstoneSubmission submission(Row row) {
        Integer total = row.scores() == null ? null : row.scores().values().stream().mapToInt(Integer::intValue).sum();
        return new CapstoneSubmission(row.id(), row.status(), row.description(), row.revision(), row.submittedAt(), row.dueAt(), row.gradedAt(), row.scores(), total, row.comment());
    }

    private Row row(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        String scores = rs.getString("scores");
        Map<String, Integer> parsed = null;
        if (scores != null) {
            try {
                parsed = json.readValue(scores, new TypeReference<LinkedHashMap<String, Integer>>() {
                });
            } catch (JsonProcessingException e) {
                throw new IllegalStateException("Điểm dự án tốt nghiệp đã lưu không đọc được", e);
            }
        }
        OffsetDateTime graded = rs.getObject("graded_at", OffsetDateTime.class);
        return new Row(rs.getObject("id", UUID.class), rs.getObject("student_id", UUID.class), rs.getObject("course_id", UUID.class), rs.getObject("lesson_id", UUID.class),
                rs.getObject("activity_id", UUID.class), rs.getString("activity_type"), rs.getString("description"), rs.getInt("project_version"), rs.getString("status"), rs.getInt("revision"),
                rs.getObject("submitted_at", OffsetDateTime.class).toInstant(), rs.getObject("due_at", OffsetDateTime.class).toInstant(), graded == null ? null : graded.toInstant(), parsed, rs.getString("comment"));
    }

    private String write(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
