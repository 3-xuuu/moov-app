package com.moovpark.moovapp.ai.internal;

import java.util.List;
import java.util.UUID;

/**
 * Cổng tới dịch vụ AI (hợp đồng ở plan GĐ2 mục 6). Ba bản: {@code off} (mặc định, prod cho tới khi có engine thật: ẩn mọi nút AI), {@code fake} (dev, test) và
 * {@code http} (dịch vụ AI thật). Không bản nào được gửi dữ liệu cá nhân: chỉ câu mẫu, giọng nói của lượt chấm, đề bài đã bỏ định dạng và đáp án. Mọi lỗi và timeout
 * là {@link AiGatewayException}: người gọi hoàn credit.
 *
 * <p>Sinh bài ({@code /v1/generate}) và dịch ({@code /v1/translate}) của hợp đồng thuộc B19 (Studio): thêm vào đây cùng nơi dùng chúng.</p>
 */
interface AiGateway {

    record PhonemeScore(String ipa, int score) {
    }

    record WordScore(String text, int score, List<PhonemeScore> phonemes) {
    }

    record PronunciationTip(String word, String ipa, String text) {
    }

    /** @param score 0 đến 100 */
    record PronunciationResult(int score, List<WordScore> words, List<PronunciationTip> tips) {
    }

    /** @param correctAnswer chỉ gửi cho AI ở server, học sinh không bao giờ nhận; @param previousHints các gợi ý trước của bài này, theo thứ tự */
    record HintInput(String language, String activityType, String question, String correctAnswer, String studentAnswer, List<String> previousHints, int step) {
    }

    /** Bản này có gọi được AI không ({@code off} là không): cùng công tắc {@code ai.enabled} quyết định nút AI có hiện hay không. */
    boolean available();

    /**
     * @param requestId mã mờ của lượt (uuid, không gắn với học sinh)
     * @throws AiGatewayException AI lỗi, quá giờ hay trả sai định dạng
     */
    PronunciationResult pronounce(UUID requestId, String text, String language, byte[] audio, String contentType);

    /** @return lời gợi ý (chưa qua kiểm tra lộ đáp án: việc của người gọi) */
    String hint(UUID requestId, HintInput input);
}
