package com.moovpark.moovapp.ai.internal;

import com.moovpark.moovapp.content.ReadAloudAudio;
import com.moovpark.moovapp.learning.SpeakingScores;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.error.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

/**
 * Giọng mẫu của bài luyện nói (moov-ai-be#11): câu chưa có file của giáo viên thì đọc bằng giọng Google của ai-service. Dựng ở lần bấm đầu tiên rồi lưu vào kho audio đọc to của trung tâm chủ khoá,
 * nên Moov trả tiền TTS một lần cho mỗi câu và mọi khoá đang có dùng được ngay, không phải xuất bản lại.
 *
 * <p>Chỉ gửi câu giáo viên soạn, không có dữ liệu của em, nên KHÔNG xét công tắc AI của phụ huynh (như đọc to K8). Miễn phí cho em, không ghi {@code ai_requests}. Mọi lỗi ở đây web đều thay bằng giọng của máy.</p>
 */
@Service
class SpeakingSampleService {

    private static final Logger log = LoggerFactory.getLogger(SpeakingSampleService.class);

    private final AiPipeline pipeline;
    private final AiGateway gateway;
    private final AiIpGuard ipGuard;
    private final SpeakingScores speakingScores;
    private final ReadAloudAudio audio;
    private final PlatformSettings settings;
    private final RateLimiter limiter;

    SpeakingSampleService(AiPipeline pipeline, AiGateway gateway, AiIpGuard ipGuard, SpeakingScores speakingScores, ReadAloudAudio audio, PlatformSettings settings, RateLimiter limiter) {
        this.pipeline = pipeline;
        this.gateway = gateway;
        this.ipGuard = ipGuard;
        this.speakingScores = speakingScores;
        this.audio = audio;
        this.settings = settings;
        this.limiter = limiter;
    }

    /**
     * Đường phát câu mẫu. Câu đã có audio thì trả ngay, kể cả khi AI đang tắt; chưa có thì gọi TTS (ngoài transaction) rồi lưu.
     *
     * @param examAttemptId lần thi đang mở nếu câu nằm trong đề thi, null là bài luyện thường
     * @throws ApiException các lỗi của {@link SpeakingScores#resolve}; 400 {@code INVALID_REQUEST} (không có gì để đọc), 503 {@code AI_UNAVAILABLE}, 409 {@code CENTER_NOT_EDITABLE}, 429 {@code AI_IP_BLOCKED} và
     *                      {@code SPEAKING_SAMPLE_DAILY_CAP}, 502 {@code AI_FAILED} (lượt lỗi không tính)
     */
    String audioUrl(UUID studentId, UUID centerId, UUID courseId, UUID activityId, String itemId, UUID examAttemptId, String clientIp) {
        String sentence = speakingScores.resolve(studentId, centerId, courseId, activityId, itemId, examAttemptId).sentence();
        ReadAloudAudio.Sample sample = audio.sample(courseId, PronunciationService.LANGUAGE, sentence)
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Chưa có chữ để đọc."));
        if (sample.audioUrl() != null) {
            return sample.audioUrl();
        }
        // read_aloud.enabled là công tắc tổng của mọi audio TTS lưu lại (Moov trả tiền), nên câu mẫu cũng theo nó.
        if (!pipeline.enabled() || !settings.getBoolean("read_aloud.enabled") || !gateway.canSynthesize()) {
            throw AiPipeline.Block.AI_OFF.error();
        }
        audio.requireSavable(sample);
        if (!ipGuard.allowSpeakingSample(clientIp)) {
            throw AiPipeline.Block.IP_BLOCKED.error();
        }
        // Chỉ đếm lượt DỰNG MỚI, cùng trần với nút Nghe của tra từ nhưng bộ đếm riêng. Khoá có ngày nên sang ngày mới là bộ đếm mới (như LookupSpeechService).
        String dayKey = RateLimiter.key("speaking-sample-day", studentId + ":" + AiPipeline.globalToday(settings));
        int cap = settings.getInt("ai.lookup_speech_daily_cap");
        if (!limiter.tryAcquire(dayKey, cap, Duration.ofHours(26))) {
            limiter.release(dayKey);
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "SPEAKING_SAMPLE_DAILY_CAP", "Hôm nay em đã nghe đủ " + cap + " câu mẫu mới.", Map.of("dailyCap", cap));
        }
        try {
            // Cùng giọng và tốc độ với đọc to, và ghi tên giọng: trung tâm mua Giọng đọc AI sau này gặp đúng chữ này thì dùng lại, không trả tiền lần hai.
            String voice = settings.get("read_aloud.voices").path(sample.language()).asText(null);
            byte[] bytes = gateway.synthesizeSpeech(UUID.randomUUID(), sample.plain(), sample.language(), new AiGateway.SpeechOptions(voice, settings.getInt("read_aloud.speed_percent"))).bytes();
            return audio.saveSample(sample, bytes, voice);
        } catch (RuntimeException e) {
            limiter.release(dayKey);
            log.warn("Giọng mẫu luyện nói lỗi ({})", e instanceof AiGatewayException g ? g.code() : e instanceof ApiException a ? a.code() : e.getClass().getSimpleName());
            throw new ApiException(HttpStatus.BAD_GATEWAY, "AI_FAILED", "Chưa đọc được. Em thử lại nhé.");
        }
    }
}
