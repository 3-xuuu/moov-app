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

    /** Dev, test: giải thích giả chỉ ra dòng đầu tiên. {@code error} chứa {@code fake-leak:} thì giải thích là phần chữ sau đó (để test đường chặn lộ lời giải), {@code fake-fail} thì lỗi AI. */
    @Override
    public CodeDebugResult codeDebug(UUID requestId, CodeDebugInput input) {
        String error = input.error() == null ? "" : input.error();
        if (error.contains("fake-fail")) {
            throw new AiGatewayException("UPSTREAM_ERROR", "Giả lập AI lỗi");
        }
        int leak = error.indexOf("fake-leak:");
        if (leak >= 0) {
            return new CodeDebugResult(error.substring(leak + "fake-leak:".length()), 1);
        }
        return new CodeDebugResult("Giả lập: em xem lại dòng 1 và so với đề bài. Lỗi: " + (error.isBlank() ? "đầu ra chưa khớp" : error.lines().findFirst().orElse("")), 1);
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

    /**
     * Dàn bài giả đủ số chương, bài học và bài tập yêu cầu, dạng bài lần lượt theo {@code activityTypes}; chủ đề {@code "fail"} giả lỗi AI. Chủ đề từng bài chứa số thứ tự để
     * test phân biệt được từng mục.
     */
    @Override
    public GeneratedOutline generateOutline(UUID requestId, OutlineInput input) {
        String seed = (input.topic() != null && !input.topic().isBlank() ? input.topic() : "Khoá học").strip();
        if (seed.equalsIgnoreCase("fail")) {
            throw new AiGatewayException("UPSTREAM_ERROR", "Giả lập AI lỗi");
        }
        List<String> types = input.activityTypes() == null || input.activityTypes().isEmpty() ? List.of("MCQ") : input.activityTypes();
        int next = 0;
        List<OutlineModule> modules = new ArrayList<>();
        for (int m = 1; m <= input.modules().size(); m++) {
            ModuleSize size = input.modules().get(m - 1);
            List<OutlineLesson> lessons = new ArrayList<>();
            for (int l = 1; l <= size.lessons(); l++) {
                List<OutlinePlanEntry> plan = new ArrayList<>();
                for (int a = 1; a <= size.activitiesPerLesson(); a++) {
                    plan.add(new OutlinePlanEntry(types.get(next++ % types.size()), esc(seed) + " " + m + "." + l + "." + a));
                }
                lessons.add(new OutlineLesson("Bài " + m + "." + l, "Mục tiêu bài " + m + "." + l, plan));
            }
            modules.add(new OutlineModule("Chương " + m, lessons));
        }
        return new GeneratedOutline(seed.length() > 150 ? seed.substring(0, 150) : seed, "Khoá học giả về " + esc(seed) + ".", modules);
    }

    /** Dịch giả: thêm tiền tố ngôn ngữ vào tên bài, nội dung giữ nguyên (nên luôn qua được {@code ActivityCodec}); tên bài chứa {@code "fail"} giả lỗi AI. */
    @Override
    public GeneratedActivity translateActivity(UUID requestId, String targetLanguage, String type, String title, JsonNode content) {
        if (title.toLowerCase().contains("fail")) {
            throw new AiGatewayException("UPSTREAM_ERROR", "Giả lập AI lỗi");
        }
        String translated = "[" + targetLanguage + "] " + title;
        return new GeneratedActivity(type, translated.length() > 200 ? translated.substring(0, 200) : translated, null, null, content);
    }

    @Override
    public List<TranslatedText> translateTexts(UUID requestId, String targetLanguage, List<TextItem> texts) {
        return texts.stream().map(item -> {
            if (item.text().toLowerCase().contains("fail")) {
                throw new AiGatewayException("UPSTREAM_ERROR", "Giả lập AI lỗi");
            }
            String translated = "[" + targetLanguage + "] " + item.text();
            return new TranslatedText(item.key(), translated.length() > item.max() ? translated.substring(0, item.max()) : translated);
        }).toList();
    }

    /** Chỉ đọc file chữ (TXT, MD, CSV): dev và test không cần bộ đọc PDF hay Office, bộ đọc thật nằm ở ai-service. Loại khác là {@code FILE_TYPE_NOT_SUPPORTED} như ai-service. */
    @Override
    public String extractText(UUID requestId, byte[] file, String fileName, String contentType) {
        String name = fileName == null ? "" : fileName.toLowerCase(java.util.Locale.ROOT);
        boolean text = name.endsWith(".txt") || name.endsWith(".md") || name.endsWith(".csv") || (contentType != null && contentType.toLowerCase(java.util.Locale.ROOT).startsWith("text/"));
        if (!text) {
            throw new AiGatewayException("FILE_TYPE_NOT_SUPPORTED", "Giả lập: chỉ đọc file chữ");
        }
        String content = new String(file, java.nio.charset.StandardCharsets.UTF_8).strip();
        if (content.isEmpty()) {
            throw new AiGatewayException("FILE_NO_TEXT", "Giả lập: file không có chữ");
        }
        return content;
    }

    private static String esc(String text) {
        return text.replace("\\", "").replace("\"", "'").replaceAll("[\\p{Cntrl}{}]", " ");
    }
}
