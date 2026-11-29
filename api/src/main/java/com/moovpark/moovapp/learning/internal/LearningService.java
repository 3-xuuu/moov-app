package com.moovpark.moovapp.learning.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.moovpark.moovapp.code.StudentEnrollments;
import com.moovpark.moovapp.content.PublishedCourses;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * App học của học sinh (plan mục 4.9): danh sách khoá, sườn khoá kèm tiến độ, nội dung một bài học (đã bỏ đáp án), nộp
 * bài và chấm điểm. Học sinh luôn lấy từ token và trung tâm từ host; id khoá, bài, bài tập trong URL chỉ để chọn, và mọi
 * truy cập đều phải có quyền học còn hạn của chính học sinh đó.
 *
 * <p>Chỉ đọc bản ĐÃ XUẤT BẢN ({@link PublishedCourses}): học sinh không thấy bản nháp, và không bao giờ nhận đáp án trước khi nộp.</p>
 */
@Service
class LearningService {

    /** @param world thế giới của khoá (null: web tự chọn theo id khoá) */
    record CourseSummary(UUID courseId, String title, String description, String world, Instant accessEnd, boolean expired,
                         int lessonsTotal, int lessonsDone, int activitiesTotal, int activitiesDone) {
    }

    record ActivityState(UUID id, String type, String title, int points, boolean done) {
    }

    /** @param timeLimitMinutes giờ làm bài của đề thi (kind EXAM); null với bài học thường */
    record LessonState(UUID id, String title, String kind, Integer timeLimitMinutes, int activitiesTotal, int activitiesDone, List<ActivityState> activities) {
    }

    record ModuleState(UUID id, String title, List<LessonState> lessons) {
    }

    record CourseState(UUID courseId, String title, String description, String world, Instant accessEnd, int version,
                       int lessonsTotal, int lessonsDone, int activitiesTotal, int activitiesDone, List<ModuleState> modules) {
    }

    /** @param hintAvailable giáo viên đã bật Auto-Hint cho bài này (B18); em chỉ xin được gợi ý khi lần nộp gần nhất sai và AI đang bật */
    record ActivityView(UUID id, String type, String title, int points, JsonNode content, boolean done, boolean hintAvailable) {
    }

    record LessonView(UUID id, String title, String kind, List<ActivityView> activities) {
    }

    /**
     * @param counted lần nộp đầu của bài tập này: chỉ lần này tính điểm; @param replay gửi lại một lần nộp đã có
     * @param xpGained XP vừa cộng (chỉ lần làm đầu, 0 nếu gửi lại); @param streak chuỗi ngày hiện tại, null nếu gửi lại;
     *                 @param newBadges huy hiệu vừa mở ({@code Gamification.Badge});
     *                 @param chest rương chặng vừa có (em vừa làm xong chặng), nhận bằng {@code POST /chests/module/{moduleId}/claim}; null nếu không
     */
    record AttemptResult(double fraction, boolean correct, int pointsPossible, int pointsEarned, boolean counted, boolean replay, JsonNode feedback,
                         int xpGained, Integer streak, List<String> newBadges, Chests.ChestEarned chest) {
    }

    private static final Duration ATTEMPT_WINDOW = Duration.ofHours(1);
    // Câu trả lời hợp lệ dài nhất cũng chỉ vài trăm byte (20 chỗ trống x 200 ký tự là trần). Lớn hơn nhiều là gửi bậy.
    private static final int MAX_ANSWER_CHARS = 8_000;
    /**
     * Trần của câu trả lời bài lập trình bằng chữ (B27: mã 20 000 ký tự và 20 đầu ra, mỗi cái tối đa 5 000) và Xưởng App (B28: dự án tối đa 200 KB). Chỉ hai loại đó được vượt
     * {@link #MAX_ANSWER_CHARS}; bộ chấm của từng loại còn kiểm kỹ hơn.
     */
    private static final int MAX_CODE_ANSWER_CHARS = 260_000;
    /** Số câu trả lời lớn (trên {@link #MAX_ANSWER_CHARS}) tối đa mỗi giờ của một em. */
    private static final int BIG_ANSWERS_PER_HOUR = 60;

    private final JdbcClient jdbc;
    private final StudentEnrollments enrollments;
    private final PublishedCourses published;
    private final AttemptStore attempts;
    private final RateLimiter limiter;
    private final PlatformSettings settings;
    private final SpeakingScoreStore speaking;

    LearningService(JdbcClient jdbc, StudentEnrollments enrollments, PublishedCourses published, AttemptStore attempts, RateLimiter limiter, PlatformSettings settings,
                    SpeakingScoreStore speaking) {
        this.speaking = speaking;
        this.jdbc = jdbc;
        this.enrollments = enrollments;
        this.published = published;
        this.attempts = attempts;
        this.limiter = limiter;
        this.settings = settings;
    }

