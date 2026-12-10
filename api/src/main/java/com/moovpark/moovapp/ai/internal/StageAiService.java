package com.moovpark.moovapp.ai.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.code.StudentEnrollments;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.crypto.PiiCipher;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.text.FreeTextPolicy;
import com.moovpark.moovapp.student.ParentSettings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Proxy AI cho extension {@code text2speech} và {@code translate} của Sân khấu Khối (bài B8) và khối {@code Translator} của Xưởng App (Nhóm 11, K9). Bộ chạy nằm trong iframe sandbox không ra được
 * mạng; cửa sổ cha của app học sinh nhận {@code postMessage} từ nó và gọi hai endpoint ở {@link StageAiController}, endpoint gọi vào đây.
 *
 * <p>Trình tự theo {@link AiPipeline} (cùng thứ tự các bước), NHƯNG không đi qua {@code AiPipeline.run}: lượt ở đây miễn phí cho em (Moov trả), ngắn và liên tiếp (hoạt hình đọc từng câu), nên không dùng
 * giờ nghỉ {@code ai.cooldown_seconds} và trần ngày {@code ai.daily_cap} chung với gợi ý (một đoạn hội thoại sẽ ăn hết lượt gợi ý của em), không ghi {@code ai_requests} (không bảng mới, không lưu chữ nào),
 * và khoá IP bất thường của gợi ý ({@link AiIpGuard}) không bị lớp học chung một IP làm kích hoạt. Thay vào đó có bộ đếm RIÊNG, đọc từ setting {@code stage_ai.*}:</p>
 * <ol>
 *   <li>công tắc tổng {@code ai.enabled}, công tắc riêng ({@code ai.stage_speech_enabled}, {@code ai.stage_translate_enabled}) và cổng sẵn sàng ({@code off} thì tắt hẳn);</li>
 *   <li>em còn ít nhất một khoá trong hạn ({@link StudentEnrollments}); đăng nhập và máy đang học do controller kiểm trước;</li>
 *   <li>phụ huynh cho dùng AI ({@code ParentSettings.rules().aiEnabled()});</li>
 *   <li>kiểm chữ và ngôn ngữ (trước các bộ đếm: lượt sai đầu vào không tốn hạn mức);</li>
 *   <li>trần theo IP mỗi phút (khoá HMAC của IP), theo em mỗi phút và mỗi ngày (múi giờ trung tâm);</li>
 *   <li>gọi AI (không có transaction DB); lỗi thì trả lại lượt của em (trần IP giữ nguyên: máy dò gọi lỗi liên tục vẫn bị chặn).</li>
 * </ol>
 * Không có dữ liệu cá nhân nào đi tới AI: chỉ chữ đã lọc và mã ngôn ngữ; {@code requestId} là uuid ngẫu nhiên mỗi lượt, không gắn với em. Chữ không được ghi vào log.
 */
@Service
class StageAiService {

    private static final Logger log = LoggerFactory.getLogger(StageAiService.class);
    static final String SPEECH = "STAGE_SPEECH";
    static final String TRANSLATE = "STAGE_TRANSLATE";

    /** @param maxChars trần độ dài một đoạn chữ; @param perMinute trần lượt mỗi phút của em; @param languages ngôn ngữ nhận (mã hai chữ) */
    record Status(boolean speechEnabled, boolean translateEnabled, boolean parentAllowed, int maxChars, int perMinute, List<String> languages) {
    }

    record Speech(byte[] bytes, String contentType) {
    }

    record Translation(String text, String language) {
    }

    private final AiPipeline pipeline;
    private final AiGateway gateway;
    private final PlatformSettings settings;
    private final ParentSettings parents;
    private final StudentEnrollments enrollments;
    private final RateLimiter limiter;
    private final CenterLookup centers;
    private final PiiCipher pii;

    StageAiService(AiPipeline pipeline, AiGateway gateway, PlatformSettings settings, ParentSettings parents, StudentEnrollments enrollments, RateLimiter limiter, CenterLookup centers, PiiCipher pii) {
        this.pipeline = pipeline;
        this.gateway = gateway;
        this.settings = settings;
        this.parents = parents;
        this.enrollments = enrollments;
        this.limiter = limiter;
        this.centers = centers;
        this.pii = pii;
    }

