package com.moovpark.moovapp.ai.internal;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * AI giả cho dev, test và e2e: trả đúng hình dạng của hợp đồng mà không gọi mạng. Điểm phát âm suy ra từ giọng nói gửi lên (60 đến 100, cùng giọng thì cùng điểm)
 * nên test đoán được; gợi ý là câu mẫu không chứa đáp án. {@code ProductionConfigGuard} chặn bản này ngoài profile dev.
 */
@Component
@ConditionalOnProperty(name = "moovapp.ai.mode", havingValue = "fake")
class FakeAiGateway implements AiGateway {

    @Override
    public boolean available() {
        return true;
    }

    @Override
    public PronunciationResult pronounce(UUID requestId, String text, String language, byte[] audio, String contentType) {
        int sum = 0;
        for (byte b : audio) {
            sum += b & 0xFF;
        }
        int score = 60 + sum % 41;
        List<WordScore> words = new ArrayList<>();
        List<PronunciationTip> tips = new ArrayList<>();
        for (String word : text.split("\\s+")) {
            if (word.isBlank()) {
                continue;
            }
            words.add(new WordScore(word, score, List.of(new PhonemeScore("/" + word.toLowerCase() + "/", score))));
            if (score < 80 && tips.isEmpty()) {
                tips.add(new PronunciationTip(word, "/" + word.toLowerCase() + "/", "Đọc chậm và rõ âm cuối của từ này."));
            }
        }
        return new PronunciationResult(score, words, tips);
    }

    @Override
    public String hint(UUID requestId, HintInput input) {
        return "Gợi ý " + input.step() + ": em đọc lại đề, gạch chân từ khoá rồi thử loại bớt cách làm chưa hợp lý.";
    }
}
