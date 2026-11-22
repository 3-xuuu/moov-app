package com.moovpark.moovapp.ai.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.moovpark.moovapp.shared.web.OutboundHttp;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Dịch vụ AI thật qua HTTPS (hợp đồng plan GĐ2 mục 6): header {@code X-Api-Key} và {@code X-Request-Id}; timeout kết nối 3 giây, đọc 10 giây ({@link OutboundHttp}). Mọi lỗi HTTP,
 * timeout và phản hồi sai định dạng là {@link AiGatewayException}. Phản hồi là dữ liệu không tin cậy: kiểm tra kiểu, kẹp điểm vào 0 đến 100 và cắt độ dài, để một
 * engine lỗi không ghi rác vào nhật ký hay điểm của em.
 */
@Component
@ConditionalOnProperty(name = "moovapp.ai.mode", havingValue = "http")
class HttpAiGateway implements AiGateway {

    private static final int MAX_WORDS = 60;
    private static final int MAX_PHONEMES = 20;
    private static final int MAX_TIPS = 10;
    private static final int MAX_TEXT = 200;
    private static final int MAX_HINT = 1_000;

    private final RestClient client;

    HttpAiGateway(AiProperties properties, RestClient.Builder builder) {
        // Dev chạy engine cục bộ được qua http://localhost; ngoài ra bắt buộc https. Prod còn bị ProductionConfigGuard chặn từ trước.
        if (!secure(properties.baseUrl()) || properties.apiKey().isEmpty()) {
            throw new IllegalStateException("moovapp.ai.mode=http cần moovapp.ai.base-url (https) và moovapp.ai.api-key");
        }
        this.client = builder.requestFactory(OutboundHttp.requestFactory()).baseUrl(properties.baseUrl())
                .defaultHeader("X-Api-Key", properties.apiKey()).build();
    }

    /** https, hoặc http tới chính máy này (so TÊN MÁY đã phân tích: "http://localhost.evil.com" không phải localhost). */
    static boolean secure(String baseUrl) {
        try {
            java.net.URI uri = java.net.URI.create(baseUrl);
            if ("https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null) {
                return true;
            }
            return "http".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null
                    && java.util.Set.of("localhost", "127.0.0.1", "[::1]").contains(uri.getHost().toLowerCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    @Override
    public boolean available() {
        return true;
    }

    @Override
    public PronunciationResult pronounce(UUID requestId, String text, String language, byte[] audio, String contentType) {
        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("text", text);
        body.add("language", language);
        HttpHeaders audioHeaders = new HttpHeaders();
        audioHeaders.setContentType(MediaType.parseMediaType(contentType));
        body.add("audio", new HttpEntity<>(new ByteArrayResource(audio) {
            @Override
            public String getFilename() {
                return "audio";
            }
        }, audioHeaders));
        JsonNode response = call(() -> client.post().uri("/v1/pronunciation").header("X-Request-Id", requestId.toString())
                .contentType(MediaType.MULTIPART_FORM_DATA).body(body).retrieve().body(JsonNode.class));
        JsonNode score = response.path("score");
        if (!score.isNumber()) {
            throw new AiGatewayException("BAD_RESPONSE", "Phản hồi chấm phát âm thiếu score");
        }
        List<WordScore> words = new ArrayList<>();
        for (JsonNode word : limited(response.path("words"), MAX_WORDS)) {
            List<PhonemeScore> phonemes = new ArrayList<>();
            for (JsonNode phoneme : limited(word.path("phonemes"), MAX_PHONEMES)) {
                phonemes.add(new PhonemeScore(text(phoneme.path("ipa")), clamp(phoneme.path("score"))));
            }
            words.add(new WordScore(text(word.path("text")), clamp(word.path("score")), phonemes));
        }
        List<PronunciationTip> tips = new ArrayList<>();
        for (JsonNode tip : limited(response.path("tips"), MAX_TIPS)) {
            tips.add(new PronunciationTip(text(tip.path("word")), text(tip.path("ipa")), text(tip.path("text"))));
        }
        return new PronunciationResult(clamp(score), words, tips);
    }

    @Override
    public String hint(UUID requestId, HintInput input) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("language", input.language());
        body.put("activityType", input.activityType());
        body.put("question", input.question());
        body.put("correctAnswer", input.correctAnswer());
        body.put("studentAnswer", input.studentAnswer());
        body.put("previousHints", input.previousHints());
        body.put("step", input.step());
        JsonNode response = call(() -> client.post().uri("/v1/hint").header("X-Request-Id", requestId.toString())
                .contentType(MediaType.APPLICATION_JSON).body(body).retrieve().body(JsonNode.class));
        JsonNode hint = response.path("hint");
        if (!hint.isTextual() || hint.asText().isBlank()) {
            throw new AiGatewayException("BAD_RESPONSE", "Phản hồi gợi ý thiếu hint");
        }
        String value = hint.asText().strip();
        return value.length() > MAX_HINT ? value.substring(0, MAX_HINT) : value;
    }

    private static JsonNode call(java.util.function.Supplier<JsonNode> request) {
        try {
            JsonNode response = request.get();
            if (response == null || !response.isObject()) {
                throw new AiGatewayException("BAD_RESPONSE", "Phản hồi AI không phải JSON object");
            }
            return response;
        } catch (AiGatewayException e) {
            throw e;
        } catch (RuntimeException e) {
            // Không đưa thân phản hồi lỗi vào thông báo: có thể chứa nội dung gửi đi.
            throw new AiGatewayException("UPSTREAM_ERROR", "Gọi dịch vụ AI lỗi: " + e.getClass().getSimpleName(), e);
        }
    }

    private static Iterable<JsonNode> limited(JsonNode array, int max) {
        List<JsonNode> items = new ArrayList<>();
        if (array.isArray()) {
            for (JsonNode item : array) {
                if (items.size() == max) {
                    break;
                }
                items.add(item);
            }
        }
        return items;
    }

    private static int clamp(JsonNode score) {
        return score.isNumber() ? (int) Math.max(0, Math.min(100, Math.round(score.asDouble()))) : 0;
    }

    private static String text(JsonNode value) {
        String text = value.isTextual() ? value.asText() : "";
        return text.length() > MAX_TEXT ? text.substring(0, MAX_TEXT) : text;
    }
}