    /** Trạng thái cho cửa sổ cha: hai công tắc đã tính cả công tắc tổng và cổng (đọc công tắc tổng MỘT lần, như {@code /ai/status}). Không gọi AI, không tính hạn mức. */
    Status status(UUID studentId) {
        boolean master = pipeline.enabled();
        return new Status(master && pipeline.featureOn(SPEECH) && gateway.canSynthesize(), master && pipeline.featureOn(TRANSLATE), parents.rules(studentId).aiEnabled(), settings.getInt("stage_ai.max_chars"),
                settings.getInt("stage_ai.per_minute"), languages());
    }

    Speech speech(UUID studentId, UUID centerId, String rawText, String rawLanguage, String ip) {
        if (!pipeline.enabled(SPEECH) || !gateway.canSynthesize()) {
            throw unavailable();
        }
        Held held = gate(studentId, centerId, rawText, rawLanguage, ip);
        try {
            AiGateway.SpeechAudio audio = gateway.synthesizeSpeech(UUID.randomUUID(), held.text(), held.language(), AiGateway.SpeechOptions.DEFAULT);
            String type = SpeechFiles.sniff(audio.bytes());
            if (type == null || audio.bytes().length > settings.getInt("read_aloud.max_audio_bytes")) {
                // Loại thật nhận từ NỘI DUNG, không tin Content-Type của ai-service; file lạ (html, quá lớn) không được chuyển cho em.
                throw new AiGatewayException("BAD_RESPONSE", "Audio không hợp lệ");
            }
            return new Speech(audio.bytes(), type);
        } catch (RuntimeException e) {
            throw failed(held, e);
        }
    }

    Translation translate(UUID studentId, UUID centerId, String rawText, String rawLanguage, String ip) {
        if (!pipeline.enabled(TRANSLATE)) {
            throw unavailable();
        }
        Held held = gate(studentId, centerId, rawText, rawLanguage, ip);
        try {
            // Bản dịch có thể dài hơn câu gốc (tiếng Việt sang Nhật...): cho gấp đôi trần, đủ rộng cho câu ngắn và vẫn có trần.
            String translated = gateway.translateShort(UUID.randomUUID(), held.language(), held.text(), settings.getInt("stage_ai.max_chars") * 2);
            return new Translation(translated, held.language());
        } catch (RuntimeException e) {
            throw failed(held, e);
        }
    }

    // ── Các bước chung ────────────────────────────────────────────────────────

    private record Held(String text, String language, List<String> keys) {
    }

