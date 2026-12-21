package com.moovpark.moovapp.arena.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.code.StudentEnrollments;
import com.moovpark.moovapp.learning.StudentCards;
import com.moovpark.moovapp.learning.StudyLimits;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Cổng vào và các màn đọc của Đấu trường (B22): sảnh, vào hàng chờ, bảng tuần. Việc ghép trận và đồng hồ là của {@link ArenaEngine}.
 *
 * <p>Cổng vào hàng chờ, theo thứ tự: em có khoá ở trung tâm này; hạn mức xếp hàng; giờ ngừng học và giới hạn phút của phụ huynh ({@link StudyLimits}, cùng luật với mở bài học);
 * em đã đặt biệt danh (bạn chơi chỉ thấy biệt danh, cấp, bậc); có mùa hiện tại; chủ đề có thật và đủ câu.</p>
 */
@Service
class ArenaService {

    record ArenaSeasonView(String name, Instant startsAt, Instant endsAt) {
    }

    record ArenaTopicView(String key, String name) {
    }

    record ArenaTierView(String key, int division) {
    }

    /** @param rating điểm hạng; @param tier bậc; @param level cấp của em */
    record ArenaMeView(String nickname, int level, int rating, ArenaTierView tier, int wins, int losses, int draws, StudentCards.Look look) {
    }

    /** @param ranked false là trận giao hữu (thách đấu bằng mã): không đổi điểm hạng, không thưởng năng lượng */
    record ArenaRecentView(UUID matchId, String topicKey, String topicName, String mode, boolean ranked, int placement, String result, int score, int ratingDelta, int energy, Instant finishedAt) {
    }

    record ArenaQueueView(String state, UUID matchId, long waitedSeconds) {
    }

    /**
     * @param season null khi chưa có mùa (không xếp hàng được); @param me null khi em chưa đặt biệt danh; @param tierPoints độ rộng một bậc con (để vẽ thanh lên bậc);
     * @param questionsPerMatch, questionSeconds luật trận hiển thị ở sảnh
     */
    record ArenaLobbyView(ArenaSeasonView season, ArenaMeView me, List<ArenaTopicView> topics, ArenaQueueView queue, List<ArenaRecentView> recent, int tierPoints, int questionsPerMatch,
                          int questionSeconds) {
    }

    record ArenaBoardEntry(int rank, String nickname, int level, long points, long wins, long played, boolean me, StudentCards.Look look) {
    }

    /**
     * @param enabled false khi trung tâm tắt bảng xếp hạng (cùng cờ với bảng XP tuần)
     * @param scope {@code week}, {@code month} hay {@code season}; ở {@code season} mỗi dòng {@code points} là điểm hạng hiện có trong mùa, còn lại là điểm hạng kiếm được trong kỳ (tên chung vì cùng một cột trên bảng; đọc theo {@code scope})
     * @param periodStart ngày đầu của kỳ (thứ Hai, mùng 1, ngày bắt đầu mùa; theo múi giờ trung tâm)
     */
    record ArenaBoardView(boolean enabled, LocalDate weekStart, List<ArenaBoardEntry> entries, String scope, LocalDate periodStart) {
    }

    /** Số dòng lấy dư cho mỗi dòng của bảng: em ẩn hoặc chưa có biệt danh bị lọc sau khi đã cắt theo điểm. */
    private static final int BOARD_OVERFETCH = 5;

    /** Em đã qua cổng chơi: thẻ tên, mùa hiện tại và điểm hạng của em trong mùa đó. */
    record Eligible(StudentCards.Card card, ArenaStore.Season season, int rating) {
    }

    private final ArenaStore store;
    private final ArenaChallengeStore challenges;
    private final ArenaEngine engine;
    private final StudentEnrollments enrollments;
    private final StudentCards cards;
    private final StudyLimits studyLimits;
    private final CenterLookup centers;
    private final RateLimiter limiter;
    private final PlatformSettings settings;

    ArenaService(ArenaStore store, ArenaChallengeStore challenges, ArenaEngine engine, StudentEnrollments enrollments, StudentCards cards, StudyLimits studyLimits, CenterLookup centers, RateLimiter limiter,
                 PlatformSettings settings) {
        this.store = store;
        this.challenges = challenges;
        this.engine = engine;
        this.enrollments = enrollments;
        this.cards = cards;
        this.studyLimits = studyLimits;
        this.centers = centers;
        this.limiter = limiter;
        this.settings = settings;
    }

