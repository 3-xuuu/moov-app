package com.moovpark.moovapp.ai.internal;

import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

/**
 * Kiểm một câu luyện nói lúc giáo viên soạn (moov-ai-be#7): máy chấm từ chối câu có chữ số hay từ lạ, em đọc đúng cũng không có điểm. Chỉ là lời nhắc,
 * nên mọi lý do không hỏi được (AI tắt, máy chấm chưa nối, quá hạn mức) đều trả {@code checked = false} và giáo viên vẫn lưu được câu.
 */
@Service
class SpeechCheckService {

    record SpeechCheckView(boolean checked, boolean supported, List<String> unsupportedWords) {
    }

    private static final SpeechCheckView UNCHECKED = new SpeechCheckView(false, true, List.of());
    private static final Logger log = LoggerFactory.getLogger(SpeechCheckService.class);

    private final AiGateway gateway;
    private final PlatformSettings settings;
    private final RateLimiter limiter;

    SpeechCheckService(AiGateway gateway, PlatformSettings settings, RateLimiter limiter) {
        this.gateway = gateway;
        this.settings = settings;
        this.limiter = limiter;
    }

    /** Không phụ thuộc {@code ai.pronunciation_enabled}: giáo viên soạn bài trước ngày bật chấm cũng cần biết câu nào hỏng. */
    SpeechCheckView check(UUID centerId, String text) {
        if (!settings.getBoolean("ai.enabled") || !gateway.available()
                || !limiter.tryAcquire(RateLimiter.key("speech-check", centerId.toString()), settings.getInt("ai.pronunciation_check_per_minute"), Duration.ofMinutes(1))) {
            return UNCHECKED;
        }
        try {
            // Máy chấm mới chỉ có tiếng Anh, như lúc chấm.
            AiGateway.SentenceCheck result = gateway.checkSentence(text.strip(), PronunciationService.LANGUAGE);
            return new SpeechCheckView(true, result.supported(), result.unsupportedWords());
        } catch (AiGatewayException e) {
            log.debug("Không kiểm được câu luyện nói: {}", e.code());
            return UNCHECKED;
        }
    }
}
