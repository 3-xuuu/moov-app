package com.moovpark.moovapp.ai.internal;

import com.moovpark.moovapp.code.StudentEnrollments;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.student.ParentSettings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Nút Nghe của popup tra từ (V157): đọc chữ em bôi đen bằng giọng Google của ai-service. Đi cùng công tắc {@code LOOKUP}, miễn phí cho em, không ghi {@code ai_requests}
 * (không lưu chữ nào); trần riêng {@code ai.lookup_speech_daily_cap} lượt mỗi em mỗi ngày. Mọi lỗi ở đây web đều thay bằng giọng của máy.
 */
@Service
class LookupSpeechService {

    /** Mỗi ký tự tính vào hạn mức Google hằng tháng của Moov; dài hơn thì web dùng giọng của máy. */
    static final int MAX_TEXT = 300;
    private static final Logger log = LoggerFactory.getLogger(LookupSpeechService.class);
    private static final Pattern SPEAKABLE = Pattern.compile("[\\p{L}\\p{N}]");

    record Speech(byte[] bytes, String contentType) {
    }

    private final AiPipeline pipeline;
    private final AiGateway gateway;
    private final AiIpGuard ipGuard;
    private final PlatformSettings settings;
    private final ParentSettings parents;
    private final StudentEnrollments enrollments;
    private final RateLimiter limiter;

    LookupSpeechService(AiPipeline pipeline, AiGateway gateway, AiIpGuard ipGuard, PlatformSettings settings, ParentSettings parents, StudentEnrollments enrollments, RateLimiter limiter) {
        this.pipeline = pipeline;
        this.gateway = gateway;
        this.ipGuard = ipGuard;
        this.settings = settings;
        this.parents = parents;
        this.enrollments = enrollments;
        this.limiter = limiter;
    }

    /**
     * @param language một mã của {@link LookupService#TARGETS}
     * @throws ApiException 503 {@code AI_UNAVAILABLE}, 403 {@code AI_NOT_ALLOWED} và {@code ENROLLMENT_EXPIRED}, 400 {@code INVALID_REQUEST} (không có gì để đọc), 429 {@code AI_IP_BLOCKED} và
     *                      {@code LOOKUP_SPEECH_DAILY_CAP}, 502 {@code AI_FAILED} (lượt lỗi không tính)
     */
    Speech speak(UUID studentId, UUID centerId, String text, String language, String clientIp) {
        if (!pipeline.enabled(LookupService.FEATURE) || !gateway.canSynthesize()) {
            throw AiPipeline.Block.AI_OFF.error();
        }
        if (!parents.rules(studentId).aiEnabled()) {
            throw AiPipeline.Block.PARENT_OFF.error();
        }
        Instant now = Instant.now();
        if (enrollments.list(studentId, centerId).stream().noneMatch(e -> e.activeAt(now))) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ENROLLMENT_EXPIRED", "Khoá học đã hết hạn. Nhập mã mới để học tiếp.");
        }
        if (!SPEAKABLE.matcher(text).find()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Chưa có chữ để đọc.");
        }
        if (!ipGuard.allowLookupSpeech(clientIp)) {
            throw AiPipeline.Block.IP_BLOCKED.error();
        }
        // Khoá có ngày nên sang ngày mới là bộ đếm mới; cửa sổ 26 giờ chỉ để dòng đếm tự hết hạn (như StageAiService).
        String dayKey = RateLimiter.key("lookup-speech-day", studentId + ":" + AiPipeline.globalToday(settings));
        int cap = settings.getInt("ai.lookup_speech_daily_cap");
        if (!limiter.tryAcquire(dayKey, cap, Duration.ofHours(26))) {
            // tryAcquire đã đếm cả lượt bị từ chối: trả lại, để Moov nâng trần giữa ngày thì em nghe tiếp được ngay.
            limiter.release(dayKey);
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "LOOKUP_SPEECH_DAILY_CAP", "Hôm nay em đã nghe đủ " + cap + " lần.", Map.of("dailyCap", cap));
        }
        try {
            // Không gửi giọng: ai-service chọn giọng nữ mặc định của từng ngôn ngữ.
            byte[] audio = gateway.synthesizeSpeech(UUID.randomUUID(), text, language, AiGateway.SpeechOptions.DEFAULT).bytes();
            String type = SpeechFiles.sniff(audio);
            if (type == null || audio.length > settings.getInt("read_aloud.max_audio_bytes")) {
                throw new AiGatewayException("BAD_RESPONSE", "Audio không hợp lệ");
            }
            return new Speech(audio, type);
        } catch (RuntimeException e) {
            limiter.release(dayKey);
            // Chỉ ghi MÃ lỗi: chữ em chọn không vào log.
            log.warn("Nút Nghe của tra từ lỗi ({})", e instanceof AiGatewayException g ? g.code() : e.getClass().getSimpleName());
            throw new ApiException(HttpStatus.BAD_GATEWAY, "AI_FAILED", "Chưa đọc được. Em thử lại nhé.");
        }
    }
}