    ArenaLobbyView lobby(UUID studentId, UUID centerId) {
        requireProfile(studentId, centerId);
        ArenaStore.Season season = store.currentSeason().orElse(null);
        StudentCards.Card card = cards.cards(centerId, Set.of(studentId)).get(studentId);
        int tierPoints = settings.getInt("arena.tier_points");
        ArenaMeView me = null;
        if (card != null && card.nickname() != null && season != null) {
            ArenaStore.Standing standing = store.standing(studentId, centerId, season.id());
            Tiers tier = Tiers.of(standing.rating(), tierPoints);
            me = new ArenaMeView(card.nickname(), card.level(), standing.rating(), new ArenaTierView(tier.key(), tier.division()), standing.wins(), standing.losses(), standing.draws(), card.look());
        }
        int needed = settings.getInt("arena.questions_per_match");
        List<ArenaTopicView> topics = store.topics().stream().filter(topic -> topic.playable(needed)).map(topic -> new ArenaTopicView(topic.key(), topic.name())).toList();
        ArenaEngine.QueueState queue = engine.queueState(studentId, centerId);
        List<ArenaRecentView> recent = store.recent(studentId, centerId, settings.getInt("arena.recent_matches")).stream()
                .map(r -> new ArenaRecentView(r.matchId(), r.topicKey(), r.topicName(), r.mode(), r.ranked(), r.placement(), r.result(), r.score(), r.ratingDelta(), r.energy(), r.finishedAt())).toList();
        return new ArenaLobbyView(season == null ? null : new ArenaSeasonView(season.name(), season.startsAt(), season.endsAt()), me, topics,
                new ArenaQueueView(queue.state(), queue.matchId(), queue.waitedSeconds()), recent, tierPoints, needed, settings.getInt("arena.question_seconds"));
    }

