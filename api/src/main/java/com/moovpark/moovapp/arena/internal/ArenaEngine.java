package com.moovpark.moovapp.arena.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.learning.StudentCards;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.realtime.SseHub;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;

/**
 * Bộ máy Đấu trường của MỘT instance api (B22): hàng chờ, ghép trận, đồng hồ trận, gửi ảnh chụp qua {@link SseHub} và lưu kết quả ({@link ArenaStore}).
 *
 * <p><b>Trạng thái nằm trong RAM của instance này</b> (hàng chờ, các {@link LiveMatch}): chỉ chạy MỘT instance api (AGENTS.md). Lúc khởi động, trận còn dở trong DB bị đánh dấu
 * ABANDONED (không cộng hay trừ điểm hạng); deploy làm rớt trận đang đấu nên deploy ngoài giờ cao điểm.</p>
 *
 * <p>Đồng hồ: một luồng "ticker" mỗi 100ms ghép trận, đẩy các trận tới hạn và dọn trận đã xong. Không có việc nặng trên luồng đó: ghi DB (tạo trận, lưu kết quả) chạy trên luồng ảo
 * riêng; ghi mạng nằm ở {@link SseHub}. Khoá: {@link #queueLock} cho hàng chờ; mỗi trận có {@code lock} riêng bọc "chụp ảnh rồi đẩy" để ảnh đến máy khách đúng thứ tự (thứ tự khoá
 * luôn là {@code live.lock} rồi tới khoá trong {@link LiveMatch}).</p>
 */
@Service
class ArenaEngine {

    private static final Logger log = LoggerFactory.getLogger(ArenaEngine.class);

    /** Cache setting (làm mới mỗi 5 giây): ticker chạy 10 lần mỗi giây, không đọc DB mỗi nhịp. */
    private static final long TUNING_TTL_NANOS = Duration.ofSeconds(5).toNanos();
    private static final Duration SSE_TIMEOUT = Duration.ofMinutes(15);

    /** Một em đang xếp hàng. {@code rating} đọc lúc vào hàng (mùa hiện tại). */
    /** @param enqueuedAt lúc vào hàng (mốc tính thời gian chờ); @param lastSeen lần cuối máy khách của em còn hỏi trạng thái hàng chờ (mục im lặng quá {@code arena.queue_idle_seconds} bị loại) */
    record Waiting(UUID studentId, UUID centerId, ArenaStore.Topic topic, LiveMatch.Mode mode, int rating, String nickname, int level, StudentCards.Look look, long enqueuedAt, long lastSeen) {
        Waiting(UUID studentId, UUID centerId, ArenaStore.Topic topic, LiveMatch.Mode mode, int rating, String nickname, int level, StudentCards.Look look, long enqueuedAt) {
            this(studentId, centerId, topic, mode, rating, nickname, level, look, enqueuedAt, enqueuedAt);
        }

        Waiting seen(long now) {
            return new Waiting(studentId, centerId, topic, mode, rating, nickname, level, look, enqueuedAt, now);
        }
    }

    /** Trạng thái hàng chờ của một em: IDLE, WAITING (chưa có trận) hoặc MATCHED (có trận, mở {@code matchId}). */
    record QueueState(String state, UUID matchId, long waitedSeconds) {
    }

    /** Mọi setting Đấu trường cần ở tầng engine, đọc một lần và giữ vài giây. */
    record Tuning(LiveMatch.Rules rules, int questions, Map<Integer, int[]> deltas, int energyWin, int energyDraw, int energyLoss, int energyCap, int bandPoints, long widenNanos,
                  long groupWaitNanos, int maxLive, long keepNanos, long queueIdleNanos, int badgeWins) {
    }

    private static final class Live {
        final UUID id;
        final UUID centerId;
        /** Trung tâm của từng em (trận ghép em của mọi trung tâm): điểm hạng và thưởng theo đây. */
        final Map<UUID, UUID> centers;
        final UUID seasonId;
        final LiveMatch match;
        final Tuning tuning;
        /** Bọc "chụp ảnh rồi đẩy" để thứ tự ảnh đến máy khách là thứ tự trạng thái. */
        final Object lock = new Object();
        final AtomicBoolean finishing = new AtomicBoolean();
        volatile boolean persisted;