    /** Khoá đã xuất bản mà học sinh có quyền ở trung tâm này, kể cả đã hết hạn (để app nhắc nhập mã gia hạn). */
    List<CourseSummary> courses(UUID studentId, UUID centerId) {
        Instant now = Instant.now();
        Set<UUID> done = doneActivities(studentId, centerId, null);
        List<StudentEnrollments.Entitlement> entitlements = enrollments.list(studentId, centerId);
        Map<UUID, PublishedCourses.Outline> outlines = published.outlines(centerId, entitlements.stream().map(StudentEnrollments.Entitlement::courseId).toList());
        return entitlements.stream()
                .map(entitlement -> Optional.ofNullable(outlines.get(entitlement.courseId())).map(outline -> summary(outline, entitlement, done, now)))
                .flatMap(Optional::stream)
                .toList();
    }

    CourseState course(UUID studentId, UUID centerId, UUID courseId) {
        StudentEnrollments.Entitlement entitlement = requireAccess(studentId, centerId, courseId);
        PublishedCourses.Outline outline = published.outline(centerId, courseId).orElseThrow(LearningService::courseNotFound);
        Set<UUID> done = doneActivities(studentId, centerId, courseId);
        List<ModuleState> modules = outline.modules().stream().map(module -> new ModuleState(module.id(), module.title(),
                module.lessons().stream().map(lesson -> {
                    List<ActivityState> states = lesson.activities().stream()
                            .map(a -> new ActivityState(a.id(), a.type(), a.title(), a.points(), done.contains(a.id()))).toList();
                    return new LessonState(lesson.id(), lesson.title(), lesson.kind(), lesson.timeLimitMinutes(), states.size(), (int) states.stream().filter(ActivityState::done).count(), states);
                }).toList())).toList();
        CourseSummary totals = summary(outline, entitlement, done, Instant.now());
        return new CourseState(courseId, outline.title(), outline.description(), outline.world(), entitlement.accessEnd(), outline.version(),
                totals.lessonsTotal(), totals.lessonsDone(), totals.activitiesTotal(), totals.activitiesDone(), modules);
    }

