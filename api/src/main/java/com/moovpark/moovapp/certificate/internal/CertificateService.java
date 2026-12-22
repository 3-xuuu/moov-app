package com.moovpark.moovapp.certificate.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.code.StudentEnrollments;
import com.moovpark.moovapp.content.PublishedCourses;
import com.moovpark.moovapp.learning.Capstones;
import com.moovpark.moovapp.learning.CertificateEvidence;
import com.moovpark.moovapp.learning.FamilyNotices;
import com.moovpark.moovapp.notification.InAppNotifications;
import org.springframework.transaction.annotation.Propagation;
import com.moovpark.moovapp.learning.StudentCards;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.AppUrls;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.text.FreeTextPolicy;
import com.moovpark.moovapp.student.StudentProfiles;
import com.moovpark.moovapp.shared.web.PageResponse;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Chứng chỉ hoàn thành khoá (Nhóm 11, K6, V103). Đủ điều kiện = thi chứng chỉ đạt (điểm cao nhất từ điểm đạt của đề) VÀ dự án tốt nghiệp được duyệt (nếu khoá có). Server tính điều kiện lúc cấp,
 * không tin client. Phụ huynh nhập tên người nhận và gửi yêu cầu ở chế độ phụ huynh; chủ trung tâm duyệt thì mới cấp (V155), hay trả lại kèm lý do. Thu hồi giữ dòng; không cấp lại tự động.
 */
@Service
class CertificateService {

    /** Bảng chữ cái của mã công khai: bỏ I, L, O, 0, 1 (dễ nhầm khi đọc hay chép tay). */
    private static final String ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    /** Một khoá của em có đề chứng chỉ, kèm tình trạng điều kiện và chứng chỉ đã cấp (nếu có). {@code capstoneStatus}: NOT_REQUIRED, NOT_CONFIGURED, NONE, SUBMITTED, REVISION, APPROVED. */
    record CertificateCourseView(UUID courseId, String courseTitle, boolean eligible, Double bestPercent, int passScore, int examAttempts, String capstoneStatus, String grade, CertificateView certificate, String suggestedName, CertificateRequestView request) {
    }

    /** Yêu cầu cấp chứng chỉ của một khoá, phía phụ huynh. {@code status}: PENDING, RETURNED, APPROVED; {@code reason} chỉ có khi bị trả lại. */
    record CertificateRequestView(UUID id, String status, String holderName, boolean showProject, Instant requestedAt, String reason) {
    }

    /**
     * Một yêu cầu đang chờ chủ trung tâm: đủ thông tin để quyết trên một màn. {@code eligible} tính lại lúc xem (dự án có thể bị chấm lại sau khi gửi); {@code capstoneStatus} như ở
     * {@link CertificateCourseView}; {@code capstoneId} để mở dự án đã nộp.
     */
    record CertificateRequestItem(UUID id, String courseTitle, String holderName, String nickname, Instant requestedAt, boolean eligible, int lessonsDone, int lessonsTotal, Integer examScore,
                                  int passScore, String capstoneStatus, UUID capstoneId, Integer capstoneScore, Instant capstoneApprovedAt, String grade) {
    }

    record CertificateView(UUID id, String publicCode, String verifyUrl, String holderName, String courseTitle, String grade, int score, boolean showProject, boolean nameEditable, Instant issuedAt, Instant revokedAt) {
    }

    /** Trang xác thực công khai: KHÔNG có tuổi, trường, email, ảnh, điểm. */
    record CertificateVerifyView(String publicCode, String status, String holderName, String courseTitle, String centerName, String grade, Instant issuedAt, Instant revokedAt, boolean showProject) {
    }

    record CertificateAdminItem(UUID id, String publicCode, String holderName, String courseTitle, String grade, int score, Instant issuedAt, Instant revokedAt, String revokedReason) {
    }

    private record Row(UUID id, String publicCode, UUID studentId, UUID centerId, UUID courseId, String courseTitle, String holderName, int nameEdits, String grade, int score, boolean showProject,
                       Instant issuedAt, Instant revokedAt, String revokedReason) {
    }

    private static final String COLUMNS = "id, public_code, student_id, center_id, course_id, course_title, holder_name, name_edits, grade, score, show_project, issued_at, revoked_at, revoked_reason";

    private static final String REQUEST_COLUMNS = "id, status, holder_name, show_project, requested_at, reason";
    private static final String PENDING_COLUMNS = "id, student_id, course_id, holder_name, show_project, requested_at";

    private record Pending(UUID id, UUID studentId, UUID courseId, String holderName, boolean showProject, Instant requestedAt) {
    }

