package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.code.StudentEnrollments;
import com.moovpark.moovapp.content.PublishedCourses;
import com.moovpark.moovapp.learning.StreakRules;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.text.Normalizer;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * XP, streak, huy hiệu và bảng xếp hạng tuần (plan mục 4.9, tuần 6, lát B5).
 *
 * <p>Mọi số liệu cộng dồn được cập nhật NGAY trong transaction ghi lần nộp ({@link #onAttempt} do {@link AttemptStore#record} gọi), từ
 * kết quả mà {@code activity_progress} vừa quyết định: XP chỉ cộng ở lần làm ĐẦU của một bài tập ({@code first}, nguyên tử nhờ câu
 * upsert của bảng tiến độ), nên nộp lại, nộp song song hay thi lại không bao giờ cộng hai lần. Đọc (trang chủ, bảng xếp hạng) chỉ
 * đụng các bảng cộng dồn, không quét lần nộp (AGENTS.md, mục Hiệu năng).</p>
 *
 * <p>Ngày của streak và tuần của bảng xếp hạng tính theo múi giờ của trung tâm, không theo máy chủ hay máy học sinh.</p>
 */
@Service
class Gamification {

    /** Luật mở huy hiệu viết ở đây (plan mục 4.9). Tên là giá trị lưu trong {@code student_badges.badge}. */
    enum Badge {
        FIRST_ACTIVITY, STREAK_3, STREAK_7, STREAK_30, COURSE_25, COURSE_50, COURSE_100, EXAM_PERFECT, WEEK_TOP3, ARENA_CHAMPION,
        /** Cấp lập trình (L2): điểm tối đa ở một bài Robot, Sân khấu Khối, Xưởng App, Code chữ. {@link Gamification#CODING_BADGES} là bảng loại bài sang huy hiệu. */
        CODE_ROBOT, CODE_STAGE, CODE_APP, CODE_TEXT,
        /** Chặng Sân khấu Bé (J1, V90): điểm tối đa ở một bài {@code BLOCK_JR}. */
        CODE_JR
    }

    /** Loại bài sang huy hiệu cấp lập trình (L2). Thêm chặng mới thì thêm vào đây, vào enum, vào hai CHECK của migration và vào `BADGES` của web. */
    static final java.util.Map<String, Badge> CODING_BADGES = java.util.Map.of(
            "CODE_GRID", Badge.CODE_ROBOT, "BLOCK_STAGE", Badge.CODE_STAGE, "APP_BUILDER", Badge.CODE_APP, "CODE_TEXT", Badge.CODE_TEXT,
            "BLOCK_JR", Badge.CODE_JR);

    /**
     * Phần thưởng của một lần nộp.
     *
     * @param xp XP vừa được cộng (0 nếu không phải lần làm đầu, hoặc làm sai hết)
     * @param streak chuỗi ngày hiện tại sau lần nộp này; null với lần gửi lại (không tính gì)
     * @param newBadges huy hiệu vừa mở, tên theo {@link Badge}
     * @param chest rương chặng vừa có (em vừa làm xong chặng, B12); null nếu không
     */
    record Gain(int xp, Integer streak, List<String> newBadges, Chests.ChestEarned chest) {

        static final Gain NONE = new Gain(0, null, List.of(), null);
    }

    record BadgeView(String badge, String scope, Instant earnedAt) {
    }

    /**
     * @param streak 0 nếu chuỗi đã đứt (nghỉ quá `gamification.streak_grace_days` ngày)
     * @param activeToday hôm nay đã học: app hiện "giữ chuỗi" nếu chưa
     * @param weekXp XP tuần này (theo múi giờ trung tâm)
     * @param nickname null nếu học sinh chưa đặt: chưa vào bảng xếp hạng
     * @param level cấp hiện tại (từ 1), hàm của {@code xp} (B11)
     * @param levelXp XP đã có trong cấp này; @param nextLevelXp XP cần để lên cấp kế (cả đoạn của cấp này, không phải phần còn thiếu)
     * @param weekDays những ngày đã học trong tuần này (thứ Hai tới Chủ nhật theo múi giờ trung tâm), tăng dần
     * @param outfit key trang phục đang mặc (B13), null nếu không mặc; @param frame khung avatar đang dùng; @param theme theme phòng học đang dùng
     */
    record Progress(int xp, int activitiesCompleted, int streak, int streakBest, boolean activeToday, int weekXp, String nickname,
                    boolean leaderboardEnabled, int level, int levelXp, int nextLevelXp, List<LocalDate> weekDays, String outfit, String frame, String theme,
                    List<BadgeView> badges, String avatar) {
    }

    /** Cấp của một mức XP. */
    record Level(int level, int into, int span) {
    }

    /** {@code outfit}, {@code frame}: trang phục và khung đang dùng của em đó (B13), null nếu không có. */
    record LeaderboardEntry(int rank, String nickname, long xp, boolean me, String outfit, String frame, String avatar) {
    }

    /**
     * @param enabled false: trung tâm tắt bảng xếp hạng, không có danh sách
     * @param top số hạng hiện trên bảng ({@code leaderboard.top_size})
     * @param entries tối đa {@code top} dòng, XP cao nhất trước, chỉ học sinh đã đặt biệt danh
     * @param me dòng của chính học sinh (kể cả ngoài bảng); null nếu chưa đặt biệt danh hoặc tuần này chưa có XP
     */
    record Leaderboard(boolean enabled, LocalDate weekStart, int top, List<LeaderboardEntry> entries, LeaderboardEntry me) {
    }

    private static final int STREAK_3 = 3;
    private static final int STREAK_7 = 7;
    private static final int STREAK_30 = 30;
    private static final int[] COURSE_STEPS = {25, 50, 100};
    private static final Duration WINDOW = Duration.ofHours(1);
    private static final Pattern NICKNAME = Pattern.compile("[\\p{L}\\p{N}][\\p{L}\\p{N} _-]*");

    private final JdbcClient jdbc;
    private final CenterLookup centers;
    private final PublishedCourses published;
    private final StudentEnrollments enrollments;
    private final RateLimiter limiter;
    private final StudyDays studyDays;
    private final PlatformSettings platform;
    private final Quests quests;
    private final Chests chests;
    private final Referrals referrals;

    Gamification(JdbcClient jdbc, CenterLookup centers, PublishedCourses published, StudentEnrollments enrollments, RateLimiter limiter,
                 StudyDays studyDays, PlatformSettings platform, Quests quests, Chests chests, Referrals referrals) {
        this.jdbc = jdbc;
        this.centers = centers;
        this.published = published;
        this.enrollments = enrollments;
        this.limiter = limiter;
        this.studyDays = studyDays;
        this.platform = platform;
        this.quests = quests;
        this.chests = chests;
        this.referrals = referrals;
    }

    // ── Ghi: gọi trong transaction của AttemptStore.record ────────────────────

    /**
     * Cộng dồn sau một lần nộp MỚI (không phải gửi lại). Streak tính cho mọi lần nộp (học lại cũng là một ngày học); số bài đã
     * làm, nhiệm vụ, rương và huy hiệu theo bài chỉ ở lần làm đầu. XP: lần đầu là cả điểm; làm lại thì chỉ phần CHÊNH khi điểm cao hơn điểm cao nhất trước đó (`improvement`).
     *
     * <p>Cũng cộng vào {@code study_days} (B11) với đúng ngày vừa tính cho streak, và vào tiến độ nhiệm vụ hằng ngày và rương chặng (B12):
     * thêm tối đa một câu upsert cho mỗi lần làm đầu, thêm một câu nữa chỉ ở lần xong bài học, và một câu ở lần xong chặng.</p>
     *
     * @param earned điểm của lần nộp (cộng vào XP khi {@code first}); @param improvement phần điểm tăng so với điểm cao nhất khi làm lại (XP của lần làm lại)
     * @param activeMs thời gian app đo cho lần nộp này, đã chặn trong khoảng cho phép
     */
    @Transactional(propagation = Propagation.MANDATORY)
    Gain onAttempt(UUID studentId, UUID centerId, UUID courseId, UUID lessonId, UUID activityId, String activityType, int earned, int possible, boolean correct, int activeMs, boolean first, int improvement) {
        // Không đoán múi giờ khi không tìm thấy trung tâm (ngày và tuần ghi ở đây phải là ngày và tuần mà đường đọc tính): báo lỗi như đường đọc.
        ZoneId zone = settings(centerId).zone();
        LocalDate today = LocalDate.now(zone);
        // Lần làm lại cao hơn điểm cao nhất: chỉ cộng phần chênh (cùng điểm hay thấp hơn thì 0), nên làm đi làm lại không cày được XP.
        int xp = first ? earned : improvement;

        // Một câu upsert: streak nối tiếp (+1 mỗi ngày học) nếu ngày học gần nhất cách hôm nay không quá `gamification.streak_grace_days` ngày (StreakRules: nghỉ tới 7 ngày vẫn giữ chuỗi),
        // giữ nguyên nếu hôm nay đã học (hay ngày học gần nhất còn ở tương lai, khi múi giờ trung tâm bị đổi lùi), ngược lại về 1. Câu tự khoá dòng nên hai
        // lần nộp song song của một học sinh đi lần lượt. CASE lặp hai lần vì SET không đọc được giá trị mới của chính nó.
        String nextStreak = """
                CASE WHEN student_stats.last_active_date >= CAST(:today AS date) THEN student_stats.streak_current
                     WHEN student_stats.last_active_date >= CAST(:today AS date) - CAST(:grace AS integer) THEN student_stats.streak_current + 1
                     ELSE 1 END""";
        record Stats(int streak, int completed) {
        }
        Stats stats = jdbc.sql("""
                        INSERT INTO student_stats (student_id, center_id, xp_total, activities_completed, streak_current, streak_best, last_active_date)
                        VALUES (:student, :center, :xp, :completed, 1, 1, CAST(:today AS date))
                        ON CONFLICT (student_id, center_id) DO UPDATE SET
                            xp_total = student_stats.xp_total + :xp,
                            activities_completed = student_stats.activities_completed + :completed,
                            streak_current = %s,
                            streak_best = GREATEST(student_stats.streak_best, %s),
                            last_active_date = GREATEST(student_stats.last_active_date, CAST(:today AS date)),
                            updated_at = now()
                        RETURNING streak_current, activities_completed""".formatted(nextStreak, nextStreak))
                .param("student", studentId).param("center", centerId).param("xp", xp).param("completed", first ? 1 : 0).param("today", today).param("grace", platform.getInt("gamification.streak_grace_days"))
                .query((rs, i) -> new Stats(rs.getInt("streak_current"), rs.getInt("activities_completed"))).single();

        studyDays.record(new StudyDays.Entry(studentId, centerId, courseId, lessonId, today, first, earned, possible, correct, xp, activeMs));

        if (xp > 0) {
            LocalDate weekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            jdbc.sql("""
                            INSERT INTO weekly_xp (center_id, week_start, student_id, course_id, xp) VALUES (:center, :week, :student, :course, :xp)
                            ON CONFLICT (center_id, week_start, student_id, course_id) DO UPDATE SET xp = weekly_xp.xp + EXCLUDED.xp""")
                    .param("center", centerId).param("week", weekStart).param("student", studentId).param("course", courseId).param("xp", xp).update();
        }

        // Chuỗi đúng liên tiếp của nhiệm vụ hằng ngày: chỉ bài có điểm, chỉ lần làm đầu (làm lại cùng một câu không cày được).
        if (first && possible > 0) {
            quests.onScoredFirstAttempt(studentId, centerId, today, correct);
        }

        List<String> badges = new ArrayList<>();
        if (first && stats.completed() == 1) {
            award(studentId, centerId, Badge.FIRST_ACTIVITY, "", badges);
        }
        // Cấp lập trình (L2; `activityType` null khi bài không có điều kiện nào để đạt, xem AttemptStore.substantive): điểm tối đa ở lần nộp nào cũng được (bài dự án nộp lại để đủ tiêu chí); mỗi chặng một huy hiệu, trao một lần.
        Badge level = correct && activityType != null ? CODING_BADGES.get(activityType) : null;
        if (level != null) {
            award(studentId, centerId, level, "", badges);
        }
        // Streak tăng từng ngày một nên đi qua đúng từng mốc; mốc đã có thì khoá chính bỏ qua.
        switch (stats.streak()) {
            case STREAK_3 -> award(studentId, centerId, Badge.STREAK_3, "", badges);
            case STREAK_7 -> award(studentId, centerId, Badge.STREAK_7, "", badges);
            case STREAK_30 -> award(studentId, centerId, Badge.STREAK_30, "", badges);
            default -> {
            }
        }
        Chests.ChestEarned chest = first ? courseProgress(studentId, centerId, courseId, activityId, today, badges) : null;
        return new Gain(xp, stats.streak(), List.copyOf(badges), chest);
    }

    /** Huy hiệu "đề thi điểm tuyệt đối" của một bài thi. Rỗng nếu đã có. Gọi trong transaction nộp bài thi. */
    @Transactional(propagation = Propagation.MANDATORY)
    Optional<String> examPerfect(UUID studentId, UUID centerId, UUID lessonId) {
        List<String> out = new ArrayList<>();
        award(studentId, centerId, Badge.EXAM_PERFECT, lessonId.toString(), out);
        return out.stream().findFirst();
    }

    /** Cộng thời gian làm đề thi vào ngày học hôm nay (múi giờ trung tâm), một lần lúc chấm. Gọi trong transaction nộp bài thi. */
    @Transactional(propagation = Propagation.MANDATORY)
    void examTime(UUID studentId, UUID centerId, UUID courseId, UUID lessonId, int activeMs) {
        studyDays.addExamTime(studentId, centerId, courseId, lessonId, LocalDate.now(settings(centerId).zone()), activeMs);
    }

    /**
     * Mọi thứ phụ thuộc "bài tập này nằm ở đâu trong khoá", tính ở lần làm đầu: huy hiệu xong 25%, 50%, 100% khoá (chỉ mốc VỪA vượt),
     * nhiệm vụ "học xong bài học" (bài học vừa có đủ bài tập đã làm) và rương chặng (chặng vừa có đủ). Một lần đọc sườn khoá và một
     * lần đọc tiến độ của khoá cho cả ba, không ghi gì khi không qua mốc nào. Tính trên bản xuất bản mới nhất: bài đã xoá không có
     * trong mẫu số.
     *
     * <p>"Vừa" là chính xác theo sườn khoá đang xuất bản: bài tập này mới được ghi tiến độ ở lần làm đầu, nên trước đó chưa đủ. Giáo viên
     * thêm bài vào một bài học hay chặng em đã xong rồi xuất bản lại thì em chưa xong nữa, và làm bài mới là xong lần nữa (nhiệm vụ đếm
     * thêm một bài học; rương chặng đã có thì không có rương thứ hai, khoá chính). Hai lần nộp song song của một học
     * sinh đi lần lượt (câu upsert thống kê ở {@link #onAttempt} khoá dòng tới hết transaction) nên lần sau thấy tiến độ của lần trước.</p>
     *
     * @return rương chặng mới có, hoặc null
     */
    private Chests.ChestEarned courseProgress(UUID studentId, UUID centerId, UUID courseId, UUID activityId, LocalDate today, List<String> out) {
        Optional<PublishedCourses.Outline> outline = published.outline(centerId, courseId);
        if (outline.isEmpty()) {
            return null;
        }
        Set<UUID> inCourse = new HashSet<>();
        PublishedCourses.ModuleOutline module = null;
        PublishedCourses.LessonOutline lesson = null;
        for (PublishedCourses.ModuleOutline m : outline.get().modules()) {
            for (PublishedCourses.LessonOutline l : m.lessons()) {
                for (PublishedCourses.ActivityOutline a : l.activities()) {
                    inCourse.add(a.id());
                    if (a.id().equals(activityId)) {
                        module = m;
                        lesson = l;
                    }
                }
            }
        }
        if (inCourse.isEmpty() || module == null) {
            return null;
        }
        Set<UUID> done = new HashSet<>(jdbc.sql("SELECT activity_id FROM activity_progress WHERE student_id = :student AND center_id = :center AND course_id = :course")
                .param("student", studentId).param("center", centerId).param("course", courseId)
                .query(UUID.class).list());
        done.retainAll(inCourse);
        int after = done.size();
        int total = inCourse.size();
        int percentBefore = (after - 1) * 100 / total;
        int percentAfter = after * 100 / total;
        for (int step : COURSE_STEPS) {
            if (percentBefore < step && step <= percentAfter) {
                award(studentId, centerId, step == 25 ? Badge.COURSE_25 : step == 50 ? Badge.COURSE_50 : Badge.COURSE_100, courseId.toString(), out);
            }
        }
        if (lesson.activities().stream().allMatch(a -> done.contains(a.id()))) {
            quests.onLessonDone(studentId, centerId, today);
            // Bạn được mời học xong bài học đầu tiên: thưởng cho cả hai (một câu UPDATE có điều kiện; không có lượt mời nào đang chờ thì không làm gì).
            referrals.onLessonDone(studentId, centerId);
        }
        boolean moduleDone = module.lessons().stream().allMatch(l -> l.activities().stream().allMatch(a -> done.contains(a.id())));
        return moduleDone ? chests.earnModule(studentId, centerId, courseId, module.id()).orElse(null) : null;
    }

    private void award(UUID studentId, UUID centerId, Badge badge, String scope, List<String> out) {
        int inserted = jdbc.sql("""
                        INSERT INTO student_badges (student_id, center_id, badge, scope) VALUES (:student, :center, :badge, :scope)
                        ON CONFLICT (student_id, center_id, badge, scope) DO NOTHING""")
                .param("student", studentId).param("center", centerId).param("badge", badge.name()).param("scope", scope).update();
        if (inserted > 0) {
            out.add(badge.name());
        }
    }

    // ── Đọc ───────────────────────────────────────────────────────────────────

    /** Thống kê và huy hiệu của học sinh ở trung tâm này. Chưa học gì thì toàn số 0. */
    @Transactional(readOnly = true)
    Progress progress(UUID studentId, UUID centerId) {
        CenterLookup.LearningSettings settings = settings(centerId);
        LocalDate today = LocalDate.now(settings.zone());
        record Stats(int xp, int completed, int streak, int best, LocalDate last, String nickname, String avatar) {
        }
        Stats stats = jdbc.sql("SELECT xp_total, activities_completed, streak_current, streak_best, last_active_date, nickname, avatar FROM student_stats WHERE student_id = :student AND center_id = :center")
                .param("student", studentId).param("center", centerId)
                .query((rs, i) -> new Stats(rs.getInt("xp_total"), rs.getInt("activities_completed"), rs.getInt("streak_current"), rs.getInt("streak_best"),
                        rs.getObject("last_active_date", LocalDate.class), rs.getString("nickname"), rs.getString("avatar")))
                .optional().orElse(new Stats(0, 0, 0, 0, null, null, null));
        // Chuỗi còn sống nếu ngày học gần nhất cách hôm nay không quá `gamification.streak_grace_days` (StreakRules); đứt thì hiện 0 (bản ghi giữ số cũ tới lần học sau).
        boolean alive = StreakRules.alive(stats.last(), today, platform.getInt("gamification.streak_grace_days"));
        boolean activeToday = stats.last() != null && !stats.last().isBefore(today);
        int weekXp = jdbc.sql("SELECT COALESCE(sum(xp), 0) FROM weekly_xp WHERE center_id = :center AND week_start = :week AND student_id = :student")
                .param("center", centerId).param("week", weekStart(today)).param("student", studentId).query(Integer.class).single();
        List<BadgeView> badges = jdbc.sql("SELECT badge, scope, earned_at FROM student_badges WHERE student_id = :student AND center_id = :center ORDER BY earned_at, badge")
                .param("student", studentId).param("center", centerId)
                .query((rs, i) -> new BadgeView(rs.getString("badge"), rs.getString("scope"), rs.getObject("earned_at", OffsetDateTime.class).toInstant())).list();
        LocalDate monday = weekStart(today);
        List<LocalDate> weekDays = studyDays.daysBetween(studentId, centerId, monday, monday.plusDays(6));
        Level level = levelOf(stats.xp(), platform.getInt("gamification.level_base_xp"), platform.getInt("gamification.level_step_xp"));
        Map<String, String> equipped = new HashMap<>();
        jdbc.sql("SELECT category, item_key FROM student_items WHERE student_id = :student AND center_id = :center AND equipped")
                .param("student", studentId).param("center", centerId).query((rs, i) -> equipped.put(rs.getString("category"), rs.getString("item_key"))).list();
        return new Progress(stats.xp(), stats.completed(), alive ? stats.streak() : 0, stats.best(), activeToday, weekXp, stats.nickname(),
                settings.leaderboardEnabled(), level.level(), level.into(), level.span(), weekDays,
                equipped.get("OUTFIT"), equipped.get("FRAME"), equipped.get("THEME"), badges, stats.avatar());
    }

    /**
     * Cấp của một mức XP. Lên từ cấp n sang n+1 cần {@code base + step * (n - 1)} XP, nên cấp L bắt đầu ở
     * {@code start(k) = base * k + step * k * (k - 1) / 2} XP với {@code k = L - 1}. {@code into} là XP đã có trong cấp, {@code span} là
     * độ dài của cấp. Giải thẳng phương trình bậc hai (không lặp theo cấp: base nhỏ và step 0 cho phép tới hàng triệu cấp, mà hàm chạy
     * ở mỗi lần mở {@code /progress}), rồi chỉnh vài bước cho khớp số học nguyên.
     */
    static Level levelOf(long xp, int base, int step) {
        // Cấp lớn nhất k có start(k) <= xp. step = 0 là tuyến tính; ngược lại nghiệm dương của (step/2) k^2 + (base - step/2) k - xp = 0.
        long k = step == 0 ? xp / base : (long) Math.floor((-(base - step / 2.0) + Math.sqrt(Math.pow(base - step / 2.0, 2) + 2.0 * step * xp)) / step);
        k = Math.max(0, k);
        while (k > 0 && levelStart(k, base, step) > xp) {
            k--;
        }
        while (levelStart(k + 1, base, step) <= xp) {
            k++;
        }
        long start = levelStart(k, base, step);
        // xp_total là integer nên cấp tối đa cũng vừa int (base 1, step 0 cho đúng xp + 1 cấp): chặn để không tràn.
        return new Level((int) Math.min(k + 1, Integer.MAX_VALUE), (int) (xp - start), (int) Math.min(base + (long) step * k, Integer.MAX_VALUE));
    }

    /** XP tại đó cấp k + 1 bắt đầu (cấp 1 bắt đầu ở 0). */
    private static long levelStart(long k, int base, int step) {
        return base * k + (long) step * k * (k - 1) / 2;
    }

    /**
     * Bảng xếp hạng tuần này của trung tâm, hoặc của một khoá. Chỉ học sinh đã đặt biệt danh, hiện biệt danh chứ không tên hay SĐT.
     *
     * @param courseId null là cả trung tâm; có thì học sinh phải có khoá đó ở trung tâm này
     * @throws ApiException 404 {@code COURSE_NOT_FOUND}
     */
    @Transactional(readOnly = true)
    Leaderboard leaderboard(UUID studentId, UUID centerId, UUID courseId) {
        CenterLookup.LearningSettings settings = settings(centerId);
        LocalDate week = weekStart(LocalDate.now(settings.zone()));
        if (!settings.leaderboardEnabled()) {
            return new Leaderboard(false, week, 0, List.of(), null);
        }
        // Chỉ học sinh của trung tâm này xem được bảng của nó (biệt danh của trẻ em): không có khoá nào ở đây thì như chưa vào trung tâm.
        if (enrollments.list(studentId, centerId).isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "PROFILE_NOT_FOUND", "Em chưa có khoá học nào ở trung tâm này.");
        }
        if (courseId != null && enrollments.find(studentId, centerId, courseId).isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Không tìm thấy khoá học.");
        }
        // Hạng đánh theo XP giảm dần, cùng XP thì theo biệt danh: ổn định giữa các lần tải. Lấy các hạng đầu và dòng của chính học sinh trong một câu.
        int top = platform.getInt("leaderboard.top_size");
        List<LeaderboardEntry> rows = jdbc.sql("""
                        SELECT r.student_id, r.nickname, r.xp, r.rnk, o.item_key AS outfit, f.item_key AS frame, st.avatar AS avatar FROM (
                            SELECT student_id, nickname, xp, rnk FROM (
                                SELECT w.student_id, s.nickname, sum(w.xp) AS xp,
                                       row_number() OVER (ORDER BY sum(w.xp) DESC, lower(s.nickname)) AS rnk
                                  FROM weekly_xp w
                                  JOIN student_stats s ON s.student_id = w.student_id AND s.center_id = w.center_id
                                 WHERE w.center_id = :center AND w.week_start = :week AND s.nickname IS NOT NULL
                                   AND (NOT s.leaderboard_hidden OR w.student_id = :me)
                                   AND (CAST(:course AS uuid) IS NULL OR w.course_id = :course)
                                 GROUP BY w.student_id, s.nickname
                                HAVING sum(w.xp) > 0) ranked
                             WHERE rnk <= :top OR student_id = :me) r
                          LEFT JOIN student_stats st ON st.student_id = r.student_id AND st.center_id = :center
                          LEFT JOIN student_items o ON o.student_id = r.student_id AND o.center_id = :center AND o.category = 'OUTFIT' AND o.equipped
                          LEFT JOIN student_items f ON f.student_id = r.student_id AND f.center_id = :center AND f.category = 'FRAME' AND f.equipped
                         ORDER BY r.rnk""")
                .param("center", centerId).param("week", week).param("course", courseId).param("top", top).param("me", studentId)
                .query((rs, i) -> new LeaderboardEntry(rs.getInt("rnk"), rs.getString("nickname"), rs.getLong("xp"), rs.getObject("student_id", UUID.class).equals(studentId),
                        rs.getString("outfit"), rs.getString("frame"), rs.getString("avatar")))
                .list();
        return new Leaderboard(true, week, top, rows.stream().filter(e -> e.rank() <= top).toList(), rows.stream().filter(LeaderboardEntry::me).findFirst().orElse(null));
    }

    // ── Biệt danh ─────────────────────────────────────────────────────────────

    /**
     * Đặt biệt danh cho bảng xếp hạng của trung tâm này. Phải có ít nhất một khoá ở trung tâm này (đã kích hoạt mã). Biệt danh là dữ
     * liệu của trẻ em: chỉ chữ, số, khoảng trắng, gạch dưới, gạch nối; không '@', không dãy số dài (SĐT), phải có chữ cái.
     *
     * @throws ApiException 400 {@code NICKNAME_INVALID}, 409 {@code NICKNAME_TAKEN}, 404 {@code PROFILE_NOT_FOUND}, 429 {@code RATE_LIMITED}
     */
    void setNickname(UUID studentId, UUID centerId, String raw) {
        limiter.check(RateLimiter.key("nickname:student", studentId.toString()), platform.getInt("gamification.nickname_changes_per_hour"), WINDOW);
        String nickname = normalizeNickname(raw);
        if (enrollments.list(studentId, centerId).isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "PROFILE_NOT_FOUND", "Em chưa có khoá học nào ở trung tâm này.");
        }
        try {
            jdbc.sql("""
                            INSERT INTO student_stats (student_id, center_id, nickname) VALUES (:student, :center, :nickname)
                            ON CONFLICT (student_id, center_id) DO UPDATE SET nickname = :nickname, updated_at = now()""")
                    .param("student", studentId).param("center", centerId).param("nickname", nickname).update();
        } catch (DuplicateKeyException e) {
            throw new ApiException(HttpStatus.CONFLICT, "NICKNAME_TAKEN", "Biệt danh này đã có người dùng. Chọn tên khác.");
        }
    }

    /** Avatar miễn phí em được chọn (khớp `web/public/site/avatars/<khoá>.webp`; thêm avatar thì thêm cả hai chỗ). */
    static final java.util.Set<String> AVATARS = java.util.Set.of("kid-girl-pigtails", "kid-boy-glasses", "kid-girl-hijab", "kid-boy-cap", "kid-girl-bob", "kid-boy-freckles");

    /** Chọn avatar miễn phí: không cần cấp độ, XP hay mua; chỉ cần em có khoá học ở trung tâm này. Đổi lúc nào cũng được. */
    void setAvatar(UUID studentId, UUID centerId, String avatar) {
        if (avatar == null || !AVATARS.contains(avatar)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "AVATAR_INVALID", "Avatar này không có trong danh sách.");
        }
        if (enrollments.list(studentId, centerId).isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "PROFILE_NOT_FOUND", "Em chưa có khoá học nào ở trung tâm này.");
        }
        jdbc.sql("""
                        INSERT INTO student_stats (student_id, center_id, avatar) VALUES (:student, :center, :avatar)
                        ON CONFLICT (student_id, center_id) DO UPDATE SET avatar = :avatar, updated_at = now()""")
                .param("student", studentId).param("center", centerId).param("avatar", avatar).update();
    }

    /** Rút khỏi bảng xếp hạng (xoá biệt danh). XP và huy hiệu giữ nguyên. */
    void clearNickname(UUID studentId, UUID centerId) {
        jdbc.sql("UPDATE student_stats SET nickname = NULL, updated_at = now() WHERE student_id = :student AND center_id = :center")
                .param("student", studentId).param("center", centerId).update();
    }

    static String normalizeNickname(String raw) {
        String nickname = raw == null ? "" : Normalizer.normalize(raw, Normalizer.Form.NFC).strip().replaceAll("\\s+", " ");
        int length = nickname.codePointCount(0, nickname.length());
        boolean ok = length >= 2 && length <= 20 && NICKNAME.matcher(nickname).matches()
                && nickname.codePoints().anyMatch(Character::isLetter)
                // Dãy số dài giống SĐT: không cho lộ qua biệt danh. Đếm mọi ký tự số của Unicode (chữ số rộng, ①, ², số La Mã), không chỉ
                // Character.isDigit (chỉ loại Nd): "①②③④⑤⑥" cũng là số điện thoại.
                && nickname.codePoints().filter(Gamification::isNumeric).count() <= 4;
        if (!ok) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "NICKNAME_INVALID",
                    "Biệt danh dài 2 đến 20 ký tự, chỉ gồm chữ, số, khoảng trắng, gạch dưới và gạch nối, có ít nhất một chữ cái, không quá 4 chữ số.");
        }
        return nickname;
    }

    private static boolean isNumeric(int codePoint) {
        int type = Character.getType(codePoint);
        return type == Character.DECIMAL_DIGIT_NUMBER || type == Character.LETTER_NUMBER || type == Character.OTHER_NUMBER;
    }

    private CenterLookup.LearningSettings settings(UUID centerId) {
        return centers.learningSettings(centerId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm."));
    }

    private static LocalDate weekStart(LocalDate day) {
        return day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }
}