    LessonView lesson(UUID studentId, UUID centerId, UUID courseId, UUID lessonId) {
        requireAccess(studentId, centerId, courseId);
        PublishedCourses.DeliveredLesson lesson = published.deliver(centerId, courseId, lessonId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "LESSON_NOT_FOUND", "Không tìm thấy bài học."));
        Set<UUID> done = doneActivities(studentId, centerId, courseId);
        return new LessonView(lesson.id(), lesson.title(), lesson.kind(), lesson.activities().stream()
                .map(a -> new ActivityView(a.id(), a.type(), a.title(), a.points(), a.content(), done.contains(a.id()), a.hintAvailable())).toList());
    }

    /**
     * Không {@code @Transactional}: chấm điểm xong rồi mới mở transaction ngắn của {@link AttemptStore}.
     *
     * @param activeMs thời gian app đo lúc em mở bài tập (B11); null là không đo. Server chặn trong [0, {@code learning.max_active_ms}]
     *                 vì số này do client đo, không tin được; chỉ lần nộp mới ghi, gửi lại không cộng
     *
     * @throws ApiException 404 {@code COURSE_NOT_FOUND}, 403 {@code ENROLLMENT_EXPIRED}, 404 {@code ACTIVITY_NOT_FOUND},
     *                      400 {@code ANSWER_INVALID}, 409 {@code ATTEMPT_ID_REUSED}, 429 {@code RATE_LIMITED}
     */
    AttemptResult submit(UUID studentId, UUID centerId, UUID courseId, UUID activityId, UUID clientAttemptId, JsonNode answer, Integer activeMs) {
        requireAccess(studentId, centerId, courseId);
        // Lần gửi lại một lần nộp đã lưu trả đúng kết quả cũ, kể cả khi bài vừa bị xoá hoặc sửa trong lúc chờ: tìm TRƯỚC khi chấm.
        Optional<AttemptStore.Outcome> stored = attempts.findReplay(studentId, activityId, clientAttemptId);
        if (stored.isPresent()) {
            return result(stored.get());
        }
        // Tính cả lần gửi lại: mỗi lần là một lần ghi DB. Hạn mức là setting, đủ rộng cho một em học bình thường.
        limiter.check(RateLimiter.key("attempt:student", studentId.toString()), settings.getInt("learning.attempts_per_hour"), ATTEMPT_WINDOW);
        if (answer == null || answer.toString().length() > MAX_CODE_ANSWER_CHARS) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "ANSWER_INVALID", "Câu trả lời không hợp lệ: thiếu hoặc quá dài.");
        }
        PublishedCourses.Scored scored = published.score(centerId, courseId, activityId, answer)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ACTIVITY_NOT_FOUND", "Không tìm thấy bài tập."));
        // Giới hạn chung 8 000 ký tự, trừ bài lập trình bằng chữ (mã và đầu ra các test) và Xưởng App (dự án): kiểm sau khi biết loại bài, và trước mọi ghi DB.
        if (answer.toString().length() > MAX_ANSWER_CHARS) {
            if (!"CODE_TEXT".equals(scored.type()) && !"APP_BUILDER".equals(scored.type())) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "ANSWER_INVALID", "Câu trả lời không hợp lệ: thiếu hoặc quá dài.");
            }
            // Câu trả lời lớn được lưu nguyên: hạn mức riêng và thấp, để một tài khoản tự động hoá không đổ hàng trăm MB mỗi giờ vào activity_attempts.
            limiter.check(RateLimiter.key("attempt-big:student", studentId.toString()), BIG_ANSWERS_PER_HOUR, ATTEMPT_WINDOW);
        }
        // Bài luyện nói chấm theo điểm AI đã lưu của từng câu, không theo `answer` (client chỉ báo "em đã xong").
        scored = speaking.applyToLesson(scored, studentId, centerId, activityId);
        int capped = activeMs == null ? 0 : Math.max(0, Math.min(activeMs, settings.getInt("learning.max_active_ms")));
        return result(attempts.record(studentId, centerId, courseId, activityId, clientAttemptId, answer, scored, capped));
    }

    private static AttemptResult result(AttemptStore.Outcome outcome) {
        return new AttemptResult(outcome.fraction(), outcome.fraction() >= 1.0, outcome.pointsPossible(), outcome.pointsEarned(), outcome.counted(), outcome.replay(), outcome.feedback(),
                outcome.gain().xp(), outcome.gain().streak(), outcome.gain().newBadges(), outcome.gain().chest());
    }

    // ── Dùng chung ────────────────────────────────────────────────────────────

    /**
     * Quyền học còn hạn của chính học sinh này ở trung tâm này. Chưa từng kích hoạt khoá (hoặc khoá của trung tâm khác) là 404
     * như khoá không tồn tại; hết hạn là 403 riêng để app nhắc nhập mã gia hạn (Câu 11).
     */
    StudentEnrollments.Entitlement requireAccess(UUID studentId, UUID centerId, UUID courseId) {
        StudentEnrollments.Entitlement entitlement = enrollments.find(studentId, centerId, courseId).orElseThrow(LearningService::courseNotFound);
        if (!entitlement.activeAt(Instant.now())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ENROLLMENT_EXPIRED", "Khoá học đã hết hạn. Nhập mã mới để học tiếp.");
        }
        return entitlement;
    }

    /** Id mọi bài tập học sinh đã làm ở trung tâm này. Một câu SELECT trên bảng cộng dồn, không quét lần nộp. */
    private Set<UUID> doneActivities(UUID studentId, UUID centerId, UUID courseId) {
        // Có khoá thì lọc theo khoá (dùng ix_activity_progress_course): không tải tiến độ của mọi khoá khác ở mỗi lần mở bài.
        return new HashSet<>(jdbc.sql("SELECT activity_id FROM activity_progress WHERE student_id = :student AND center_id = :center"
                        + " AND (CAST(:course AS uuid) IS NULL OR course_id = :course)")
                .param("student", studentId).param("center", centerId).param("course", courseId).query(UUID.class).list());
    }

    /** Chỉ đếm bài tập có trong bản xuất bản mới nhất: bài giáo viên đã xoá không làm tiến độ lệch. */
    static CourseSummary summary(PublishedCourses.Outline outline, StudentEnrollments.Entitlement entitlement, Set<UUID> done, Instant now) {
        int lessons = 0;
        int lessonsDone = 0;
        int activities = 0;
        int activitiesDone = 0;
        for (PublishedCourses.ModuleOutline module : outline.modules()) {
            for (PublishedCourses.LessonOutline lesson : module.lessons()) {
                lessons++;
                int lessonDone = (int) lesson.activities().stream().filter(a -> done.contains(a.id())).count();
                activities += lesson.activities().size();
                activitiesDone += lessonDone;
                if (!lesson.activities().isEmpty() && lessonDone == lesson.activities().size()) {
                    lessonsDone++;
                }
            }
        }
        return new CourseSummary(outline.courseId(), outline.title(), outline.description(), outline.world(), entitlement.accessEnd(), !entitlement.activeAt(now),
                lessons, lessonsDone, activities, activitiesDone);
    }

    private static ApiException courseNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Không tìm thấy khoá học.");
    }
}
