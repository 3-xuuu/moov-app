package com.moovpark.moovapp.arena.internal;

import com.moovpark.moovapp.code.StudentEnrollments;
import com.moovpark.moovapp.content.PublishedCourses;
import com.moovpark.moovapp.learning.EnergyGrants;
import com.moovpark.moovapp.learning.StudentAttempts;
import com.moovpark.moovapp.learning.StudentCards;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Đấu thực hành: hai em cùng khoá nhận CÙNG MỘT bài dự án (Sân khấu Khối, Sân khấu Bé, Xưởng App) và đua trong số phút theo LOẠI bài ({@code arena.practice_minutes_stage}, {@code _jr}, {@code _app}: dựng một dự án thật cần nhiều thời gian hơn một con số chung). Mỗi em làm bài ở trình dựng quen thuộc và
 * nộp như bài thường; trận chỉ ĐỌC các lần nộp từ lúc bắt đầu ({@link StudentAttempts#bestSince}) rồi so: nhiều tiêu chí rubric đạt hơn thắng, bằng nhau thì ai đạt sớm hơn thắng, cả hai 0 là hoà.
 * Có ai đạt đủ mọi tiêu chí thì trận chốt ngay (người kia không thể hơn một em đã đạt tối đa và đạt trước).
 *
 * <p>Không có tiến trình nền: trận quá giờ được chốt lúc có người hỏi (mọi lời gọi qua {@link #settle}, đúng một lời gọi thắng câu UPDATE chốt nên thưởng chỉ phát một lần). Trận giao hữu về
 * điểm hạng (không đổi hạng); thưởng năng lượng chỉ khi người thắng thật sự có tiến độ, đi qua {@link EnergyGrants} nên chịu trần mỗi ngày của Đấu trường.</p>
 */
@Service
class PracticeDuels {

    /** Ba loại bài dự án; đề thi không có (dự án trong đề đã có luật phòng thi riêng). */
    static final Set<String> TYPES = Set.of("BLOCK_STAGE", "BLOCK_JR", "APP_BUILDER");
    private static final String ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
    private static final int MAX_COURSES = 20;
    private static final int MAX_TASKS = 100;
    private static final int CODE_TRIES = 5;
    private static final double FULL = 1.0 - 1e-9;

    record PracticeTask(UUID courseId, String courseTitle, UUID lessonId, String lessonTitle, UUID activityId, String title, String type) {
    }

    record PracticeTasks(List<PracticeTask> tasks) {
    }

    /** @param percent phần trăm tiêu chí rubric đạt tốt nhất từ lúc trận bắt đầu (0 nếu chưa nộp) */
    record PracticePlayer(String nickname, int level, StudentCards.Look look, int percent) {
    }

    /**
     * @param role CREATOR hoặc OPPONENT (vai của người xem); @param status WAITING (chờ bạn nhập mã), RUNNING, DONE; @param other null khi chưa có bạn;
     * @param result chỉ khi DONE: WIN, LOSE, DRAW; @param energy năng lượng em nhận được (0 nếu không thắng, hoà hay chạm trần ngày)
     */
    record PracticeDuelView(String role, String code, String status, PracticeTask task, Instant endsAt, long remainingSeconds, long waitExpiresInSeconds, PracticePlayer me, PracticePlayer other,
                            String result, int energy) {
    }

    /** @param duel null khi em không có trận nào */
    record PracticeState(PracticeDuelView duel) {
    }

    /** Hai kết quả tốt nhất (mỗi em) tính một lần cho một lời gọi. */
    private record Bests(Optional<StudentAttempts.BestSince> creator, Optional<StudentAttempts.BestSince> opponent) {
        double creatorFraction() {
            return creator.map(StudentAttempts.BestSince::fraction).orElse(0.0);
        }

        double opponentFraction() {
            return opponent.map(StudentAttempts.BestSince::fraction).orElse(0.0);
        }
    }

    private final PracticeDuelStore store;
    private final ArenaService arena;
    private final PublishedCourses courses;
    private final StudentEnrollments enrollments;
    private final StudentAttempts attempts;
    private final StudentCards cards;
    private final EnergyGrants grants;
    private final PlatformSettings settings;
    private final RateLimiter limiter;
    private final SecureRandom random = new SecureRandom();

    PracticeDuels(PracticeDuelStore store, ArenaService arena, PublishedCourses courses, StudentEnrollments enrollments, StudentAttempts attempts, StudentCards cards, EnergyGrants grants,
                  PlatformSettings settings, RateLimiter limiter) {
        this.store = store;
        this.arena = arena;
        this.courses = courses;
        this.enrollments = enrollments;
        this.attempts = attempts;
        this.cards = cards;
        this.grants = grants;
        this.settings = settings;
        this.limiter = limiter;
    }

    /** Các bài dự án em có thể chọn để đấu: bài thường (không phải đề thi) của các khoá em còn hạn học. */
    @Transactional(readOnly = true)
    PracticeTasks tasks(UUID studentId, UUID centerId) {
        List<PracticeTask> out = new ArrayList<>();
        Instant now = Instant.now();
        int scanned = 0;
        for (StudentEnrollments.Entitlement entitlement : enrollments.list(studentId, centerId)) {
            if (!entitlement.activeAt(now) || scanned++ >= MAX_COURSES) {
                continue;
            }
            courses.outline(centerId, entitlement.courseId()).ifPresent(outline -> collect(outline, out));
            if (out.size() >= MAX_TASKS) {
                break;
            }
        }
        return new PracticeTasks(out.size() > MAX_TASKS ? out.subList(0, MAX_TASKS) : out);
    }

    private static void collect(PublishedCourses.Outline outline, List<PracticeTask> out) {
        for (PublishedCourses.ModuleOutline module : outline.modules()) {
            for (PublishedCourses.LessonOutline lesson : module.lessons()) {
                if ("EXAM".equals(lesson.kind())) {
                    continue;
                }
                for (PublishedCourses.ActivityOutline activity : lesson.activities()) {
                    if (TYPES.contains(activity.type())) {
                        out.add(new PracticeTask(outline.courseId(), outline.title(), lesson.id(), lesson.title(), activity.id(), activity.title(), activity.type()));
                    }
                }
            }
        }
    }

    /**
     * Tạo trận chờ bạn. Trận chờ cũ của em bị huỷ. Em đang trong một trận đang chạy thì không tạo thêm.
     *
     * @throws ApiException các lỗi của {@link ArenaService#requireEligible}; 404 {@code PRACTICE_TASK_NOT_FOUND}; 409 {@code PRACTICE_IN_PROGRESS}
     */
    @Transactional
    PracticeState create(UUID studentId, UUID centerId, UUID courseId, UUID activityId) {
        arena.requireEligible(studentId, centerId,
                () -> limiter.check(RateLimiter.key("arena-practice-create", studentId + ":" + centerId), settings.getInt("arena.practice_creates_per_hour"), Duration.ofHours(1)));
        settleOpen(studentId, centerId);
        if (store.hasOpen(centerId, studentId)) {
            throw new ApiException(HttpStatus.CONFLICT, "PRACTICE_IN_PROGRESS", "Em đang trong một trận đấu thực hành.");
        }
        PracticeTask task = tasks(studentId, centerId).tasks().stream().filter(t -> t.courseId().equals(courseId) && t.activityId().equals(activityId)).findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "PRACTICE_TASK_NOT_FOUND", "Không tìm thấy bài thực hành này trong các khoá của em."));
        store.cancelWaiting(studentId);
        for (int i = 0; i < CODE_TRIES; i++) {
            Optional<PracticeDuelStore.Row> row;
            try {
                row = store.insert(centerId, newCode(), task.courseId(), task.lessonId(), task.activityId(), task.title(), task.type(), studentId, settings.getInt("arena.practice_wait_minutes"));
            } catch (DuplicateKeyException e) {
                // Bấm đúp tạo hai trận chờ: trận chờ cũ đã huỷ ở trên, nên đây là lời gọi song song; trả trạng thái hiện tại.
                return current(studentId, centerId);
            }
            if (row.isPresent()) {
                return state(row.get(), studentId, null);
            }
        }
        throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "PRACTICE_BUSY", "Chưa tạo được mã trận. Em thử lại nhé.");
    }

    /**
     * Vào trận của bạn bằng mã; trận chạy ngay. Mọi lý do mã không dùng được (sai, hết hạn, trung tâm khác, em chưa học khoá đó) là cùng một lỗi, để không dò được mã.
     *
     * @throws ApiException 404 {@code PRACTICE_CODE_INVALID}; 409 {@code PRACTICE_IN_PROGRESS}
     */
    @Transactional
    PracticeState join(UUID studentId, UUID centerId, String rawCode) {
        limiter.check(RateLimiter.key("arena-practice-join", studentId.toString()), settings.getInt("arena.challenge_joins_per_minute"), Duration.ofMinutes(1));
        arena.requireEligible(studentId, centerId, () -> { });
        settleOpen(studentId, centerId);
        if (store.hasOpen(centerId, studentId)) {
            throw new ApiException(HttpStatus.CONFLICT, "PRACTICE_IN_PROGRESS", "Em đang trong một trận đấu thực hành.");
        }
        String code = rawCode.strip().toUpperCase(Locale.ROOT);
        PracticeDuelStore.Row row = store.claim(centerId, code, studentId, settings.getInt("arena.practice_minutes_stage"), settings.getInt("arena.practice_minutes_jr"), settings.getInt("arena.practice_minutes_app")).orElseThrow(PracticeDuels::invalidCode);
        // Em chưa học khoá của bài thì không đấu được: ném lỗi làm transaction rollback, câu chiếm không giữ lại và trận vẫn chờ bạn khác.
        Instant now = Instant.now();
        if (enrollments.find(studentId, centerId, row.courseId()).filter(e -> e.activeAt(now)).isEmpty()) {
            throw invalidCode();
        }
        store.cancelWaiting(studentId);
        return state(row, studentId, null);
    }

    /** Trận hiện tại của em (chờ bạn, đang chạy, hay vừa xong), hoặc rỗng. Trận quá giờ hay đã có người đạt đủ thì được chốt ở đây. Máy khách hỏi mỗi giây. */
    @Transactional
    PracticeState current(UUID studentId, UUID centerId) {
        PracticeDuelStore.Row row = store.current(centerId, studentId, settings.getInt("arena.practice_result_minutes")).orElse(null);
        if (row == null) {
            return new PracticeState(null);
        }
        Bests bests = null;
        if ("RUNNING".equals(row.status())) {
            bests = bests(row);
            PracticeDuelStore.Row settled = settle(row, bests);
            if (settled != row) {
                row = settled;
                bests = null;
            }
        }
        return state(row, studentId, bests);
    }

    /** Em rời trận đang chờ bạn (huỷ). Trận đang chạy không rời được: nó tự kết thúc. */
    @Transactional
    PracticeState leave(UUID studentId, UUID centerId) {
        store.cancelWaiting(studentId);
        return current(studentId, centerId);
    }

    /** Chốt trận đang chạy của em nếu đã tới lúc, để em tạo hay vào trận mới. */
    private void settleOpen(UUID studentId, UUID centerId) {
        store.current(centerId, studentId, 1).filter(row -> "RUNNING".equals(row.status())).ifPresent(row -> settle(row, bests(row)));
    }

    private Bests bests(PracticeDuelStore.Row row) {
        return new Bests(attempts.bestSince(row.creatorId(), row.centerId(), row.activityId(), row.startedAt()), attempts.bestSince(row.opponentId(), row.centerId(), row.activityId(), row.startedAt()));
    }

    /** Chốt nếu hết giờ hay có người đạt đủ; trả dòng đã chốt, hoặc chính {@code row} khi chưa tới lúc (hay người khác đã chốt trước: đọc lại dòng). */
    private PracticeDuelStore.Row settle(PracticeDuelStore.Row row, Bests bests) {
        boolean full = bests.creatorFraction() >= FULL || bests.opponentFraction() >= FULL;
        if (!full && Instant.now().isBefore(row.endsAt())) {
            return row;
        }
        UUID winner = winner(row, bests);
        if (store.finish(row.id(), bests.creatorFraction(), bests.opponentFraction(), winner)) {
            reward(row, bests, winner);
        }
        return store.find(row.id()).orElse(row);
    }

    private static UUID winner(PracticeDuelStore.Row row, Bests bests) {
        double a = bests.creatorFraction();
        double b = bests.opponentFraction();
        if (a > b + 1e-9) {
            return row.creatorId();
        }
        if (b > a + 1e-9) {
            return row.opponentId();
        }
        if (a <= 0 || bests.creator().isEmpty() || bests.opponent().isEmpty()) {
            return null;
        }
        Instant at = bests.creator().get().at();
        Instant bt = bests.opponent().get().at();
        return at.isBefore(bt) ? row.creatorId() : bt.isBefore(at) ? row.opponentId() : null;
    }

    /** Thắng thì năng lượng thắng, hoà (có tiến độ) thì năng lượng hoà cho cả hai, chỉ khi có tiến độ thật; chạm trần ngày thì {@link EnergyGrants} cộng ít hơn hay không cộng. */
    private void reward(PracticeDuelStore.Row row, Bests bests, UUID winner) {
        int win = settings.getInt("arena.practice_energy_win");
        int draw = settings.getInt("arena.practice_energy_draw");
        int cap = settings.getInt("arena.energy_daily_cap");
        boolean progress = Math.max(bests.creatorFraction(), bests.opponentFraction()) > 0;
        if (!progress) {
            return;
        }
        int creator = grant(row, row.creatorId(), winner == null ? draw : winner.equals(row.creatorId()) ? win : 0, cap);
        int opponent = grant(row, row.opponentId(), winner == null ? draw : winner.equals(row.opponentId()) ? win : 0, cap);
        store.setEnergy(row.id(), creator, opponent);
    }

    private int grant(PracticeDuelStore.Row row, UUID studentId, int energy, int cap) {
        return energy <= 0 ? 0 : grants.grantCapped(studentId, row.centerId(), EnergyGrants.Source.ARENA, "practice:" + row.id() + ":" + studentId, energy, cap);
    }

    private PracticeState state(PracticeDuelStore.Row row, UUID studentId, Bests liveBests) {
        boolean creator = row.creatorId().equals(studentId);
        UUID otherId = row.otherOf(studentId);
        Map<UUID, StudentCards.Card> byId = cards.cards(row.centerId(), otherId == null ? Set.of(studentId) : Set.of(studentId, otherId));
        Bests bests = liveBests;
        int myPercent;
        int otherPercent;
        if ("DONE".equals(row.status())) {
            myPercent = percent(creator ? row.creatorFraction() : row.opponentFraction());
            otherPercent = percent(creator ? row.opponentFraction() : row.creatorFraction());
        } else if ("RUNNING".equals(row.status())) {
            if (bests == null) {
                bests = bests(row);
            }
            myPercent = percent(creator ? bests.creatorFraction() : bests.opponentFraction());
            otherPercent = percent(creator ? bests.opponentFraction() : bests.creatorFraction());
        } else {
            myPercent = 0;
            otherPercent = 0;
        }
        Instant now = Instant.now();
        long remaining = row.endsAt() == null ? 0 : Math.max(0, Duration.between(now, row.endsAt()).toSeconds());
        long waitLeft = "WAITING".equals(row.status()) ? Math.max(0, Duration.between(now, row.expiresAt()).toSeconds()) : 0;
        String result = null;
        int energy = 0;
        if ("DONE".equals(row.status())) {
            result = row.winnerId() == null ? "DRAW" : row.winnerId().equals(studentId) ? "WIN" : "LOSE";
            energy = creator ? row.creatorEnergy() : row.opponentEnergy();
        }
        PracticeTask task = new PracticeTask(row.courseId(), null, row.lessonId(), null, row.activityId(), row.taskTitle(), row.taskType());
        return new PracticeState(new PracticeDuelView(creator ? "CREATOR" : "OPPONENT", row.code(), row.status(), task, row.endsAt(), remaining, waitLeft, player(byId.get(studentId), myPercent),
                otherId == null ? null : player(byId.get(otherId), otherPercent), result, energy));
    }

    private static PracticePlayer player(StudentCards.Card card, int percent) {
        return new PracticePlayer(card == null ? null : card.nickname(), card == null ? 1 : card.level(), card == null ? StudentCards.Look.NONE : card.look(), percent);
    }

    private static int percent(Double fraction) {
        return fraction == null ? 0 : (int) Math.round(Math.max(0, Math.min(1, fraction)) * 100);
    }

    private static ApiException invalidCode() {
        return new ApiException(HttpStatus.NOT_FOUND, "PRACTICE_CODE_INVALID", "Mã không đúng, đã hết hạn, hoặc em chưa học khoá của bài này.");
    }

    private String newCode() {
        StringBuilder code = new StringBuilder();
        for (int i = 0; i < 6; i++) {
            code.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        return code.toString();
    }
}