        Live(UUID id, UUID centerId, Map<UUID, UUID> centers, UUID seasonId, LiveMatch match, Tuning tuning) {
            this.id = id;
            this.centerId = centerId;
            this.centers = centers;
            this.seasonId = seasonId;
            this.match = match;
            this.tuning = tuning;
        }
    }

    /** @param ranked false là trận giao hữu (thách đấu bằng mã): không đổi điểm hạng, không thưởng năng lượng */
    private record Pending(UUID matchId, List<Waiting> group, boolean ranked) {
    }

    /** Trận em đang chơi (từ lúc được ghép tới lúc kết quả lưu xong) và trung tâm của trận. */
    private record Playing(UUID matchId, UUID centerId) {
    }

    /** Setting đã đọc và mốc đọc (một giá trị duy nhất để đọc cả hai cùng lúc). */
    private record CachedTuning(Tuning value, long at) {
    }

    private final ArenaStore store;
    private final SseHub hub;
    private final PlatformSettings settings;
    private final boolean tickerEnabled;
    private final Random random = new Random();

    private final Object queueLock = new Object();
    /** Đang xếp hàng (theo học sinh). Truy cập dưới {@link #queueLock}. */
    private final Map<UUID, Waiting> waiting = new LinkedHashMap<>();
    /** Học sinh đang trong trận và trận của họ. */
    private final Map<UUID, Playing> playing = new ConcurrentHashMap<>();
    private final Map<UUID, Live> matches = new ConcurrentHashMap<>();

    private final ExecutorService workers = Executors.newThreadPerTaskExecutor(Thread.ofVirtual().name("arena-worker-", 0).factory());
    private ScheduledExecutorService ticker;
    private volatile LongSupplier clock = System::nanoTime;
    private volatile CachedTuning cachedTuning;
    private final AtomicBoolean refreshingTuning = new AtomicBoolean();

    ArenaEngine(ArenaStore store, SseHub hub, PlatformSettings settings, @Value("${moovapp.arena.ticker-enabled:true}") boolean tickerEnabled) {
        this.store = store;
        this.hub = hub;
        this.settings = settings;
        this.tickerEnabled = tickerEnabled;
    }

