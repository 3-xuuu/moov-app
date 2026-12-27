package com.moovpark.moovapp.learning.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.moovpark.moovapp.code.StudentEnrollments;
import com.moovpark.moovapp.content.PublishedCourses;
import com.moovpark.moovapp.content.WritingRubrics;
import com.moovpark.moovapp.learning.StudentLanguages;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Làm bài thi (plan mục 4.9, tuần 5, lát B4b). Luồng: {@link #start} (mở hoặc mở lại lần thi đang làm, giờ đếm ngược chạy từ
 * lúc bắt đầu), {@link #saveAnswer} (lưu nháp từng câu, không chấm, không trả đáp án), {@link #submit} (chấm cả đề một lần).
 *
 * <p>Giờ tính ở server ({@code deadline_at}). Hết giờ mà học sinh chưa nộp thì server tự nộp phần đã lưu, nhưng KHÔNG bằng job
 * nền (VM nhỏ): lúc học sinh quay lại, hoặc lúc app lưu/nộp trễ, request đó thấy lần thi quá hạn và chấm nó. Chưa ai quay lại thì
 * lần thi nằm đó ở trạng thái đang làm; không ai bị thiệt vì hết giờ rồi thì không ghi thêm được gì.</p>
 *
 * <p>Giữa lúc thi không có đáp án nào đi ra: đề phát đã bỏ đáp án, lưu nháp không trả gì, kết quả chỉ có sau khi nộp. Vì thế đề
 * thi không đi qua API làm từng bài ({@code PublishedCourses} trả 409 {@code EXAM_ONLY}).</p>
 *
 * <p>Thi lại được (sau khi nộp, bắt đầu một lần mới); chỉ bài tập của lần thi đầu tính điểm vào tiến độ, như mọi bài tập
 * ({@link AttemptStore}). Không giữ kết nối DB trong lúc ký URL media: {@link ExamStore} chỉ mở transaction ngắn từng bước.</p>
 */
@Service
class ExamService implements com.moovpark.moovapp.learning.ExamPractical {

    private static final Duration WINDOW = Duration.ofHours(1);
    // Đo trên JSON đã escape: bài viết 6.000 ký tự có thể thành 36.000 khi toàn dấu ngoặc kép hay ký tự cần \\u. Cỡ thật của bài viết do
    // ActivityScorer giới hạn (6.000 ký tự gốc); trần này chỉ chặn body bậy bạ.
    private static final int MAX_ANSWER_CHARS = 40_000;

    record Section(String name, List<PublishedCourses.ExamActivity> activities) {
    }

    /**
     * Trạng thái một lần thi. {@code IN_PROGRESS}: có {@code sections} (đề đã bỏ đáp án), {@code answers} đã lưu, {@code deadlineAt}
     * và {@code serverNow} để căn đồng hồ đếm ngược. {@code SUBMITTED}: có {@code result} (điểm theo phần, kết quả từng bài kèm
     * đáp án đúng); {@code autoSubmitted} là hết giờ mà server tự nộp. {@code plays} (chỉ khi đang làm): số lượt đã nghe của từng bài nghe có giới hạn.
     * {@code scoreScale} (chỉ khi đang làm): thang điểm của đề, để phòng viết biết Task 2 có tính gấp đôi không.
     */
    record ExamState(UUID attemptId, String status, boolean autoSubmitted, String lessonTitle, Integer timeLimitMinutes, Instant startedAt,
                     Instant deadlineAt, Instant serverNow, List<Section> sections, Map<UUID, JsonNode> answers, JsonNode result,
                     List<SectionPlan> plan, Integer currentSection, JsonNode scale, JsonNode writing, Verdict verdict, Map<UUID, Integer> plays, String scoreScale) {
    }

    /** Số lượt đã nghe và số lượt cho phép của một bài nghe trong đề ({@code max} 0: không giới hạn, không đếm). */
    record ListeningPlayCount(int used, int max) {
    }

    /**
     * Kết luận của một lần thi ĐÃ NỘP theo luật của đề (Nhóm 12, E1); null nếu đề không có luật. {@code passed}: lần này đạt hay chưa; {@code attemptsLeft} null là không giới hạn;
     * {@code retakeAt} là lúc được thi lại nếu đang phải chờ; {@code answersShown} false thì {@code result} đã bị bỏ đáp án và kết quả từng câu (luật {@code showAnswers}).
     */
    record Verdict(boolean passed, String passMode, int passScore, Integer passCount, Integer correctCount, Integer gradableCount, Double percent, int attemptsUsed, Integer maxAttempts,
                   Integer attemptsLeft, Instant retakeAt, boolean answersShown) {
    }

    /**
     * Đề chia phần (B25): kế hoạch các phần ({@code status} DONE, CURRENT, UPCOMING; giờ bắt đầu và kết thúc, phần chưa tới là dự kiến). Lúc đang thi {@code sections} chỉ có
     * bài của phần hiện tại: phần đã qua khoá, phần chưa tới chưa lộ (kể cả bài đọc, bài nghe).
     */
    record SectionPlan(String name, int minutes, String status, Instant startsAt, Instant endsAt) {
    }

    /** Một đề trong danh sách đề của học sinh (U16). {@code track}: {@code IELTS_TOEIC} nếu đề có thang điểm, còn lại {@code CAMBRIDGE}. */
    record ExamListItem(UUID courseId, String courseTitle, UUID lessonId, String title, int timeLimitMinutes, String track, String scoreScale, List<SectionInfo> sections, LastAttempt last,
                        ExamRulesView rules) {
    }

    /**
     * Vai trò và luật của đề trong khung khoá bán lẻ (K5a), kèm tình trạng của em: {@code attemptsUsed}, {@code bestPercent} (cao nhất), {@code passed} (cao nhất đạt điểm đạt), và nếu
     * chưa thi được thì {@code lockedCode} ({@code EXAM_LOCKED}, {@code EXAM_WAIT}, {@code EXAM_ATTEMPTS_EXHAUSTED}) cùng {@code lockedReason} (câu cho em đọc). Null với đề thường.
     */
    record ExamRulesView(String role, Integer passScore, Integer maxAttempts, int waitHours, Integer minLessonsDone, boolean requiresMock, int attemptsUsed, Double bestPercent, Boolean passed,
                 String lockedCode, String lockedReason, String passMode, Integer passCount, Integer bestCorrect, Integer attemptsLeft, String showAnswers, String scoreCounts, Integer drawAll) {
    }

    /** Lý do em chưa bắt đầu được lần thi mới (K5a). */
    private record Gate(String code, HttpStatus status, String message) {
        ApiException error() {
            return new ApiException(status, code, message);
        }
    }

    record SectionInfo(String name, Integer minutes) {
    }

    /**
     * @param overall điểm tổng theo thang của đề (null nếu chưa có, ví dụ còn chờ chấm Writing); @param pendingWriting còn bài viết chờ giáo viên chấm
     * @param overallMax tổng điểm tối đa, chỉ thang {@code TOEIC_RAW} (điểm thô, như 24 trên 28); thang khác null
     */
    record LastAttempt(UUID attemptId, String status, Instant startedAt, Instant submittedAt, Integer pointsEarned, Integer pointsPossible, Double overall, boolean pendingWriting, Integer overallMax) {
    }

    private final ExamStore store;
    private final PublishedCourses published;
    private final LearningService learning;
    private final RateLimiter limiter;
    private final PlatformSettings settings;
    private final StudentEnrollments enrollments;
    private final ObjectMapper json;
    private final StudentLanguages languages;

    private final com.moovpark.moovapp.learning.ExamProjects projects;

    private final ExamPlays listening;

    ExamService(ExamStore store, PublishedCourses published, LearningService learning, RateLimiter limiter, PlatformSettings settings, StudentEnrollments enrollments, ObjectMapper json,
                StudentLanguages languages, com.moovpark.moovapp.learning.ExamProjects projects, ExamPlays listening) {
        this.listening = listening;
        this.projects = projects;
        this.languages = languages;
        this.enrollments = enrollments;
        this.json = json;
        this.store = store;
        this.published = published;
        this.learning = learning;
        this.limiter = limiter;
        this.settings = settings;
    }

    /**
     * Bắt đầu thi, hoặc mở lại lần đang làm (tải lại trang, đổi máy): cùng {@code deadlineAt}, các câu đã lưu còn nguyên. Một lần
     * thi quá hạn chưa nộp được chấm nốt rồi mới mở lần mới.
     *
     * @throws ApiException 404 {@code COURSE_NOT_FOUND}, 403 {@code ENROLLMENT_EXPIRED}, 404 {@code EXAM_NOT_FOUND} (bài học không
     *                      phải đề thi), 429 {@code RATE_LIMITED}
     */
    ExamState start(UUID studentId, UUID centerId, UUID courseId, UUID lessonId) {
        StudentEnrollments.Entitlement entitlement = learning.requireAccess(studentId, centerId, courseId);
        limiter.check(RateLimiter.key("exam-start:student", studentId.toString()), settings.getInt("exam.starts_per_hour"), WINDOW);
        Optional<ExamStore.Attempt> open = store.findOpen(studentId, centerId, lessonId);
        ExamStore.Attempt finalized = null;
        if (open.isPresent() && open.get().overdue()) {
            finalized = store.finalizeAttempt(open.get().id(), studentId, centerId, false);
            open = Optional.empty();
        }
        ExamStore.Attempt attempt;
        if (open.isPresent()) {
            attempt = open.get();
        } else {
            // Ngôn ngữ chốt NGAY LÚC BẮT ĐẦU (V84): đổi ngôn ngữ trong lúc thi không làm đề đổi chữ và chấm lệch.
            String language = languages.of(centerId, studentId, courseId, entitlement.language());
            PublishedCourses.ExamHead head = published.latestExam(centerId, courseId, lessonId, language)
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "EXAM_NOT_FOUND", "Không tìm thấy đề thi."));
            Gate gate = gate(studentId, centerId, courseId, lessonId, head.config(), store.statsByLesson(studentId, centerId, List.of(lessonId)).getOrDefault(lessonId, ExamStore.Stats.NONE), null);
            if (gate != null) {
                // Lần dở vừa được chấm nốt (em mở lại lúc đã quá hạn) mà luật chặn lần mới: trả kết quả lần vừa nộp, không báo lỗi cho một lần mở lại hợp lệ.
                if (finalized != null) {
                    return state(finalized);
                }
                throw gate.error();
            }
            // Bốc câu MỘT lần lúc bắt đầu (K5b): mở lại, lưu nháp và chấm đều theo danh sách này.
            java.util.Set<UUID> drawn = ExamDraw.pick(head.config(), published.examActivityIds(head.versionId(), courseId, lessonId), new java.security.SecureRandom());
            // Phần thực hành (K5c phần B) chỉ tính bản làm trong phòng thi: mỗi lần thi mới bắt đầu từ dự án mẫu, không từ dự án em làm lần trước. Xoá TRƯỚC khi tạo lần thi: lần thi chưa
            // tồn tại thì không có cửa sổ làm dự án, nên không có dự án mới nào bị xoá nhầm.
            for (PublishedCourses.ProjectActivity project : published.examProjectActivities(head.versionId(), courseId, lessonId)) {
                if (drawn == null || drawn.contains(project.id())) {
                    projects.reset(studentId, centerId, project.id(), project.type());
                }
            }
            attempt = store.start(studentId, centerId, courseId, lessonId, head.versionId(), head.timeLimitMinutes(), language, drawn);
        }
        return state(attempt);
    }

    /**
     * Cửa sổ làm dự án trong đề (K5c phần B): em có lần thi đang mở, chưa quá hạn, bài thuộc lần thi (đã bốc) và phần chứa bài đang mở. Không có lý do nào được lộ cho workshop ngoài đúng/sai.
     */
    @Override
    @Transactional(readOnly = true)
    public boolean open(UUID studentId, UUID centerId, UUID courseId, UUID lessonId, UUID activityId) {
        Optional<ExamStore.Attempt> attempt = store.findOpen(studentId, centerId, lessonId);
        if (attempt.isEmpty() || attempt.get().overdue() || !attempt.get().courseId().equals(courseId)) {
            return false;
        }
        try {
            requireDrawn(attempt.get(), activityId);
            requireSectionOpen(attempt.get(), activityId);
            return true;
        } catch (ApiException e) {
            return false;
        }
    }

    /** Trạng thái một lần thi. Lần thi quá hạn chưa nộp được chấm nốt trước khi trả. */
    ExamState get(UUID studentId, UUID centerId, UUID attemptId) {
        ExamStore.Attempt attempt = store.find(attemptId, studentId, centerId).orElseThrow(ExamStore::notFound);
        if (!attempt.submitted() && attempt.overdue()) {
            attempt = store.finalizeAttempt(attemptId, studentId, centerId, false);
        }
        return state(attempt);
    }

    /**
     * Lưu nháp một câu (gọi lại để sửa). Không chấm và không trả gì về. Chỉ kiểm tra đúng định dạng của loại bài.
     *
     * @throws ApiException 404 {@code EXAM_NOT_FOUND}, 409 {@code EXAM_SUBMITTED}, 409 {@code EXAM_TIME_UP} (quá deadline cộng dung
     *                      sai: phần đã lưu được tự nộp), 404 {@code ACTIVITY_NOT_FOUND}, 400 {@code ANSWER_INVALID}
     */
    void saveAnswer(UUID studentId, UUID centerId, UUID attemptId, UUID activityId, JsonNode answer) {
        limiter.check(RateLimiter.key("exam-save:student", studentId.toString()), settings.getInt("exam.saves_per_hour"), WINDOW);
        if (answer == null || answer.toString().length() > MAX_ANSWER_CHARS) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "ANSWER_INVALID", "Câu trả lời không hợp lệ: thiếu hoặc quá dài.");
        }
        ExamStore.Attempt attempt = store.find(attemptId, studentId, centerId).orElseThrow(ExamStore::notFound);
        requireOpen(attempt);
        requireDrawn(attempt, activityId);
        requireSectionOpen(attempt, activityId);
        published.checkExamAnswer(attempt.versionId(), attempt.courseId(), attempt.lessonId(), activityId, answer, attempt.language());
        if (!store.saveAnswer(attemptId, studentId, centerId, activityId, answer)) {
            lostRace(attemptId, studentId, centerId);
        }
    }

    /**
     * Xoá câu trả lời nháp: học sinh bỏ hết lựa chọn hay xoá trắng bài viết thì câu đó phải thành bỏ trống, không phải nộp câu cũ.
     * Lưu nháp chỉ nhận câu trả lời đủ định dạng nên "chưa trả lời" phải có lệnh riêng. Chung hạn mức với lưu nháp.
     */
    void clearAnswer(UUID studentId, UUID centerId, UUID attemptId, UUID activityId) {
        limiter.check(RateLimiter.key("exam-save:student", studentId.toString()), settings.getInt("exam.saves_per_hour"), WINDOW);
        ExamStore.Attempt attempt = store.find(attemptId, studentId, centerId).orElseThrow(ExamStore::notFound);
        requireOpen(attempt);
        requireSectionOpen(attempt, activityId);
        if (!store.clearAnswer(attemptId, studentId, centerId, activityId)) {
            lostRace(attemptId, studentId, centerId);
        }
    }

    /**
     * Một lượt nghe bài nghe: web báo lúc bắt đầu ({@code started}) và lúc nghe hết. Gọi lại cùng {@code playId} không đếm thêm.
     *
     * @throws ApiException 404 {@code EXAM_NOT_FOUND}, {@code ACTIVITY_NOT_FOUND}, 409 {@code EXAM_SUBMITTED}, {@code EXAM_TIME_UP}, {@code EXAM_SECTION_LOCKED}
     */
    ListeningPlayCount play(UUID studentId, UUID centerId, UUID attemptId, UUID activityId, UUID playId, boolean started) {
        limiter.check(RateLimiter.key("exam-save:student", studentId.toString()), settings.getInt("exam.saves_per_hour"), WINDOW);
        ExamStore.Attempt attempt = store.find(attemptId, studentId, centerId).orElseThrow(ExamStore::notFound);
        requireOpen(attempt);
        requireDrawn(attempt, activityId);
        Integer max = published.examListeningLimits(attempt.versionId(), attempt.courseId(), attempt.lessonId()).get(activityId);
        if (max == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "ACTIVITY_NOT_FOUND", "Không tìm thấy bài nghe trong đề thi.");
        }
        requireSectionOpen(attempt, activityId);
        return max == 0 ? new ListeningPlayCount(0, 0) : new ListeningPlayCount(listening.record(attemptId, activityId, playId, started, max), max);
    }

    /** Nộp cả đề. Nộp lần hai (hay song song) trả đúng kết quả đã có; nộp sau deadline vẫn nhận phần đã lưu, đánh dấu tự nộp. */
    ExamState submit(UUID studentId, UUID centerId, UUID attemptId) {
        return state(store.finalizeAttempt(attemptId, studentId, centerId, true));
    }

    /**
     * Sang phần kế (đề chia phần): đóng phần hiện tại ngay bây giờ, phần kế bắt đầu đếm giờ. Phần hết giờ thì tự khoá, không cần gọi. Gọi lặp (bấm đúp) không làm gì thêm. Ở phần cuối
     * thì phải nộp bài, không có "phần kế".
     *
     * @throws ApiException 404 {@code EXAM_NOT_FOUND}, 409 {@code EXAM_SUBMITTED}, {@code EXAM_TIME_UP}, {@code EXAM_NOT_SECTIONED}, {@code EXAM_LAST_SECTION}
     */
    ExamState nextSection(UUID studentId, UUID centerId, UUID attemptId) {
        limiter.check(RateLimiter.key("exam-save:student", studentId.toString()), settings.getInt("exam.saves_per_hour"), WINDOW);
        ExamStore.Attempt attempt = store.find(attemptId, studentId, centerId).orElseThrow(ExamStore::notFound);
        requireOpen(attempt);
        PublishedCourses.ExamConfig config = published.examConfig(attempt.versionId(), attempt.courseId(), attempt.lessonId());
        if (!config.sectioned()) {
            throw new ApiException(HttpStatus.CONFLICT, "EXAM_NOT_SECTIONED", "Đề này không chia phần.");
        }
        ExamSections.Plan plan = plan(config, attempt, attempt.serverNow());
        if (plan.finished() || plan.current() >= plan.slots().size() - 1) {
            throw new ApiException(HttpStatus.CONFLICT, "EXAM_LAST_SECTION", "Đây là phần cuối. Hãy nộp bài.");
        }
        if (!store.closeSection(attemptId, studentId, centerId, plan.current())) {
            // Đã đóng rồi (bấm đúp) hoặc vừa hết giờ giữa hai câu lệnh: không phải lỗi, trả trạng thái hiện tại.
            requireOpen(store.find(attemptId, studentId, centerId).orElseThrow(ExamStore::notFound));
        }
        return state(store.find(attemptId, studentId, centerId).orElseThrow(ExamStore::notFound));
    }

    /**
     * Danh sách đề của học sinh ở trung tâm này (U16): đề của mọi khoá còn hạn, kèm lần thi gần nhất. Mỗi khoá một lần đọc bản xuất bản (bộ nhớ đệm), một câu SELECT cho mọi lần
     * thi gần nhất.
     */
    List<ExamListItem> list(UUID studentId, UUID centerId) {
        List<PublishedCourses.ExamListing> listings = new ArrayList<>();
        java.time.Instant now = java.time.Instant.now();
        List<StudentEnrollments.Entitlement> active = enrollments.list(studentId, centerId).stream().filter(e -> e.activeAt(now)).toList();
        // Ngôn ngữ từng khoá tính từ MỘT lần đọc sườn gốc cho cả danh sách (không mỗi khoá một câu).
        Map<UUID, String> chosen = LearningService.chosenLanguages(active);
        Map<UUID, String> perCourse = languages.forCourses(studentId, chosen, published.outlines(centerId, active.stream().map(StudentEnrollments.Entitlement::courseId).toList()));
        for (StudentEnrollments.Entitlement entitlement : active) {
            listings.addAll(published.examListings(centerId, entitlement.courseId(), perCourse.get(entitlement.courseId())));
        }
        Map<UUID, ExamStore.Attempt> latest = store.latestByLesson(studentId, centerId, listings.stream().map(PublishedCourses.ExamListing::lessonId).toList());
        Map<UUID, ExamStore.Stats> stats = store.statsByLesson(studentId, centerId, listings.stream().filter(l -> l.config().role() != null || l.config().rules() != null).map(PublishedCourses.ExamListing::lessonId).toList());
        Map<UUID, PublishedCourses.Outline> outlines = new java.util.HashMap<>();
        List<ExamListItem> items = new ArrayList<>();
        for (PublishedCourses.ExamListing listing : listings) {
            PublishedCourses.ExamConfig config = listing.config();
            List<SectionInfo> sections = listing.sections().stream().map(name -> new SectionInfo(name, config.sections().stream().filter(s -> s.name().equals(name)).map(PublishedCourses.SectionTime::minutes).findFirst().orElse(null))).toList();
            ExamStore.Attempt attempt = latest.get(listing.lessonId());
            items.add(new ExamListItem(listing.courseId(), listing.courseTitle(), listing.lessonId(), listing.title(), listing.timeLimitMinutes(),
                    "NONE".equals(config.scoreScale()) ? "CAMBRIDGE" : "IELTS_TOEIC", config.scoreScale(), sections, attempt == null ? null : lastAttempt(attempt),
                    rulesView(studentId, centerId, listing, stats, attempt != null && !attempt.submitted(), now, outlines)));
        }
        return items;
    }

    /** Phần luật của một mục trong danh sách; null với đề không có vai trò và không có luật. Đang có lần thi dở thì không bị chặn (mở lại lần đó). */
    private ExamRulesView rulesView(UUID studentId, UUID centerId, PublishedCourses.ExamListing listing, Map<UUID, ExamStore.Stats> stats, boolean inProgress, Instant now,
                            Map<UUID, PublishedCourses.Outline> outlines) {
        PublishedCourses.ExamConfig config = listing.config();
        PublishedCourses.ExamRules rules = config.rules();
        if (config.role() == null && rules == null) {
            return null;
        }
        ExamStore.Stats stat = stats.getOrDefault(listing.lessonId(), ExamStore.Stats.NONE);
        Gate gate = inProgress || rules == null ? null : gate(studentId, centerId, listing.courseId(), listing.lessonId(), config, stat, outlines);
        boolean last = rules != null && "LAST".equals(rules.scoreCounts());
        Double counted = last ? stat.lastPercent() : stat.bestPercent();
        Boolean passed = rules == null ? null : ExamPass.passedByStats(rules, stat);
        return new ExamRulesView(config.role(), rules == null ? null : rules.passScore(), rules == null ? null : rules.maxAttempts(), rules == null ? 0 : rules.waitHours(),
                rules == null ? null : rules.minLessonsDone(), rules != null && rules.requiresMock(), stat.submitted(), counted, passed, gate == null ? null : gate.code(),
                gate == null ? null : gate.message(), rules == null ? null : rules.passMode(), rules == null ? null : rules.passCount(), last ? stat.lastCorrect() : stat.bestCorrect(),
                rules == null || rules.maxAttempts() == null ? null : Math.max(0, rules.maxAttempts() - stat.submitted()), rules == null ? null : rules.showAnswers(), rules == null ? null : rules.scoreCounts(),
                config.draw() == null ? null : config.draw().all());
    }

    /**
     * Em có được bắt đầu một lần thi MỚI của đề này không (K5a): hết lượt, chưa tới giờ thi lại, hoặc chưa đủ điều kiện mở (số bài đã xong, thi thử). Null là được. Server quyết định,
     * khoá trên màn chỉ là gợi ý. {@code outlines} là bộ nhớ đệm sườn khoá cho danh sách (null: đọc thẳng).
     */
    private Gate gate(UUID studentId, UUID centerId, UUID courseId, UUID lessonId, PublishedCourses.ExamConfig config, ExamStore.Stats stats,
                      Map<UUID, PublishedCourses.Outline> outlines) {
        PublishedCourses.ExamRules rules = config.rules();
        if (rules == null) {
            return null;
        }
        if (rules.maxAttempts() != null && stats.submitted() >= rules.maxAttempts()) {
            return new Gate("EXAM_ATTEMPTS_EXHAUSTED", HttpStatus.CONFLICT, "Bạn đã dùng hết " + rules.maxAttempts() + " lần thi.");
        }
        if (rules.waitHours() > 0 && stats.lastSubmittedAt() != null) {
            Instant next = stats.lastSubmittedAt().plus(Duration.ofHours(rules.waitHours()));
            Instant now = Instant.now();
            if (now.isBefore(next)) {
                long hours = Math.max(1, (Duration.between(now, next).toMinutes() + 59) / 60);
                return new Gate("EXAM_WAIT", HttpStatus.CONFLICT, "Chưa tới lần thi tiếp theo: còn khoảng " + hours + " giờ nữa (mỗi lần thi cách nhau ít nhất " + rules.waitHours() + " giờ).");
            }
        }
        if ("CERT".equals(config.role())) {
            return certGate(studentId, centerId, courseId, outlines);
        }
        if (rules.minLessonsDone() != null || rules.requiresMock()) {
            PublishedCourses.Outline outline = outlines == null ? published.outline(centerId, courseId).orElse(null)
                    : outlines.computeIfAbsent(courseId, id -> published.outline(centerId, id).orElse(null));
            if (outline == null) {
                return null;
            }
            if (rules.minLessonsDone() != null) {
                // Đề thường (không phải chứng chỉ) đòi nhiều bài hơn khoá đang có thì đòi tối đa số bài có thật, không thì khoá đề mãi mãi.
                int available = (int) outline.modules().stream().flatMap(m -> m.lessons().stream()).filter(l -> !"EXAM".equals(l.kind()) && !l.activities().isEmpty()).count();
                int required = Math.min(rules.minLessonsDone(), available);
                int done = learning.lessonsDone(studentId, centerId, outline, true);
                if (done < required) {
                    return new Gate("EXAM_LOCKED", HttpStatus.FORBIDDEN, "Cần học xong ít nhất " + required + " bài trước khi thi (bạn đã xong " + done + ").");
                }
            }
            if (rules.requiresMock()) {
                List<UUID> mocks = outline.modules().stream().flatMap(m -> m.lessons().stream()).filter(l -> l.examConfig() != null && "MOCK".equals(l.examConfig().role()))
                        .map(PublishedCourses.LessonOutline::id).toList();
                // Khoá chưa có thi thử thì điều kiện này không thể thoả: bỏ qua thay vì khoá em mãi mãi.
                if (!mocks.isEmpty() && store.statsByLesson(studentId, centerId, mocks).isEmpty()) {
                    return new Gate("EXAM_LOCKED", HttpStatus.FORBIDDEN, "Hãy làm ít nhất một bài thi thử trước khi thi chứng chỉ.");
                }
            }
        }
        return null;
    }

    /**
     * Đề chứng chỉ là bài cuối của khoá (chủ dự án chốt 22/12): em phải xong MỌI bài học thường và nộp mọi đề khác ít nhất một lần. Dự án tốt nghiệp làm song song (chứng chỉ đòi riêng).
     * Cố ý không dùng {@code minLessonsDone}, {@code requiresMock} của luật: bản đã xuất bản trước đó còn mang "16 bài và 1 thi thử".
     */
    private Gate certGate(UUID studentId, UUID centerId, UUID courseId, Map<UUID, PublishedCourses.Outline> outlines) {
        PublishedCourses.Outline outline = outlines == null ? published.outline(centerId, courseId).orElse(null)
                : outlines.computeIfAbsent(courseId, id -> published.outline(centerId, id).orElse(null));
        if (outline == null) {
            return null;
        }
        int required = (int) outline.modules().stream().flatMap(m -> m.lessons().stream())
                .filter(l -> !"EXAM".equals(l.kind()) && !l.capstone() && !l.activities().isEmpty()).count();
        int done = learning.lessonsDone(studentId, centerId, outline, false);
        if (done < required) {
            return new Gate("EXAM_LOCKED", HttpStatus.FORBIDDEN, "Cần học xong tất cả " + required + " bài trước khi thi chứng chỉ (bạn đã xong " + done + ").");
        }
        List<UUID> exams = outline.modules().stream().flatMap(m -> m.lessons().stream())
                .filter(l -> "EXAM".equals(l.kind()) && !l.activities().isEmpty() && (l.examConfig() == null || !"CERT".equals(l.examConfig().role())))
                .map(PublishedCourses.LessonOutline::id).toList();
        int left = exams.size() - store.statsByLesson(studentId, centerId, exams).size();
        if (left > 0) {
            return new Gate("EXAM_LOCKED", HttpStatus.FORBIDDEN, "Còn " + left + " bài thi chưa làm: làm hết các bài thi trước đó rồi mới thi chứng chỉ.");
        }
        return null;
    }

    private LastAttempt lastAttempt(ExamStore.Attempt attempt) {
        if (!attempt.submitted()) {
            return new LastAttempt(attempt.id(), "IN_PROGRESS", attempt.startedAt(), null, null, null, null, false, null);
        }
        JsonNode scale = scaleOf(attempt);
        return new LastAttempt(attempt.id(), "SUBMITTED", attempt.startedAt(), attempt.submittedAt(), attempt.result().path("pointsEarned").asInt(),
                attempt.result().path("pointsPossible").asInt(), scale != null && scale.has("overall") ? scale.get("overall").asDouble() : null, scale != null && scale.path("pendingWriting").asBoolean(),
                scale != null && scale.has("max") ? scale.get("max").asInt() : null);
    }

    // ── Hỗ trợ ────────────────────────────────────────────────────────────────

    private void requireOpen(ExamStore.Attempt attempt) {
        if (attempt.submitted()) {
            throw new ApiException(HttpStatus.CONFLICT, "EXAM_SUBMITTED", "Bài thi đã nộp.");
        }
        if (attempt.overdue()) {
            store.finalizeAttempt(attempt.id(), attempt.studentId(), attempt.centerId(), false);
            throw timeUp();
        }
    }

    /** Câu UPDATE có điều kiện không ghi được: vừa nộp, hoặc vừa quá giờ giữa hai câu lệnh. */
    private void lostRace(UUID attemptId, UUID studentId, UUID centerId) {
        requireOpen(store.find(attemptId, studentId, centerId).orElseThrow(ExamStore::notFound));
        store.finalizeAttempt(attemptId, studentId, centerId, false);
        throw timeUp();
    }

    /** Đề có luật bốc: chỉ lưu nháp cho bài đã bốc vào lần thi này (bài ngoài danh sách như không tồn tại trong đề). */
    private static void requireDrawn(ExamStore.Attempt attempt, UUID activityId) {
        if (attempt.activityIds() != null && !attempt.activityIds().contains(activityId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "ACTIVITY_NOT_FOUND", "Không tìm thấy bài tập trong đề thi.");
        }
    }

    private static ApiException timeUp() {
        return new ApiException(HttpStatus.CONFLICT, "EXAM_TIME_UP", "Hết giờ làm bài. Phần đã lưu được nộp tự động.");
    }

    private ExamSections.Plan plan(PublishedCourses.ExamConfig config, ExamStore.Attempt attempt, Instant at) {
        List<String> names = config.sectionNames();
        List<Integer> minutes = config.sections().stream().map(PublishedCourses.SectionTime::minutes).toList();
        return ExamSections.plan(names, minutes, attempt.startedAt(), attempt.sectionsClosed(), at);
    }

    /**
     * Đề chia phần: chỉ lưu nháp cho bài của phần đang mở. Phần hiện tại tính ở giờ DB, và thêm phần vừa hết giờ trong dung sai (bù độ trễ mạng của lần lưu cuối) nếu học sinh
     * chưa bấm sang phần kế. Phần cuối đã hết giờ thật (kể cả khi các phần trước đóng sớm, nên sớm hơn {@code deadline_at}) thì chỉ còn dung sai đó. Khác thì 409 {@code EXAM_SECTION_LOCKED}.
     */
    private void requireSectionOpen(ExamStore.Attempt attempt, UUID activityId) {
        PublishedCourses.ExamConfig config = published.examConfig(attempt.versionId(), attempt.courseId(), attempt.lessonId());
        if (!config.sectioned()) {
            return;
        }
        String section = published.examSections(attempt.versionId(), attempt.courseId(), attempt.lessonId()).get(activityId);
        ExamSections.Plan now = plan(config, attempt, attempt.serverNow());
        ExamSections.Plan slightlyBefore = plan(config, attempt, attempt.serverNow().minusSeconds(settings.getInt("exam.grace_seconds")));
        boolean open = section != null && (section.equals(now.currentName()) && !now.finished()
                || section.equals(slightlyBefore.currentName()) && !attempt.sectionsClosed().containsKey(slightlyBefore.current()) && !slightlyBefore.finished());
        if (!open) {
            throw new ApiException(HttpStatus.CONFLICT, "EXAM_SECTION_LOCKED", "Phần này đã khoá hoặc chưa tới giờ làm.");
        }
    }

    private JsonNode scaleOf(ExamStore.Attempt attempt) {
        PublishedCourses.ExamConfig config = published.examConfig(attempt.versionId(), attempt.courseId(), attempt.lessonId());
        Map<UUID, Double> grades = new java.util.HashMap<>();
        store.grades(attempt.id()).forEach((id, grade) -> grades.put(id, grade.score()));
        Map<UUID, Integer> maxes = new java.util.HashMap<>();
        if ("TOEIC_RAW".equals(config.scoreScale())) {
            // Tổng điểm tối đa (28 với đủ 8 câu) theo dạng của từng bài viết trong lần thi này, đọc từ bản đã xuất bản (cache, không thêm câu SQL).
            for (JsonNode activity : attempt.result().path("activities")) {
                if ("WRITING".equals(activity.path("type").asText())) {
                    UUID id = UUID.fromString(activity.path("id").asText());
                    published.writingGuide(attempt.versionId(), attempt.courseId(), id).map(g -> WritingRubrics.maxScore(g.rubric(), g.taskType())).ifPresent(max -> maxes.put(id, max));
                }
            }
        }
        return ExamScoring.scale(json, config, attempt.result(), grades, maxes);
    }

    private JsonNode writingOf(ExamStore.Attempt attempt) {
        ArrayNode out = json.createArrayNode();
        store.grades(attempt.id()).forEach((id, grade) -> {
            var node = out.addObject();
            node.put("activityId", id.toString());
            node.put("score", grade.score());
            if (grade.comment() != null) {
                node.put("comment", grade.comment());
            }
            // Chỉ mã, điểm tối đa và điểm giáo viên chấm: không dạng đề, ý bắt buộc, mô tả tranh hay bản AI nháp.
            List<WritingRubrics.RubricCriterion> rubric = grade.criteria() == null ? null : rubric(attempt, id);
            if (rubric != null) {
                ArrayNode criteria = node.putArray("criteria");
                rubric.forEach(c -> criteria.addObject().put("code", c.code()).put("max", c.max()).put("score", grade.criteria().path(c.code()).asInt()));
            }
        });
        return out;
    }

    /** Bộ tiêu chí của một bài viết theo bản em đã thi; null nếu bài không cài dạng đề. */
    private List<WritingRubrics.RubricCriterion> rubric(ExamStore.Attempt attempt, UUID activityId) {
        return published.writingGuide(attempt.versionId(), attempt.courseId(), activityId).map(g -> WritingRubrics.criteria(g.rubric(), g.taskType())).orElse(null);
    }

    private ExamState state(ExamStore.Attempt attempt) {
        if (attempt.submitted()) {
            Verdict verdict = verdict(attempt);
            // Luật showAnswers: chưa được xem đáp án thì kết quả chỉ còn điểm tổng và điểm từng phần (không đúng sai, không đáp án từng câu).
            JsonNode result = verdict != null && !verdict.answersShown() ? withoutAnswers(attempt.result()) : attempt.result();
            // Bài nghe: URL file ký mới mỗi lần xem kết quả. Đề chưa cho xem đáp án thì phản hồi đã bị bỏ ở trên.
            if (result != null) {
                List<JsonNode> feedbacks = new ArrayList<>();
                result.path("activities").forEach(activity -> feedbacks.add(activity.get("feedback")));
                published.signListeningAudio(attempt.courseId(), feedbacks);
            }
            return new ExamState(attempt.id(), "SUBMITTED", attempt.autoSubmitted(), null, null, attempt.startedAt(), attempt.deadlineAt(),
                    attempt.serverNow(), null, null, result, null, null, scaleOf(attempt), writingOf(attempt), verdict, null, null);
        }
        PublishedCourses.DeliveredExam exam = published.deliverExam(attempt.versionId(), attempt.courseId(), attempt.lessonId(), attempt.language(), attempt.activityIds(),
                        java.time.Duration.between(attempt.serverNow(), attempt.deadlineAt()))
                .orElseThrow(() -> new IllegalStateException("Bản " + attempt.versionId() + " không còn đề thi " + attempt.lessonId()));
        // Phần theo thứ tự xuất hiện đầu tiên; bài không đặt phần thuộc phần chung (tên null).
        Map<String, List<PublishedCourses.ExamActivity>> bySection = new LinkedHashMap<>();
        for (PublishedCourses.ExamActivity activity : exam.activities()) {
            bySection.computeIfAbsent(activity.section() == null ? "" : activity.section(), k -> new ArrayList<>()).add(activity);
        }
        PublishedCourses.ExamRules rules = exam.config().rules();
        boolean shuffleQuestions = rules != null && rules.shuffleQuestions();
        boolean shuffleOptions = rules != null && rules.shuffleOptions();
        List<Section> sections = bySection.entrySet().stream().map(e -> new Section(e.getKey().isEmpty() ? null : e.getKey(), arrange(e.getValue(), attempt.id(), shuffleQuestions, shuffleOptions))).toList();
        Map<UUID, JsonNode> answers = attempt.answers();
        Map<UUID, Integer> limits = new LinkedHashMap<>(published.examListeningLimits(attempt.versionId(), attempt.courseId(), attempt.lessonId()));
        List<SectionPlan> plan = null;
        Integer current = null;
        if (exam.config().sectioned()) {
            // Đề chia phần: chỉ phát bài của phần hiện tại (phần chưa tới không lộ, phần đã qua khoá) và chỉ trả câu trả lời của phần đó.
            ExamSections.Plan sectionPlan = plan(exam.config(), attempt, attempt.serverNow());
            plan = sectionPlan.slots().stream().map(slot -> new SectionPlan(slot.name(), slot.minutes(), slot.status(), slot.startsAt(), slot.endsAt())).toList();
            current = sectionPlan.current();
            String name = sectionPlan.currentName();
            sections = sections.stream().filter(section -> name.equals(section.name())).toList();
            java.util.Set<UUID> visible = new java.util.HashSet<>();
            sections.forEach(section -> section.activities().forEach(a -> visible.add(a.id())));
            answers = answers.entrySet().stream().filter(e -> visible.contains(e.getKey())).collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        }
        // Chỉ bài đang phát cho em (đề chia phần, luật bốc).
        java.util.Set<UUID> shown = sections.stream().flatMap(section -> section.activities().stream()).map(PublishedCourses.ExamActivity::id).collect(java.util.stream.Collectors.toSet());
        limits.keySet().retainAll(shown);
        return new ExamState(attempt.id(), "IN_PROGRESS", false, exam.title(), exam.timeLimitMinutes(), attempt.startedAt(), attempt.deadlineAt(),
                attempt.serverNow(), sections, answers, null, plan, current, null, null, null, listening.used(attempt.id(), limits), exam.config().scoreScale());
    }

    /** Đảo câu và đáp án theo luật đề (E1); hạt giống là id lần thi nên mở lại ra đúng thứ tự cũ. */
    private static List<PublishedCourses.ExamActivity> arrange(List<PublishedCourses.ExamActivity> activities, UUID attemptId, boolean questions, boolean options) {
        List<PublishedCourses.ExamActivity> out = questions ? ExamShuffle.questions(activities, attemptId) : activities;
        return options ? out.stream().map(a -> ExamShuffle.options(a, attemptId)).toList() : out;
    }

    /** Kết luận của lần đã nộp theo luật của đề; null nếu đề không có luật. */
    private Verdict verdict(ExamStore.Attempt attempt) {
        PublishedCourses.ExamRules rules = published.examConfig(attempt.versionId(), attempt.courseId(), attempt.lessonId()).rules();
        // Lần thi đã nộp luôn có result; kiểm cho chắc để một dòng lệch không làm hỏng cả màn kết quả (kết quả cũ vẫn trả được, chỉ thiếu kết luận).
        if (rules == null || attempt.result() == null) {
            return null;
        }
        ExamStore.Stats stats = store.statsByLesson(attempt.studentId(), attempt.centerId(), List.of(attempt.lessonId())).getOrDefault(attempt.lessonId(), ExamStore.Stats.NONE);
        JsonNode result = attempt.result();
        double possible = result.path("pointsPossible").asDouble();
        Double percent = possible > 0 ? Math.round(result.path("pointsEarned").asDouble() * 10_000 / possible) / 100.0 : null;
        Integer correct = result.has("correctCount") ? result.path("correctCount").asInt() : null;
        Integer gradable = result.has("gradableCount") ? result.path("gradableCount").asInt() : null;
        boolean passed = ExamPass.passed(rules, percent, correct);
        Integer left = rules.maxAttempts() == null ? null : Math.max(0, rules.maxAttempts() - stats.submitted());
        Instant retakeAt = null;
        if (rules.waitHours() > 0 && stats.lastSubmittedAt() != null) {
            Instant next = stats.lastSubmittedAt().plus(Duration.ofHours(rules.waitHours()));
            retakeAt = next.isAfter(Instant.now()) ? next : null;
        }
        boolean shown = switch (rules.showAnswers()) {
            case "NEVER" -> false;
            case "AFTER_PASS" -> Boolean.TRUE.equals(ExamPass.passedByStats(rules, stats));
            case "AFTER_LAST_ATTEMPT" -> rules.maxAttempts() != null && stats.submitted() >= rules.maxAttempts();
            default -> true;
        };
        return new Verdict(passed, rules.passMode(), rules.passScore(), rules.passCount(), correct, gradable, percent, stats.submitted(), rules.maxAttempts(), left, retakeAt, shown);
    }

    /** Kết quả không có đáp án: chỉ điểm tổng, điểm từng phần và xem từng bài đã trả lời hay chưa (không đúng sai, không điểm từng bài, không đáp án đúng). */
    private JsonNode withoutAnswers(JsonNode result) {
        com.fasterxml.jackson.databind.node.ObjectNode copy = result.deepCopy();
        ArrayNode slim = json.createArrayNode();
        for (JsonNode activity : result.path("activities")) {
            com.fasterxml.jackson.databind.node.ObjectNode node = slim.addObject();
            for (String field : List.of("id", "type", "section", "answered", "graded")) {
                if (activity.has(field)) {
                    node.set(field, activity.get(field));
                }
            }
        }
        copy.set("activities", slim);
        return copy;
    }
}