    /**
     * Vào hàng chờ.
     *
     * @throws ApiException 404 {@code PROFILE_NOT_FOUND}, 403 {@code ENROLLMENT_EXPIRED}, 429 {@code RATE_LIMITED}, 409 {@code STUDY_CURFEW} và {@code STUDY_LIMIT_REACHED}, 409 {@code NICKNAME_REQUIRED},
     *                      409 {@code ARENA_NO_SEASON}, 404 {@code ARENA_TOPIC_NOT_FOUND}, 409 {@code ARENA_TOPIC_EMPTY}, 400 {@code ARENA_MODE_INVALID}, 409 {@code ARENA_IN_MATCH}, 409 {@code ARENA_IN_CHALLENGE}, 503 {@code ARENA_BUSY}
     */
    ArenaQueueView join(UUID studentId, UUID centerId, String topicKey, String modeName) {
        LiveMatch.Mode mode;
        try {
            mode = LiveMatch.Mode.valueOf(modeName);
        } catch (IllegalArgumentException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "ARENA_MODE_INVALID", "Kiểu trận không hợp lệ.");
        }
        Eligible eligible = requireEligible(studentId, centerId,
                () -> limiter.check(RateLimiter.key("arena-queue", studentId + ":" + centerId), settings.getInt("arena.queue_per_minute"), Duration.ofMinutes(1)));
        ArenaStore.Topic topic = requireTopic(topicKey);
        if (challenges.hasOpen(studentId)) {
            // Đang trong một thách đấu bằng mã: xếp hàng ghép trận cùng lúc sẽ kéo em vào trận khác trước khi bạn kịp bấm sẵn sàng.
            throw new ApiException(HttpStatus.CONFLICT, "ARENA_IN_CHALLENGE", "Em đang trong một thách đấu. Rời thách đấu trước khi xếp hàng ghép trận.");
        }
        ArenaEngine.QueueState state = engine.join(studentId, centerId, topic, mode, eligible.rating(), eligible.card().nickname(), eligible.card().level(), eligible.card().look());
        return new ArenaQueueView(state.state(), state.matchId(), state.waitedSeconds());
    }

    /**
     * Cổng chung để chơi (xếp hàng ghép trận, tạo hay vào thách đấu), theo thứ tự: em có khoá ở trung tâm (404 {@code PROFILE_NOT_FOUND}); còn ít nhất một khoá CÒN HẠN (403
     * {@code ENROLLMENT_EXPIRED}: em hết hạn xem được sảnh và bảng nhưng không chơi, không thì chơi Đấu trường mà không còn trả tiền); {@code limit} (hạn mức của việc đang làm, ném 429
     * {@code RATE_LIMITED}); giờ ngừng học và giới hạn phút của phụ huynh ({@link StudyLimits}); đã đặt biệt danh (409 {@code NICKNAME_REQUIRED}); có mùa hiện tại (409
     * {@code ARENA_NO_SEASON}).
     */
    Eligible requireEligible(UUID studentId, UUID centerId, Runnable limit) {
        requireProfile(studentId, centerId);
        Instant now = Instant.now();
        if (enrollments.list(studentId, centerId).stream().noneMatch(entitlement -> entitlement.activeAt(now))) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ENROLLMENT_EXPIRED", "Khoá học đã hết hạn. Nhập mã mới để học tiếp.");
        }
        limit.run();
        studyLimits.require(studentId, centerId);
        StudentCards.Card card = cards.cards(centerId, Set.of(studentId)).get(studentId);
        if (card == null || card.nickname() == null) {
            throw new ApiException(HttpStatus.CONFLICT, "NICKNAME_REQUIRED", "Em cần đặt biệt danh trước khi vào Đấu trường.");
        }
        ArenaStore.Season season = store.currentSeason().orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "ARENA_NO_SEASON", "Đấu trường đang nghỉ giữa hai mùa."));
        return new Eligible(card, season, store.standing(studentId, centerId, season.id()).rating());
    }

    /** Chủ đề đang bật và đủ câu (404 {@code ARENA_TOPIC_NOT_FOUND}, 409 {@code ARENA_TOPIC_EMPTY}). */
    ArenaStore.Topic requireTopic(String topicKey) {
        ArenaStore.Topic topic = store.topic(topicKey).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ARENA_TOPIC_NOT_FOUND", "Không tìm thấy chủ đề."));
        if (!topic.playable(settings.getInt("arena.questions_per_match"))) {
            throw new ApiException(HttpStatus.CONFLICT, "ARENA_TOPIC_EMPTY", "Chủ đề này chưa đủ câu hỏi.");
        }
        return topic;
    }

    ArenaQueueView leave(UUID studentId, UUID centerId) {
        engine.leave(studentId);
        return queue(studentId, centerId);
    }

    /** Trạng thái hàng chờ của em ở trung tâm này (hàng chờ hay trận ở trung tâm khác không hiện). */
    ArenaQueueView queue(UUID studentId, UUID centerId) {
        ArenaEngine.QueueState state = engine.queueState(studentId, centerId);
        return new ArenaQueueView(state.state(), state.matchId(), state.waitedSeconds());
    }

    /** Ảnh chụp hiện tại của trận cho một em (xem {@link ArenaEngine#snapshot}). */
    LiveMatch.ArenaSnapshot snapshot(UUID studentId, UUID matchId) {
        return engine.snapshot(studentId, matchId);
    }

    /** Mở luồng SSE của trận cho một em (xem {@link ArenaEngine#subscribe}). */
    SseEmitter subscribe(UUID studentId, UUID matchId) {
        return engine.subscribe(studentId, matchId);
    }

    /** Trả lời một câu: hạn mức theo em, rồi {@link ArenaEngine#answer}. */
    void answer(UUID studentId, UUID matchId, int questionNo, int optionId) {
        limiter.check(RateLimiter.key("arena-answer", studentId.toString()), settings.getInt("arena.answers_per_minute"), Duration.ofMinutes(1));
        engine.answer(studentId, matchId, questionNo, optionId);
    }

    /** Bảng tuần của trung tâm: điểm hạng kiếm được trong tuần. Em ẩn khỏi bảng xếp hạng không hiện (trừ chính em), em chưa có biệt danh không hiện. */
    ArenaBoardView board(UUID studentId, UUID centerId, String scope) {
        if (!List.of("week", "month", "season").contains(scope)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "BOARD_SCOPE_INVALID", "Bảng chỉ có week, month hoặc season.");
        }
        CenterLookup.LearningSettings learning = centers.learningSettings(centerId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm."));
        ZoneId zone = learning.zone();
        // Một lần đọc ngày cho cả tuần và tháng: hai lần đọc có thể rơi hai bên nửa đêm (weekStart của hôm qua, periodStart của tháng mới).
        LocalDate today = LocalDate.now(zone);
        LocalDate week = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        if (!learning.leaderboardEnabled()) {
            return new ArenaBoardView(false, week, List.of(), scope, week);
        }
        requireProfile(studentId, centerId);
        int size = settings.getInt("arena.board_size");
        LocalDate start = week;
        List<ArenaStore.WeekRow> rows;
        if ("season".equals(scope)) {
            ArenaStore.Season season = store.currentSeason().orElse(null);
            start = season == null ? week : season.startsAt().atZone(zone).toLocalDate();
            rows = season == null ? List.of() : store.seasonBoard(centerId, season.id(), size * BOARD_OVERFETCH);
        } else {
            LocalDate end = week.plusWeeks(1);
            if ("month".equals(scope)) {
                start = today.withDayOfMonth(1);
                end = start.plusMonths(1);
            }
            rows = store.weekBoard(centerId, start.atStartOfDay(zone).toInstant(), end.atStartOfDay(zone).toInstant(), size * BOARD_OVERFETCH);
        }
        Map<UUID, StudentCards.Card> byStudent = cards.cards(centerId, rows.stream().map(ArenaStore.WeekRow::studentId).collect(Collectors.toSet()));
        List<ArenaBoardEntry> entries = new ArrayList<>();
        for (ArenaStore.WeekRow row : rows) {
            StudentCards.Card card = byStudent.get(row.studentId());
            boolean me = row.studentId().equals(studentId);
            if (card == null || card.nickname() == null || (card.hidden() && !me)) {
                continue;
            }
            entries.add(new ArenaBoardEntry(entries.size() + 1, card.nickname(), card.level(), row.gained(), row.wins(), row.played(), me, card.look()));
            if (entries.size() == size) {
                break;
            }
        }
        return new ArenaBoardView(true, week, entries, scope, start);
    }

    /** Em phải có khoá ở trung tâm này (không thì như chưa vào trung tâm: biệt danh của trẻ em chỉ lộ cho học sinh của trung tâm). */
    private void requireProfile(UUID studentId, UUID centerId) {
        if (enrollments.list(studentId, centerId).isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "PROFILE_NOT_FOUND", "Em chưa có khoá học nào ở trung tâm này.");
        }
    }
}
