package com.moovpark.moovapp.ai.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Cổng AI thật qua HTTP (hợp đồng plan GĐ2 mục 6), chạy với máy chủ giả ở localhost: header, thân gửi đi, và phản hồi không tin cậy. */
class HttpAiGatewayTest {

    private HttpServer server;
    private final AtomicReference<com.sun.net.httpserver.Headers> seenHeaders = new AtomicReference<>();
    private final AtomicReference<byte[]> seenBody = new AtomicReference<>();
    private final AtomicReference<String> reply = new AtomicReference<>("{}");
    private final AtomicReference<Integer> replyStatus = new AtomicReference<>(200);
    private final ObjectMapper json = new ObjectMapper();

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            seenHeaders.set(exchange.getRequestHeaders());
            seenBody.set(exchange.getRequestBody().readAllBytes());
            byte[] out = reply.get().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(replyStatus.get(), out.length);
            exchange.getResponseBody().write(out);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private HttpAiGateway gateway() {
        return new HttpAiGateway(new AiProperties("http", "http://localhost:" + server.getAddress().getPort(), "secret-key"), RestClient.builder());
    }

    @Test
    void aHintSendsTheContractBodyWithTheKeyAndAnOpaqueRequestId() throws Exception {
        reply.set("{\"hint\":\"  Nhớ chia động từ nhé.  \"}");
        UUID request = UUID.randomUUID();
        String hint = gateway().hint(request, new AiGateway.HintInput("vi", "FILL_BLANK", "I ___ to school.", "go", "went", List.of("Gợi ý một"), 2));
        assertThat(hint).isEqualTo("Nhớ chia động từ nhé.");
        assertThat(seenHeaders.get().getFirst("X-Api-Key")).isEqualTo("secret-key");
        assertThat(seenHeaders.get().getFirst("X-Request-Id")).isEqualTo(request.toString());
        JsonNode sent = json.readTree(new String(seenBody.get(), StandardCharsets.UTF_8));
        assertThat(sent.get("language").asText()).isEqualTo("vi");
        assertThat(sent.get("activityType").asText()).isEqualTo("FILL_BLANK");
        assertThat(sent.get("correctAnswer").asText()).isEqualTo("go");
        assertThat(sent.get("studentAnswer").asText()).isEqualTo("went");
        assertThat(sent.get("previousHints").get(0).asText()).isEqualTo("Gợi ý một");
        assertThat(sent.get("step").asInt()).isEqualTo(2);
        // Không có trường nào có thể là dữ liệu cá nhân.
        assertThat(sent.fieldNames()).toIterable().containsExactlyInAnyOrder("language", "activityType", "question", "correctAnswer", "studentAnswer", "previousHints", "step");
    }

    @Test
    void pronunciationIsMultipartWithTheSentenceAndTheAudioAndTheReplyIsClamped() throws Exception {
        reply.set("{\"score\":150,\"words\":[{\"text\":\"cats\",\"score\":-5,\"phonemes\":[{\"ipa\":\"/k/\",\"score\":90.4}]}],\"tips\":[{\"word\":\"cats\",\"ipa\":\"/kæts/\",\"text\":\"Đọc rõ âm s\"}]}");
        byte[] audio = "RIFFxxxxWAVE-audio-bytes".getBytes(StandardCharsets.ISO_8859_1);
        AiGateway.PronunciationResult result = gateway().pronounce(UUID.randomUUID(), "I like cats", "en", audio, "audio/wav");
        assertThat(seenHeaders.get().getFirst("Content-Type")).startsWith("multipart/form-data");
        assertThat(seenHeaders.get().getFirst("X-Api-Key")).isEqualTo("secret-key");
        assertThat(new String(seenBody.get(), StandardCharsets.ISO_8859_1)).contains("name=\"text\"").contains("I like cats").contains("name=\"language\"").contains("name=\"audio\"").contains("RIFFxxxxWAVE-audio-bytes");
        assertThat(result.score()).isEqualTo(100);
        assertThat(result.words()).hasSize(1);
        assertThat(result.words().getFirst().score()).isZero();
        assertThat(result.words().getFirst().phonemes().getFirst().score()).isEqualTo(90);
        assertThat(result.tips().getFirst().text()).isEqualTo("Đọc rõ âm s");
    }

    @Test
    void anUnusableReplyIsAGatewayFailure() {
        replyStatus.set(500);
        reply.set("{\"code\":\"BOOM\",\"message\":\"secret detail\"}");
        assertThatThrownBy(() -> gateway().hint(UUID.randomUUID(), new AiGateway.HintInput("vi", "MCQ", "q", "a", "b", List.of(), 1)))
                .isInstanceOfSatisfying(AiGatewayException.class, e -> {
                    assertThat(e.code()).isEqualTo("UPSTREAM_ERROR");
                    assertThat(e.getMessage()).doesNotContain("secret detail"); // không đưa thân phản hồi vào thông báo
                });
        replyStatus.set(200);
        reply.set("{\"hint\":\"\"}");
        assertThatThrownBy(() -> gateway().hint(UUID.randomUUID(), new AiGateway.HintInput("vi", "MCQ", "q", "a", "b", List.of(), 1)))
                .isInstanceOfSatisfying(AiGatewayException.class, e -> assertThat(e.code()).isEqualTo("BAD_RESPONSE"));
        reply.set("[1,2]");
        assertThatThrownBy(() -> gateway().hint(UUID.randomUUID(), new AiGateway.HintInput("vi", "MCQ", "q", "a", "b", List.of(), 1)))
                .isInstanceOfSatisfying(AiGatewayException.class, e -> assertThat(e.code()).isEqualTo("BAD_RESPONSE"));
        reply.set("{\"words\":[]}");
        assertThatThrownBy(() -> gateway().pronounce(UUID.randomUUID(), "x", "en", new byte[]{1}, "audio/wav"))
                .isInstanceOfSatisfying(AiGatewayException.class, e -> assertThat(e.code()).isEqualTo("BAD_RESPONSE"));
    }

    @Test
    void aSlowOrDeadServerIsAGatewayFailureNotAnUncheckedCrash() {
        server.stop(0);
        assertThatThrownBy(() -> gateway().hint(UUID.randomUUID(), new AiGateway.HintInput("vi", "MCQ", "q", "a", "b", List.of(), 1)))
                .isInstanceOfSatisfying(AiGatewayException.class, e -> assertThat(e.code()).isEqualTo("UPSTREAM_ERROR"));
    }

    @Test
    void theGatewayRefusesToStartWithoutHttpsOrAKey() {
        assertThatThrownBy(() -> new HttpAiGateway(new AiProperties("http", "http://ai.example.com", "k"), RestClient.builder())).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new HttpAiGateway(new AiProperties("http", "https://ai.example.com", ""), RestClient.builder())).isInstanceOf(IllegalStateException.class);
        assertThat(new HttpAiGateway(new AiProperties("http", "https://ai.example.com", "k"), RestClient.builder()).available()).isTrue();
    }
}
