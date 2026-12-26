package com.moovpark.moovapp.ai.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.aicredit.AiWallets;
import com.moovpark.moovapp.code.StudentEnrollments;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Tra từ / dịch khi em bôi đen chữ ở trang học (V152). Mỗi ngày {@code ai.lookup_free_daily} lượt miễn phí (mỗi lượt cũng ăn một lượt của tổng theo mã, V175), sau đó
 * {@code ai.cost_lookup} Kim cương mỗi lượt và em phải đồng ý ({@code allowPaid}), trần cứng {@code ai.lookup_daily_cap}. Đi qua {@link AiPipeline#runMetered}: không giờ nghỉ, không tính vào {@code ai.daily_cap}.
 *
 * <p>Riêng tư: chữ em chọn KHÔNG vào {@code summary} (phụ huynh chỉ thấy "Tra từ/dịch"). Kết quả nằm ở {@code result.view} vài phút để gửi lại cùng {@code requestId} không tính hai lần,
 * rồi {@link AiMaintenance} xoá; còn lại {@code mode}, {@code targetLanguage}, {@code chars}, {@code paid}.</p>
 */
@Service
class LookupService {

    static final String FEATURE = "LOOKUP";
    static final int MAX_TEXT = 2_000;
    static final int MAX_CONTEXT = 500;
    /** Mã ngôn ngữ đích ai-service nhận. */
    static final String TARGETS = "vi|en|zh|ja|ko|th|id|ms|fr|es";
    private static final String SUMMARY = "Tra từ/dịch";
    private static final Pattern LETTER = Pattern.compile("\\p{L}");

    private final AiPipeline pipeline;
    private final AiGateway gateway;
    private final AiRequestStore store;
    private final PlatformSettings settings;
    private final AiWallets wallets;
    private final StudentEnrollments enrollments;
    private final ObjectMapper json;

    LookupService(AiPipeline pipeline, AiGateway gateway, AiRequestStore store, PlatformSettings settings, AiWallets wallets, StudentEnrollments enrollments, ObjectMapper json) {
        this.pipeline = pipeline;
        this.gateway = gateway;
        this.store = store;
        this.settings = settings;
        this.wallets = wallets;
        this.enrollments = enrollments;
        this.json = json;
    }

    /**
     * @throws ApiException 400 {@code INVALID_REQUEST} (không có chữ cái nào), 403 {@code ENROLLMENT_EXPIRED} (không còn khoá nào trong hạn ở trung tâm này), 402
     *                      {@code LOOKUP_NEEDS_PAYMENT} (hết lượt miễn phí mà chưa đồng ý trả, hoặc giá vừa tăng quá mức em đã đồng ý; {@code details} có {@code cost},
     *                      {@code balance}, {@code freeDaily}), 429 {@code LOOKUP_DAILY_CAP}, 409 {@code LOOKUP_EXPIRED} (gửi lại mã cũ khi kết quả đã xoá); và các lỗi của {@link AiPipeline}
     */
    AiStudentController.AiLookupView lookup(UUID studentId, UUID centerId, AiStudentController.AiLookupBody body, String clientIp) {
        if (!LETTER.matcher(body.text()).find()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Chữ cần tra phải có ít nhất một chữ cái.");
        }
        AiPipeline.Ask ask = new AiPipeline.Ask(studentId, centerId, body.requestId(), FEATURE, null, SUMMARY, 0, clientIp);
        JsonNode stored = pipeline.replay(ask).orElse(null);
        if (stored == null) {
            Instant now = Instant.now();
            if (enrollments.list(studentId, centerId).stream().noneMatch(e -> e.activeAt(now))) {
                throw new ApiException(HttpStatus.FORBIDDEN, "ENROLLMENT_EXPIRED", "Khoá học đã hết hạn. Nhập mã mới để học tiếp.");
            }
            stored = pipeline.runMetered(ask, () -> price(studentId, body), job(body));
        } else if (!sameRequest(stored, body)) {
            throw new ApiException(HttpStatus.CONFLICT, "REQUEST_ID_REUSED", "Mã yêu cầu này đã được dùng cho một việc khác.");
        } else if (!stored.hasNonNull("view")) {
            throw new ApiException(HttpStatus.CONFLICT, "LOOKUP_EXPIRED", "Kết quả này đã hết hạn. Em tra lại nhé.");
        }
        AiGateway.LookupResult result = json.convertValue(stored.path("view"), AiGateway.LookupResult.class);
        Usage usage = usage(studentId);
        return new AiStudentController.AiLookupView(body.requestId(), result.kind(), result.sourceLanguage(), result.text(), result.word(), result.translation(),
                // Lượt ghi trước khi có trường này (giữ 10 phút): kết quả luôn ở ngôn ngữ em chọn.
                result.targetLanguage() == null ? body.targetLanguage() : result.targetLanguage(), stored.path("paid").asBoolean(),
                usage.freeLeft(), usage.used(), wallets.balance(studentId));
    }

    /** @param used lượt hôm nay (cả lượt trả tiền, không tính lượt lỗi); @param freeLeft lượt miễn phí còn lại */
    record Usage(int used, int freeLeft) {
    }

    Usage usage(UUID studentId) {
        int used = store.lookupsSince(studentId, AiPipeline.dayStart(settings));
        // Trần cứng nhỏ hơn số lượt miễn phí thì trần thắng.
        int free = Math.min(settings.getInt("ai.lookup_free_daily"), settings.getInt("ai.lookup_daily_cap"));
        return new Usage(used, Math.max(0, Math.min(free - used, pipeline.poolLeft(studentId))));
    }

    /** Giá của lượt sắp ghi, chạy TRONG transaction ghi lượt: khoá theo em trước khi đếm, để hai lượt song song không cùng nhận lượt miễn phí cuối. */
    private AiPipeline.Price price(UUID studentId, AiStudentController.AiLookupBody body) {
        store.lockLookups(studentId);
        // Tổng theo mã dùng chung với các tính năng khác: khoá thêm khoá của chúng.
        store.lockFreeTurns(studentId);
        Usage usage = usage(studentId);
        int cap = settings.getInt("ai.lookup_daily_cap");
        if (usage.used() >= cap) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "LOOKUP_DAILY_CAP", "Hôm nay em đã tra đủ " + cap + " lần. Mai tra tiếp nhé.", Map.of("dailyCap", cap));
        }
        if (usage.freeLeft() > 0) {
            return new AiPipeline.Price(0, 1);
        }
        int cost = settings.getInt("ai.cost_lookup");
        if (!body.allowPaid() || (body.acceptedCost() != null && cost > body.acceptedCost())) {
            throw new ApiException(HttpStatus.PAYMENT_REQUIRED, "LOOKUP_NEEDS_PAYMENT", "Em đã dùng hết lượt tra miễn phí.",
                    Map.of("cost", cost, "balance", wallets.balance(studentId), "freeDaily", settings.getInt("ai.lookup_free_daily")));
        }
        return new AiPipeline.Price(cost, 0);
    }

    private static boolean sameRequest(JsonNode stored, AiStudentController.AiLookupBody body) {
        return stored.path("mode").asText().equals(body.mode()) && stored.path("targetLanguage").asText().equals(body.targetLanguage()) && stored.path("chars").asInt() == body.text().length();
    }

    private AiPipeline.Job<AiGateway.LookupInput> job(AiStudentController.AiLookupBody body) {
        return new AiPipeline.Job<>() {
            @Override
            public AiGateway.LookupInput prepare() {
                String context = "word".equals(body.mode()) && body.context() != null && !body.context().isBlank() ? body.context() : null;
                return new AiGateway.LookupInput(body.text(), body.mode(), body.targetLanguage(), context, body.fallbackLanguage());
            }

            @Override
            public JsonNode call(AiGateway.LookupInput input) {
                ObjectNode result = json.createObjectNode();
                result.put("mode", input.mode());
                result.put("targetLanguage", input.targetLanguage());
                result.put("chars", input.text().length());
                result.set("view", json.valueToTree(gateway.lookup(body.requestId(), input)));
                return result;
            }

            @Override
            public JsonNode finish(AiGateway.LookupInput input, JsonNode result, int cost) {
                return ((ObjectNode) result).put("paid", cost > 0 && !worthless(result));
            }

            @Override
            public boolean worthless(JsonNode result) {
                return "same_language".equals(result.path("view").path("kind").asText());
            }
        };
    }
}
