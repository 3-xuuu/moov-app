package com.moovpark.moovapp.learning.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.moovpark.moovapp.code.StudentEnrollments;
import com.moovpark.moovapp.content.CenterWorlds;
import com.moovpark.moovapp.content.CourseOverviews;
import com.moovpark.moovapp.content.PublishedCourses;
import com.moovpark.moovapp.learning.StudentLanguages;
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

    /**
     * @param world thế giới của khoá (null: web tự chọn theo id khoá)
     * @param languages ngôn ngữ của khoá, ngôn ngữ gốc trước (V83); từ hai ngôn ngữ thì app cho em chọn
     * @param language ngôn ngữ chữ đang phát cho em (V84)
     * @param languageChosen em đã tự chọn ngôn ngữ cho khoá này (chưa chọn thì {@code language} là mặc định theo ngôn ngữ app)
     * @param modulesTotal số chặng; @param ageMin độ tuổi của khoá (Nhóm 13; null nếu khoá không ghi), cùng {@code ageMax}; @param durationWeeks thời lượng gợi ý, tuần (null nếu không ghi)
     */
    record CourseSummary(UUID courseId, String title, String description, String world, Instant accessEnd, boolean expired,
                         int lessonsTotal, int lessonsDone, int activitiesTotal, int activitiesDone, List<String> languages, String language, boolean languageChosen,
                         int modulesTotal, Integer ageMin, Integer ageMax, Integer durationWeeks) {
    }

    record ActivityState(UUID id, String type, String title, int points, boolean done) {
    }

    /**
     * @param timeLimitMinutes giờ làm bài của đề thi (kind EXAM); null với bài học thường
     * @param examRole vai trò của đề thi ({@code CHECKPOINT}, {@code MOCK}, {@code CERT}); null với bài học thường hay đề không có vai trò
     * @param capstone bài học là dự án tốt nghiệp (K5c)
     * @param score điểm tốt nhất của em cho bài học, 0 đến 1 (Nhóm 13: tính sao): trung bình {@code best_fraction} của các bài tập CHẤM ĐƯỢC (điểm lớn hơn 0), bài chưa làm tính 0;
     *              null nếu bài học không có bài chấm được hay em chưa làm bài chấm được nào
     */
    record LessonState(UUID id, String title, String kind, Integer timeLimitMinutes, int activitiesTotal, int activitiesDone, List<ActivityState> activities,
                       String examRole, boolean capstone, Double score) {
    }

    record ModuleState(UUID id, String title, List<LessonState> lessons) {
    }

    /**
     * Thế giới riêng của trung tâm cho bản đồ khoá (Nhóm 9): chỉ có khi khoá gắn thế giới riêng ĐÃ XUẤT BẢN và chưa lưu trữ. App so {@code version} để biết khi nào tải lại cảnh
     * ({@code GET /api/student/worlds/{id}}); không có thì dùng cảnh mẫu của {@code world}.
     */
    record CustomWorld(UUID id, int version, String name) {
    }

    /**
     * @param intro lời mở đầu kể chuyện của khoá (Nhóm 13): mảng 1 đến 4 khung {@code {say, mood, imageUrl?, speak?, lang?, audioUrl?, autoplay?}} theo ngôn ngữ em học (chữ gốc nếu chưa dịch); null nếu khoá không có
     *              (app dùng lời mở đầu chung của thế giới)
     * @param overview giới thiệu khoá (V139), chỉ có ở {@code /overview}, null ở nơi khác: chủ đề và kết quả từng chặng, kỹ năng, điều kiện chứng chỉ, tính năng phụ huynh, số liệu tính từ cây khoá
     * @param modulesTotal, ageMin, ageMax, durationWeeks như {@link CourseSummary}
     */
    record CourseState(UUID courseId, String title, String description, String world, CustomWorld customWorld, Instant accessEnd, int version,
                       int lessonsTotal, int lessonsDone, int activitiesTotal, int activitiesDone, List<ModuleState> modules, List<String> languages, String language, boolean languageChosen,
                       int modulesTotal, Integer ageMin, Integer ageMax, Integer durationWeeks, JsonNode intro, CourseOverviews.IntroOverview overview) {
    }

    /**
     * Một bài tập ở màn xem lại (Nhóm 13) theo lần nộp GẦN NHẤT của em. Bài chưa nộp: {@code attempted} false, {@code fraction}, {@code answer}, {@code feedback} đều null (không lộ đáp án trước khi nộp, quy tắc 6).
     *
     * @param feedback phản hồi đã trả lúc nộp (đáp án đúng, lời giải): đúng bản đã lưu của lần nộp đó
     */
    record ReviewItem(UUID activityId, String type, String title, boolean attempted, Double fraction, JsonNode answer, JsonNode feedback) {
    }

    record ReviewView(UUID lessonId, String title, List<ReviewItem> activities) {
    }

    /** @param hintAvailable giáo viên đã bật Auto-Hint cho bài này (B18); em chỉ xin được gợi ý khi lần nộp gần nhất sai và AI đang bật */
    record ActivityView(UUID id, String type, String title, int points, JsonNode content, boolean done, boolean hintAvailable, String skill) {
    }

    /** @param language ngôn ngữ của chữ đang phát (V84): app gửi lại khi nộp bài để chấm đúng bản em đã làm, dù em vừa đổi ngôn ngữ ở máy khác */
    record LessonView(UUID id, String title, String kind, List<ActivityView> activities, String language) {
    }

    /**
     * @param counted lần nộp đầu của bài tập này; @param improved lần làm lại cao hơn điểm cao nhất (điểm bài tăng, XP cộng phần chênh); @param bestPoints điểm cao nhất của em ở bài này (mọi lần làm);
     *                @param replay gửi lại một lần nộp đã có
     * @param xpGained XP vừa cộng (chỉ lần làm đầu, 0 nếu gửi lại); @param streak chuỗi ngày hiện tại, null nếu gửi lại;
     *                 @param newBadges huy hiệu vừa mở ({@code Gamification.Badge});
     *                 @param chest rương chặng vừa có (em vừa làm xong chặng), nhận bằng {@code POST /chests/module/{moduleId}/claim}; null nếu không
     */
    record AttemptResult(double fraction, boolean correct, int pointsPossible, int pointsEarned, boolean counted, boolean improved, int bestPoints, boolean replay, JsonNode feedback,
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

    private final JdbcClient jdbc;
    private final StudentEnrollments enrollments;
    private final PublishedCourses published;
    private final AttemptStore attempts;
    private final RateLimiter limiter;
    private final PlatformSettings settings;
    private final SpeakingScoreStore speaking;
    private final StudentLanguages languages;
    private final CenterWorlds worlds;
    private final CourseOverviews overviews;

    LearningService(JdbcClient jdbc, StudentEnrollments enrollments, PublishedCourses published, AttemptStore attempts, RateLimiter limiter, PlatformSettings settings,
                    SpeakingScoreStore speaking, StudentLanguages languages, CenterWorlds worlds, CourseOverviews overviews) {
        this.overviews = overviews;
        this.worlds = worlds;
        this.speaking = speaking;
        this.languages = languages;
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
        Set<UUID> submittedExams = submittedExamLessons(jdbc, studentId, centerId, null);
        List<StudentEnrollments.Entitlement> entitlements = enrollments.list(studentId, centerId);
        Map<UUID, PublishedCourses.Outline> outlines = languages.outlines(centerId, studentId, entitlements.stream().map(StudentEnrollments.Entitlement::courseId).toList(), chosenLanguages(entitlements));
        return entitlements.stream()
                .map(entitlement -> Optional.ofNullable(outlines.get(entitlement.courseId())).map(outline -> summary(outline, entitlement, withSubmittedExams(done, outline, submittedExams), now)))
                .flatMap(Optional::stream)
                .toList();
    }

    CourseState course(UUID studentId, UUID centerId, UUID courseId) {
        return course(studentId, centerId, courseId, false);
    }

    /** @param withOverview kèm giới thiệu khoá ({@link CourseState#overview}): chỉ trang giới thiệu cần; bản đồ và bài học không (đỡ 3 truy vấn mỗi lần tải lại). */
    CourseState course(UUID studentId, UUID centerId, UUID courseId, boolean withOverview) {
        StudentEnrollments.Entitlement entitlement = requireAccess(studentId, centerId, courseId);
        String lang = languages.of(centerId, studentId, courseId, entitlement.language());
        PublishedCourses.Outline outline = published.outline(centerId, courseId, lang).orElseThrow(LearningService::courseNotFound);
        Map<UUID, Double> best = bestFractions(studentId, centerId, courseId);
        Set<UUID> done = best.keySet();
        // Đề thi đã nộp tính là xong dù em chỉ làm một phần ngân hàng câu (bốc ngẫu nhiên, đề chia phần): không thì bản đồ cứ bắt thi lại.
        Set<UUID> submittedExams = submittedExamLessons(jdbc, studentId, centerId, courseId);
        List<ModuleState> modules = outline.modules().stream().map(module -> new ModuleState(module.id(), module.title(),
                module.lessons().stream().map(lesson -> {
                    List<ActivityState> states = lesson.activities().stream()
                            .map(a -> new ActivityState(a.id(), a.type(), a.title(), a.points(), done.contains(a.id()))).toList();
                    int statesDone = submittedExams.contains(lesson.id()) ? states.size() : (int) states.stream().filter(ActivityState::done).count();
                    return new LessonState(lesson.id(), lesson.title(), lesson.kind(), lesson.timeLimitMinutes(), states.size(), statesDone, states,
                            lesson.examConfig() == null ? null : lesson.examConfig().role(), lesson.capstone(), score(lesson, best));
                }).toList())).toList();
        CourseSummary totals = summary(outline, entitlement, withSubmittedExams(done, outline, submittedExams), Instant.now());
        CustomWorld customWorld = outline.customWorldId() == null ? null
                : worlds.published(centerId, outline.customWorldId()).map(w -> new CustomWorld(w.id(), w.version(), w.name())).orElse(null);
        return new CourseState(courseId, outline.title(), outline.description(), outline.world(), customWorld, entitlement.accessEnd(), outline.version(),
                totals.lessonsTotal(), totals.lessonsDone(), totals.activitiesTotal(), totals.activitiesDone(), modules, totals.languages(), totals.language(), totals.languageChosen(),
                totals.modulesTotal(), totals.ageMin(), totals.ageMax(), totals.durationWeeks(), published.intro(centerId, courseId, lang).orElse(null), withOverview ? overviews.overview(outline, lang) : null);
    }

    /** Điểm của bài học để tính sao (xem {@link LessonState#score}); null nếu không có bài chấm được hay chưa làm bài nào trong số đó. */
    static Double score(PublishedCourses.LessonOutline lesson, Map<UUID, Double> best) {
        List<PublishedCourses.ActivityOutline> scored = lesson.activities().stream().filter(a -> a.points() > 0).toList();
        if (scored.isEmpty() || scored.stream().noneMatch(a -> best.containsKey(a.id()))) {
            return null;
        }
        return scored.stream().mapToDouble(a -> best.getOrDefault(a.id(), 0.0)).sum() / scored.size();
    }

    /**
     * Xem lại bài đã làm (Nhóm 13): mỗi bài tập của bài học kèm lần nộp GẦN NHẤT của em. Chỉ bài học thường: đề thi (kind EXAM) có luật {@code showAnswers} riêng ở phòng thi nên không xem lại ở đây
     * (404 {@code REVIEW_NOT_AVAILABLE}). Bài chưa nộp không có phản hồi nào. Một câu SELECT cho cả bài học.
     *
     * @throws ApiException 404 {@code COURSE_NOT_FOUND}, 403 {@code ENROLLMENT_EXPIRED}, 404 {@code LESSON_NOT_FOUND}, 404 {@code REVIEW_NOT_AVAILABLE}
     */
    ReviewView review(UUID studentId, UUID centerId, UUID courseId, UUID lessonId) {
        StudentEnrollments.Entitlement entitlement = requireAccess(studentId, centerId, courseId);
        PublishedCourses.Outline outline = published.outline(centerId, courseId, languages.of(centerId, studentId, courseId, entitlement.language())).orElseThrow(LearningService::courseNotFound);
        PublishedCourses.LessonOutline lesson = outline.modules().stream().flatMap(m -> m.lessons().stream()).filter(l -> l.id().equals(lessonId)).findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "LESSON_NOT_FOUND", "Không tìm thấy bài học."));
        if ("EXAM".equals(lesson.kind())) {
            throw new ApiException(HttpStatus.NOT_FOUND, "REVIEW_NOT_AVAILABLE", "Đề thi không xem lại ở đây.");
        }
        Map<UUID, AttemptStore.Latest> latest = attempts.latest(studentId, centerId, lesson.activities().stream().map(PublishedCourses.ActivityOutline::id).toList());
        List<ReviewItem> items = lesson.activities().stream().map(a -> {
            AttemptStore.Latest last = latest.get(a.id());
            return last == null ? new ReviewItem(a.id(), a.type(), a.title(), false, null, null, null)
                    : new ReviewItem(a.id(), a.type(), a.title(), true, last.fraction(), last.answer(), last.feedback());
        }).toList();
        published.signListeningAudio(courseId, items.stream().map(ReviewItem::feedback).toList());
        return new ReviewView(lesson.id(), lesson.title(), items);
    }

    LessonView lesson(UUID studentId, UUID centerId, UUID courseId, UUID lessonId) {
        StudentEnrollments.Entitlement entitlement = requireAccess(studentId, centerId, courseId);
        StudentLanguages.Served served = languages.served(centerId, studentId, courseId, entitlement.language(), null);
        PublishedCourses.DeliveredLesson lesson = published.deliver(centerId, courseId, lessonId, served.lang())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "LESSON_NOT_FOUND", "Không tìm thấy bài học."));
        Set<UUID> done = doneActivities(studentId, centerId, courseId);
        return new LessonView(lesson.id(), lesson.title(), lesson.kind(), lesson.activities().stream()
                .map(a -> new ActivityView(a.id(), a.type(), a.title(), a.points(), a.content(), done.contains(a.id()), a.hintAvailable(), com.moovpark.moovapp.content.PracticeSkills.of(a.type(), a.content()))).toList(), served.code());
    }

    /**
     * Không {@code @Transactional}: chấm điểm xong rồi mới mở transaction ngắn của {@link AttemptStore}.
     *
     * @param language ngôn ngữ chữ app đã phát cho em lúc mở bài (tuỳ chọn): chấm theo đúng bản đó, vì đáp án điền từ đổi theo ngôn ngữ
     * @param activeMs thời gian app đo lúc em mở bài tập (B11); null là không đo. Server chặn trong [0, {@code learning.max_active_ms}]
     *                 vì số này do client đo, không tin được; chỉ lần nộp mới ghi, gửi lại không cộng
     *
     * @throws ApiException 404 {@code COURSE_NOT_FOUND}, 403 {@code ENROLLMENT_EXPIRED}, 404 {@code ACTIVITY_NOT_FOUND},
     *                      400 {@code ANSWER_INVALID}, 409 {@code ATTEMPT_ID_REUSED}, 429 {@code RATE_LIMITED}
     */
    AttemptResult submit(UUID studentId, UUID centerId, UUID courseId, UUID activityId, UUID clientAttemptId, JsonNode answer, Integer activeMs, String language) {
        return submit(studentId, centerId, courseId, activityId, clientAttemptId, answer, activeMs, language, null);
    }

    /**
     * @param trustedType không null chỉ từ {@link ProjectAttemptsService} (workshop): {@code answer} là facts ({@code Sb3Inspector.Facts} hay {@code JrInspector.Facts}) do SERVER đọc từ file
     *                    em đã lưu, không phải do client gửi, và là loại bài mà endpoint của workshop chấm. Bài dự án ({@link #isProject}: {@code BLOCK_STAGE}, {@code BLOCK_JR}) CHỈ chấm
     *                    theo đường tin cậy (client tự khai facts thì gian lận được), và đường tin cậy CHỈ chấm đúng loại {@code trustedType} của endpoint gọi nó (Sân khấu Khối không chấm bài
     *                    Sân khấu Bé và ngược lại): kiểm sau khi biết loại bài (chấm là hàm thuần) và trước mọi ghi DB. 400 {@code ANSWER_INVALID} nếu lệch.
     */
    AttemptResult submit(UUID studentId, UUID centerId, UUID courseId, UUID activityId, UUID clientAttemptId, JsonNode answer, Integer activeMs, String language, String trustedType) {
        StudentEnrollments.Entitlement entitlement = requireAccess(studentId, centerId, courseId);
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
        PublishedCourses.Scored scored = published.score(centerId, courseId, activityId, answer, languages.served(centerId, studentId, courseId, entitlement.language(), language).lang())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ACTIVITY_NOT_FOUND", "Không tìm thấy bài tập."));
        if (trustedType == null ? isProject(scored.type()) : (!isProject(trustedType) || !trustedType.equals(scored.type()))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "ANSWER_INVALID", "Bài này không nộp theo đường này.");
        }
        // Giới hạn chung 8 000 ký tự, trừ bài lập trình bằng chữ (mã và đầu ra các test), Xưởng App (dự án), Sân khấu Khối và Sân khấu Bé (facts do SERVER dựng từ file đã lưu, có thể dài với dự án
        // lớn: lưu được rồi mà không nộp được thì em không có cách sửa): kiểm sau khi biết loại bài, và trước mọi ghi DB.
        if (answer.toString().length() > MAX_ANSWER_CHARS) {
            if (!"CODE_TEXT".equals(scored.type()) && !"APP_BUILDER".equals(scored.type()) && !isProject(scored.type())) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "ANSWER_INVALID", "Câu trả lời không hợp lệ: thiếu hoặc quá dài.");
            }
            // Câu trả lời lớn được lưu nguyên: hạn mức riêng và thấp, để một tài khoản tự động hoá không đổ hàng trăm MB mỗi giờ vào activity_attempts.
            limiter.check(RateLimiter.key("attempt-big:student", studentId.toString()), settings.getInt("learning.big_answers_per_hour"), ATTEMPT_WINDOW);
        }
        // Bài luyện nói chấm theo điểm AI đã lưu của từng câu, không theo `answer` (client chỉ báo "em đã xong").
        scored = speaking.applyToLesson(scored, studentId, centerId, activityId);
        int capped = activeMs == null ? 0 : Math.max(0, Math.min(activeMs, settings.getInt("learning.max_active_ms")));
        AttemptStore.Outcome outcome = attempts.record(studentId, centerId, courseId, activityId, clientAttemptId, answer, scored, capped);
        published.signListeningAudio(courseId, java.util.Collections.singletonList(outcome.feedback()));
        return result(outcome);
    }

    /** Bài dự án chấm từ facts do server đọc ở file đã lưu (workshop): Sân khấu Khối và Sân khấu Bé. Thêm loại dự án mới thì thêm vào đây. */
    private static boolean isProject(String type) {
        return "BLOCK_STAGE".equals(type) || "BLOCK_JR".equals(type);
    }

    private static AttemptResult result(AttemptStore.Outcome outcome) {
        return new AttemptResult(outcome.fraction(), outcome.fraction() >= 1.0, outcome.pointsPossible(), outcome.pointsEarned(), outcome.counted(), outcome.improved(), outcome.bestPoints(), outcome.replay(), outcome.feedback(),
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
    /** Bài học EXAM em đã NỘP ít nhất một lần (lần thi dở không tính). Có khoá thì lọc theo khoá. */
    static Set<UUID> submittedExamLessons(JdbcClient jdbc, UUID studentId, UUID centerId, UUID courseId) {
        return new HashSet<>(jdbc.sql("SELECT DISTINCT lesson_id FROM exam_attempts WHERE student_id = :student AND center_id = :center AND status = 'SUBMITTED'"
                        + " AND (CAST(:course AS uuid) IS NULL OR course_id = :course)")
                .param("student", studentId).param("center", centerId).param("course", courseId).query(UUID.class).list());
    }

    /** Thêm vào tập "đã làm" mọi bài tập của đề thi đã nộp, để số bài xong và tiến độ khoá tính đề đó là xong. */
    static Set<UUID> withSubmittedExams(Set<UUID> done, PublishedCourses.Outline outline, Set<UUID> submittedExams) {
        if (submittedExams.isEmpty()) {
            return done;
        }
        Set<UUID> out = new HashSet<>(done);
        for (PublishedCourses.ModuleOutline module : outline.modules()) {
            for (PublishedCourses.LessonOutline lesson : module.lessons()) {
                if (submittedExams.contains(lesson.id())) {
                    lesson.activities().forEach(a -> out.add(a.id()));
                }
            }
        }
        return out;
    }

    private Set<UUID> doneActivities(UUID studentId, UUID centerId, UUID courseId) {
        // Có khoá thì lọc theo khoá (dùng ix_activity_progress_course): không tải tiến độ của mọi khoá khác ở mỗi lần mở bài.
        return new HashSet<>(jdbc.sql("SELECT activity_id FROM activity_progress WHERE student_id = :student AND center_id = :center"
                        + " AND (CAST(:course AS uuid) IS NULL OR course_id = :course)")
                .param("student", studentId).param("center", centerId).param("course", courseId).query(UUID.class).list());
    }

    /** Điểm tốt nhất (0 đến 1) của mọi bài tập em đã làm ở khoá này: một câu SELECT trên bảng cộng dồn như {@link #doneActivities}; khoá của map là các bài tập đã làm. */
    private Map<UUID, Double> bestFractions(UUID studentId, UUID centerId, UUID courseId) {
        Map<UUID, Double> best = new java.util.HashMap<>();
        jdbc.sql("SELECT activity_id, best_fraction FROM activity_progress WHERE student_id = :student AND center_id = :center AND course_id = :course")
                .param("student", studentId).param("center", centerId).param("course", courseId)
                .query((rs, i) -> best.put(rs.getObject("activity_id", UUID.class), rs.getBigDecimal("best_fraction").doubleValue())).list();
        return best;
    }

    /**
     * Số bài học THƯỜNG (không phải đề thi) em đã làm hết mọi bài tập, theo bản xuất bản mới nhất: điều kiện mở thi chứng chỉ (K5a, "xong ít nhất 16/20 bài"). Đề thi, thử thách chặng và
     * thi thử đều là bài học EXAM nên không tính.
     */
    int lessonsDone(UUID studentId, UUID centerId, PublishedCourses.Outline outline, boolean withCapstone) {
        return lessonsDone(doneActivities(studentId, centerId, outline.courseId()), outline, withCapstone);
    }

    /** Như trên cho nhiều em cùng một khoá: một câu SELECT, mỗi em có một mục (0 nếu chưa làm gì). */
    Map<UUID, Integer> lessonsDone(java.util.Collection<UUID> studentIds, UUID centerId, PublishedCourses.Outline outline, boolean withCapstone) {
        Map<UUID, Set<UUID>> done = new java.util.HashMap<>();
        if (!studentIds.isEmpty()) {
            jdbc.sql("SELECT student_id, activity_id FROM activity_progress WHERE student_id IN (:students) AND center_id = :center AND course_id = :course")
                    .param("students", studentIds).param("center", centerId).param("course", outline.courseId())
                    .query((rs, i) -> done.computeIfAbsent(rs.getObject("student_id", UUID.class), id -> new HashSet<>()).add(rs.getObject("activity_id", UUID.class))).list();
        }
        Map<UUID, Integer> out = new java.util.HashMap<>();
        studentIds.forEach(id -> out.put(id, lessonsDone(done.getOrDefault(id, Set.of()), outline, withCapstone)));
        return out;
    }

    private static int lessonsDone(Set<UUID> done, PublishedCourses.Outline outline, boolean withCapstone) {
        int count = 0;
        for (PublishedCourses.ModuleOutline module : outline.modules()) {
            for (PublishedCourses.LessonOutline lesson : module.lessons()) {
                if (!"EXAM".equals(lesson.kind()) && (withCapstone || !lesson.capstone()) && !lesson.activities().isEmpty() && lesson.activities().stream().allMatch(a -> done.contains(a.id()))) {
                    count++;
                }
            }
        }
        return count;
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
        List<String> courseLanguages = outline.languages();
        return new CourseSummary(outline.courseId(), outline.title(), outline.description(), outline.world(), entitlement.accessEnd(), !entitlement.activeAt(now),
                lessons, lessonsDone, activities, activitiesDone, courseLanguages, outline.language(), entitlement.language() != null && courseLanguages.contains(entitlement.language()),
                outline.modules().size(), outline.ageMin(), outline.ageMax(), outline.durationWeeks());
    }

    /** Ngôn ngữ đã chọn theo khoá, cho {@link StudentLanguages#outlines}. */
    static Map<UUID, String> chosenLanguages(List<StudentEnrollments.Entitlement> entitlements) {
        Map<UUID, String> chosen = new java.util.HashMap<>();
        entitlements.forEach(e -> {
            if (e.language() != null) {
                chosen.put(e.courseId(), e.language());
            }
        });
        return chosen;
    }

    /**
     * Em đổi ngôn ngữ học của một khoá (V84). Chỉ đổi chữ: mã, tiến độ, XP giữ nguyên (khoá theo id khoá và id bài). Hết hạn vẫn đổi được (chọn trước khi gia hạn).
     *
     * @throws ApiException 404 {@code COURSE_NOT_FOUND}, 400 {@code LANGUAGE_NOT_AVAILABLE}
     */
    CourseSummary setLanguage(UUID studentId, UUID centerId, UUID courseId, String language) {
        enrollments.find(studentId, centerId, courseId).orElseThrow(LearningService::courseNotFound);
        if (!published.languagesOf(centerId, courseId).contains(language)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "LANGUAGE_NOT_AVAILABLE", "Khoá này không có ngôn ngữ đó.");
        }
        enrollments.setLanguage(studentId, centerId, courseId, language);
        return courses(studentId, centerId).stream().filter(c -> c.courseId().equals(courseId)).findFirst().orElseThrow(LearningService::courseNotFound);
    }

    private static ApiException courseNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Không tìm thấy khoá học.");
    }
}
