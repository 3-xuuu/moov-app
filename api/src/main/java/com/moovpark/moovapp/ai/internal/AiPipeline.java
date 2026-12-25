package com.moovpark.moovapp.ai.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.moovpark.moovapp.aicredit.AiWallets;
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
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.IntSupplier;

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
 * Tra từ (LOOKUP, V152) đi qua {@link #runMetered}: bỏ bước 4 và 5, giá và trần riêng tính trong transaction của bước 6.
 *
 * Từ 19/12, gợi ý, tìm lỗi mã và Buddy đều trừ Kim cương theo giá cấu hình và dùng trần ngày chung, kể cả khoá từng kèm AI Buddy.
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
     * @param feature HINT, PRONUNCIATION, CODE_DEBUG, BUDDY, LOOKUP hoặc WRITING_PRACTICE; @param summary "con hỏi gì" cho phụ huynh (tên bài, câu đọc, câu hỏi Buddy), không có câu trả lời hay giọng nói của em
     * @param cost credit mỗi lượt (0 là miễn phí); @param clientIp IP người dùng ({@code ClientIp.of}, đã gộp IPv6 về /64)
     * @param uses số lượt hạn mức lượt này tính (1; ảnh chụp của Buddy là {@code ai.buddy_image_uses})
     */
    record Ask(UUID studentId, UUID centerId, UUID requestId, String feature, UUID activityId, String summary, int cost, String clientIp, int uses) {

        /** Lượt không gắn khoá (chấm phát âm). */
        Ask(UUID studentId, UUID centerId, UUID requestId, String feature, UUID activityId, String summary, int cost, String clientIp) {
            this(studentId, centerId, requestId, feature, activityId, summary, cost, clientIp, 1);
        }

        Ask withSummary(String newSummary) {
            return new Ask(studentId, centerId, requestId, feature, activityId, newSummary, cost, clientIp, uses);
        }

    }

    /** Lượt vừa ghi PENDING và Kim cương đã trừ. */
    private record Claim(UUID id, int cost) {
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

        /** Như {@link #finish(Object, JsonNode)}, kèm Kim cương đã trừ (lượt {@link #runMetered} chỉ biết giá lúc ghi lượt). */
        default JsonNode finish(P prepared, JsonNode result, int cost) {
            return finish(prepared, result);
        }

        /** Lượt xong nhưng không đáng tiền (tra chữ đã ở ngôn ngữ đích): trả lại Kim cương, vẫn tính là một lượt. */
        default boolean worthless(JsonNode finished) {
            return false;
        }
    }

    private final PlatformSettings settings;
    private final ParentSettings parents;
    private final AiGateway gateway;
    private final AiIpGuard ipGuard;
    private final RateLimiter limiter;
    private final AiWallets wallets;
    private final AiRequestStore store;
    private final TransactionTemplate tx;

    AiPipeline(PlatformSettings settings, ParentSettings parents, AiGateway gateway, AiIpGuard ipGuard, RateLimiter limiter, AiWallets wallets,
               AiRequestStore store, TransactionTemplate tx) {
        this.settings = settings;
        this.parents = parents;
        this.gateway = gateway;
        this.ipGuard = ipGuard;
        this.limiter = limiter;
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
            case "LOOKUP" -> "ai.lookup_enabled";
            // Giáo viên bấm, không trừ Kim cương: {@link WritingDraftService} không đi qua run().
            case "WRITING_GRADE" -> "ai.writing_grade_enabled";
            case "WRITING_PRACTICE" -> "ai.writing_practice_enabled";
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
            case "FAILED" -> throw failure(row.feature(), row.errorCode());
            default -> throw pendingError();
        };
    }

    /** Khoá trần lượt AI mỗi ngày của em, chung mọi trung tâm (V114), theo múi giờ ai.daily_cap_zone. */
    private String globalDayKey(Ask ask) {
        return RateLimiter.key("ai-day", ask.studentId() + ":" + globalToday(settings));
    }

    /** Múi giờ mặc định nếu setting thiếu hay hỏng (SettingValidator chặn sửa sai, nhưng một dòng bị xoá tay không được làm mọi lượt AI trả 500). */
    private static final ZoneId DEFAULT_CAP_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    /** Ngày hôm nay của trần AI chung mọi trung tâm ({@code ai.daily_cap_zone}); dùng chung với {@link StageAiService}. */
    static LocalDate globalToday(PlatformSettings settings) {
        return LocalDate.now(capZone(settings));
    }

    /** Lúc bắt đầu ngày hôm nay theo cùng múi giờ với {@link #globalToday}. */
    static Instant dayStart(PlatformSettings settings) {
        ZoneId zone = capZone(settings);
        return LocalDate.now(zone).atStartOfDay(zone).toInstant();
    }

    private static ZoneId capZone(PlatformSettings settings) {
        try {
            return ZoneId.of(settings.get("ai.daily_cap_zone").asText());
        } catch (RuntimeException e) {
            log.warn("ai.daily_cap_zone thiếu hay không hợp lệ: dùng {}", DEFAULT_CAP_ZONE);
            return DEFAULT_CAP_ZONE;
        }
    }

    /** @return kết quả đã lưu (kèm {@code finish}) */
    <P> JsonNode run(Ask ask, Job<P> job) {
        gate(ask, false);
        // 4. Chờ giữa hai lượt. Hạn mức cố định theo cửa sổ: lượt đầu mở cửa sổ, lượt thứ hai trong cửa sổ bị chặn.
        List<String> held = new ArrayList<>();
        int cooldown = settings.getInt("ai.cooldown_seconds");
        if (cooldown > 0) {
            String key = cooldownKey(ask);
            if (!limiter.tryAcquire(key, 1, Duration.ofSeconds(cooldown))) {
                throw blocked(ask, Block.COOLDOWN);
            }
            held.add(key);
        }
        // 5. Trần mỗi ngày. Khoá có ngày theo múi giờ chung; cửa sổ 26 giờ để bộ đếm tự hết hạn.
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

        P prepared;
        try {
            prepared = job.prepare();
        } catch (RuntimeException e) {
            release(held);
            throw e;
        }
        return execute(ask, job, prepared, held, ask::cost);
    }

    /**
     * Lượt có hạn mức riêng (tra từ): như {@link #run} nhưng KHÔNG chờ {@code ai.cooldown_seconds} và KHÔNG tính vào {@code ai.daily_cap}.
     *
     * @param price chạy trong transaction ghi lượt, trước khi ghi: trả giá của lượt này, hoặc ném {@link ApiException} (hết trần, cần em đồng ý trả) và khi đó không có dòng nhật ký nào,
     *              nên cùng {@code requestId} gửi lại được. {@code ask.cost()} không dùng tới
     */
    <P> JsonNode runMetered(Ask ask, IntSupplier price, Job<P> job) {
        gate(ask, true);
        return execute(ask, job, job.prepare(), List.of(), price);
    }

    /** Bước 1 đến 3: công tắc, phụ huynh, IP. {@code metered}: bộ đếm IP riêng của tra từ. */
    private void gate(Ask ask, boolean metered) {
        // 1. Công tắc toàn hệ thống và công tắc của tính năng này.
        if (!enabled(ask.feature())) {
            throw blocked(ask, Block.AI_OFF);
        }
        // 2. Phụ huynh.
        if (!parents.rules(ask.studentId()).aiEnabled()) {
            throw blocked(ask, Block.PARENT_OFF);
        }
        // 3. IP bất thường.
        if (!(metered ? ipGuard.allowLookup(ask.clientIp()) : ipGuard.allow(ask.clientIp()))) {
            throw blocked(ask, Block.IP_BLOCKED);
        }
    }

    /** Bước 6 đến 8. {@code held}: các khoá hạn mức đã giữ, trả lại khi lượt không thành. */
    private <P> JsonNode execute(Ask ask, Job<P> job, P prepared, List<String> held, IntSupplier price) {
        // 6. Ghi PENDING rồi trừ credit, cùng một transaction: không có lượt nào trừ tiền mà không có dòng nhật ký (hay ngược lại).
        Claim claim;
        try {
            claim = tx.execute(status -> {
                int cost = price.getAsInt();
                UUID claimed = store.claim(ask.studentId(), ask.centerId(), ask.requestId(), ask.feature(), ask.summary(), ask.activityId(), cost).orElse(null);
                if (claimed == null) {
                    throw pendingError();
                }
                if (cost > 0) {
                    // Khoá sổ theo id DÒNG ai_requests (sự kiện gốc), không theo requestId của client: ví chung có khoá chống lặp theo học sinh, mà cùng requestId có thể
                    // được gửi ở hai trung tâm.
                    wallets.charge(ask.studentId(), ask.centerId(), cost, "ai-use:" + claimed, "AI_REQUEST", ask.requestId().toString());
                }
                return new Claim(claimed, cost);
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

        UUID id = claim.id();
        int charged = claim.cost();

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
                JsonNode finished = job.finish(prepared, result, charged);
                if (!store.markDone(id, finished)) {
                    // Job dọn đã đánh dấu lượt này FAILED và hoàn credit (AI trả lời quá muộn): bỏ kết quả, rollback phần finish.
                    throw new ApiException(HttpStatus.CONFLICT, "AI_REQUEST_EXPIRED", "Lượt AI này đã hết hạn và Kim cương đã được hoàn. Em thử lại nhé.");
                }
                if (charged > 0 && job.worthless(finished)) {
                    store.markRefunded(id);
                    wallets.refund(ask.studentId(), ask.centerId(), charged, "ai-refund:" + id, "AI_REQUEST", ask.requestId().toString());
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
        // Máy chấm đã nghe xong rồi mới từ chối (im lặng, đọc câu khác): vẫn hoàn Kim cương và lượt trong ngày, nhưng giữ nhịp chờ giữa hai lượt.
        // Không thì gửi bản ghi im lặng liên tục chiếm hết máy chấm mà không mất gì.
        List<String> released = "PRONUNCIATION".equals(ask.feature()) && HEARD_BUT_REFUSED.contains(errorCode)
                ? held.stream().filter(key -> !key.equals(cooldownKey(ask))).toList() : held;
        settle(ask, id, errorCode, released);
        return failure(ask.feature(), errorCode);
    }

    private static final java.util.Set<String> HEARD_BUT_REFUSED = java.util.Set.of("OFF_SCRIPT", "NO_SPEECH", "AUDIO_UNREADABLE");

    /** Chung mọi trung tâm (V114): em không nhân đôi nhịp dùng AI bằng cách đổi trung tâm. */
    private static String cooldownKey(Ask ask) {
        return RateLimiter.key("ai-cd", ask.studentId().toString());
    }

    /** Lỗi trả cho em của một lượt FAILED: lần đầu và khi gửi lại cùng mã ({@link #replay}) phải như nhau. */
    private static ApiException failure(String feature, String errorCode) {
        return "PRONUNCIATION".equals(feature) && errorCode != null ? speechError(errorCode) : failedError();
    }

    /** Bản ghi không chấm được vì chính bản ghi hay câu gốc: nói đúng việc em cần làm, thay vì "AI đang bận". Kim cương đã hoàn như mọi lượt lỗi. */
    private static ApiException speechError(String errorCode) {
        return switch (errorCode) {
            case "OFF_SCRIPT" -> new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "SPEECH_OFF_SCRIPT", "Em đọc chưa đúng câu này. Em đọc lại cả câu nhé.");
            case "NO_SPEECH" -> new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "SPEECH_NOT_HEARD", "Moov AI chưa nghe thấy tiếng em đọc. Em đọc to hơn nhé.");
            case "AUDIO_UNREADABLE" -> new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "SPEECH_UNREADABLE", "Bản ghi bị lỗi. Em ghi lại nhé.");
            case "TEXT_NOT_SUPPORTED" -> new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "SPEECH_NOT_SUPPORTED", "Moov AI chưa chấm được câu này. Em vẫn nghe mẫu và luyện đọc được.");
            // Từ PR #105 của ai-service, INVALID_REQUEST chỉ còn là request sai hay bản ghi quá 15 giây, quá 1 MB (câu không chấm được đã có mã riêng).
            case "INVALID_REQUEST" -> new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "SPEECH_RECORD_AGAIN", "Bản ghi chưa dùng được, có thể dài quá. Em ghi lại ngắn hơn nhé.");
            default -> failedError();
        };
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
        return new ApiException(HttpStatus.BAD_GATEWAY, "AI_FAILED", "Trợ lý AI đang bận, em thử lại sau nhé. Kim cương của em đã được hoàn lại.");
    }

    private static ApiException pendingError() {
        return new ApiException(HttpStatus.CONFLICT, "AI_REQUEST_PENDING", "Yêu cầu AI này đang được xử lý.");
    }
}