    private static Pending pending(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        return new Pending(rs.getObject("id", UUID.class), rs.getObject("student_id", UUID.class), rs.getObject("course_id", UUID.class), rs.getString("holder_name"), rs.getBoolean("show_project"),
                rs.getObject("requested_at", OffsetDateTime.class).toInstant());
    }

    private static CertificateRequestView requestView(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        return new CertificateRequestView(rs.getObject("id", UUID.class), rs.getString("status"), rs.getString("holder_name"), rs.getBoolean("show_project"),
                rs.getObject("requested_at", OffsetDateTime.class).toInstant(), rs.getString("reason"));
    }

    private final JdbcClient jdbc;
    private final PlatformSettings settings;
    private final RateLimiter limiter;
    private final AuditLog audit;
    private final PublishedCourses published;
    private final CertificateEvidence evidence;
    private final Capstones capstones;
    private final StudentEnrollments enrollments;
    private final CenterLookup centers;
    private final AppUrls urls;
    private final StudentProfiles profiles;
    private final CertificateTemplateService templates;
    private final StudentCards cards;
    private final FamilyNotices notices;

    CertificateService(JdbcClient jdbc, PlatformSettings settings, RateLimiter limiter, AuditLog audit, PublishedCourses published, CertificateEvidence evidence, Capstones capstones,
                       StudentEnrollments enrollments, CenterLookup centers, AppUrls urls, StudentProfiles profiles, CertificateTemplateService templates, StudentCards cards,
                       FamilyNotices notices) {
        this.notices = notices;
        this.cards = cards;
        this.urls = urls;
        this.profiles = profiles;
        this.templates = templates;
        this.jdbc = jdbc;
        this.settings = settings;
        this.limiter = limiter;
        this.audit = audit;
        this.published = published;
        this.evidence = evidence;
        this.capstones = capstones;
        this.enrollments = enrollments;
        this.centers = centers;
    }

    /** Mọi thứ cần để dựng PDF, đọc xong trong transaction; ảnh nạp từ storage ở ngoài. */
    record Printable(CertificatePdf.Content content, CertificateTemplate template) {
    }

    private record Check(boolean eligible, CertificateEvidence.CertResult exam, String capstoneStatus, UUID capstoneId) {
    }

    private Optional<Check> check(UUID studentId, UUID centerId, UUID courseId) {
        return evidence.certExam(studentId, centerId, courseId).map(exam -> {
            boolean capstoneRequired = published.capstone(centerId, courseId).isPresent();
            boolean examOnly = !capstoneRequired && published.certificateExamOnly(centerId, courseId);
            return check(exam, capstoneRequired, examOnly, capstones.find(studentId, centerId, courseId).orElse(null));
        });
    }

    /** Luật đủ điều kiện, MỘT chỗ cho cả kiểm từng em lẫn danh sách chờ duyệt. Không có dự án chỉ được bỏ qua khi chủ khoá chọn rõ (V153): khoá quên đánh dấu dự án không được tự cấp bằng điểm thi. */
    private static Check check(CertificateEvidence.CertResult exam, boolean capstoneRequired, boolean examOnly, Capstones.CapstoneSubmission submission) {
        String status = capstoneRequired ? (submission == null ? "NONE" : submission.status()) : examOnly ? "NOT_REQUIRED" : "NOT_CONFIGURED";
        boolean capstoneOk = capstoneRequired ? "APPROVED".equals(status) : examOnly;
        return new Check(exam.passed() && capstoneOk, exam, status, submission != null && "APPROVED".equals(submission.status()) ? submission.id() : null);
    }

    String gradeOf(double percent) {
        return grade(percent, settings.getInt("certificate.excellent_from"), settings.getInt("certificate.good_from"));
    }

    private static String grade(double percent, int excellentFrom, int goodFrom) {
        if (percent >= excellentFrom) {
            return "EXCELLENT";
        }
        return percent >= goodFrom ? "GOOD" : "PASS";
    }

