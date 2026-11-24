package com.moovpark.moovapp.ai.internal;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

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

    private static final ObjectMapper JSON = new ObjectMapper();

    /**
     * Bài giả đúng hình dạng {@code ActivityContent} của từng loại (qua được {@code ActivityCodec}), nội dung lấy từ chủ đề hay chữ nguồn để test thấy được. Loại chưa
     * hỗ trợ (như ai-service đợt 1) báo {@code ACTIVITY_TYPE_NOT_SUPPORTED}; chủ đề {@code "fail"} giả lỗi AI để test đường lỗi.
     */
    @Override
    public GeneratedActivity generateActivity(UUID requestId, ActivityDraftInput input) {
        String seed = (input.topic() != null && !input.topic().isBlank() ? input.topic() : input.sourceText() == null ? "bài" : input.sourceText()).strip();
        if (seed.equalsIgnoreCase("fail")) {
            throw new AiGatewayException("UPSTREAM_ERROR", "Giả lập AI lỗi");
        }
        String word = seed.length() > 40 ? seed.substring(0, 40) : seed;
        String json = switch (input.requestedType()) {
            case "MCQ" -> "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Câu hỏi về " + esc(word) + "?\"}],\"options\":[{\"id\":\"a\",\"text\":\"Đúng\",\"correct\":true},{\"id\":\"b\",\"text\":\"Sai\",\"correct\":false}],\"multiple\":false,\"explanation\":\"Giải thích.\"}";
            case "FILL_BLANK" -> "{\"text\":\"" + esc(word) + " là {{1}}.\",\"blanks\":[{\"answers\":[\"đáp án\"],\"caseSensitive\":false}],\"explanation\":\"Giải thích.\"}";
            case "MATCH" -> "{\"pairs\":[{\"id\":\"p1\",\"left\":\"Một\",\"leftImageMediaId\":null,\"right\":\"One\"},{\"id\":\"p2\",\"left\":\"Hai\",\"leftImageMediaId\":null,\"right\":\"Two\"}],\"explanation\":\"Giải thích.\"}";
            case "ORDER" -> "{\"items\":[{\"id\":\"w1\",\"text\":\"The\"},{\"id\":\"w2\",\"text\":\"cat\"},{\"id\":\"w3\",\"text\":\"sleeps\"}],\"explanation\":\"Giải thích.\"}";
            case "FLASHCARD" -> "{\"cards\":[{\"front\":\"" + esc(word) + "\",\"back\":\"nghĩa\",\"imageMediaId\":null,\"audioMediaId\":null}]}";
            default -> throw new AiGatewayException("ACTIVITY_TYPE_NOT_SUPPORTED", "Chưa hỗ trợ loại " + input.requestedType());
        };
        try {
            JsonNode content = JSON.readTree(json);
            return new GeneratedActivity(input.requestedType(), "Bài " + input.requestedType() + ": " + word, "FLASHCARD".equals(input.requestedType()) ? Integer.valueOf(0) : input.points(),
                    input.section(), content);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String esc(String text) {
        return text.replace("\\", "").replace("\"", "'").replaceAll("[\\p{Cntrl}{}]", " ");
    }
}
