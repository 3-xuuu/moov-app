package com.moovpark.moovapp.arena.internal;

import com.moovpark.moovapp.learning.StudentCards;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Thách đấu bằng mã (B23): một em tạo thách đấu (mã 6 ký tự, sống {@code arena.challenge_minutes} phút), bạn CÙNG TRUNG TÂM nhập mã để vào, cả hai bấm sẵn sàng thì trận bắt đầu qua lõi
 * Đấu trường ({@link ArenaEngine#startFriendly}). Trận là GIAO HỮU: không đổi điểm hạng, không thưởng năng lượng, không vào bảng tuần (V63).
 *
 * <p>Cổng vào như xếp hàng ({@link ArenaService#requireEligible}): có khoá còn hạn ở trung tâm, giờ ngừng học và giới hạn phút, biệt danh, có mùa. Mã đoán trước được thì ai cũng vào được, nên
 * nhập mã có hạn mức theo em ({@code arena.challenge_joins_per_minute}, tính cả lượt sai), mã chỉ dùng được trong trung tâm của nó và sống ngắn. Mọi lý do mã không dùng được (sai, hết
 * hạn, trung tâm khác) trả cùng một lỗi 404.</p>
 */
@Service
class ArenaChallenges {

    private static final String ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
    private static final Pattern CODE = Pattern.compile("[A-Z2-9]{6}");
    private static final int CODE_ATTEMPTS = 8;

    record ArenaChallengePlayer(String nickname, int level, ArenaService.ArenaTierView tier, StudentCards.Look look) {
    }

    /**
     * @param role CREATOR hoặc OPPONENT (vai của người xem); @param status WAITING_OPPONENT (chờ bạn nhập mã), READY_CHECK (đã có bạn, chờ cả hai sẵn sàng) hoặc STARTED (trận đã
     * tạo); @param other null khi chưa có bạn; @param matchId id trận khi STARTED và trận đã sẵn sàng để mở luồng
     */
    record ArenaChallengeView(String role, String code, String status, String topicKey, String topicName, Instant expiresAt, long expiresInSeconds, ArenaChallengePlayer me,
                              ArenaChallengePlayer other, boolean meReady, boolean otherReady, UUID matchId) {
    }

    /** @param challenge null khi em không có thách đấu nào đang mở */
    record ArenaChallengeState(ArenaChallengeView challenge) {
    }

    private final ArenaChallengeStore store;
    private final ArenaService arena;
    private final ArenaStore arenaStore;
    private final ArenaEngine engine;
    private final StudentCards cards;
    private final PlatformSettings settings;
    private final RateLimiter limiter;
    private final SecureRandom random = new SecureRandom();

    ArenaChallenges(ArenaChallengeStore store, ArenaService arena, ArenaStore arenaStore, ArenaEngine engine, StudentCards cards, PlatformSettings settings, RateLimiter limiter) {
        this.store = store;
        this.arena = arena;
        this.arenaStore = arenaStore;
        this.engine = engine;
        this.cards = cards;
        this.settings = settings;
        this.limiter = limiter;
    }

    /**
     * Tạo thách đấu. Thách đấu cũ của em (tạo hay đã vào) bị bỏ, em rời hàng chờ ghép trận.
     *
     * @throws ApiException các lỗi của {@link ArenaService#requireEligible} và {@link ArenaService#requireTopic}; 409 {@code ARENA_IN_MATCH} khi em đang trong trận
     */
    ArenaChallengeState create(UUID studentId, UUID centerId, String topicKey) {
        arena.requireEligible(studentId, centerId,
                () -> limiter.check(RateLimiter.key("arena-challenge-create", studentId + ":" + centerId), settings.getInt("arena.challenge_creates_per_hour"), Duration.ofHours(1)));
        ArenaStore.Topic topic = arena.requireTopic(topicKey);
        leaveQueueAndChallenges(studentId);
        int minutes = settings.getInt("arena.challenge_minutes");
        for (int attempt = 0; attempt < CODE_ATTEMPTS; attempt++) {
            try {
                if (store.insert(centerId, studentId, topic.id(), newCode(), minutes).isPresent()) {
                    return current(studentId, centerId);
                }
            } catch (org.springframework.dao.DuplicateKeyException e) {
                // Bấm đúp: lệnh kia đã tạo thách đấu mở của em (chỉ mục duy nhất theo người tạo). Trả thách đấu đó, không tạo thêm.
                return current(studentId, centerId);
            }
        }
        throw new IllegalStateException("Không sinh được mã thách đấu không trùng sau " + CODE_ATTEMPTS + " lần thử");
    }

    /**
     * Vào thách đấu của bạn bằng mã.
     *
     * @throws ApiException 404 {@code CHALLENGE_NOT_FOUND} (mã sai hay hết hạn: không phân biệt), 409 {@code CHALLENGE_OWN}, 409 {@code CHALLENGE_FULL}, 429 {@code RATE_LIMITED},
     *                      và các lỗi của {@link ArenaService#requireEligible}
     */
    ArenaChallengeState join(UUID studentId, UUID centerId, String rawCode) {
        // Hạn mức tính cả lượt mã sai: không dò mã được (31^6 mã), và kiểm TRƯỚC khi tra DB.
        limiter.check(RateLimiter.key("arena-challenge-join", studentId.toString()), settings.getInt("arena.challenge_joins_per_minute"), Duration.ofMinutes(1));
        String code = rawCode == null ? "" : rawCode.trim().toUpperCase(Locale.ROOT);
        if (!CODE.matcher(code).matches()) {
            throw notFound();
        }
        arena.requireEligible(studentId, centerId, () -> {
        });
        // Xét mã TRƯỚC khi bỏ thách đấu cũ của em: gõ nhầm mã không được làm mất thách đấu em đang mở. Em vào lại đúng thách đấu mình đang là bạn thì được (chỗ được nhả ngay dưới).
        ArenaChallengeStore.Row open = store.findOpenByCode(code).orElseThrow(ArenaChallenges::notFound);
        if (open.creatorId().equals(studentId)) {
            throw new ApiException(HttpStatus.CONFLICT, "CHALLENGE_OWN", "Đây là thách đấu của chính em. Gửi mã cho bạn nhé.");
        }
        if (open.opponentId() != null && !open.opponentId().equals(studentId)) {
            throw full();
        }
        leaveQueueAndChallenges(studentId);
        // Câu chiếm chỗ: hai em nhập mã cùng lúc thì một em thắng, em kia nhận CHALLENGE_FULL.
        if (store.claimOpponent(centerId, code, studentId).isEmpty()) {
            throw full();
        }
        return current(studentId, centerId);
    }

    /**
     * Bấm sẵn sàng. Cả hai sẵn sàng thì trận bắt đầu (đúng một lời gọi thắng câu chiếm); không bắt đầu được (một em đang trong trận khác) thì thách đấu bị huỷ.
     *
     * @throws ApiException 404 {@code CHALLENGE_NOT_FOUND} khi em không có thách đấu đã có bạn và còn hạn; 409 {@code ARENA_IN_MATCH}; 503 {@code ARENA_BUSY}
     */
    ArenaChallengeState ready(UUID studentId, UUID centerId) {
        ArenaChallengeStore.Row row = store.markReady(studentId).orElse(null);
        if (row == null) {
            // Bấm đúp, hoặc bạn bấm sau và trận đã bắt đầu: trả thách đấu hiện tại (như `create`), chỉ 404 khi em không có thách đấu nào.
            ArenaChallengeState state = current(studentId, centerId);
            // Chưa có bạn thì chưa có gì để "sẵn sàng": vẫn 404. Chỉ trận đã bắt đầu mới trả lại như cũ.
            if (state.challenge() == null || !"STARTED".equals(state.challenge().status())) {
                throw notFound();
            }
            return state;
        }
        if (row.creatorReady() && row.opponentReady()) {
            ArenaChallengeStore.Row started = store.claimStart(row.id()).orElse(null);
            if (started != null) {
                start(started);
            }
        }
        return current(studentId, centerId);
    }

    /** Rời thách đấu: người tạo thì huỷ, bạn thì nhường chỗ (thách đấu mở lại cho người khác). */
    ArenaChallengeState leave(UUID studentId, UUID centerId) {
        store.leaveAll(studentId);
        return current(studentId, centerId);
    }

    /** Thách đấu hiện tại của em (mọi trung tâm), hoặc rỗng. Máy khách hỏi mỗi giây trong lúc chờ bạn và chờ sẵn sàng. */
    ArenaChallengeState current(UUID studentId, UUID centerId) {
        ArenaChallengeStore.Row row = store.current(studentId).orElse(null);
        if (row == null) {
            return new ArenaChallengeState(null);
        }
        UUID matchId = null;
        if ("STARTED".equals(row.status())) {
            // Chỉ hiện khi trận của thách đấu CHÍNH LÀ trận em đang ở (kể cả lúc trận còn đang dựng, `matchId` null cho tới khi sẵn sàng): trận đã xong, hay em đã xếp hàng
            // ghép trận khác sau đó, thì thách đấu này không còn gì để hiện. Không lấy theo cửa sổ thời gian: khỏi con số cứng, và không mở nhầm trận tính điểm.
            UUID live = engine.playingMatchId(studentId);
            if (live == null || (row.matchId() != null && !row.matchId().equals(live))) {
                return new ArenaChallengeState(null);
            }
            ArenaEngine.QueueState state = engine.queueState(studentId, centerId);
            matchId = "MATCHED".equals(state.state()) ? state.matchId() : null;
        }
        boolean creator = row.creatorId().equals(studentId);
        UUID otherId = creator ? row.opponentId() : row.creatorId();
        ArenaStore.Topic topic = arenaStore.topicById(row.topicId()).orElse(null);
        ArenaStore.Season season = arenaStore.currentSeason().orElse(null);
        int tierPoints = settings.getInt("arena.tier_points");
        // Bạn có thể ở trung tâm khác: thẻ và điểm hạng của mỗi em đọc theo trung tâm của em đó.
        UUID otherCenter = otherId == null ? null : (creator ? row.opponentCenterId() : row.centerId());
        java.util.Map<UUID, StudentCards.Card> byId = new java.util.HashMap<>(cards.cards(centerId, Set.of(studentId)));
        if (otherId != null) {
            byId.putAll(cards.cards(otherCenter, Set.of(otherId)));
        }
        long expiresIn = Math.max(0, Duration.between(Instant.now(), row.expiresAt()).toSeconds());
        return new ArenaChallengeState(new ArenaChallengeView(creator ? "CREATOR" : "OPPONENT", row.code(), status(row), topic == null ? null : topic.key(), topic == null ? null : topic.name(),
                row.expiresAt(), expiresIn, player(studentId, centerId, byId, season, tierPoints), otherId == null ? null : player(otherId, otherCenter, byId, season, tierPoints),
                creator ? row.creatorReady() : row.opponentReady(), creator ? row.opponentReady() : row.creatorReady(), matchId));
    }

    private static String status(ArenaChallengeStore.Row row) {
        if ("STARTED".equals(row.status())) {
            return "STARTED";
        }
        return row.opponentId() == null ? "WAITING_OPPONENT" : "READY_CHECK";
    }

    private ArenaChallengePlayer player(UUID studentId, UUID centerId, java.util.Map<UUID, StudentCards.Card> byId, ArenaStore.Season season, int tierPoints) {
        StudentCards.Card card = byId.get(studentId);
        int rating = season == null ? 0 : arenaStore.standing(studentId, centerId, season.id()).rating();
        Tiers tier = Tiers.of(rating, tierPoints);
        return new ArenaChallengePlayer(card == null ? null : card.nickname(), card == null ? 1 : card.level(), new ArenaService.ArenaTierView(tier.key(), tier.division()), card == null ? StudentCards.Look.NONE : card.look());
    }

    /** Cả hai đã sẵn sàng và câu chiếm đã thắng: tạo trận giao hữu. Không tạo được thì huỷ thách đấu (không để nó kẹt STARTED không có trận). */
    private void start(ArenaChallengeStore.Row row) {
        try {
            ArenaStore.Topic topic = arenaStore.topicById(row.topicId()).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ARENA_TOPIC_NOT_FOUND", "Không tìm thấy chủ đề."));
            ArenaStore.Season season = arenaStore.currentSeason().orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "ARENA_NO_SEASON", "Đấu trường đang nghỉ giữa hai mùa."));
            java.util.Map<UUID, StudentCards.Card> byId = new java.util.HashMap<>(cards.cards(row.centerId(), Set.of(row.creatorId())));
            byId.putAll(cards.cards(row.opponentCenterId(), Set.of(row.opponentId())));
            UUID matchId = UUID.randomUUID();
            engine.startFriendly(matchId, waiting(row.centerId(), topic, season, row.creatorId(), byId), waiting(row.opponentCenterId(), topic, season, row.opponentId(), byId));
            store.setMatch(row.id(), matchId);
        } catch (RuntimeException e) {
            store.cancel(row.id());
            throw e;
        }
    }

    private ArenaEngine.Waiting waiting(UUID centerId, ArenaStore.Topic topic, ArenaStore.Season season, UUID studentId, java.util.Map<UUID, StudentCards.Card> byId) {
        StudentCards.Card card = byId.get(studentId);
        if (card == null || card.nickname() == null) {
            throw new ApiException(HttpStatus.CONFLICT, "NICKNAME_REQUIRED", "Em cần đặt biệt danh trước khi vào Đấu trường.");
        }
        int rating = arenaStore.standing(studentId, centerId, season.id()).rating();
        return new ArenaEngine.Waiting(studentId, centerId, topic, LiveMatch.Mode.DUEL, rating, card.nickname(), card.level(), card.look(), 0);
    }

    /** Em đang xếp hàng ghép trận thì rời hàng chờ; đang trong trận thì không tạo hay vào thách đấu được. Rồi bỏ mọi thách đấu mở của em. */
    private void leaveQueueAndChallenges(UUID studentId) {
        if (engine.isPlaying(studentId)) {
            throw new ApiException(HttpStatus.CONFLICT, "ARENA_IN_MATCH", "Em đang trong một trận đấu.");
        }
        engine.leave(studentId);
        store.leaveAll(studentId);
    }

    private String newCode() {
        StringBuilder code = new StringBuilder();
        for (int i = 0; i < 6; i++) {
            code.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        return code.toString();
    }

    private static ApiException full() {
        return new ApiException(HttpStatus.CONFLICT, "CHALLENGE_FULL", "Thách đấu này đã có bạn khác vào.");
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "CHALLENGE_NOT_FOUND", "Không tìm thấy thách đấu. Kiểm tra lại mã nhé.");
    }
}