    /** Các khoá của em ở trung tâm này có đề chứng chỉ, kèm điều kiện và chứng chỉ đã cấp. Mỗi khoá vài câu SELECT cố định (khoá ít). */
    @Transactional(readOnly = true)
    List<CertificateCourseView> forStudent(UUID studentId, UUID centerId) {
        Map<UUID, Row> issued = new java.util.HashMap<>();
        jdbc.sql("SELECT " + COLUMNS + " FROM certificates WHERE student_id = :student AND center_id = :center").param("student", studentId).param("center", centerId).query(this::row).list()
                .forEach(row -> issued.put(row.courseId(), row));
        String suggestedName = profiles.displayNameOf(studentId).orElse(null);
        List<CertificateCourseView> out = new ArrayList<>();
        Map<UUID, CertificateRequestView> requests = new java.util.HashMap<>();
        jdbc.sql("SELECT course_id, " + REQUEST_COLUMNS + " FROM certificate_requests WHERE student_id = :student AND center_id = :center").param("student", studentId).param("center", centerId)
                .query((rs, i) -> requests.put(rs.getObject("course_id", UUID.class), requestView(rs, i))).list();
        for (StudentEnrollments.Entitlement entitlement : enrollments.list(studentId, centerId)) {
            UUID courseId = entitlement.courseId();
            Optional<Check> check = check(studentId, centerId, courseId);
            Row existing = issued.get(courseId);
            if (check.isEmpty() && existing == null) {
                continue;
            }
            String title = existing != null ? existing.courseTitle() : published.outline(centerId, courseId).map(PublishedCourses.Outline::title).orElse(null);
            Double best = check.map(c -> c.exam().bestPercent()).orElse(null);
            out.add(new CertificateCourseView(courseId, title, check.map(Check::eligible).orElse(false), best, check.map(c -> c.exam().passScore()).orElse(0),
                    check.map(c -> c.exam().attempts()).orElse(0), check.map(Check::capstoneStatus).orElse("NONE"), best == null ? null : gradeOf(Math.round(best)), existing == null ? null : view(existing), existing == null && !requests.containsKey(courseId) ? suggestedName : null,
                    requests.get(courseId)));
        }
        return out;
    }