    private Held gate(UUID studentId, UUID centerId, String rawText, String rawLanguage, String ip) {
        // 2. Khoá còn hạn.
        Instant now = Instant.now();
        if (enrollments.list(studentId, centerId).stream().noneMatch(e -> e.activeAt(now))) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ENROLLMENT_EXPIRED", "Khoá học đã hết hạn. Nhập mã mới để học tiếp.");
        }
        // 3. Phụ huynh.
        if (!parents.rules(studentId).aiEnabled()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "AI_NOT_ALLOWED", "Phụ huynh chưa cho phép em dùng trợ lý AI.");
        }
        // 4. Đầu vào (không tốn hạn mức).
        String language = language(rawLanguage);
        String text = text(rawText);
        // 5. Hạn mức: IP trước (một em hay một lớp), rồi em mỗi phút, rồi em mỗi ngày.
        List<String> held = new ArrayList<>();
        String ipKey = "stage-ai-ip:" + pii.blindIndex("stage-ai-ip", ip);
        if (!limiter.tryAcquire(ipKey, settings.getInt("stage_ai.ip_per_minute"), Duration.ofMinutes(1))) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "STAGE_AI_IP_LIMITED", "Mạng này gửi quá nhiều yêu cầu. Hãy thử lại sau một chút.");
        }
        String minuteKey = RateLimiter.key("stage-ai-min", studentId + ":" + centerId);
        if (!limiter.tryAcquire(minuteKey, settings.getInt("stage_ai.per_minute"), Duration.ofMinutes(1))) {
            // tryAcquire đã đếm cả lượt bị từ chối: trả lại, để lượt bị chặn không kéo dài thời gian chờ của em hay làm hạn mức nới ra rồi vẫn thiếu.
            limiter.release(minuteKey);
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "STAGE_AI_RATE_LIMITED", "Em chờ một chút rồi thử tiếp nhé.");
        }
        held.add(minuteKey);
        // Khoá có ngày (múi giờ trung tâm) nên sang ngày mới là bộ đếm mới; cửa sổ 26 giờ chỉ để dòng đếm tự hết hạn (như AiPipeline).
        String dayKey = RateLimiter.key("stage-ai-day", studentId + ":" + centerId + ":" + LocalDate.now(centers.learningSettings(centerId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm.")).zone()));
        if (!limiter.tryAcquire(dayKey, settings.getInt("stage_ai.per_day"), Duration.ofHours(26))) {
            limiter.release(dayKey);
            release(held);
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "STAGE_AI_DAILY_CAP", "Hôm nay em đã dùng hết số lượt đọc và dịch. Mai quay lại nhé.");
        }
        held.add(dayKey);
        return new Held(text, language, held);
    }

    /** Chữ đã lọc: xuống dòng thành dấu cách, cắt đầu cuối; có đường dẫn, email, tên miền, số điện thoại, ký tự ẩn hay không có chữ nào thì từ chối ({@link FreeTextPolicy}). */
    String text(String raw) {
        int max = settings.getInt("stage_ai.max_chars");
        String flat = raw == null ? "" : raw.replaceAll("[\\r\\n\\t]+", " ").strip();
        if (flat.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "STAGE_TEXT_INVALID", "Chưa có chữ để đọc hay dịch.");
        }
        if (flat.codePointCount(0, flat.length()) > max) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "STAGE_TEXT_TOO_LONG", "Câu quá dài (tối đa " + max + " ký tự).");
        }
        String accepted = FreeTextPolicy.accept(flat, 1, max);
        if (accepted == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "STAGE_TEXT_NOT_ALLOWED", "Câu này không dùng được: đừng ghi đường dẫn, email, số điện thoại hay ký tự lạ.");
        }
        return accepted;
    }

    /** Mã ngôn ngữ chính ({@code en-US} thành {@code en}, chữ thường) và phải nằm trong {@code stage_ai.languages}. */
    String language(String raw) {
        String code = raw == null ? "" : raw.strip().toLowerCase(Locale.ROOT);
        int dash = code.indexOf('-');
        String primary = dash > 0 ? code.substring(0, dash) : code;
        if (!languages().contains(primary)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "STAGE_LANGUAGE_INVALID", "Ngôn ngữ này chưa dùng được.");
        }
        return primary;
    }

    private List<String> languages() {
        return Arrays.stream(settings.get("stage_ai.languages").asText("").split(",")).map(String::strip).filter(s -> !s.isEmpty()).toList();
    }

    private ApiException failed(Held held, RuntimeException cause) {
        if (cause instanceof ApiException api) {
            release(held.keys());
            return api;
        }
        String code = cause instanceof AiGatewayException g ? g.code() : "UNEXPECTED";
        // Chỉ ghi MÃ lỗi: chữ của em không vào log.
        log.warn("Lượt AI của Sân khấu lỗi ({})", code);
        release(held.keys());
        return switch (code) {
            case "LANGUAGE_NOT_SUPPORTED", "VOICE_NOT_FOUND" -> new ApiException(HttpStatus.BAD_REQUEST, "STAGE_LANGUAGE_INVALID", "Ngôn ngữ này chưa dùng được.");
            // Hết credit hay sai khoá của Moov: thử lại không đổi được gì và không phải lỗi của em.
            case "NO_CREDIT", "NOT_CONFIGURED" -> unavailable();
            default -> new ApiException(HttpStatus.BAD_GATEWAY, "STAGE_AI_FAILED", "Trợ lý đang bận, em thử lại sau nhé.");
        };
    }

    private void release(List<String> keys) {
        keys.forEach(limiter::release);
    }

    private static ApiException unavailable() {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "STAGE_AI_UNAVAILABLE", "Tính năng đọc và dịch đang tạm tắt.");
    }
}
