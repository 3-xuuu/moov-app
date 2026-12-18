package com.moovpark.moovapp.arena.internal;

import com.moovpark.moovapp.learning.StudentCards;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Trạng thái MỘT trận Đấu trường đang chạy, trong RAM (B22). Logic thuần: đồng hồ do người gọi đưa vào ({@code now}, nano giây của {@code System.nanoTime}), không gọi DB,
 * không gửi mạng; {@link ArenaEngine} lo ghép trận, đồng hồ thật, SSE và lưu kết quả.
 *
 * <p>Vòng đời: COUNTDOWN (đếm ngược để các em kịp nối luồng) rồi với mỗi câu QUESTION (có hạn) và REVEAL (xem đáp án), cuối cùng DONE. Câu đóng khi hết giờ HOẶC khi mọi em
 * đã trả lời. Mốc câu kế tiếp tính từ mốc đã LÊN LỊCH (không phải từ lúc ticker kịp chạy), nên ticker chậm vài chục mili giây không làm lệch cả trận.</p>
 *
 * <p>Mọi phương thức public đều {@code synchronized}: ticker, các request trả lời và các lượt kết nối SSE chạy trên nhiều luồng. Hạn trả lời tính theo đồng hồ của server;
 * câu trả lời sau hạn bị từ chối. ĐÁP ÁN chỉ đi vào ảnh chụp khi câu đã đóng ({@link #snapshot}): trước đó không trường nào của ảnh chụp mang đáp án hay kết quả đúng sai
 * của ai (kể cả điểm của người kia chỉ đổi lúc câu đóng, để không đoán được "họ vừa trả lời đúng").</p>
 */
final class LiveMatch {

    enum Mode {
        DUEL(2), GROUP(4);

        final int size;

        Mode(int size) {
            this.size = size;
        }
    }

    enum Phase {
        COUNTDOWN, QUESTION, REVEAL, DONE
    }

    /**
     * Một câu của trận, ĐÃ XÁO. Mọi loại câu trả lời bằng MỘT số nguyên {@code answer} và chấm bằng {@code answer == correct}:
     * <ul>
     * <li>{@code CHOICE}: {@code options} đúng 4 lựa chọn, {@code answer} và {@code correct} là chỉ số lựa chọn (0 đến 3).</li>
     * <li>{@code ORDER}, {@code MATCH}, {@code FILL}: {@code options} là kho các mục đã xáo (mã 0 đến n-1), {@code slots} là số ô trả lời (ORDER: n vị trí; MATCH: n vế trái; FILL: số chỗ trống);
     * em chọn mã mục cho từng ô, {@code answer} = tổng (mã ô i) nhân n mũ i (xem {@link AnswerCode}); {@code lefts} là vế trái của MATCH (theo thứ tự hiển thị).</li>
     * </ul>
     */
    record Question(String prompt, List<String> options, int correct, String kind, List<String> lefts, int slots) {
        Question(String prompt, List<String> options, int correct) {
            this(prompt, options, correct, "CHOICE", null, 1);
        }

        /** Số câu trả lời hợp lệ: câu trả lời nằm trong [0, answerSpace). */
        int answerSpace() {
            return AnswerCode.space(options.size(), slots);
        }
    }

    /** @param questionNanos thời gian một câu; @param speedMax điểm thưởng tối đa theo phần thời gian còn lại; @param comboStreak số câu đúng liền nhau để bắt đầu có combo */
    record Rules(long questionNanos, long countdownNanos, long revealNanos, int pointsCorrect, int speedMax, int comboStreak, int comboBonus, int tierPoints) {
    }

    /** Một người chơi lúc ghép xong. {@code seat} là thứ tự trong trận (0 trở đi). */
    record Seat(UUID studentId, String nickname, int level, int ratingBefore, StudentCards.Look look) {
        Seat(UUID studentId, String nickname, int level, int ratingBefore) {
            this(studentId, nickname, level, ratingBefore, StudentCards.Look.NONE);
        }
    }

    /** Kết quả lưu của một em: điểm hạng sau trận (đã tính sàn 0) và năng lượng thật sự cộng. */
    record Saved(int ratingAfter, int energy) {
    }

    // ── Ảnh chụp gửi cho máy khách (không có id học sinh: bạn chơi chỉ thấy biệt danh, cấp, bậc) ──────────────────────────────────

    record ArenaOptionView(int id, String text) {
    }

    /** @param myChoice lựa chọn của CHÍNH người xem (null nếu chưa trả lời); người khác không bao giờ thấy lựa chọn của nhau trước khi câu đóng */
    record ArenaQuestionView(int no, String prompt, List<ArenaOptionView> options, Integer myChoice, String kind, List<String> lefts, int slots) {
    }

    record ArenaTierView(String key, int division) {
    }

    record ArenaPlayerView(String nickname, int level, ArenaTierView tier, int score, int streak, boolean answered, boolean me, StudentCards.Look look) {
    }

    /** @param fired em đúng và nhanh nhất câu này ("bắn"); UI vẽ thành lượt */
    record ArenaAnswerView(String nickname, Integer optionId, boolean correct, boolean fired, int points) {
    }

    record ArenaReveal(int correctOptionId, List<ArenaAnswerView> answers) {
    }

    /** @param ratingDelta, energy null cho tới khi kết quả được lưu ({@code saved}) */
    record ArenaResultRow(String nickname, int placement, String result, int score, int correctCount, Integer ratingDelta, ArenaTierView tier, Integer energy, boolean me, StudentCards.Look look) {
    }

    /**
     * @param saveFailed kết quả không lưu được (lỗi DB): không có điểm hạng hay thưởng, máy khách thôi chờ "đang lưu"; @param noContest không em nào ghi được điểm (không ai trả lời hoặc chỉ trả lời sai): trận không có tác dụng (không điểm hạng, không năng lượng); @param ranked false là trận giao hữu (thách đấu bằng mã):
     * không đổi điểm hạng, không thưởng năng lượng
     */
    record ArenaResult(boolean saved, boolean saveFailed, boolean noContest, boolean ranked, List<ArenaResultRow> rows) {
    }

    /**
     * @param seq tăng sau mỗi lần đổi: máy khách bỏ ảnh có seq cũ hơn ảnh đã nhận; @param questionNo câu hiện tại (1 trở đi), 0 khi đang đếm ngược
     * @param phaseEndsInMs thời gian còn lại của giai đoạn hiện tại tại lúc chụp (đo bằng đồng hồ server, máy khách đếm tiếp từ lúc nhận); @param questionMs thời gian mỗi câu
     */
    record ArenaSnapshot(long seq, String matchId, String mode, String phase, int questionNo, int totalQuestions, long questionMs, long phaseEndsInMs, ArenaQuestionView question,
                    List<ArenaPlayerView> players, ArenaReveal reveal, ArenaResult result) {
    }

    /** Lỗi một lượt trả lời bị từ chối: mã và trạng thái theo {@link ApiException}. */
    private static ApiException reject(HttpStatus status, String code, String message) {
        return new ApiException(status, code, message);
    }

    private static final class Player {
        final Seat seat;
        final int index;
        int score;
        int correct;
        int streak;
        int[] choice;
        long[] answeredAt;
        int[] order;
        int[] points;
        boolean[] right;
        boolean[] fired;
        int placement;
        String result;
        int ratingDelta;
        int ratingAfter;
        int energy;

        Player(Seat seat, int index, int questions) {
            this.seat = seat;
            this.index = index;
            this.choice = new int[questions];
            Arrays.fill(choice, -1);
            this.answeredAt = new long[questions];
            this.order = new int[questions];
            this.points = new int[questions];
            this.right = new boolean[questions];
            this.fired = new boolean[questions];
        }
    }

    private final UUID id;
    private final Mode mode;
    private final boolean ranked;
    private final List<Question> questions;
    private final List<Player> players = new ArrayList<>();
    private final Rules rules;

    private Phase phase = Phase.COUNTDOWN;
    private int questionIndex = -1;
    private long phaseEnd;
    private long questionEnd;
    private long seq = 1;
    private int answerCounter;
    private boolean saved;
    private boolean saveFailed;
    private long finishedAt;

    /** @param ranked false là trận giao hữu: kết quả được ghi nhưng không đổi điểm hạng và không thưởng năng lượng */
    LiveMatch(UUID id, Mode mode, boolean ranked, List<Question> questions, List<Seat> seats, Rules rules, long now) {
        this.id = id;
        this.mode = mode;
        this.ranked = ranked;
        this.questions = List.copyOf(questions);
        this.rules = rules;
        for (int i = 0; i < seats.size(); i++) {
            players.add(new Player(seats.get(i), i, questions.size()));
        }
        this.phaseEnd = now + rules.countdownNanos();
        if (rules.countdownNanos() <= 0) {
            startQuestion(0, now);
        }
    }

    UUID id() {
        return id;
    }

    synchronized boolean isDone() {
        return phase == Phase.DONE;
    }

    synchronized boolean hasPlayer(UUID studentId) {
        return find(studentId) != null;
    }

    synchronized List<UUID> studentIds() {
        return players.stream().map(p -> p.seat.studentId()).toList();
    }

    /** Mốc (nano giây) trận xong; chỉ có nghĩa khi {@link #isDone}. */
    synchronized long finishedAt() {
        return finishedAt;
    }

    /**
     * Làm các bước đã tới hạn: hết đếm ngược, hết giờ câu, hết giờ xem đáp án. Có thể làm nhiều bước một lần nếu ticker chậm.
     *
     * @return true nếu trạng thái đã đổi (cần gửi ảnh chụp mới)
     */
    synchronized boolean advance(long now) {
        boolean changed = false;
        while (phase != Phase.DONE && now - phaseEnd >= 0) {
            switch (phase) {
                case COUNTDOWN -> startQuestion(0, phaseEnd);
                case QUESTION -> closeQuestion(phaseEnd);
                case REVEAL -> {
                    if (questionIndex == questions.size() - 1) {
                        finish(phaseEnd);
                    } else {
                        startQuestion(questionIndex + 1, phaseEnd);
                    }
                }
                default -> throw new IllegalStateException(phase.name());
            }
            changed = true;
        }
        if (changed) {
            seq++;
        }
        return changed;
    }

    /**
     * Ghi câu trả lời của một em. Từ chối khi: lựa chọn âm hay ngoài khoảng của loại câu đang mở (400 {@code ARENA_OPTION_INVALID}); câu chưa mở (409 {@code ARENA_QUESTION_NOT_OPEN}); câu đã đóng, quá hạn
     * hoặc trận đã xong (409 {@code ARENA_ANSWER_LATE}); em đã trả lời câu này (409 {@code ARENA_ALREADY_ANSWERED}). Hạn là đồng hồ của server: tới đúng hạn là đã quá.
     */
    synchronized void answer(UUID studentId, int questionNo, int option, long now) {
        Player player = find(studentId);
        if (player == null) {
            throw new IllegalArgumentException("Không phải người chơi của trận này.");
        }
        if (option < 0) {
            throw reject(HttpStatus.BAD_REQUEST, "ARENA_OPTION_INVALID", "Lựa chọn không hợp lệ.");
        }
        int current = questionIndex + 1;
        if (phase == Phase.DONE || questionNo < current || (phase == Phase.REVEAL && questionNo == current)) {
            throw reject(HttpStatus.CONFLICT, "ARENA_ANSWER_LATE", "Câu này đã đóng.");
        }
        if (phase == Phase.COUNTDOWN || questionNo != current) {
            throw reject(HttpStatus.CONFLICT, "ARENA_QUESTION_NOT_OPEN", "Câu này chưa mở.");
        }
        if (now - questionEnd >= 0) {
            // Ticker chưa kịp đóng câu nhưng hạn đã qua: câu trả lời này vẫn là trễ.
            throw reject(HttpStatus.CONFLICT, "ARENA_ANSWER_LATE", "Câu này đã đóng.");
        }
        if (player.choice[questionIndex] != -1) {
            throw reject(HttpStatus.CONFLICT, "ARENA_ALREADY_ANSWERED", "Em đã trả lời câu này rồi.");
        }
        // Khoảng hợp lệ theo loại của CÂU ĐANG MỞ (trắc nghiệm 0 đến 3; ORDER, MATCH, FILL là n mũ số ô).
        if (option >= questions.get(questionIndex).answerSpace()) {
            throw reject(HttpStatus.BAD_REQUEST, "ARENA_OPTION_INVALID", "Lựa chọn không hợp lệ.");
        }
        player.choice[questionIndex] = option;
        player.answeredAt[questionIndex] = now;
        player.order[questionIndex] = answerCounter++;
        if (players.stream().allMatch(p -> p.choice[questionIndex] != -1)) {
            closeQuestion(now);
        }
        seq++;
    }

    /** Ghi kết quả đã lưu (điểm hạng sau trận, năng lượng) để ảnh chụp cuối có số thật. */
    synchronized void applySaved(Map<UUID, Saved> savedByStudent) {
        for (Player player : players) {
            Saved result = savedByStudent.get(player.seat.studentId());
            if (result != null) {
                player.ratingAfter = result.ratingAfter();
                player.energy = result.energy();
                player.ratingDelta = result.ratingAfter() - player.seat.ratingBefore();
            }
        }
        saved = true;
        seq++;
    }

    /** Kết quả không lưu được: ảnh chụp cuối báo {@code saveFailed} để máy khách thôi chờ "đang lưu". */
    synchronized void markSaveFailed() {
        saveFailed = true;
        seq++;
    }

    /** Điểm cuối và hạng của từng em, theo thứ tự ghế. Chỉ có nghĩa khi trận đã xong. */
    synchronized List<Standing> standings() {
        List<Standing> list = new ArrayList<>();
        for (Player player : players) {
            list.add(new Standing(player.seat.studentId(), player.seat.ratingBefore(), player.score, player.correct, answered(player), player.placement, player.result));
        }
        return list;
    }

    /** @param answered số câu em đã trả lời (0 là em bỏ cả trận: không được thưởng năng lượng) */
    record Standing(UUID studentId, int ratingBefore, int score, int correct, int answered, int placement, String result) {
    }

    /**
     * Không em nào trả lời câu nào (cả hai cùng bỏ trận): trận hoà 0 đến 0 sẽ cộng điểm hạng và năng lượng cho người không chơi, nên coi như không có trận. Chỉ có nghĩa
     * khi trận đã xong.
     */
    synchronized boolean noContest() {
        return noContestLocked();
    }

    private boolean noContestLocked() {
        // Không em nào ghi được điểm: không ai trả lời, hoặc chỉ trả lời sai. Nếu chỉ xét "không ai trả lời", một em trả lời sai một câu còn em kia bỏ trận sẽ thành HOÀ 0-0 và cả hai
        // được điểm hạng (phần chia của hạng chung), nên hai tài khoản cày được.
        return phase == Phase.DONE && players.stream().allMatch(player -> player.score == 0);
    }

    private int answered(Player player) {
        int count = 0;
        for (int choice : player.choice) {
            if (choice != -1) {
                count++;
            }
        }
        return count;
    }

    /** Ảnh chụp trạng thái cho một người xem. {@code now} là đồng hồ server lúc chụp (để tính thời gian còn lại). */
    synchronized ArenaSnapshot snapshot(UUID viewer, long now) {
        int current = questionIndex + 1;
        boolean open = phase == Phase.QUESTION;
        ArenaQuestionView question = null;
        if (phase == Phase.QUESTION || phase == Phase.REVEAL) {
            Question q = questions.get(questionIndex);
            List<ArenaOptionView> options = new ArrayList<>();
            for (int i = 0; i < q.options().size(); i++) {
                options.add(new ArenaOptionView(i, q.options().get(i)));
            }
            Player me = find(viewer);
            int mine = me == null ? -1 : me.choice[questionIndex];
            question = new ArenaQuestionView(current, q.prompt(), options, mine == -1 ? null : mine, q.kind(), q.lefts(), q.slots());
        }
        List<ArenaPlayerView> views = new ArrayList<>();
        for (Player player : players) {
            boolean answered = (open || phase == Phase.REVEAL) && player.choice[questionIndex] != -1;
            int rating = phase == Phase.DONE && saved ? player.ratingAfter : player.seat.ratingBefore();
            views.add(new ArenaPlayerView(player.seat.nickname(), player.seat.level(), tier(rating), player.score, player.streak, answered, player.seat.studentId().equals(viewer), player.seat.look()));
        }
        ArenaReveal reveal = null;
        if (phase == Phase.REVEAL || phase == Phase.DONE) {
            int last = questionIndex;
            List<ArenaAnswerView> answers = new ArrayList<>();
            for (Player player : players) {
                int chosen = player.choice[last];
                answers.add(new ArenaAnswerView(player.seat.nickname(), chosen == -1 ? null : chosen, player.right[last], player.fired[last], player.points[last]));
            }
            reveal = new ArenaReveal(questions.get(last).correct(), answers);
        }
        ArenaResult result = null;
        if (phase == Phase.DONE) {
            List<ArenaResultRow> rows = new ArrayList<>();
            players.stream().sorted(Comparator.comparingInt((Player p) -> p.placement).thenComparingInt(p -> p.index)).forEach(player -> rows.add(new ArenaResultRow(player.seat.nickname(),
                    player.placement, player.result, player.score, player.correct, saved ? player.ratingDelta : null, tier(saved ? player.ratingAfter : player.seat.ratingBefore()),
                    saved ? player.energy : null, player.seat.studentId().equals(viewer), player.seat.look())));
            result = new ArenaResult(saved, saveFailed, noContestLocked(), ranked, rows);
        }
        long endsIn = phase == Phase.DONE ? 0 : Math.max(0, (phaseEnd - now) / 1_000_000);
        return new ArenaSnapshot(seq, id.toString(), mode.name(), phase.name(), current, questions.size(), rules.questionNanos() / 1_000_000, endsIn, question, views, reveal, result);
    }

    // ── Bước chuyển trạng thái (đã giữ khoá) ────────────────────────────────────────────────────────────────────────────────────

    private void startQuestion(int index, long startAt) {
        phase = Phase.QUESTION;
        questionIndex = index;
        questionEnd = startAt + rules.questionNanos();
        phaseEnd = questionEnd;
    }

    /** Đóng câu hiện tại: tính điểm theo thời điểm trả lời đã ghi, rồi sang REVEAL bắt đầu từ {@code at}. */
    private void closeQuestion(long at) {
        int q = questionIndex;
        Question question = questions.get(q);
        Player fastest = null;
        for (Player player : players) {
            player.right[q] = player.choice[q] == question.correct();
            if (player.right[q] && (fastest == null || player.answeredAt[q] - fastest.answeredAt[q] < 0
                    || (player.answeredAt[q] == fastest.answeredAt[q] && player.order[q] < fastest.order[q]))) {
                fastest = player;
            }
        }
        for (Player player : players) {
            int points = 0;
            if (player.right[q]) {
                long remaining = Math.max(0, questionEnd - player.answeredAt[q]);
                points = rules.pointsCorrect() + (int) (rules.speedMax() * Math.min(remaining, rules.questionNanos()) / rules.questionNanos());
                player.streak++;
                player.correct++;
                if (player.streak >= rules.comboStreak()) {
                    points += rules.comboBonus();
                }
            } else {
                player.streak = 0;
            }
            player.points[q] = points;
            player.score += points;
            player.fired[q] = player == fastest;
        }
        phase = Phase.REVEAL;
        phaseEnd = at + rules.revealNanos();
    }

    private void finish(long at) {
        phase = Phase.DONE;
        finishedAt = at;
        int[] scores = players.stream().mapToInt(p -> p.score).toArray();
        int[] placements = Scoring.placements(scores);
        for (Player player : players) {
            player.placement = placements[player.index];
            player.result = Scoring.result(player.placement, placements);
            player.ratingAfter = player.seat.ratingBefore();
        }
    }

    private ArenaTierView tier(int rating) {
        Tiers tier = Tiers.of(rating, rules.tierPoints());
        return new ArenaTierView(tier.key(), tier.division());
    }

    private Player find(UUID studentId) {
        for (Player player : players) {
            if (player.seat.studentId().equals(studentId)) {
                return player;
            }
        }
        return null;
    }
}