    /**
     * Phụ huynh gửi yêu cầu cấp chứng chỉ, xác nhận tên THẬT của bé (bắt buộc {@code nameConfirmed}). Gửi lại khi đang chờ là sửa tên (giữ chỗ trong hàng); gửi lại sau khi bị trả về là yêu cầu mới.
     * Server kiểm điều kiện (không tin client). Chứng chỉ chỉ có khi chủ trung tâm duyệt ({@link #approve}).
     *
     * @throws ApiException 400 {@code HOLDER_NAME_INVALID}, {@code NAME_NOT_CONFIRMED}, 404 {@code COURSE_NOT_FOUND}, 409 {@code CERTIFICATE_NOT_ELIGIBLE}, {@code CERTIFICATE_EXISTS}, 429
     */
    @Transactional
    CertificateRequestView request(UUID studentId, UUID centerId, UUID courseId, String holderName, boolean showProject, boolean nameConfirmed) {
        String name = FreeTextPolicy.accept(holderName, 2, 80);
        if (name == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "HOLDER_NAME_INVALID", "Tên trên chứng chỉ từ 2 đến 80 ký tự, không chứa liên kết hay số điện thoại.");
        }
        if (!nameConfirmed) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "NAME_NOT_CONFIRMED", "Xác nhận đây là họ và tên thật của bé trước khi gửi yêu cầu.");
        }
        limiter.check(RateLimiter.key("certificate-issue:student", studentId.toString()), settings.getInt("certificate.issues_per_hour"), Duration.ofHours(1));
        enrollments.find(studentId, centerId, courseId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Không tìm thấy khoá học."));
        if (exists(studentId, centerId, courseId)) {
            throw new ApiException(HttpStatus.CONFLICT, "CERTIFICATE_EXISTS", "Khoá này đã có chứng chỉ.");
        }
        if (check(studentId, centerId, courseId).filter(Check::eligible).isEmpty()) {
            throw notEligible();
        }
        int written = jdbc.sql("""
                        INSERT INTO certificate_requests (student_id, center_id, course_id, holder_name, show_project) VALUES (:student, :center, :course, :name, :show)
                        ON CONFLICT (student_id, center_id, course_id) DO UPDATE SET holder_name = EXCLUDED.holder_name, show_project = EXCLUDED.show_project,
                            requested_at = CASE WHEN certificate_requests.status = 'PENDING' THEN certificate_requests.requested_at ELSE now() END,
                            status = 'PENDING', decided_at = NULL, decided_by = NULL, reason = NULL,
                            staff_notified_at = CASE WHEN certificate_requests.status = 'PENDING' THEN certificate_requests.staff_notified_at END
                        WHERE certificate_requests.status <> 'APPROVED'""")
                .param("student", studentId).param("center", centerId).param("course", courseId).param("name", name).param("show", showProject).update();
        // Chủ trung tâm duyệt xen giữa lúc exists() ở trên và câu này: không được kéo yêu cầu đã duyệt về lại hàng chờ.
        if (written == 0) {
            throw new ApiException(HttpStatus.CONFLICT, "CERTIFICATE_EXISTS", "Khoá này đã có chứng chỉ.");
        }
        CertificateRequestView view = jdbc.sql("SELECT " + REQUEST_COLUMNS + " FROM certificate_requests WHERE student_id = :student AND center_id = :center AND course_id = :course")
                .param("student", studentId).param("center", centerId).param("course", courseId).query(CertificateService::requestView).single();
        audit.record(AuditLog.ACTOR_STUDENT, studentId, centerId, "certificate.request", "certificate_request", view.id().toString(), Map.of("course", courseId.toString()));
        return view;
    }

    private record CourseFacts(String title, boolean capstoneRequired, boolean examOnly, Map<UUID, CertificateEvidence.CertResult> exams, Map<UUID, Capstones.CapstoneSubmission> capstones,
                               Map<UUID, CertificateEvidence.LessonCount> lessons) {
    }

    /** Yêu cầu đang chờ của trung tâm, gửi trước đứng trước. */
    @Transactional(readOnly = true)
    PageResponse<CertificateRequestItem> requests(UUID centerId, int page, int size) {
        long total = jdbc.sql("SELECT count(*) FROM certificate_requests WHERE center_id = :center AND status = 'PENDING'").param("center", centerId).query(Long.class).single();
        List<Pending> rows = jdbc.sql("SELECT " + PENDING_COLUMNS + " FROM certificate_requests WHERE center_id = :center AND status = 'PENDING' ORDER BY requested_at, id LIMIT :size OFFSET :offset")
                .param("center", centerId).param("size", size).param("offset", (long) page * size).query(CertificateService::pending).list();
        Map<UUID, StudentCards.Card> names = cards.cards(centerId, rows.stream().map(Pending::studentId).distinct().toList());
        // Đọc theo KHOÁ chứ không theo dòng: số câu SELECT không tăng theo số yêu cầu trong trang.
        Map<UUID, CourseFacts> facts = new java.util.HashMap<>();
        rows.stream().collect(java.util.stream.Collectors.groupingBy(Pending::courseId)).forEach((courseId, sameCourse) -> {
            List<UUID> students = sameCourse.stream().map(Pending::studentId).toList();
            boolean capstoneRequired = published.capstone(centerId, courseId).isPresent();
            facts.put(courseId, new CourseFacts(title(centerId, courseId), capstoneRequired, !capstoneRequired && published.certificateExamOnly(centerId, courseId),
                    evidence.certExams(students, centerId, courseId), capstones.findAll(students, centerId, courseId), evidence.lessons(students, centerId, courseId)));
        });
        int excellentFrom = settings.getInt("certificate.excellent_from");
        int goodFrom = settings.getInt("certificate.good_from");
        List<CertificateRequestItem> items = rows.stream().map(row -> {
            CourseFacts course = facts.get(row.courseId());
            Capstones.CapstoneSubmission capstone = course.capstones().get(row.studentId());
            Optional<Check> check = Optional.ofNullable(course.exams().get(row.studentId())).map(exam -> check(exam, course.capstoneRequired(), course.examOnly(), capstone));
            CertificateEvidence.LessonCount lessons = course.lessons().getOrDefault(row.studentId(), new CertificateEvidence.LessonCount(0, 0));
            Double best = check.map(c -> c.exam().bestPercent()).orElse(null);
            Integer score = best == null ? null : (int) Math.round(best);
            StudentCards.Card card = names.get(row.studentId());
            boolean approvedProject = check.map(Check::capstoneId).orElse(null) != null;
            return new CertificateRequestItem(row.id(), course.title(), row.holderName(), card == null ? null : card.nickname(), row.requestedAt(), check.map(Check::eligible).orElse(false), lessons.done(),
                    lessons.total(), score, check.map(c -> c.exam().passScore()).orElse(0), check.map(Check::capstoneStatus).orElse("NONE"), check.map(Check::capstoneId).orElse(null),
                    approvedProject ? capstone.total() : null, approvedProject ? capstone.gradedAt() : null, score == null ? null : grade(score, excellentFrom, goodFrom));
        }).toList();
        return new PageResponse<>(items, page, size, total);
    }

    /**
     * Chủ trung tâm duyệt: kiểm điều kiện lại rồi cấp. {@code holderName} là tên người duyệt ĐÃ NHÌN THẤY: phụ huynh vừa sửa thì 409 để duyệt lại đúng tên sẽ in.
     *
     * @throws ApiException 404 {@code CERTIFICATE_REQUEST_NOT_FOUND}, 409 {@code CERTIFICATE_REQUEST_DECIDED}, {@code CERTIFICATE_REQUEST_CHANGED}, {@code CERTIFICATE_NOT_ELIGIBLE}, {@code CERTIFICATE_EXISTS}
     */
    @Transactional
    CertificateAdminItem approve(UUID centerId, UUID staffId, UUID requestId, String holderName) {
        Pending request = lockPending(centerId, requestId);
        if (!request.holderName().equals(holderName)) {
            throw new ApiException(HttpStatus.CONFLICT, "CERTIFICATE_REQUEST_CHANGED", "Phụ huynh vừa sửa tên. Xem lại rồi duyệt.");
        }
        if (exists(request.studentId(), centerId, request.courseId())) {
            throw new ApiException(HttpStatus.CONFLICT, "CERTIFICATE_EXISTS", "Khoá này đã có chứng chỉ.");
        }
        Check check = check(request.studentId(), centerId, request.courseId()).filter(Check::eligible).orElseThrow(CertificateService::notEligible);
        UUID id = insert(request, centerId, check);
        jdbc.sql("UPDATE certificate_requests SET status = 'APPROVED', decided_at = now(), decided_by = :staff WHERE id = :id").param("staff", staffId).param("id", requestId).update();
        CertificateAdminItem item = adminItem(id);
        notices.tell(request.studentId(), centerId, request.courseId(), item.courseTitle(), InAppNotifications.Kind.CERTIFICATE_ISSUED, "cert-issued:" + id, true);
        audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "certificate.issue", "certificate", id.toString(), Map.of("grade", item.grade(), "code", item.publicCode()));
        return item;
    }

    /** Trả yêu cầu về cho phụ huynh kèm lý do (phụ huynh đọc được): sửa rồi gửi lại. */
    @Transactional
    void sendBack(UUID centerId, UUID staffId, UUID requestId, String reason) {
        String text = requireReason(reason, "Ghi lý do trả lại để phụ huynh biết sửa gì, từ 3 đến 500 ký tự.");
        Pending request = lockPending(centerId, requestId);
        // Mỗi lần trả lại là một thông báo riêng (gửi lại rồi bị trả lần nữa vẫn báo).
        notices.tell(request.studentId(), centerId, request.courseId(), title(centerId, request.courseId()), InAppNotifications.Kind.CERTIFICATE_RETURNED,
                "cert-returned:" + requestId + ":" + System.currentTimeMillis(), true);
        jdbc.sql("UPDATE certificate_requests SET status = 'RETURNED', decided_at = now(), decided_by = :staff, reason = :reason WHERE id = :id").param("staff", staffId).param("reason", text)
                .param("id", requestId).update();
        audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "certificate.return", "certificate_request", requestId.toString(), Map.of("reason", text));
    }

    private Pending lockPending(UUID centerId, UUID requestId) {
        record Locked(Pending pending, String status) {
        }
        Locked locked = jdbc.sql("SELECT status, " + PENDING_COLUMNS + " FROM certificate_requests WHERE id = :id AND center_id = :center FOR UPDATE").param("id", requestId).param("center", centerId)
                .query((rs, i) -> new Locked(pending(rs, i), rs.getString("status"))).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CERTIFICATE_REQUEST_NOT_FOUND", "Không tìm thấy yêu cầu cấp chứng chỉ."));
        if (!"PENDING".equals(locked.status())) {
            throw new ApiException(HttpStatus.CONFLICT, "CERTIFICATE_REQUEST_DECIDED", "Yêu cầu này đã được xử lý.");
        }
        return locked.pending();
    }

    private String title(UUID centerId, UUID courseId) {
        return published.outline(centerId, courseId).map(PublishedCourses.Outline::title).orElse("");
    }

    /** Em vừa đủ điều kiện (chưa có chứng chỉ, chưa gửi yêu cầu) thì báo em và phụ huynh, mỗi khoá một lần. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    void announceIfEligible(UUID studentId, UUID centerId, UUID courseId) {
        boolean asked = jdbc.sql("SELECT EXISTS (SELECT 1 FROM certificate_requests WHERE student_id = :student AND center_id = :center AND course_id = :course)")
                .param("student", studentId).param("center", centerId).param("course", courseId).query(Boolean.class).single();
        if (!asked && !exists(studentId, centerId, courseId) && check(studentId, centerId, courseId).filter(Check::eligible).isPresent()) {
            notices.tell(studentId, centerId, courseId, title(centerId, courseId), InAppNotifications.Kind.CERTIFICATE_ELIGIBLE, "cert-eligible:" + courseId, true);
        }
    }

    /** Số yêu cầu chờ duyệt chưa báo cho chủ trung tâm, theo trung tâm; gọi là đánh dấu đã báo. */
    @Transactional
    Map<UUID, Integer> claimUnannouncedRequests() {
        Map<UUID, Integer> counts = new java.util.HashMap<>();
        jdbc.sql("UPDATE certificate_requests SET staff_notified_at = now() WHERE status = 'PENDING' AND staff_notified_at IS NULL RETURNING center_id")
                .query((rs, i) -> rs.getObject("center_id", UUID.class)).list().forEach(center -> counts.merge(center, 1, Integer::sum));
        return counts;
    }

    private boolean exists(UUID studentId, UUID centerId, UUID courseId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM certificates WHERE student_id = :student AND center_id = :center AND course_id = :course)").param("student", studentId).param("center", centerId)
                .param("course", courseId).query(Boolean.class).single();
    }

    private static ApiException notEligible() {
        return new ApiException(HttpStatus.CONFLICT, "CERTIFICATE_NOT_ELIGIBLE", "Chưa đủ điều kiện nhận chứng chỉ: cần thi chứng chỉ đạt và dự án tốt nghiệp được duyệt.");
    }

    private UUID insert(Pending request, UUID centerId, Check check) {
        String title = title(centerId, request.courseId());
        // Điểm in trên chứng chỉ là số làm tròn; xếp loại tính theo ĐÚNG số này (89,6 in là 90 thì không thể là "Giỏi").
        int score = (int) Math.round(check.exam().bestPercent());
        String grade = gradeOf(score);
        String template = templates.snapshot(centerId);
        for (int attempt = 0; ; attempt++) {
            // ON CONFLICT DO NOTHING thay vì bắt DuplicateKeyException: Postgres huỷ cả giao dịch sau lỗi vi phạm ràng buộc, câu SELECT kiểm tra ngay sau đó sẽ lỗi 500 thay vì ra 409.
            Optional<UUID> id = jdbc.sql("""
                            INSERT INTO certificates (public_code, student_id, center_id, course_id, course_title, holder_name, grade, score, exam_lesson_id, capstone_id, show_project, template)
                            VALUES (:code, :student, :center, :course, :title, :name, :grade, :score, :exam, :capstone, :show, CAST(:template AS jsonb)) ON CONFLICT DO NOTHING RETURNING id""")
                    .param("code", newCode()).param("student", request.studentId()).param("center", centerId).param("course", request.courseId()).param("title", title)
                    .param("name", request.holderName()).param("grade", grade).param("score", score).param("exam", check.exam().examLessonId()).param("capstone", check.capstoneId())
                    .param("show", request.showProject()).param("template", template, java.sql.Types.VARCHAR).query(UUID.class).optional();
            if (id.isPresent()) {
                return id.get();
            }
            // Không chèn được: trùng (em, khoá) là hai lần cấp song song, còn lại là trùng mã (xác suất ~ 1/2^60) thì thử mã khác.
            if (attempt >= 5 || exists(request.studentId(), centerId, request.courseId())) {
                throw new ApiException(HttpStatus.CONFLICT, "CERTIFICATE_EXISTS", "Khoá này đã có chứng chỉ.");
            }
        }
    }

    /**
     * Sửa tên (một lần duy nhất: dùng khi nhập sai) và/hay bật tắt hiện dự án. Chứng chỉ đã thu hồi không sửa nữa.
     *
     * @throws ApiException 404 {@code CERTIFICATE_NOT_FOUND}, 400 {@code HOLDER_NAME_INVALID}, 409 {@code CERTIFICATE_NAME_LOCKED}, {@code CERTIFICATE_REVOKED}
     */
    @Transactional
    CertificateView edit(UUID id, UUID studentId, UUID centerId, String holderName, Boolean showProject) {
        Row row = jdbc.sql("SELECT " + COLUMNS + " FROM certificates WHERE id = :id AND student_id = :student AND center_id = :center FOR UPDATE").param("id", id).param("student", studentId)
                .param("center", centerId).query(this::row).optional().orElseThrow(CertificateService::notFound);
        if (row.revokedAt() != null) {
            throw new ApiException(HttpStatus.CONFLICT, "CERTIFICATE_REVOKED", "Chứng chỉ này đã bị thu hồi.");
        }
        String name = row.holderName();
        int edits = row.nameEdits();
        String clean = holderName == null ? null : FreeTextPolicy.accept(holderName, 2, 80);
        if (holderName != null && clean == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "HOLDER_NAME_INVALID", "Tên trên chứng chỉ từ 2 đến 80 ký tự, không chứa liên kết hay số điện thoại.");
        }
        // So với tên đã chuẩn hoá (cắt cả NBSP): gửi lại đúng tên cũ không tốn lượt sửa duy nhất.
        if (clean != null && !clean.equals(row.holderName())) {
            if (edits >= 1) {
                throw new ApiException(HttpStatus.CONFLICT, "CERTIFICATE_NAME_LOCKED", "Tên trên chứng chỉ chỉ sửa được một lần. Liên hệ trung tâm nếu cần đổi nữa.");
            }
            name = clean;
            edits++;
        }
        jdbc.sql("UPDATE certificates SET holder_name = :name, name_edits = :edits, show_project = :show WHERE id = :id").param("name", name).param("edits", edits)
                .param("show", showProject == null ? row.showProject() : showProject).param("id", id).update();
        audit.record(AuditLog.ACTOR_STUDENT, studentId, centerId, "certificate.edit", "certificate", id.toString(), Map.of("nameChanged", edits != row.nameEdits()));
        return view(load(id, studentId, centerId));
    }

    @Transactional(readOnly = true)
    Row load(UUID id, UUID studentId, UUID centerId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM certificates WHERE id = :id AND student_id = :student AND center_id = :center").param("id", id).param("student", studentId)
                .param("center", centerId).query(this::row).optional().orElseThrow(CertificateService::notFound);
    }

    /** Dữ liệu để dựng PDF: chỉ chứng chỉ còn hiệu lực. */
    @Transactional(readOnly = true)
    Printable printable(UUID id, UUID studentId, UUID centerId) {
        Row row = load(id, studentId, centerId);
        if (row.revokedAt() != null) {
            throw new ApiException(HttpStatus.CONFLICT, "CERTIFICATE_REVOKED", "Chứng chỉ này đã bị thu hồi.");
        }
        String center = centers.findById(row.centerId()).map(CenterLookup.CenterRef::name).orElse("");
        CertificateTemplate template = templates.parse(jdbc.sql("SELECT template::text FROM certificates WHERE id = :id").param("id", id)
                .query((rs, i) -> java.util.Optional.ofNullable(rs.getString(1))).single().orElse(null));
        return new Printable(new CertificatePdf.Content(row.holderName(), row.courseTitle(), center, row.grade(), row.score(), row.issuedAt(), row.publicCode()), template);
    }

    /** Tra mã ở trang xác thực công khai. Mã sai định dạng hay không có đều là cùng một 404. Hạn mức theo IP do controller kiểm. */
    @Transactional(readOnly = true)
    CertificateVerifyView verify(String code) {
        Row row = jdbc.sql("SELECT " + COLUMNS + " FROM certificates WHERE public_code = :code").param("code", code).query(this::row).optional().orElseThrow(CertificateService::notFound);
        String center = centers.findById(row.centerId()).map(CenterLookup.CenterRef::name).orElse("");
        return new CertificateVerifyView(row.publicCode(), row.revokedAt() == null ? "VALID" : "REVOKED", row.holderName(), row.courseTitle(), center, row.grade(), row.issuedAt(), row.revokedAt(),
                row.showProject() && row.revokedAt() == null);
    }

    @Transactional(readOnly = true)
    PageResponse<CertificateAdminItem> list(UUID centerId, int page, int size) {
        long total = jdbc.sql("SELECT count(*) FROM certificates WHERE center_id = :center").param("center", centerId).query(Long.class).single();
        List<CertificateAdminItem> items = jdbc.sql("SELECT " + COLUMNS + " FROM certificates WHERE center_id = :center ORDER BY issued_at DESC, id LIMIT :size OFFSET :offset")
                .param("center", centerId).param("size", size).param("offset", (long) page * size).query(this::row).list().stream()
                .map(r -> new CertificateAdminItem(r.id(), r.publicCode(), r.holderName(), r.courseTitle(), r.grade(), r.score(), r.issuedAt(), r.revokedAt(), r.revokedReason())).toList();
        return new PageResponse<>(items, page, size, total);
    }

    /**
     * Thu hồi (trung tâm của chứng chỉ): trang xác thực hiện "đã thu hồi", PDF không tải được nữa. Thu hồi lặp là 409.
     *
     * @throws ApiException 404 {@code CERTIFICATE_NOT_FOUND} (của trung tâm khác hay không có), 400 {@code REASON_REQUIRED}, 409 {@code CERTIFICATE_REVOKED}
     */
    @Transactional
    CertificateAdminItem revoke(UUID centerId, UUID staffId, UUID id, String reason) {
        String text = requireReason(reason, "Ghi lý do thu hồi, từ 3 đến 500 ký tự.");
        Row row = lockInCenter(id, centerId);
        jdbc.sql("UPDATE certificates SET revoked_at = now(), revoked_reason = :reason, revoked_by = :staff WHERE id = :id").param("reason", text).param("staff", staffId).param("id", id).update();
        notices.tell(row.studentId(), centerId, row.courseId(), row.courseTitle(), InAppNotifications.Kind.CERTIFICATE_REVOKED, "cert-revoked:" + id, true);
        audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "certificate.revoke", "certificate", id.toString(), Map.of("code", row.publicCode(), "reason", text));
        return adminItem(id);
    }

    /**
     * Chủ trung tâm sửa tên in trên chứng chỉ (phụ huynh gõ sai và đã hết lượt tự sửa). Không tính vào lượt sửa của phụ huynh. Nhật ký ghi lý do và mã, KHÔNG ghi tên.
     *
     * @throws ApiException 404 {@code CERTIFICATE_NOT_FOUND}, 400 {@code HOLDER_NAME_INVALID}, {@code REASON_REQUIRED}, 409 {@code CERTIFICATE_REVOKED}
     */
    @Transactional
    CertificateAdminItem rename(UUID centerId, UUID staffId, UUID id, String holderName, String reason) {
        String name = FreeTextPolicy.accept(holderName, 2, 80);
        if (name == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "HOLDER_NAME_INVALID", "Tên trên chứng chỉ từ 2 đến 80 ký tự, không chứa liên kết hay số điện thoại.");
        }
        String text = requireReason(reason, "Ghi lý do sửa tên, từ 3 đến 500 ký tự.");
        Row row = lockInCenter(id, centerId);
        jdbc.sql("UPDATE certificates SET holder_name = :name WHERE id = :id").param("name", name).param("id", id).update();
        audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "certificate.rename", "certificate", id.toString(), Map.of("code", row.publicCode(), "reason", text));
        return adminItem(id);
    }

    private static String requireReason(String reason, String message) {
        String text = reason == null ? "" : reason.strip();
        if (text.length() < 3 || text.length() > 500) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "REASON_REQUIRED", message);
        }
        return text;
    }

    /** Khoá dòng chứng chỉ CỦA trung tâm này, còn hiệu lực. */
    private Row lockInCenter(UUID id, UUID centerId) {
        Row row = jdbc.sql("SELECT " + COLUMNS + " FROM certificates WHERE id = :id AND center_id = :center FOR UPDATE").param("id", id).param("center", centerId).query(this::row).optional()
                .orElseThrow(CertificateService::notFound);
        if (row.revokedAt() != null) {
            throw new ApiException(HttpStatus.CONFLICT, "CERTIFICATE_REVOKED", "Chứng chỉ này đã bị thu hồi.");
        }
        return row;
    }

    private CertificateAdminItem adminItem(UUID id) {
        Row row = jdbc.sql("SELECT " + COLUMNS + " FROM certificates WHERE id = :id").param("id", id).query(this::row).single();
        return new CertificateAdminItem(row.id(), row.publicCode(), row.holderName(), row.courseTitle(), row.grade(), row.score(), row.issuedAt(), row.revokedAt(), row.revokedReason());
    }

    private CertificateView view(Row row) {
        // Trang xác thực luôn ở trang Moov (một địa chỉ duy nhất, kể cả khi trung tâm có tên miền riêng): web không tự suy từ host của em.
        return new CertificateView(row.id(), row.publicCode(), urls.platform("/verify/" + row.publicCode()), row.holderName(), row.courseTitle(), row.grade(), row.score(), row.showProject(), row.nameEdits() < 1 && row.revokedAt() == null,
                row.issuedAt(), row.revokedAt());
    }

    private Row row(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        OffsetDateTime revoked = rs.getObject("revoked_at", OffsetDateTime.class);
        return new Row(rs.getObject("id", UUID.class), rs.getString("public_code"), rs.getObject("student_id", UUID.class), rs.getObject("center_id", UUID.class), rs.getObject("course_id", UUID.class),
                rs.getString("course_title"), rs.getString("holder_name"), rs.getInt("name_edits"), rs.getString("grade"), rs.getInt("score"), rs.getBoolean("show_project"),
                rs.getObject("issued_at", OffsetDateTime.class).toInstant(), revoked == null ? null : revoked.toInstant(), rs.getString("revoked_reason"));
    }

    private static String newCode() {
        StringBuilder sb = new StringBuilder("MP");
        for (int group = 0; group < 3; group++) {
            sb.append('-');
            for (int i = 0; i < 4; i++) {
                sb.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
            }
        }
        return sb.toString();
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "CERTIFICATE_NOT_FOUND", "Không tìm thấy chứng chỉ.");
    }
}