    @PostConstruct
    void start() {
        int abandoned = store.abandonLive();
        if (abandoned > 0) {
            log.warn("Đã đánh dấu {} trận Đấu trường còn dở là ABANDONED (api khởi động lại).", abandoned);
        }
        if (tickerEnabled) {
            ticker = Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "arena-ticker");
                thread.setDaemon(true);
                return thread;
            });
            ticker.scheduleWithFixedDelay(this::tickSafely, 100, 100, TimeUnit.MILLISECONDS);
        }
    }

    @PreDestroy
    void stop() {
        if (ticker != null) {
            ticker.shutdownNow();
        }
        workers.shutdownNow();
    }

    /** Dành cho test: đồng hồ do test điều khiển. */
    void useClock(LongSupplier clock) {
        this.clock = clock;
        this.cachedTuning = null;
    }

    /** Dành cho test: xoá hàng chờ và mọi trận trong RAM (các test dùng chung một engine). */
    void reset() {
        synchronized (queueLock) {
            waiting.clear();
        }
        playing.clear();
        matches.clear();
    }

    /** Dành cho test: đọc lại setting ngay (sau khi test đổi {@code platform_settings}). */
    void refreshSettings() {
        this.cachedTuning = null;
    }

    // ── Hàng chờ ─────────────────────────────────────────────────────────────────────────────────────────────────────────────

    /**
     * Vào hàng chờ. Gọi lặp với cùng yêu cầu (trung tâm, chủ đề, kiểu) thì giữ nguyên mốc chờ và trả trạng thái hiện tại. Yêu cầu KHÁC (đổi chủ đề, kiểu, hay sang trung tâm
     * khác) thay yêu cầu cũ và tính lại thời gian chờ: yêu cầu mới nhất của em là yêu cầu có hiệu lực.
     *
     * @throws ApiException 409 {@code ARENA_IN_MATCH} khi em đang trong một trận ở trung tâm khác; 503 {@code ARENA_BUSY} khi instance đã đủ {@code arena.max_live_players}
     *                      người chơi và xếp hàng
     */
    QueueState join(UUID studentId, UUID centerId, ArenaStore.Topic topic, LiveMatch.Mode mode, int rating, String nickname, int level, StudentCards.Look look) {
        Tuning t = tuning();
        long now = clock.getAsLong();
        synchronized (queueLock) {
            Playing current = playing.get(studentId);
            if (current != null) {
                if (!current.centerId().equals(centerId)) {
                    throw new ApiException(HttpStatus.CONFLICT, "ARENA_IN_MATCH", "Em đang trong một trận đấu ở trung tâm khác.");
                }
                return state(studentId, centerId, now);
            }
            Waiting existing = waiting.get(studentId);
            if (existing != null && existing.centerId().equals(centerId) && existing.topic().id().equals(topic.id()) && existing.mode() == mode) {
                return state(studentId, centerId, now);
            }
            if (existing == null && waiting.size() + playing.size() >= t.maxLive()) {
                throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "ARENA_BUSY", "Đấu trường đang đông. Em thử lại sau một chút nhé.");
            }
            // Yêu cầu mới thay yêu cầu cũ: gỡ trước khi đặt, nếu không LinkedHashMap giữ chỗ cũ của em ở đầu hàng dù mốc chờ đã tính lại.
            waiting.remove(studentId);
            waiting.put(studentId, new Waiting(studentId, centerId, topic, mode, rating, nickname, level, look, now));
            return new QueueState("WAITING", null, 0);
        }
    }

    /**
     * Bắt đầu trận GIAO HỮU của hai em đã chấp nhận thách đấu bằng mã (B23), bỏ qua hàng chờ: hai em rời hàng chờ (nếu đang chờ) và vào trận ngay. Trận giao hữu không đổi điểm hạng
     * và không thưởng năng lượng ({@code arena_matches.ranked = false}). Việc dựng trận (ghi DB) chạy trên luồng riêng như trận ghép từ hàng chờ.
     *
     * @throws ApiException 409 {@code ARENA_IN_MATCH} khi một trong hai em đang trong trận khác; 503 {@code ARENA_BUSY} khi instance đã đủ người
     */
    void startFriendly(UUID matchId, Waiting first, Waiting second) {
        Tuning t = tuning();
        synchronized (queueLock) {
            for (Waiting player : List.of(first, second)) {
                if (playing.containsKey(player.studentId())) {
                    throw new ApiException(HttpStatus.CONFLICT, "ARENA_IN_MATCH", "Một trong hai em đang trong một trận đấu khác.");
                }
            }
            waiting.remove(first.studentId());
            waiting.remove(second.studentId());
            if (waiting.size() + playing.size() + 2 > t.maxLive()) {
                throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "ARENA_BUSY", "Đấu trường đang đông. Em thử lại sau một chút nhé.");
            }
            playing.put(first.studentId(), new Playing(matchId, first.centerId()));
            playing.put(second.studentId(), new Playing(matchId, second.centerId()));
        }
        Pending pending = new Pending(matchId, List.of(first, second), false);
        workers.execute(() -> create(pending, t));
    }

    /** Rời hàng chờ. Đã được ghép thì không rời được (trận đã bắt đầu). @return true nếu em đang xếp hàng và đã được gỡ */
    boolean leave(UUID studentId) {
        synchronized (queueLock) {
            return waiting.remove(studentId) != null;
        }
    }

    /** Trạng thái hàng chờ của em Ở TRUNG TÂM NÀY: hàng chờ hay trận ở trung tâm khác không hiện (IDLE). */
    QueueState queueState(UUID studentId, UUID centerId) {
        synchronized (queueLock) {
            return state(studentId, centerId, clock.getAsLong());
        }
    }

    /** Dưới {@link #queueLock}. */
    private QueueState state(UUID studentId, UUID centerId, long now) {
        Playing current = playing.get(studentId);
        if (current != null) {
            if (!current.centerId().equals(centerId)) {
                return new QueueState("IDLE", null, 0);
            }
            // Trận đã được chọn nhưng còn đang dựng (ghi DB): em vẫn là "đang chờ" cho tới khi trận sẵn sàng, để máy khách không mở luồng của trận chưa có.
            return matches.containsKey(current.matchId()) ? new QueueState("MATCHED", current.matchId(), 0) : new QueueState("WAITING", null, 0);
        }
        Waiting entry = waiting.get(studentId);
        if (entry == null || !entry.centerId().equals(centerId)) {
            return new QueueState("IDLE", null, 0);
        }
        // Máy khách hỏi trạng thái mỗi giây khi đang chờ: đó là tín hiệu "còn ở đó". Đóng tab hay mất mạng thì im lặng và bị loại khỏi hàng ở nhịp ghép trận.
        waiting.replace(studentId, entry.seen(now));
        return new QueueState("WAITING", null, Math.max(0, (now - entry.enqueuedAt()) / 1_000_000_000L));
    }

    /** Em đang trong một trận (đã được ghép, kết quả chưa lưu xong). */
    boolean isPlaying(UUID studentId) {
        return playing.containsKey(studentId);
    }

    /** Id trận em đang ở (kể cả trận còn đang dựng), hoặc null khi em không trong trận nào. */
    UUID playingMatchId(UUID studentId) {
        Playing current = playing.get(studentId);
        return current == null ? null : current.matchId();
    }

    /** Số em đang chơi hoặc xếp hàng trên instance này. */
    int live() {
        synchronized (queueLock) {
            return waiting.size() + playing.size();
        }
    }

    // ── Trong trận ───────────────────────────────────────────────────────────────────────────────────────────────────────────

    /**
     * Ghi câu trả lời của một em. Sau khi ghi, gửi ảnh chụp mới cho cả trận (người kia thấy "đã trả lời"; nếu mọi em đã trả lời thì câu đóng ngay).
     *
     * @throws ApiException 404 {@code ARENA_MATCH_NOT_FOUND} (trận không có hoặc em không chơi trận này: không phân biệt, để không dò được id trận), và các lỗi của {@link LiveMatch#answer}
     */
    void answer(UUID studentId, UUID matchId, int questionNo, int option) {
        Live live = requireLive(studentId, matchId);
        live.match.answer(studentId, questionNo, option, clock.getAsLong());
        publish(live);
    }

    /** Ảnh chụp hiện tại của một trận cho một em (cùng dữ liệu với luồng SSE; dùng khi không mở được SSE hoặc để lấy lại trạng thái một lần). */
    LiveMatch.ArenaSnapshot snapshot(UUID studentId, UUID matchId) {
        Live live = requireLive(studentId, matchId);
        synchronized (live.lock) {
            return live.match.snapshot(studentId, clock.getAsLong());
        }
    }

    /** Mở luồng SSE của một trận cho một em. Kết nối lại nhận ngay ảnh chụp mới nhất. */
    SseEmitter subscribe(UUID studentId, UUID matchId) {
        Live live = requireLive(studentId, matchId);
        synchronized (live.lock) {
            SseEmitter emitter = hub.open(channel(matchId), studentId, live.match.snapshot(studentId, clock.getAsLong()), SSE_TIMEOUT);
            if (live.persisted) {
                // Trận đã xong và đã lưu: ảnh chụp cuối là tất cả những gì còn lại. Gửi xong thì đóng.
                hub.close(channel(matchId));
            }
            return emitter;
        }
    }

    private Live requireLive(UUID studentId, UUID matchId) {
        Live live = matches.get(matchId);
        if (live == null || !live.match.hasPlayer(studentId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "ARENA_MATCH_NOT_FOUND", "Không tìm thấy trận đấu.");
        }
        return live;
    }

    // ── Nhịp đồng hồ ─────────────────────────────────────────────────────────────────────────────────────────────────────────

    private void tickSafely() {
        try {
            tick();
        } catch (RuntimeException e) {
            // Một nhịp lỗi không được dừng ticker: các trận đang chạy cần nhịp kế tiếp.
            log.error("Nhịp Đấu trường lỗi", e);
        }
    }

    /** Một nhịp: ghép trận, đẩy các trận tới hạn, dọn trận đã xong. Test gọi tay khi tắt ticker. */
    void tick() {
        long now = clock.getAsLong();
        Tuning t = tuning();
        for (Pending pending : matchmake(now, t)) {
            workers.execute(() -> create(pending, t));
        }
        for (Live live : matches.values()) {
            synchronized (live.lock) {
                if (live.match.advance(now)) {
                    publish(live, now);
                }
            }
            if (live.match.isDone() && live.finishing.compareAndSet(false, true)) {
                workers.execute(() -> finish(live));
            }
            if (live.persisted && now - live.match.finishedAt() > t.keepNanos()) {
                matches.remove(live.id);
                hub.close(channel(live.id));
            }
        }
    }

    /**
     * Chọn các nhóm sẽ thành trận: cùng trung tâm, cùng chủ đề, cùng kiểu; hai em ghép được khi điểm hạng chênh không quá {@code arena.band_points} hoặc một trong hai đã chờ quá
     * {@code arena.widen_after_seconds}. DUEL cần đủ 2 em; GROUP bắt đầu khi đủ 4 em, hoặc khi em chờ lâu nhất đã chờ {@code arena.group_wait_seconds} mà có từ 2 em. Các em được chọn
     * rời hàng chờ và được ghi vào {@link #playing} ngay trong khoá, rồi việc dựng trận (ghi DB) chạy ngoài khoá.
     */
    private List<Pending> matchmake(long now, Tuning t) {
        List<Pending> pending = new ArrayList<>();
        synchronized (queueLock) {
            // Loại mục đã im lặng (đóng tab, sập trình duyệt, mất mạng): không để một người vắng mặt bị ghép vào trận (đối thủ chờ một người không có ở đó, và người vắng mặt bị tính thua).
            waiting.values().removeIf(entry -> now - entry.lastSeen() > t.queueIdleNanos());
            if (waiting.size() < 2) {
                return pending;
            }
            Map<String, List<Waiting>> pools = new LinkedHashMap<>();
            for (Waiting entry : waiting.values()) {
                pools.computeIfAbsent(entry.topic().id() + "|" + entry.mode(), key -> new ArrayList<>()).add(entry);
            }
            for (List<Waiting> pool : pools.values()) {
                // Cũ nhất trước (LinkedHashMap giữ thứ tự vào hàng).
                while (pool.size() >= 2) {
                    Waiting anchor = pool.get(0);
                    int target = anchor.mode().size;
                    List<Waiting> group = new ArrayList<>(List.of(anchor));
                    for (int i = 1; i < pool.size() && group.size() < target; i++) {
                        if (compatible(anchor, pool.get(i), now, t)) {
                            group.add(pool.get(i));
                        }
                    }
                    boolean ready = group.size() == target || (anchor.mode() == LiveMatch.Mode.GROUP && group.size() >= 2 && now - anchor.enqueuedAt() >= t.groupWaitNanos());
                    if (!ready) {
                        // Em đứng đầu chưa ghép được: thử các em sau mà không có em đó.
                        pool.remove(0);
                        continue;
                    }
                    UUID matchId = UUID.randomUUID();
                    for (Waiting member : group) {
                        waiting.remove(member.studentId());
                        playing.put(member.studentId(), new Playing(matchId, member.centerId()));
                    }
                    pool.removeAll(group);
                    pending.add(new Pending(matchId, group, true));
                }
            }
        }
        return pending;
    }

    private static boolean compatible(Waiting a, Waiting b, long now, Tuning t) {
        return Math.abs(a.rating() - b.rating()) <= t.bandPoints() || now - a.enqueuedAt() >= t.widenNanos() || now - b.enqueuedAt() >= t.widenNanos();
    }

    /**
     * Dựng trận đã chọn: bộ câu, dòng LIVE trong DB, rồi {@link LiveMatch}. Điểm hạng của từng em đọc lại cho đúng MÙA đang dùng (em có thể xếp hàng ngay trước lúc sang mùa
     * mới). Lỗi thì trả các em về trạng thái rảnh (họ vào hàng lại). Chạy ngoài mọi khoá; trận chỉ vào {@link #matches} ở bước cuối, sau mọi việc có thể lỗi.
     */
    private void create(Pending pending, Tuning t) {
        List<Waiting> group = pending.group();
        try {
            ArenaStore.Season season = store.currentSeason().orElseThrow(() -> new IllegalStateException("Không có mùa Đấu trường hiện tại"));
            Waiting first = group.get(0);
            List<Integer> ratings = group.stream().map(member -> store.standing(member.studentId(), member.centerId(), season.id()).rating()).toList();
            int average = (int) ratings.stream().mapToInt(Integer::intValue).average().orElse(0);
            List<LiveMatch.Question> questions = questions(first.topic(), t, average);
            LiveMatch.Mode mode = first.mode();
            store.createMatch(pending.matchId(), first.centerId(), season.id(), first.topic().id(), mode, pending.ranked(), questions);
            List<LiveMatch.Seat> seats = new ArrayList<>();
            for (int i = 0; i < group.size(); i++) {
                Waiting member = group.get(i);
                seats.add(new LiveMatch.Seat(member.studentId(), member.nickname(), member.level(), ratings.get(i), member.look()));
            }
            Map<UUID, UUID> centers = new java.util.HashMap<>();
            group.forEach(member -> centers.put(member.studentId(), member.centerId()));
            matches.put(pending.matchId(), new Live(pending.matchId(), first.centerId(), Map.copyOf(centers), season.id(), new LiveMatch(pending.matchId(), mode, pending.ranked(), questions, seats, t.rules(), clock.getAsLong()), t));
        } catch (RuntimeException e) {
            log.error("Không dựng được trận Đấu trường {}", pending.matchId(), e);
            matches.remove(pending.matchId());
            try {
                store.abandon(pending.matchId());
            } catch (RuntimeException abandonFailure) {
                // Lỗi dựng trận thường chính là DB hỏng, nên đánh dấu ABANDONED cũng có thể lỗi: các em vẫn PHẢI được nhả (nếu không họ kẹt trong `playing` tới khi khởi động lại api). Dòng
                // trận còn LIVE được dọn lúc khởi động.
                log.error("Không đánh dấu được trận {} là ABANDONED", pending.matchId(), abandonFailure);
            } finally {
                group.forEach(member -> release(member.studentId(), pending.matchId()));
            }
        }
    }

    /** Nhả một em khỏi trận (chỉ khi em vẫn đang gắn với đúng trận này). */
    private void release(UUID studentId, UUID matchId) {
        playing.computeIfPresent(studentId, (key, current) -> current.matchId().equals(matchId) ? null : current);
    }

    private List<LiveMatch.Question> questions(ArenaStore.Topic topic, Tuning t, int averageRating) {
        if ("GENERATED".equals(topic.kind())) {
            return QuestionFactory.math(t.questions(), Tiers.of(averageRating, t.rules().tierPoints()).index(), random);
        }
        List<QuestionFactory.Bank> bank = store.bankQuestions(topic.id(), t.questions());
        if (bank.size() < t.questions()) {
            throw new IllegalStateException("Chủ đề " + topic.key() + " chỉ còn " + bank.size() + " câu đang bật, cần " + t.questions());
        }
        return bank.stream().map(question -> QuestionFactory.shuffled(question, random)).toList();
    }

    /** Lưu kết quả của trận đã xong, gửi ảnh chụp cuối (có điểm hạng và năng lượng thật) rồi nhả các em. Chạy ngoài khoá. */
    private void finish(Live live) {
        try {
            if (live.match.noContest()) {
                // Không em nào trả lời câu nào: không điểm hạng, không năng lượng (hai tài khoản cùng bỏ trận không cày được thưởng).
                store.abandon(live.id);
                return;
            }
            List<LiveMatch.Standing> standings = live.match.standings();
            int[] scores = standings.stream().mapToInt(LiveMatch.Standing::score).toArray();
            int[] deltas = Scoring.ratingDeltas(scores, live.tuning.deltas().get(standings.size()));
            List<ArenaStore.Outcome> outcomes = new ArrayList<>();
            for (int seat = 0; seat < standings.size(); seat++) {
                LiveMatch.Standing standing = standings.get(seat);
                outcomes.add(new ArenaStore.Outcome(standing, seat, deltas[seat], standing.answered() == 0 ? 0 : energy(standing.result(), live.tuning), live.centers.get(standing.studentId())));
            }
            Map<UUID, LiveMatch.Saved> saved = store.finish(live.id, live.centerId, live.seasonId, outcomes, live.tuning.energyCap(), live.tuning.badgeWins());
            if (!saved.isEmpty()) {
                live.match.applySaved(saved);
            } else {
                // Trận đã bị đánh dấu xong từ trước (câu chiếm không thắng): không có kết quả nào để báo.
                live.match.markSaveFailed();
            }
        } catch (RuntimeException e) {
            // Kết quả không lưu được: trận không có tác dụng gì (không điểm hạng, không năng lượng). Ảnh chụp cuối vẫn gửi (saved = false).
            log.error("Không lưu được kết quả trận Đấu trường {}", live.id, e);
            live.match.markSaveFailed();
            try {
                store.abandon(live.id);
            } catch (RuntimeException abandonFailure) {
                log.error("Không đánh dấu được trận {} là ABANDONED", live.id, abandonFailure);
            }
        } finally {
            // Nhả các em TRƯỚC khi gửi ảnh chụp cuối: máy khách thấy kết quả là đã vào hàng lại được.
            live.match.studentIds().forEach(student -> release(student, live.id));
            synchronized (live.lock) {
                live.persisted = true;
                publish(live);
                hub.close(channel(live.id));
            }
        }
    }

    private static int energy(String result, Tuning t) {
        return switch (result) {
            case "WIN" -> t.energyWin();
            case "DRAW" -> t.energyDraw();
            default -> t.energyLoss();
        };
    }

    // ── Gửi ảnh chụp ─────────────────────────────────────────────────────────────────────────────────────────────────────────

    private void publish(Live live) {
        synchronized (live.lock) {
            publish(live, clock.getAsLong());
        }
    }

    /** Dưới {@code live.lock}: chụp ảnh riêng của từng em rồi đẩy, để ảnh đi đúng thứ tự trạng thái. */
    private void publish(Live live, long now) {
        for (UUID student : live.match.studentIds()) {
            hub.publish(channel(live.id), student, live.match.snapshot(student, now));
        }
    }

    private static String channel(UUID matchId) {
        return "arena:" + matchId;
    }

    // ── Setting ──────────────────────────────────────────────────────────────────────────────────────────────────────────────

    /**
     * Setting đang dùng. Lần đầu (hay sau {@link #refreshSettings}) đọc ngay; sau đó trả bản đã giữ, và khi quá {@link #TUNING_TTL_NANOS} thì làm mới NGOÀI luồng gọi (ticker
     * không chờ DB: một lần đọc chậm không làm đứng đồng hồ mọi trận). Đọc lỗi thì giữ giá trị cũ.
     */
    Tuning tuning() {
        CachedTuning cached = cachedTuning;
        if (cached == null) {
            return load();
        }
        if (System.nanoTime() - cached.at() >= TUNING_TTL_NANOS && refreshingTuning.compareAndSet(false, true)) {
            workers.execute(() -> {
                try {
                    load();
                } catch (RuntimeException e) {
                    log.warn("Không làm mới được setting Đấu trường, giữ giá trị cũ", e);
                    // Lùi một chu kỳ trước lần thử kế tiếp: không thì mỗi nhịp ticker (100ms) lại đọc DB đang hỏng và ghi một dòng log kèm stack trace.
                    cachedTuning = new CachedTuning(cached.value(), System.nanoTime());
                } finally {
                    refreshingTuning.set(false);
                }
            });
        }
        return cached.value();
    }

    private Tuning load() {
        JsonNode table = settings.get("arena.rating_deltas");
        Map<Integer, int[]> deltas = new HashMap<>();
        for (int size : List.of(2, 3, 4)) {
            JsonNode row = table.get(String.valueOf(size));
            int[] values = new int[row.size()];
            for (int i = 0; i < values.length; i++) {
                values[i] = row.get(i).intValue();
            }
            deltas.put(size, values);
        }
        LiveMatch.Rules rules = new LiveMatch.Rules(Duration.ofSeconds(settings.getInt("arena.question_seconds")).toNanos(), Duration.ofSeconds(settings.getInt("arena.countdown_seconds")).toNanos(),
                Duration.ofSeconds(settings.getInt("arena.reveal_seconds")).toNanos(), settings.getInt("arena.points_correct"), settings.getInt("arena.points_speed_max"),
                settings.getInt("arena.combo_streak"), settings.getInt("arena.combo_bonus"), settings.getInt("arena.tier_points"));
        Tuning fresh = new Tuning(rules, settings.getInt("arena.questions_per_match"), deltas, settings.getInt("arena.energy_win"), settings.getInt("arena.energy_draw"),
                settings.getInt("arena.energy_loss"), settings.getInt("arena.energy_daily_cap"), settings.getInt("arena.band_points"),
                Duration.ofSeconds(settings.getInt("arena.widen_after_seconds")).toNanos(), Duration.ofSeconds(settings.getInt("arena.group_wait_seconds")).toNanos(),
                settings.getInt("arena.max_live_players"), Duration.ofSeconds(settings.getInt("arena.result_keep_seconds")).toNanos(),
                Duration.ofSeconds(settings.getInt("arena.queue_idle_seconds")).toNanos(), settings.getInt("arena.badge_wins"));
        cachedTuning = new CachedTuning(fresh, System.nanoTime());
        return fresh;
    }
}
