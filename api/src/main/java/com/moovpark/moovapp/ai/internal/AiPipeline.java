package com.moovpark.moovapp.ai.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.moovpark.moovapp.aicredit.AiWallets;
import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.code.StudentEnrollments;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.student.ParentSettings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Trình tự MỖI lượt dùng AI của học sinh (plan GĐ2 B18, spec 7.1):
 * <ol>
 *   <li>{@code ai.enabled} (công tắc toàn hệ thống), công tắc của đúng tính năng ({@link #featureSwitch}) và cổng AI có sẵn.</li>
 *   <li>Phụ huynh cho dùng AI.</li>
 *   <li>Chặn IP bất thường ({@link AiIpGuard}).</li>
 *   <li>Chờ {@code ai.cooldown_seconds} giữa hai lượt của một em (chung mọi trung tâm, V114).</li>
 *   <li>Trần {@code ai.daily_cap} lượt mỗi ngày, chung mọi trung tâm (ngày theo {@code ai.daily_cap_zone}, V114).</li>
 *   <li>Transaction: ghi lượt PENDING rồi trừ Kim cương ({@code ai-use:<id dòng ai_requests>}; ví là MỘT ví chung mọi trung tâm).</li>
 *   <li>Gọi AI NGOÀI transaction (không giữ kết nối DB lúc chờ mạng).</li>
 *   <li>Transaction: ghi DONE; hoặc FAILED, hoàn credit ({@code ai-refund:<id dòng ai_requests>}) và trả lượt hạn mức ({@link RateLimiter#release}).</li>
 * </ol>
 * Lượt bị chặn ở bước 1 đến 5 hay hết credit (6) vẫn ghi nhật ký, 0 credit, và KHÔNG ăn hạn mức (trả lại các lượt đã giữ). Lỗi đầu vào của chính lượt ({@code prepare}
 * ném) cũng trả hạn mức và không ghi nhật ký: đó là request sai, không phải một lượt dùng AI.
 *
 * <p>Khoá có quyền học kèm AI Buddy ({@code enrollments.ai_buddy_included}, K4c; chỉ lượt có {@link Ask#courseId}: gợi ý, tìm lỗi mã, Buddy): bước 1 đến 4 giữ nguyên; bước 5 dùng trần riêng
 * {@code ai.buddy_included_daily_cap} (hay trần của gói) thay {@code ai.daily_cap}; bước 6 ghi lượt với 0 credit và KHÔNG gọi {@link AiWallets#charge}, nên lỗi AI cũng không có gì để hoàn
 * ({@code refundFailed} chỉ hoàn số credit đã ghi trên dòng): sổ credit không có dòng nào cho lượt đó, và gửi lại cùng {@code requestId} vẫn trả đúng kết quả cũ.</p>
 */
@Service
class AiPipeline {

    private static final Logger log = LoggerFactory.getLogger(AiPipeline.class);

    /** Lý do chặn (trùng {@code ck_ai_requests_block_reason}) cùng lỗi trả về cho app. */
    enum Block {
        AI_OFF(HttpStatus.SERVICE_UNAVAILABLE, "AI_UNAVAILABLE", "Trợ lý AI đang tạm tắt."),
        PARENT_OFF(HttpStatus.FORBIDDEN, "AI_NOT_ALLOWED", "Phụ huynh chưa cho phép em dùng trợ lý AI."),
        IP_BLOCKED(HttpStatus.TOO_MANY_REQUESTS, "AI_IP_BLOCKED", "Mạng này gửi quá nhiều yêu cầu AI nên tạm bị khoá. Hãy thử lại sau."),
        COOLDOWN(HttpStatus.TOO_MANY_REQUESTS, "AI_COOLDOWN", "Em chờ một chút rồi hỏi tiếp nhé."),
        DAILY_CAP(HttpStatus.TOO_MANY_REQUESTS, "AI_DAILY_CAP", "Hôm nay em đã dùng hết số lượt AI. Mai quay lại nhé."),
        NO_CREDIT(HttpStatus.CONFLICT, "AI_CREDIT_INSUFFICIENT", "Em không đủ Kim cương.");

        private final HttpStatus status;
        private final String code;
        private final String message;

        Block(HttpStatus status, String code, String message) {
            this.status = status;
            this.code = code;
            this.message = message;
        }

        ApiException error() {
            return new ApiException(status, code, message);
        }
    }

    /**
     * @param feature HINT, PRONUNCIATION, CODE_DEBUG hoặc BUDDY; @param summary "con hỏi gì" cho phụ huynh (tên bài, câu đọc, câu hỏi Buddy), không có câu trả lời hay giọng nói của em
     * @param cost credit mỗi lượt (0 là miễn phí); @param clientIp IP người dùng ({@code ClientIp.of}, đã gộp IPv6 về /64)
     * @param courseId khoá của lượt (gợi ý, tìm lỗi mã, Buddy; null với chấm phát âm): quyền học của khoá kèm AI Buddy (K4c) thì lượt KHÔNG trừ credit và tính vào trần ngày riêng
     *                 ({@code ai.buddy_included_daily_cap}, không dính {@code ai.daily_cap})
     * @param uses số lượt hạn mức lượt này tính (1; ảnh chụp của Buddy là {@code ai.buddy_image_uses})
     */
    record Ask(UUID studentId, UUID centerId, UUID requestId, String feature, UUID activityId, String summary, int cost, String clientIp, UUID courseId, int uses) {

        /** Lượt không gắn khoá (chấm phát âm). */
        Ask(UUID studentId, UUID centerId, UUID requestId, String feature, UUID activityId, String summary, int cost, String clientIp) {
            this(studentId, centerId, requestId, feature, activityId, summary, cost, clientIp, null, 1);
        }

        /** Lượt của một khoá, tính một lượt hạn mức. */
        Ask(UUID studentId, UUID centerId, UUID requestId, String feature, UUID activityId, String summary, int cost, String clientIp, UUID courseId) {
            this(studentId, centerId, requestId, feature, activityId, summary, cost, clientIp, courseId, 1);
        }

        Ask withSummary(String newSummary) {
            return new Ask(studentId, centerId, requestId, feature, activityId, newSummary, cost, clientIp, courseId, uses);
        }

        Ask withCost(int newCost) {
            return new Ask(studentId, centerId, requestId, feature, activityId, summary, newCost, clientIp, courseId, uses);
        }
    }

    /** Một loại lượt AI. {@code prepare}: kiểm tra và đọc đầu vào sau bước 5, trước khi trừ credit. {@code finish}: trong transaction ghi DONE. */
    interface Job<P> {

        P prepare();

        /** Gọi AI (mạng). Ném {@link AiGatewayException} (hay lỗi bất kỳ) khi thất bại: lượt FAILED, hoàn credit. */
        JsonNode call(P prepared);

        /** Chạy trong transaction ghi DONE: ghi thêm kết quả nghiệp vụ (điểm luyện nói). Trả kết quả cuối lưu vào nhật ký. */
        default JsonNode finish(P prepared, JsonNode result) {
            return result;
        }
    }

    private final PlatformSettings settings;
    private final ParentSettings parents;
    private final AiGateway gateway;
    private final AiIpGuard ipGuard;
    private final RateLimiter limiter;
    private final CenterLookup centers;
    private final AiWallets wallets;
    private final AiRequestStore store;
    private final TransactionTemplate tx;
    private final StudentEnrollments enrollments;

    AiPipeline(PlatformSettings settings, ParentSettings parents, AiGateway gateway, AiIpGuard ipGuard, RateLimiter limiter, CenterLookup centers, AiWallets wallets,
               AiRequestStore store, TransactionTemplate tx, StudentEnrollments enrollments) {
        this.enrollments = enrollments;
        this.settings = settings;
        this.parents = parents;
        this.gateway = gateway;
        this.ipGuard = ipGuard;
        this.limiter = limiter;
        this.centers = centers;
        this.wallets = wallets;
        this.store = store;
        this.tx = tx;
    }

    /** Có dùng được AI ở hệ thống này không (công tắc tổng bật VÀ cổng có sẵn). Từng tính năng còn có công tắc riêng: {@link #enabled(String)}. */
    boolean enabled() {
        return settings.getBoolean("ai.enabled") && gateway.available();
    }

    /** Có dùng được tính năng này không (công tắc tổng, cổng có sẵn VÀ công tắc riêng của tính năng): nút của tính năng đó hiện hay ẩn. */
    boolean enabled(String feature) {
        return enabled() && featureOn(feature);
    }

    /** Chỉ công tắc riêng của tính năng (không xét công tắc tổng và cổng): cho nơi đã đọc công tắc tổng một lần và muốn các cờ khớp nhau. */
    boolean featureOn(String feature) {
        return settings.getBoolean(featureSwitch(feature));
    }

    /**
     * Công tắc riêng của một tính năng (V60). Thêm tính năng AI mới của học sinh (B27 {@code CODE_DEBUG}) thì thêm một nhánh ở đây: tính năng không có công tắc
     * thì ném lỗi, để không có tính năng nào chạy ngoài tầm tắt của Moov admin.
     */
    static String featureSwitch(String feature) {
        return switch (feature) {
            case "HINT" -> "ai.hint_enabled";
            case "PRONUNCIATION" -> "ai.pronunciation_enabled";
            case "CODE_DEBUG" -> "ai.code_debug_enabled";
            case "BUDDY" -> "ai.buddy_enabled";
            // K9: proxy cho Sân khấu Khối và Xưởng App ({@link StageAiService}): không đi qua run() (không trừ credit, không ghi ai_requests) nhưng cùng công tắc tổng và cổng.
            case "STAGE_SPEECH" -> "ai.stage_speech_enabled";
            case "STAGE_TRANSLATE" -> "ai.stage_translate_enabled";
            default -> throw new IllegalArgumentException("Tính năng AI chưa có công tắc: " + feature);
        };
    }

    /**
     * Gửi lại cùng mã yêu cầu (mạng lỗi, bấm đúp): lượt DONE trả đúng kết quả cũ, không gọi AI, không trừ credit lần hai. Gọi TRƯỚC mọi kiểm tra đầu vào, vì sau lượt
     * đầu các điều kiện đó có thể đã đổi (gợi ý bước 1 xong thì "bước kế" là bước 2).
     *
     * @return rỗng nếu mã này chưa có lượt nào
     * @throws ApiException 409 {@code REQUEST_ID_REUSED} mã đã dùng cho việc khác, 409 {@code AI_REQUEST_PENDING} lượt đang chạy; lượt FAILED hay BLOCKED
     *                      trả lại đúng lỗi lúc đó (muốn thử lại thì app sinh mã mới)
     */
    Optional<JsonNode> replay(Ask ask) {
        Optional<AiRequestStore.Row> found = store.find(ask.studentId(), ask.centerId(), ask.requestId());
        if (found.isEmpty()) {
            return Optional.empty();
        }
        AiRequestStore.Row row = found.get();
        if (!row.feature().equals(ask.feature()) || !Objects.equals(row.activityId(), ask.activityId())) {
            throw new ApiException(HttpStatus.CONFLICT, "REQUEST_ID_REUSED", "Mã yêu cầu này đã được dùng cho một việc khác.");
        }
        return switch (row.status()) {
            case "DONE" -> Optional.of(row.result());
            case "BLOCKED" -> throw Block.valueOf(row.blockReason()).error();
            case "FAILED" -> throw failedError();
            default -> throw pendingError();
        };
    }

    /** Gói AI Buddy của khoá (K4c): trần ngày riêng của quyền học này. Còn hạn và có cờ thì mới có; rỗng là khoá thường (trừ credit, trần {@code ai.daily_cap}). */
    private record Included(int cap) {
    }

    private Optional<Included> included(Ask ask) {
        if (ask.courseId() == null) {
            return Optional.empty();
        }
        return enrollments.find(ask.studentId(), ask.centerId(), ask.courseId())
                .filter(e -> e.aiBuddyIncluded() && e.activeAt(java.time.Instant.now()))
                .map(e -> new Included(e.aiBuddyDailyCap() != null ? e.aiBuddyDailyCap() : settings.getInt("ai.buddy_included_daily_cap")));
    }

    private String dayKey(Ask ask, String prefix) {
        return RateLimiter.key(prefix, ask.studentId() + ":" + ask.centerId() + ":" + LocalDate.now(centers.learningSettings(ask.centerId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm.")).zone()));
    }

    /**
     * Khoá trần lượt AI mỗi ngày của em, CHUNG mọi trung tâm (V114): "ngày" theo {@code ai.daily_cap_zone}, không theo múi giờ từng trung tâm (nếu không em đổi
     * trung tâm quanh nửa đêm để dùng hai lần trần). Trần Buddy theo gói của khoá học vẫn tính theo trung tâm: {@link #dayKey}.
     */
    private String globalDayKey(Ask ask) {
        return RateLimiter.key("ai-day", ask.studentId() + ":" + globalToday(settings));
    }

    /** Múi giờ mặc định nếu setting thiếu hay hỏng (SettingValidator chặn sửa sai, nhưng một dòng bị xoá tay không được làm mọi lượt AI trả 500). */
    private static final ZoneId DEFAULT_CAP_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    /** Ngày hôm nay của trần AI chung mọi trung tâm ({@code ai.daily_cap_zone}); dùng chung với {@link StageAiService}. */
    static LocalDate globalToday(PlatformSettings settings) {
        ZoneId zone = DEFAULT_CAP_ZONE;
        try {
            zone = ZoneId.of(settings.get("ai.daily_cap_zone").asText());
        } catch (RuntimeException e) {
            log.warn("ai.daily_cap_zone thiếu hay không hợp lệ: dùng {}", DEFAULT_CAP_ZONE);
        }
        return LocalDate.now(zone);
    }

    /** @param cap trần lượt mỗi ngày của quyền học này; @param left số lượt còn lại hôm nay (không tính thêm lượt nào) */
    record BuddyQuota(int cap, int left) {
    }

    /** Khoá có kèm AI Buddy (K4c) và trần, số lượt còn lại hôm nay của em; rỗng với khoá thường (trừ Kim cương, trần {@code ai.daily_cap}). */
    Optional<BuddyQuota> buddyQuota(UUID studentId, UUID centerId, UUID courseId) {
        Ask probe = new Ask(studentId, centerId, null, "BUDDY", null, null, 0, null, courseId);
        return included(probe).map(inc -> new BuddyQuota(inc.cap(), Math.max(0, inc.cap() - limiter.used(dayKey(probe, "ai-day-buddy"), Duration.ofHours(26)))));
    }

    /** @return kết quả đã lưu (kèm {@code finish}) */
    <P> JsonNode run(Ask requested, Job<P> job) {
        // Khoá kèm AI Buddy (K4c): lượt miễn credit và đếm vào trần ngày RIÊNG. Mọi bước 1 đến 4 vẫn áp dụng; chỉ bước 5 (trần) và 6 (trừ credit) đổi.
        Optional<Included> included = included(requested);
        Ask ask = included.isPresent() ? requested.withCost(0) : requested;
        // 1. Công tắc toàn hệ thống và công tắc của tính năng này.
        if (!enabled(ask.feature())) {
            throw blocked(ask, Block.AI_OFF);
        }
        // 2. Phụ huynh.
        if (!parents.rules(ask.studentId()).aiEnabled()) {
            throw blocked(ask, Block.PARENT_OFF);
        }
        // 3. IP bất thường.
        if (!ipGuard.allow(ask.clientIp())) {
            throw blocked(ask, Block.IP_BLOCKED);
        }
        // 4. Chờ giữa hai lượt. Hạn mức cố định theo cửa sổ: lượt đầu mở cửa sổ, lượt thứ hai trong cửa sổ bị chặn.
        List<String> held = new ArrayList<>();
        int cooldown = settings.getInt("ai.cooldown_seconds");
        if (cooldown > 0) {
            // Chung mọi trung tâm (V114): em không nhân đôi nhịp dùng AI bằng cách đổi trung tâm.
            String key = RateLimiter.key("ai-cd", ask.studentId().toString());
            if (!limiter.tryAcquire(key, 1, Duration.ofSeconds(cooldown))) {
                throw blocked(ask, Block.COOLDOWN);
            }
            held.add(key);
        }
        // 5. Trần mỗi ngày. Khoá có ngày (múi giờ trung tâm) nên sang ngày mới là bộ đếm mới; cửa sổ 26 giờ chỉ để dòng đếm tự hết hạn.
        if (included.isPresent()) {
            // Gói AI Buddy: bộ đếm riêng, một lượt ảnh chụp tính `uses` lượt. Lượt vượt trần trả lại cả phần vừa tính (khác bộ đếm thường: ở đó lượt bị chặn vẫn nằm trong bộ đếm).
            String buddyKey = dayKey(ask, "ai-day-buddy");
            List<String> taken = new ArrayList<>();
            for (int i = 0; i < Math.max(1, ask.uses()); i++) {
                taken.add(buddyKey);
                if (!limiter.tryAcquire(buddyKey, included.get().cap(), Duration.ofHours(26))) {
                    release(taken);
                    release(held);
                    throw blocked(ask, Block.DAILY_CAP);
                }
            }
            held.addAll(taken);
        } else {
            String dayKey = globalDayKey(ask);
            int cap = settings.getInt("ai.daily_cap");
            List<String> taken = new ArrayList<>();
            for (int i = 0; i < Math.max(1, ask.uses()); i++) {
                if (!limiter.tryAcquire(dayKey, cap, Duration.ofHours(26))) {
                    release(taken);
                    release(held);
                    throw blocked(ask, Block.DAILY_CAP);
                }
                taken.add(dayKey);
            }
            held.addAll(taken);
        }

        P prepared;
        try {
            prepared = job.prepare();
        } catch (RuntimeException e) {
            release(held);
            throw e;
        }

        // 6. Ghi PENDING rồi trừ credit, cùng một transaction: không có lượt nào trừ tiền mà không có dòng nhật ký (hay ngược lại).
        UUID id;
        try {
            id = tx.execute(status -> {
                UUID claimed = store.claim(ask.studentId(), ask.centerId(), ask.requestId(), ask.feature(), ask.summary(), ask.activityId(), ask.cost()).orElse(null);
                if (claimed == null) {
                    throw pendingError();
                }
                if (ask.cost() > 0) {
                    // Khoá sổ theo id DÒNG ai_requests (sự kiện gốc), không theo requestId của client: ví chung có khoá chống lặp theo học sinh, mà cùng requestId có thể
                    // được gửi ở hai trung tâm.
                    wallets.charge(ask.studentId(), ask.centerId(), ask.cost(), "ai-use:" + claimed, "AI_REQUEST", ask.requestId().toString());
                }
                return claimed;
            });
        } catch (ApiException e) {
            release(held);
            if ("AI_CREDIT_INSUFFICIENT".equals(e.code())) {
                throw blocked(ask, Block.NO_CREDIT);
            }
            throw e;
        } catch (RuntimeException e) {
            release(held);
            throw e;
        }

        // 7. Gọi AI, ngoài transaction.
        JsonNode result;
        try {
            result = job.call(prepared);
        } catch (RuntimeException e) {
            throw fail(ask, id, e instanceof AiGatewayException g ? g.code() : "UNEXPECTED", held, e);
        }

        // 8. Ghi DONE (và việc nghiệp vụ đi kèm) cùng một transaction.
        try {
            return tx.execute(status -> {
                JsonNode finished = job.finish(prepared, result);
                if (!store.markDone(id, finished)) {
                    // Job dọn đã đánh dấu lượt này FAILED và hoàn credit (AI trả lời quá muộn): bỏ kết quả, rollback phần finish.
                    throw new ApiException(HttpStatus.CONFLICT, "AI_REQUEST_EXPIRED", "Lượt AI này đã hết hạn và Kim cương đã được hoàn. Em thử lại nhé.");
                }
                return finished;
            });
        } catch (ApiException e) {
            // Không ghi được DONE vì lỗi nghiệp vụ (job dọn đã đánh dấu lượt này FAILED và hoàn credit, hoặc việc đi kèm bị từ chối): giữ nguyên lỗi cho em, nhưng hoàn
            // credit nếu lượt còn PENDING (câu UPDATE có điều kiện: lượt job dọn đã hoàn thì không hoàn lần hai) và trả hạn mức. Không thì lượt thử lại mà lỗi mời em làm
            // sẽ vướng ngay AI_COOLDOWN, và một lượt trong ngày mất oan.
            settle(ask, id, e.code(), held);
            throw e;
        } catch (RuntimeException e) {
            // Ghi kết quả hỏng (DB lỗi giữa chừng): hoàn credit và trả hạn mức NGAY, đừng để em chờ job dọn mới được hỏi lại.
            throw fail(ask, id, "FINISH_ERROR", held, e);
        }
    }

    /** Lượt AI lỗi: ghi FAILED, hoàn credit đã trừ, trả lại hạn mức đã giữ. Hoàn không được thì lượt vẫn PENDING và job dọn sẽ hoàn. */
    ApiException fail(Ask ask, UUID id, String errorCode, List<String> held, RuntimeException cause) {
        log.warn("Lượt AI {} lỗi ({}): {}", ask.feature(), errorCode, cause.getMessage());
        settle(ask, id, errorCode, held);
        return failedError();
    }

    /** Hoàn credit của lượt còn PENDING và trả hạn mức đã giữ. Hoàn không được thì lượt vẫn PENDING và job dọn sẽ hoàn. */
    private void settle(Ask ask, UUID id, String errorCode, List<String> held) {
        try {
            tx.executeWithoutResult(status -> refundFailed(ask.studentId(), ask.centerId(), ask.requestId(), id, errorCode));
        } catch (RuntimeException e) {
            log.error("Không hoàn được credit cho lượt AI {}: để job dọn xử lý", id, e);
        }
        release(held);
    }

    /** Trong transaction của người gọi: FAILED + hoàn credit. Dùng chung với job dọn lượt PENDING bị bỏ dở. */
    void refundFailed(UUID studentId, UUID centerId, UUID requestId, UUID id, String errorCode) {
        int credits = store.markFailed(id, errorCode);
        if (credits > 0) {
            wallets.refund(studentId, centerId, credits, "ai-refund:" + id, "AI_REQUEST", requestId.toString());
        }
    }

    private ApiException blocked(Ask ask, Block reason) {
        try {
            // Có trần số dòng nhật ký bị chặn mỗi giờ: máy dò gọi liên tục khi AI tắt không làm phình bảng.
            if (limiter.tryAcquire(RateLimiter.key("ai-blocked-log", ask.studentId() + ":" + ask.centerId()), settings.getInt("ai.blocked_log_per_hour"), Duration.ofHours(1))) {
                store.logBlocked(ask.studentId(), ask.centerId(), ask.requestId(), ask.feature(), ask.summary(), ask.activityId(), reason.name());
            }
        } catch (RuntimeException e) {
            // Ghi nhật ký hỏng không được che mất lý do chặn.
            log.warn("Không ghi được nhật ký lượt AI bị chặn ({})", reason, e);
        }
        return reason.error();
    }

    private void release(List<String> keys) {
        for (String key : keys) {
            limiter.release(key);
        }
    }

    private static ApiException failedError() {
        return new ApiException(HttpStatus.BAD_GATEWAY, "AI_FAILED", "Trợ lý AI đang bận, em thử lại sau nhé. Credit của em đã được hoàn lại.");
    }

    private static ApiException pendingError() {
        return new ApiException(HttpStatus.CONFLICT, "AI_REQUEST_PENDING", "Yêu cầu AI này đang được xử lý.");
    }
}
