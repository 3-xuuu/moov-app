package com.moovpark.moovapp.ai.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.aicredit.AiWallets;
import com.moovpark.moovapp.content.ReadingText;
import com.moovpark.moovapp.learning.SpeakingScores;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.web.UploadedFile;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

/**
 * Chấm phát âm một câu của bài luyện nói (B18). Giọng nói chỉ đi từ request tới AI, không lưu (plan GĐ2 mục 8, điểm 6). Điểm ghi vào {@code speaking_scores} (module
 * {@code learning}) trong cùng transaction ghi DONE: nộp bài và nộp đề thi đọc điểm đã lưu, không tin client.
 */
@Service
class PronunciationService {

    static final String LANGUAGE = "en";
    /** Trần của ai-service (hợp đồng 4.2): file lớn hơn thì chặn ở đây, khỏi trừ rồi hoàn Kim cương. Câu ngắn còn theo {@code ai.audio_max_bytes}, {@code ai.audio_max_seconds}. */
    private static final int MAX_AUDIO_BYTES = 2_000_000;
    /** Đoạn dài ({@link ReadingText#isLong}): ghi tới 60 giây. Là trần của máy chấm nên không phải setting. */
    static final int LONG_MAX_SECONDS = 60;

    private final AiPipeline pipeline;
    private final AiGateway gateway;
    private final SpeakingScores speakingScores;
    private final PlatformSettings settings;
    private final AiWallets wallets;
    private final ObjectMapper json;

    PronunciationService(AiPipeline pipeline, AiGateway gateway, SpeakingScores speakingScores, PlatformSettings settings, AiWallets wallets, ObjectMapper json) {
        this.pipeline = pipeline;
        this.gateway = gateway;
        this.speakingScores = speakingScores;
        this.settings = settings;
        this.wallets = wallets;
        this.json = json;
    }

    /** Giọng nói đã kiểm tra của một lượt. */
    private record Prepared(AudioFiles.Audio audio) {
    }

    /**
     * @param examAttemptId lần thi đang mở (chấm câu Nói trong lúc thi); null là bài luyện thường
     * @param durationMs độ dài giọng nói app đo, null nếu không gửi
     * @throws com.moovpark.moovapp.shared.error.ApiException các lỗi của {@link SpeakingScores#resolve}; 400 {@code AUDIO_INVALID}, {@code AUDIO_TOO_LONG}; 413
     *         {@code AUDIO_TOO_LARGE}; và các lỗi của {@link AiPipeline}
     */
    AiStudentController.AiPronunciationView pronounce(HttpServletRequest request, UUID studentId, UUID centerId, UUID requestId, UUID courseId, UUID activityId, String itemId,
                                                      UUID examAttemptId, Integer durationMs, Integer acceptedCost, String clientIp) {
        // Trong đề thi không tính tiền và không ăn lượt ngày, kể cả đọc lại (chủ dự án 30/12): Kim cương chỉ dùng cho luyện tập. Trần `ai.daily_cap` vẫn chặn lạm dụng;
        // `resolve` kiểm lần thi còn mở và bài thuộc đề, nên không gửi bừa mã lần thi để luyện miễn phí được.
        int cost = examAttemptId != null ? 0 : settings.getInt("ai.cost_pronunciation");
        AiPipeline.Ask probe = new AiPipeline.Ask(studentId, centerId, requestId, "PRONUNCIATION", activityId, null, cost, clientIp);
        JsonNode stored = pipeline.replay(probe).orElse(null);
        if (stored == null) {
            SpeakingScores.Target target = speakingScores.resolve(studentId, centerId, courseId, activityId, itemId, examAttemptId);
            AiPipeline.Ask ask = new AiPipeline.Ask(studentId, centerId, requestId, "PRONUNCIATION", activityId, target.sentence(), cost, clientIp).withAcceptedCost(acceptedCost);
            stored = pipeline.run(ask, new AiPipeline.Job<Prepared>() {
                @Override
                public Prepared prepare() {
                    // Multipart chỉ được phân tích ở đây, SAU các cổng quyền và hạn mức (UploadedFile): request bị chặn không bắt máy chủ ghi file tạm.
                    boolean longText = ReadingText.isLong(target.sentence());
                    int maxBytes = longText ? MAX_AUDIO_BYTES : settings.getInt("ai.audio_max_bytes");
                    int maxSeconds = longText ? LONG_MAX_SECONDS : settings.getInt("ai.audio_max_seconds");
                    return new Prepared(AudioFiles.read(UploadedFile.require(request, "audio"), maxBytes, maxSeconds, durationMs));
                }

                /** Câu chưa có điểm trong ngữ cảnh này: đọc lần đầu, miễn phí. Bản ghi hỏng không ghi điểm nên lần sau vẫn là lần đầu. */
                @Override
                public String alwaysFreeKey() {
                    if (speakingScores.scoredItems(studentId, centerId, activityId, target.context()).contains(itemId)) {
                        return null;
                    }
                    return RateLimiter.key("ai-first-read", studentId + ":" + centerId + ":" + activityId + ":" + target.context() + ":" + itemId);
                }

                @Override
                public JsonNode call(Prepared prepared) {
                    return json.valueToTree(gateway.pronounce(requestId, target.sentence(), LANGUAGE, prepared.audio().bytes(), prepared.audio().contentType()));
                }

                @Override
                public JsonNode finish(Prepared prepared, JsonNode result) {
                    SpeakingScores.Saved saved = speakingScores.record(studentId, centerId, activityId, itemId, target.context(), result.path("score").asInt());
                    return ((com.fasterxml.jackson.databind.node.ObjectNode) result.deepCopy()).put("best", saved.best()).put("attempts", saved.attempts());
                }
            });
        }
        try {
            AiGateway.PronunciationResult result = json.treeToValue(stored, AiGateway.PronunciationResult.class);
            return new AiStudentController.AiPronunciationView(requestId, result.score(), result.accuracy(), result.fluency(), result.completeness(), stored.path("best").asInt(),
                    stored.path("attempts").asInt(), result.words(), result.tips(), wallets.balance(studentId));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Kết quả chấm phát âm đã lưu không đọc được", e);
        }
    }

    /** Các câu đã có điểm trong ngữ cảnh đó; cùng cách kiểm quyền với chấm phát âm. */
    List<String> reads(UUID studentId, UUID centerId, UUID courseId, UUID activityId, UUID examAttemptId) {
        return speakingScores.reads(studentId, centerId, courseId, activityId, examAttemptId);
    }
}
