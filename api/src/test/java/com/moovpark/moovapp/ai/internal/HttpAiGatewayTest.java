package com.moovpark.moovapp.ai.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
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
    private final AtomicReference<String> seenPath = new AtomicReference<>();
    private final AtomicReference<String> reply = new AtomicReference<>("{}");
    private final AtomicReference<Integer> replyStatus = new AtomicReference<>(200);
    /** Khác null thì trả byte này (audio) với loại {@code replyType} thay cho JSON {@code reply}. */
    private final AtomicReference<byte[]> replyBytes = new AtomicReference<>();
    private final AtomicReference<String> replyType = new AtomicReference<>("application/json");
    private final java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
    private final ObjectMapper json = new ObjectMapper();

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            calls.incrementAndGet();
            seenHeaders.set(exchange.getRequestHeaders());
            seenPath.set(exchange.getRequestURI().toString());
            seenBody.set(exchange.getRequestBody().readAllBytes());
            byte[] out = replyBytes.get() != null ? replyBytes.get() : reply.get().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", replyType.get());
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

    private AiGateway.HintInput fillHint(List<String> previous, int step) throws Exception {
        JsonNode content = json.readTree("{\"text\":\"I {{1}} to school.\",\"blanks\":[{\"answers\":[\"go\"],\"caseSensitive\":false}],\"explanation\":null}");
        return new AiGateway.HintInput("vi", "FILL_BLANK", "Chia động từ", content, json.readTree("{\"answers\":[\"went\"]}"), previous, step);
    }

    @Test
    void speakingGradeSendsOneAnswerAndKeepsOnlyCorrectionsThatMatchTheTranscript() throws Exception {
        reply.set("""
                {"status":"GRADED","criteria":[{"code":"GRAMMAR_VOCABULARY","status":"ASSESSED","score":9,"max":5,"reason":"ok"},
                 {"code":"INTERACTIVE_COMMUNICATION","status":"NOT_ASSESSED","score":null,"max":5,"reason":"one way"}],"total":{"score":5,"max":10},"cefr":{"level":"B1"},"confidence":"SURE",
                 "responses":[{"id":"q1","status":"GRADED","transcript":{"text":"I like go.","words":[{"text":"I","confidence":0.9},{"text":"go.","confidence":7}]},
                   "corrections":[{"start":2,"end":9,"original":"like go","suggestion":"like going","explanation":"e"},{"start":0,"end":4,"original":"nope","suggestion":"x"},
                                  {"start":5,"end":99,"original":"go.","suggestion":"x"}]}],
                 "feedback":{"summary":"s","strengths":["a"],"next_steps":["b"]}}""");
        AiGateway.AiSpeakingGrade grade = gateway().gradeSpeaking(UUID.randomUUID(),
                new AiGateway.SpeakingInput("CAMBRIDGE_A2_KEY", "ANSWER_QUESTION", "What do you like?", null, "vi", "VOICE".getBytes(StandardCharsets.UTF_8), "audio/webm"));
        assertThat(seenPath.get()).isEqualTo("/api/moov-app/speaking/grade");
        String sent = new String(seenBody.get(), StandardCharsets.UTF_8);
        assertThat(sent).contains("name=\"payload\"").contains("\"mode\":\"PRACTICE\"").contains("\"audio_field\":\"audio_q1\"").contains("name=\"audio_q1\"; filename=\"audio\"").contains("VOICE");
        assertThat(grade.criteria()).extracting(AiGateway.SpeakingCriterion::score).containsExactly(5, null);
        // Có tiêu chí chưa chấm thì không có tổng, dù AI trả.
        assertThat(grade.total()).isNull();
        assertThat(grade.cefr()).isNull();
        assertThat(grade.confidence()).isEqualTo("LOW");
        assertThat(grade.transcript()).isEqualTo("I like go.");
        assertThat(grade.words()).extracting(AiGateway.SpokenWord::confidence).containsExactly(0.9, 1.0);
        assertThat(grade.corrections()).extracting(AiGateway.SpeakingCorrection::original).containsExactly("like go");
    }

    @Test
    void writingGradeSendsOnlyWhatTheTaskNeedsAndDistrustsTheReply() throws Exception {
        reply.set("""
                {"status":"GRADED","criteria":[{"code":"CONTENT","score":9,"max":5,"reason":"ok","evidence":[{"quote":"my city"}]}],"total":{"score":99,"max":10},
                 "cefr":{"level":"Z9"},"confidence":"SURE","flags":["OFF_TOPIC","<b>"]}""");
        AiGateway.AiWritingGrade grade = gateway().gradeWriting(UUID.randomUUID(), new AiGateway.WritingInput("CAMBRIDGE_A1_MOVERS", "MOVERS_WRITE_SENTENCE", "Write.", List.of(), "A dog.",
                "The dog runs.", "vi", "The dog sits."));
        assertThat(seenPath.get()).isEqualTo("/api/moov-app/writing/grade");
        assertThat(json.readTree(seenBody.get())).isEqualTo(json.readTree("{\"rubric\":\"CAMBRIDGE_A1_MOVERS\",\"task_type\":\"MOVERS_WRITE_SENTENCE\",\"mode\":\"EXAM\",\"prompt_text\":\"Write.\",\"content_points\":[],"
                + "\"visual_facts\":\"A dog.\",\"answer_text\":\"The dog runs.\",\"content_language\":\"en\",\"feedback_language\":\"vi\",\"sibling_answer\":\"The dog sits.\"}"));
        // Điểm vượt trần bị kẹp, tổng vô lý bị bỏ, nhãn lạ không lọt ra.
        assertThat(grade.criteria().get(0).score()).isEqualTo(5);
        assertThat(grade.total()).isNull();
        assertThat(grade.cefr()).isNull();
        assertThat(grade.confidence()).isEqualTo("LOW");
        assertThat(grade.flags()).containsExactly("OFF_TOPIC");
    }

    @Test
    void lookupSendsOnlyTheSelectionAndCleansWhatComesBack() throws Exception {
        reply.set("""
                {"kind":"word","source_language":"en","text":"beautiful","translation":null,"cached":false,"meta":{},"word":{"headword":"beautiful","phonetic":"/x/","phonetic_system":"klingon",
                 "senses":[{"part_of_speech":"adjective","meanings":["đẹp",""," xinh ","c","d","e"]},{"part_of_speech":"<b>","meanings":["f"]},{"part_of_speech":"noun","meanings":[]}],
                 "examples":[{"text":"A.","translation":"B."},{"text":"C.","translation":null}]}}""");
        AiGateway.LookupResult word = gateway().lookup(UUID.randomUUID(), new AiGateway.LookupInput("beautiful", "word", "vi", "She has a beautiful voice.", null));
        assertThat(seenPath.get()).isEqualTo("/api/moov-app/lookup");
        assertThat(json.readTree(seenBody.get())).isEqualTo(json.readTree("{\"text\":\"beautiful\",\"mode\":\"word\",\"target_language\":\"vi\",\"context\":\"She has a beautiful voice.\"}"));
        assertThat(word.word()).isEqualTo(new AiGateway.LookupWord("beautiful", "/x/", null,
                List.of(new AiGateway.LookupSense("adjective", List.of("đẹp", "xinh", "c")), new AiGateway.LookupSense(null, List.of("f"))), List.of(new AiGateway.LookupExample("A.", "B."))));

        // Từ không có trong từ điển: ai-service tự dịch. Ngắt đoạn giữ nguyên, mã ngôn ngữ lạ thành und.
        reply.set("{\"kind\":\"text\",\"source_language\":\"English!\",\"text\":\"a\",\"word\":null,\"translation\":\"Đoạn 1\\n\\nĐoạn 2\"}");
        AiGateway.LookupResult text = gateway().lookup(UUID.randomUUID(), new AiGateway.LookupInput("a", "text", "vi", null, null));
        assertThat(text).isEqualTo(new AiGateway.LookupResult("text", "und", "a", null, "Đoạn 1\n\nĐoạn 2", "vi"));
        assertThat(json.readTree(seenBody.get()).has("context")).isFalse();

        for (String bad : List.of("{}", "{\"kind\":\"word\",\"word\":null}", "{\"kind\":\"text\",\"translation\":\" \"}")) {
            reply.set(bad);
            assertThatThrownBy(() -> gateway().lookup(UUID.randomUUID(), new AiGateway.LookupInput("a", "text", "vi", null, null))).isInstanceOf(AiGatewayException.class);
        }
    }

    @Test
    void theFallbackLanguageIsSentAndTheResultSaysWhichLanguageItIsIn() throws Exception {
        AiGateway.LookupInput input = new AiGateway.LookupInput("bút chì", "text", "vi", null, "en");
        reply.set("{\"kind\":\"text\",\"source_language\":\"vi\",\"text\":\"bút chì\",\"translation\":\"pencil\",\"target_language\":\"en\"}");
        assertThat(gateway().lookup(UUID.randomUUID(), input)).isEqualTo(new AiGateway.LookupResult("text", "vi", "bút chì", null, "pencil", "en"));
        assertThat(json.readTree(seenBody.get())).isEqualTo(json.readTree("{\"text\":\"bút chì\",\"mode\":\"text\",\"target_language\":\"vi\",\"fallback_language\":\"en\"}"));

        // Mã không phải một trong hai ngôn ngữ đã gửi, hoặc bản ai-service cũ không có trường này: ngôn ngữ em chọn.
        for (String extra : List.of("", ",\"target_language\":\"xx\"")) {
            reply.set("{\"kind\":\"same_language\",\"source_language\":\"vi\",\"text\":\"bút chì\"" + extra + "}");
            assertThat(gateway().lookup(UUID.randomUUID(), input).targetLanguage()).isEqualTo("vi");
        }
    }

    private static org.springframework.core.io.Resource resource(byte[] bytes) {
        return new org.springframework.core.io.ByteArrayResource(bytes);
    }

    @Test
    void theSourceLanguageGoesOnlyWithTheFourNewTargets() throws Exception {
        reply.set("{\"activity\":{\"title\":\"t\",\"content\":{}}}");
        gateway().translateActivity(UUID.randomUUID(), "zh", "vi", "MCQ", "t", json.createObjectNode());
        assertThat(json.readTree(seenBody.get()).path("source_language").asText()).isEqualTo("vi");
        gateway().translateActivity(UUID.randomUUID(), "en", "vi", "MCQ", "t", json.createObjectNode());
        assertThat(json.readTree(seenBody.get()).has("source_language")).isFalse();
    }

    @Test
    void picturesAreAskedForWithImagesEqualsOne() {
        reply.set("{\"text\":\"Cats [ẢNH img-1]\",\"images\":[{\"id\":\"img-1\",\"data\":\"AQID\",\"description\":\"mèo\"},{\"id\":\"x\",\"data\":\"AQID\",\"description\":\"bỏ\"}]}");
        AiGateway.ImageText read = gateway().extractImages(UUID.randomUUID(), resource(new byte[]{1}), "a.pdf", "application/pdf").orElseThrow();
        assertThat(seenPath.get()).isEqualTo("/api/moov-app/sources/extract?images=1");
        assertThat(read.text()).isEqualTo("Cats [ẢNH img-1]");
        assertThat(read.images()).singleElement().satisfies(image -> {
            assertThat(image.id()).isEqualTo("img-1");
            assertThat(image.bytes()).containsExactly(1, 2, 3);
        });
    }

    @Test
    void aFileGoesToTheExtractEndpointAsMultipartAndOnlyItsTextComesBack() {
        reply.set("{\"text\":\"Cats like milk.\",\"file_kind\":\"text\",\"total_chars\":15,\"truncated\":false}");
        UUID request = UUID.randomUUID();
        AiGateway.ExtractedText text = gateway().extractText(request, resource("Cats like milk.".getBytes(StandardCharsets.UTF_8)), "bai.txt", "text/plain");
        assertThat(text).isEqualTo(new AiGateway.ExtractedText("Cats like milk.", 15, 0));
        assertThat(seenPath.get()).isEqualTo("/api/moov-app/sources/extract");
        assertThat(seenHeaders.get().getFirst("Content-Type")).startsWith("multipart/form-data");
        assertThat(seenHeaders.get().getFirst("x-ai-service-key")).isEqualTo("secret-key");
        assertThat(seenHeaders.get().getFirst("X-Request-Id")).isEqualTo(request.toString());
        String sent = new String(seenBody.get(), StandardCharsets.UTF_8);
        assertThat(sent).contains("name=\"file\"").contains("filename=\"bai.txt\"").contains("Cats like milk.");
    }

    @Test
    void whatTheExtractEndpointCouldNotReadIsCountedForTheTeacher() {
        // Cắt ở trần của ai-service, và PDF vừa chữ vừa scan có 4 trang quá trần mỗi lần, 1 trang nhận chữ lỗi.
        reply.set("{\"text\":\"Cats like milk.\",\"total_chars\":250000,\"truncated\":true,\"ocr\":{\"pages\":10,\"skipped_pages\":4,\"failed_pages\":1}}");
        assertThat(gateway().extractText(UUID.randomUUID(), resource(new byte[]{1}), "sach.pdf", "application/pdf")).isEqualTo(new AiGateway.ExtractedText("Cats like milk.", 250_000, 5));
    }

    @Test
    void aFileTheAiServiceRefusesKeepsItsErrorCodeAndAnEmptyAnswerIsABadResponse() {
        replyStatus.set(400);
        reply.set("{\"error\":{\"code\":\"FILE_TYPE_NOT_SUPPORTED\",\"message\":\"x\"}}");
        assertThatThrownBy(() -> gateway().extractText(UUID.randomUUID(), resource(new byte[]{1, 2}), "a.bin", "application/octet-stream")).isInstanceOfSatisfying(AiGatewayException.class,
                e -> assertThat(e.code()).isEqualTo("FILE_TYPE_NOT_SUPPORTED"));
        replyStatus.set(422);
        reply.set("{\"error\":{\"code\":\"FILE_NO_TEXT\",\"message\":\"x\"}}");
        assertThatThrownBy(() -> gateway().extractText(UUID.randomUUID(), resource(new byte[]{1}), "a.pdf", "application/pdf")).isInstanceOfSatisfying(AiGatewayException.class,
                e -> assertThat(e.code()).isEqualTo("FILE_NO_TEXT"));
        replyStatus.set(200);
        reply.set("{\"text\":\"   \"}");
        assertThatThrownBy(() -> gateway().extractText(UUID.randomUUID(), resource(new byte[]{1}), "a.txt", "text/plain")).isInstanceOfSatisfying(AiGatewayException.class,
                e -> assertThat(e.code()).isEqualTo("BAD_RESPONSE"));
    }

    @Test
    void loneTextsGoToTheTextsEndpointWithTheirKeysAndComeBackClippedInOrderAndAMismatchedKeyIsABadResponse() throws Exception {
        reply.set("{\"translations\":[{\"key\":\"course\",\"text\":\"  English for kids  \"},{\"key\":\"m:1\",\"text\":\"A very long chapter title\"}],\"cached\":false}");
        List<AiGateway.TranslatedText> out = gateway().translateTexts(UUID.randomUUID(), "en", List.of(new AiGateway.TextItem("course", "Tiếng Anh cho bé", 200), new AiGateway.TextItem("m:1", "Chương một", 10)));
        assertThat(seenPath.get()).isEqualTo("/api/moov-app/texts/translate");
        JsonNode sent = json.readTree(new String(seenBody.get(), StandardCharsets.UTF_8));
        assertThat(sent.path("target_language").asText()).isEqualTo("en");
        assertThat(sent.path("texts").get(1).path("key").asText()).isEqualTo("m:1");
        assertThat(sent.path("texts").get(1).path("max").asInt()).isEqualTo(10);
        assertThat(sent.has("root_id")).isFalse();
        assertThat(out.get(0)).isEqualTo(new AiGateway.TranslatedText("course", "English for kids"));
        assertThat(out.get(1).text()).as("cắt theo trần của ô").hasSize(10);
        // Key lệch hay thiếu ô: phản hồi hỏng, không ghép nhầm chữ vào chương khác.
        reply.set("{\"translations\":[{\"key\":\"m:2\",\"text\":\"x\"}]}");
        assertThatThrownBy(() -> gateway().translateTexts(UUID.randomUUID(), "en", List.of(new AiGateway.TextItem("m:1", "Chương", 200)))).isInstanceOfSatisfying(AiGatewayException.class,
                e -> assertThat(e.code()).isEqualTo("BAD_RESPONSE"));
        // Ai-service bỏ ô nó không dịch được (hỏng hai lần): thiếu ô là bình thường, giáo viên tự nhập ô đó.
        reply.set("{\"translations\":[{\"key\":\"m:2\",\"text\":\"Chapter two\"}],\"skipped\":[\"m:1\"]}");
        assertThat(gateway().translateTexts(UUID.randomUUID(), "en", List.of(new AiGateway.TextItem("m:1", "Chương", 200), new AiGateway.TextItem("m:2", "Chương hai", 200))))
                .containsExactly(new AiGateway.TranslatedText("m:2", "Chapter two"));
        reply.set("{\"translations\":[]}");
        assertThat(gateway().translateTexts(UUID.randomUUID(), "en", List.of(new AiGateway.TextItem("m:1", "Chương", 200)))).isEmpty();
        // Key lặp, chữ rỗng hay nhiều ô hơn đã gửi vẫn là phản hồi hỏng.
        for (String bad : List.of("{\"translations\":[{\"key\":\"m:1\",\"text\":\"a\"},{\"key\":\"m:1\",\"text\":\"b\"}]}", "{\"translations\":[{\"key\":\"m:1\",\"text\":\"  \"}]}",
                "{\"translations\":[{\"key\":\"m:1\",\"text\":\"a\"},{\"key\":\"m:2\",\"text\":\"b\"}]}")) {
            reply.set(bad);
            assertThatThrownBy(() -> gateway().translateTexts(UUID.randomUUID(), "en", List.of(new AiGateway.TextItem("m:1", "Chương", 200)))).isInstanceOfSatisfying(AiGatewayException.class,
                    e -> assertThat(e.code()).isEqualTo("BAD_RESPONSE"));
        }
    }

    @Test
    void aShortSentenceGoesToTheTextsEndpointAsOneItemWithOnlyTheTextAndTheTargetLanguage() throws Exception {
        reply.set("{\"translations\":[{\"key\":\"t\",\"text\":\"  Xin chào các bạn  \"}],\"cached\":false}");
        UUID request = UUID.randomUUID();
        assertThat(gateway().translateShort(request, "vi", "Hello my friends", 100)).isEqualTo("Xin chào các bạn");
        assertThat(seenPath.get()).isEqualTo("/api/moov-app/texts/translate");
        assertThat(seenHeaders.get().getFirst("X-Request-Id")).isEqualTo(request.toString());
        JsonNode sent = json.readTree(seenBody.get());
        assertThat(sent.fieldNames()).toIterable().containsExactlyInAnyOrder("target_language", "texts");
        assertThat(sent.get("target_language").asText()).isEqualTo("vi");
        assertThat(sent.get("texts")).hasSize(1);
        assertThat(sent.get("texts").get(0).fieldNames()).toIterable().containsExactlyInAnyOrder("key", "text", "max");
        assertThat(sent.get("texts").get(0).get("text").asText()).isEqualTo("Hello my friends");
        // Bản dịch dài hơn trần thì bị cắt; ai-service bỏ ô (không dịch được) là lỗi, không phải chuỗi rỗng.
        reply.set("{\"translations\":[{\"key\":\"t\",\"text\":\"0123456789ABC\"}]}");
        assertThat(gateway().translateShort(UUID.randomUUID(), "vi", "x", 10)).isEqualTo("0123456789");
        reply.set("{\"translations\":[],\"skipped\":[\"t\"]}");
        assertThatThrownBy(() -> gateway().translateShort(UUID.randomUUID(), "vi", "x", 10)).isInstanceOfSatisfying(AiGatewayException.class, e -> assertThat(e.code()).isEqualTo("BAD_RESPONSE"));
    }

    @Test
    void anOutlineKeepsTheOptionalSourceRangeOfEachLesson() throws Exception {
        reply.set("{\"outline\":{\"title\":\"T\",\"description\":\"D\",\"modules\":[{\"title\":\"M\",\"lessons\":[{\"title\":\"L\",\"objective\":\"O\",\"source_range\":{\"start\":10,\"end\":40},\"plan\":[{\"type\":\"MCQ\",\"topic\":\"x\"}]},{\"title\":\"L2\",\"objective\":\"O2\",\"source_range\":{\"start\":40,\"end\":40},\"plan\":[{\"type\":\"MCQ\",\"topic\":\"y\"}]}]}]}}");
        AiGateway.GeneratedOutline outline = gateway().generateOutline(UUID.randomUUID(),
                new AiGateway.OutlineInput("English", null, null, "vi", "en", "Animals", null, null, null, List.of(new AiGateway.ModuleSize(2, 1)), List.of("MCQ")));
        assertThat(outline.modules().getFirst().lessons().get(0).sourceRange()).isEqualTo(new AiGateway.SourceRange(10, 40));
        assertThat(outline.modules().getFirst().lessons().get(1).sourceRange()).as("khoảng rỗng bị bỏ").isNull();
        JsonNode serialized = json.valueToTree(outline);
        assertThat(serialized.at("/modules/0/lessons/0/source_range/start").asInt()).isEqualTo(10);
        assertThat(serialized.at("/modules/0/lessons/0/source_range/end").asInt()).isEqualTo(40);
    }

    @Test
    void anEvenOutlineKeepsTheOldScaleFieldsAndAnUnevenOneSendsTheSizeOfEachModule() throws Exception {
        reply.set("{\"outline\":{\"title\":\"T\",\"description\":\"D\",\"modules\":[{\"title\":\"M\",\"lessons\":[{\"title\":\"L\",\"objective\":\"O\",\"plan\":[{\"type\":\"MCQ\",\"topic\":\"x\"}]}]}]}}");
        List<AiGateway.ModuleSize> even = List.of(new AiGateway.ModuleSize(2, 3), new AiGateway.ModuleSize(2, 3));
        gateway().generateOutline(UUID.randomUUID(), new AiGateway.OutlineInput("English", null, null, "vi", "en", "Animals", null, null, null, even, List.of("MCQ")));
        JsonNode sent = json.readTree(seenBody.get());
        assertThat(seenPath.get()).isEqualTo("/api/moov-app/courses/outline");
        assertThat(sent.path("modules").asInt()).isEqualTo(2);
        assertThat(sent.path("lessons_per_module").asInt()).isEqualTo(2);
        assertThat(sent.path("activities_per_lesson").asInt()).isEqualTo(3);
        assertThat(sent.has("module_sizes")).isFalse();

        List<AiGateway.ModuleSize> uneven = List.of(new AiGateway.ModuleSize(1, 3), new AiGateway.ModuleSize(4, 2));
        gateway().generateOutline(UUID.randomUUID(), new AiGateway.OutlineInput("English", null, null, "vi", "en", "Animals", null, null, null, uneven, List.of("MCQ")));
        sent = json.readTree(seenBody.get());
        assertThat(sent.has("modules") || sent.has("lessons_per_module") || sent.has("activities_per_lesson")).isFalse();
        assertThat(sent.path("module_sizes").size()).isEqualTo(2);
        assertThat(sent.at("/module_sizes/0/lessons").asInt()).isEqualTo(1);
        assertThat(sent.at("/module_sizes/0/activities_per_lesson").asInt()).isEqualTo(3);
        assertThat(sent.at("/module_sizes/1/lessons").asInt()).isEqualTo(4);
        assertThat(sent.at("/module_sizes/1/activities_per_lesson").asInt()).isEqualTo(2);
    }

    @Test
    void aHintGoesToTheAiServiceEndpointWithTheWholeActivityAndTheAnswerInItsShape() throws Exception {
        reply.set("{\"hint\":\"  Nhớ chia động từ nhé.  \",\"hint_level\":2,\"cached\":false}");
        UUID request = UUID.randomUUID();
        String hint = gateway().hint(request, fillHint(List.of("Gợi ý một"), 2));
        assertThat(hint).isEqualTo("Nhớ chia động từ nhé.");
        assertThat(seenPath.get()).isEqualTo("/api/moov-app/activities/hint");
        assertThat(seenHeaders.get().getFirst("X-Api-Key")).isEqualTo("secret-key");
        assertThat(seenHeaders.get().getFirst("x-ai-service-key")).isEqualTo("secret-key");
        assertThat(seenHeaders.get().getFirst("X-Request-Id")).isEqualTo(request.toString());
        JsonNode sent = json.readTree(new String(seenBody.get(), StandardCharsets.UTF_8));
        assertThat(sent.path("activity").path("type").asText()).isEqualTo("FILL_BLANK");
        assertThat(sent.path("activity").path("title").asText()).isEqualTo("Chia động từ");
        assertThat(sent.path("activity").path("content").path("blanks").get(0).path("answers").get(0).asText()).isEqualTo("go");
        assertThat(sent.path("student_answer").path("blanks").get(0).asText()).isEqualTo("went");
        assertThat(sent.path("hint_level").asInt()).isEqualTo(2);
        assertThat(sent.path("previous_hints").get(0).asText()).isEqualTo("Gợi ý một");
        assertThat(sent.path("language").asText()).isEqualTo("vi");
        // Đúng các trường của hợp đồng (ai-service từ chối trường lạ); không trường nào là dữ liệu cá nhân.
        assertThat(sent.fieldNames()).toIterable().containsExactlyInAnyOrder("activity", "student_answer", "hint_level", "previous_hints", "language");
    }

    @Test
    void aCodeDebugRequestGoesToTheCodeEndpointWithoutTheSampleSolution() throws Exception {
        reply.set("{\"explanation\":\"  Biến chưa được khai báo.  \",\"line\":3}");
        UUID request = UUID.randomUUID();
        AiGateway.CodeDebugResult result = gateway().codeDebug(request, new AiGateway.CodeDebugInput("PYTHON", "Cộng hai số", "print(a)", "NameError: a", java.util.List.of(new AiGateway.FailedTest("2 3", "5", "23")), "fr"));
        assertThat(result.explanation()).isEqualTo("Biến chưa được khai báo.");
        assertThat(result.line()).isEqualTo(3);
        assertThat(seenPath.get()).isEqualTo("/api/moov-app/code/debug");
        assertThat(seenHeaders.get().getFirst("X-Request-Id")).isEqualTo(request.toString());
        JsonNode sent = json.readTree(new String(seenBody.get(), StandardCharsets.UTF_8));
        assertThat(sent.path("language").asText()).isEqualTo("python");
        assertThat(sent.path("code").asText()).isEqualTo("print(a)");
        assertThat(sent.path("error").asText()).isEqualTo("NameError: a");
        assertThat(sent.path("task").asText()).isEqualTo("Cộng hai số");
        // Đúng các trường của hợp đồng; không có lời giải mẫu.
        assertThat(sent.fieldNames()).toIterable().containsExactlyInAnyOrder("language", "code", "error", "task", "failedTests", "answer_language");
        assertThat(sent.path("answer_language").asText()).isEqualTo("fr");
        assertThat(sent.path("failedTests")).hasSize(1);
        assertThat(sent.path("failedTests").get(0).path("input").asText()).isEqualTo("2 3");
        assertThat(sent.path("failedTests").get(0).path("expected").asText()).isEqualTo("5");
        assertThat(sent.path("failedTests").get(0).path("actual").asText()).isEqualTo("23");
        assertThat(sent.path("failedTests").get(0).fieldNames()).toIterable().containsExactlyInAnyOrder("input", "expected", "actual");
        // Dòng không phải số nguyên dương thì bỏ; thiếu giải thích là lỗi.
        reply.set("{\"explanation\":\"x\",\"line\":0}");
        assertThat(gateway().codeDebug(UUID.randomUUID(), new AiGateway.CodeDebugInput("JAVASCRIPT", "t", "c", "", java.util.List.of(), null)).line()).isNull();
        reply.set("{\"line\":1}");
        assertThatThrownBy(() -> gateway().codeDebug(UUID.randomUUID(), new AiGateway.CodeDebugInput("PYTHON", "t", "c", "", java.util.List.of(), null))).isInstanceOfSatisfying(AiGatewayException.class, e -> assertThat(e.code()).isEqualTo("BAD_RESPONSE"));
    }

    @Test
    void parentPulseSendsOnlyFilteredStatsAndReadsTheSummaryLists() throws Exception {
        reply.set("{\"summary\":\" Con tiến bộ đều. \",\"strengths\":[\"a\",\"b\",\"c\",\"d\"],\"next_steps\":[\"x\",\"y\",\"z\"]}");
        com.moovpark.moovapp.ai.ParentPulseAi.Request request = new com.moovpark.moovapp.ai.ParentPulseAi.Request("vi", "STAGE", "Khoá Mẫu", "Chặng 1",
                List.of(new com.moovpark.moovapp.ai.ParentPulseAi.Lesson("Bài 1", true, 85, 2, 1)),
                List.of(new com.moovpark.moovapp.ai.ParentPulseAi.ExamSection("Đọc", 8, 10)), 3);
        com.moovpark.moovapp.ai.ParentPulseAi.Result result = gateway().parentPulse(UUID.randomUUID(), request);
        assertThat(seenPath.get()).isEqualTo("/api/moov-app/parent-pulse");
        JsonNode sent = json.readTree(new String(seenBody.get(), StandardCharsets.UTF_8));
        assertThat(sent.path("language").asText()).isEqualTo("vi");
        assertThat(sent.path("milestone").asText()).isEqualTo("STAGE");
        assertThat(sent.path("course_title").asText()).isEqualTo("Khoá Mẫu");
        assertThat(sent.path("lessons").get(0).path("title").asText()).isEqualTo("Bài 1");
        assertThat(sent.path("lessons").get(0).path("score_percent").asInt()).isEqualTo(85);
        assertThat(sent.path("lessons").get(0).path("attempts").asInt()).isEqualTo(2);
        assertThat(sent.path("lessons").get(0).path("hints").asInt()).isEqualTo(1);
        assertThat(sent.path("exam_sections").get(0).path("points_earned").asInt()).isEqualTo(8);
        assertThat(sent.path("buddy_questions").asInt()).isEqualTo(3);
        assertThat(result.summary()).isEqualTo("Con tiến bộ đều.");
        assertThat(result.strengths()).containsExactly("a", "b", "c");
        assertThat(result.nextSteps()).containsExactly("x", "y");
        reply.set("{\"strengths\":[]}");
        assertThatThrownBy(() -> gateway().parentPulse(UUID.randomUUID(), request)).isInstanceOfSatisfying(AiGatewayException.class,
                e -> assertThat(e.code()).isEqualTo("BAD_RESPONSE"));
    }

    @Test
    void theStudentAnswerIsRenamedPerTypeAndOnlyTheLastTwoHintsAreSent() throws Exception {
        assertThat(json.valueToTree(HttpAiGateway.studentAnswer("MCQ", json.readTree("{\"optionIds\":[\"b\"]}"))).toString()).isEqualTo("{\"selected\":[\"b\"]}");
        assertThat(json.valueToTree(HttpAiGateway.studentAnswer("NUMERIC", json.readTree("{\"value\":12.5}"))).toString()).isEqualTo("{\"value\":12.5}");
        assertThat(json.valueToTree(HttpAiGateway.studentAnswer("MATCH", json.readTree("{\"pairs\":{\"p1\":\"p2\"}}"))).toString()).isEqualTo("{\"pairs\":{\"p1\":\"p2\"}}");
        assertThat(json.valueToTree(HttpAiGateway.studentAnswer("ORDER", json.readTree("{\"itemIds\":[\"i1\",\"i2\"]}"))).toString()).isEqualTo("{\"itemIds\":[\"i1\",\"i2\"]}");
        assertThat(json.valueToTree(HttpAiGateway.studentAnswer("PASSAGE", json.readTree("{\"answers\":{\"q1\":{\"optionIds\":[\"a\"]}}}"))).toString()).isEqualTo("{\"answers\":{\"q1\":{\"optionIds\":[\"a\"]}}}");
        assertThat(json.valueToTree(HttpAiGateway.studentAnswer("DIALOGUE", json.readTree("{\"choices\":{\"t2\":\"a\"}}"))).toString()).isEqualTo("{\"choices\":{\"t2\":\"a\"}}");
        reply.set("{\"hint\":\"Gợi ý ba\"}");
        gateway().hint(UUID.randomUUID(), fillHint(List.of("một", "hai", "ba"), 3));
        JsonNode sent = json.readTree(new String(seenBody.get(), StandardCharsets.UTF_8));
        assertThat(sent.path("previous_hints")).hasSize(2);
        assertThat(sent.path("previous_hints").get(1).asText()).isEqualTo("ba");
    }

    @Test
    void anAiServiceHintErrorKeepsOnlyItsCode() {
        replyStatus.set(400);
        reply.set("{\"error\":{\"code\":\"ANSWER_IS_CORRECT\",\"message\":\"went secret\"}}");
        assertThatThrownBy(() -> gateway().hint(UUID.randomUUID(), fillHint(List.of(), 1)))
                .isInstanceOfSatisfying(AiGatewayException.class, e -> {
                    assertThat(e.code()).isEqualTo("ANSWER_IS_CORRECT");
                    assertThat(e.getMessage()).doesNotContain("secret");
                });
    }

    @Test
    void pronunciationIsMultipartWithTheSentenceAndTheAudioAndTheReplyIsClamped() throws Exception {
        reply.set("{\"score\":150,\"accuracy\":91.6,\"fluency\":83,\"completeness\":120,\"words\":[{\"text\":\"cats\",\"score\":-5,\"phonemes\":[{\"ipa\":\"/k/\",\"score\":90.4}]}],\"tips\":[{\"word\":\"cats\",\"ipa\":\"/kæts/\",\"text\":\"Đọc rõ âm s\"}]}");
        byte[] audio = "RIFFxxxxWAVE-audio-bytes".getBytes(StandardCharsets.ISO_8859_1);
        AiGateway.PronunciationResult result = gateway().pronounce(UUID.randomUUID(), "I like cats", "en", audio, "audio/wav");
        assertThat(seenHeaders.get().getFirst("Content-Type")).startsWith("multipart/form-data");
        assertThat(seenHeaders.get().getFirst("X-Api-Key")).isEqualTo("secret-key");
        assertThat(new String(seenBody.get(), StandardCharsets.ISO_8859_1)).contains("name=\"text\"").contains("I like cats").contains("name=\"language\"").contains("name=\"audio\"").contains("RIFFxxxxWAVE-audio-bytes");
        assertThat(result.score()).isEqualTo(100);
        assertThat(result.accuracy()).isEqualTo(92);
        assertThat(result.fluency()).isEqualTo(83);
        assertThat(result.completeness()).isEqualTo(100);
        assertThat(result.words()).hasSize(1);
        assertThat(result.words().getFirst().score()).isZero();
        assertThat(result.words().getFirst().phonemes().getFirst().score()).isEqualTo(90);
        assertThat(result.tips().getFirst().text()).isEqualTo("Đọc rõ âm s");
        assertThat(seenPath.get()).isEqualTo("/api/moov-app/speaking/pronunciation");
        assertThat(seenHeaders.get().getFirst("x-ai-service-key")).isEqualTo("secret-key");
    }

    @Test
    void aMissedOrMispronouncedWordKeepsItsKnownErrorTypeOnly() throws Exception {
        reply.set("{\"score\":60,\"words\":[{\"text\":\"I\",\"score\":95,\"error_type\":\"NONE\",\"phonemes\":[]},{\"text\":\"like\",\"score\":0,\"error_type\":\"OMISSION\",\"phonemes\":[]},"
                + "{\"text\":\"cats\",\"score\":82,\"error_type\":\"MISPRONUNCIATION\",\"phonemes\":[]},{\"text\":\"too\",\"score\":70,\"error_type\":\"<b>\",\"phonemes\":[]}],\"extra_words\":[],\"tips\":[]}");
        AiGateway.PronunciationResult result = gateway().pronounce(UUID.randomUUID(), "I like cats too", "en", new byte[]{1}, "audio/webm");
        assertThat(result.words()).extracting(AiGateway.WordScore::errorType).containsExactly(null, "OMISSION", "MISPRONUNCIATION", null);
        // Engine không trả điểm phụ thì để trống, không thành 0.
        assertThat(result.accuracy()).isNull();
        assertThat(result.fluency()).isNull();
        assertThat(result.completeness()).isNull();
    }

    @Test
    void theSentenceCheckSendsOnlyTheSentenceAndReadsTheWordsItCannotRead() throws Exception {
        reply.set("{\"supported\":false,\"message\":\"secret\",\"unsupported_words\":[\"3\",\"Khanh\"]}");
        AiGateway.SentenceCheck check = gateway().checkSentence("Khanh has 3 cats", "en");
        assertThat(check.supported()).isFalse();
        assertThat(check.unsupportedWords()).containsExactly("3", "Khanh");
        assertThat(seenPath.get()).isEqualTo("/api/moov-app/speaking/pronunciation/check");
        assertThat(new String(seenBody.get(), StandardCharsets.UTF_8)).contains("Khanh has 3 cats").contains("\"language\":\"en\"");
        reply.set("{\"ok\":true}");
        assertThatThrownBy(() -> gateway().checkSentence("x", "en")).isInstanceOfSatisfying(AiGatewayException.class, e -> assertThat(e.code()).isEqualTo("BAD_RESPONSE"));
    }

    /** moov-ai-be#13: máy chấm làm một đoạn dài mỗi lúc, cả lớp cùng nộp thì phải chờ tới lượt chứ không báo lỗi ngay sau một lần gọi lại. */
    @Test
    void aLongReadingWaitsForItsTurnThenGivesUp() throws Exception {
        HttpAiGateway patient = new HttpAiGateway(new AiProperties("http", "http://localhost:" + server.getAddress().getPort(), "secret-key"), RestClient.builder(), 400, 30);
        String passage = "the cat sat on the mat ".repeat(12);
        replyStatus.set(429);
        reply.set("{\"error\":{\"code\":\"BUSY\",\"message\":\"secret\"}}");
        assertThatThrownBy(() -> patient.pronounce(UUID.randomUUID(), passage, "en", new byte[]{1}, "audio/wav"))
                .isInstanceOfSatisfying(AiGatewayException.class, e -> assertThat(e.code()).isEqualTo("BUSY"));
        assertThat(calls.get()).isGreaterThan(3);
        calls.set(0);
        assertThatThrownBy(() -> patient.pronounce(UUID.randomUUID(), "the cat sat", "en", new byte[]{1}, "audio/wav")).isInstanceOf(AiGatewayException.class);
        assertThat(calls.get()).isEqualTo(2);
    }

    @Test
    void aLongReadingKeepsAllOfItsHundredAndFiftyWords() throws Exception {
        String word = "{\"text\":\"cat\",\"score\":90,\"error_type\":\"NONE\",\"phonemes\":[]}";
        reply.set("{\"score\":80,\"words\":[" + String.join(",", java.util.Collections.nCopies(170, word)) + "]}");
        assertThat(gateway().pronounce(UUID.randomUUID(), "cat ".repeat(150).strip(), "en", new byte[]{1}, "audio/wav").words()).hasSize(150);
    }

    @Test
    void aBusyScorerIsAskedOnceMoreButAStudentMistakeIsNot() throws Exception {
        replyStatus.set(429);
        reply.set("{\"error\":{\"code\":\"BUSY\",\"message\":\"secret\"}}");
        assertThatThrownBy(() -> gateway().pronounce(UUID.randomUUID(), "x", "en", new byte[]{1}, "audio/wav"))
                .isInstanceOfSatisfying(AiGatewayException.class, e -> assertThat(e.code()).isEqualTo("BUSY"));
        assertThat(calls.get()).isEqualTo(2);
        calls.set(0);
        replyStatus.set(422);
        reply.set("{\"error\":{\"code\":\"OFF_SCRIPT\",\"message\":\"secret\"}}");
        assertThatThrownBy(() -> gateway().pronounce(UUID.randomUUID(), "x", "en", new byte[]{1}, "audio/wav"))
                .isInstanceOfSatisfying(AiGatewayException.class, e -> {
                    assertThat(e.code()).isEqualTo("OFF_SCRIPT");
                    assertThat(e.getMessage()).doesNotContain("secret");
                });
        assertThat(calls.get()).isEqualTo(1);
    }

    @Test
    void anUnusableReplyIsAGatewayFailure() throws Exception {
        replyStatus.set(500);
        reply.set("{\"code\":\"BOOM\",\"message\":\"secret detail\"}");
        assertThatThrownBy(() -> gateway().hint(UUID.randomUUID(), fillHint(List.of(), 1)))
                .isInstanceOfSatisfying(AiGatewayException.class, e -> {
                    assertThat(e.code()).isEqualTo("UPSTREAM_ERROR");
                    assertThat(e.getMessage()).doesNotContain("secret detail"); // không đưa thân phản hồi vào thông báo
                });
        replyStatus.set(200);
        reply.set("{\"hint\":\"\"}");
        assertThatThrownBy(() -> gateway().hint(UUID.randomUUID(), fillHint(List.of(), 1)))
                .isInstanceOfSatisfying(AiGatewayException.class, e -> assertThat(e.code()).isEqualTo("BAD_RESPONSE"));
        reply.set("[1,2]");
        assertThatThrownBy(() -> gateway().hint(UUID.randomUUID(), fillHint(List.of(), 1)))
                .isInstanceOfSatisfying(AiGatewayException.class, e -> assertThat(e.code()).isEqualTo("BAD_RESPONSE"));
        reply.set("{\"words\":[]}");
        assertThatThrownBy(() -> gateway().pronounce(UUID.randomUUID(), "x", "en", new byte[]{1}, "audio/wav"))
                .isInstanceOfSatisfying(AiGatewayException.class, e -> assertThat(e.code()).isEqualTo("BAD_RESPONSE"));
    }

    @Test
    void aSlowOrDeadServerIsAGatewayFailureNotAnUncheckedCrash() throws Exception {
        server.stop(0);
        assertThatThrownBy(() -> gateway().hint(UUID.randomUUID(), fillHint(List.of(), 1)))
                .isInstanceOfSatisfying(AiGatewayException.class, e -> assertThat(e.code()).isEqualTo("UPSTREAM_ERROR"));
    }

    /** Test khác chạy với cổng AI giả, nên chỉ bài này dựng bean như prod (mode=http). */
    @Test
    void springBuildsTheGatewayInHttpMode() {
        new ApplicationContextRunner()
                .withPropertyValues("moovapp.ai.mode=http")
                .withBean(AiProperties.class, () -> new AiProperties("http", "https://ai.example.com", "k"))
                .withBean(RestClient.Builder.class, RestClient::builder)
                .withUserConfiguration(HttpAiGateway.class)
                .run(context -> assertThat(context).hasNotFailed().hasSingleBean(AiGateway.class));
    }

    @Test
    void theGatewayRefusesToStartWithoutHttpsOrAKey() {
        assertThatThrownBy(() -> new HttpAiGateway(new AiProperties("http", "http://ai.example.com", "k"), RestClient.builder())).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new HttpAiGateway(new AiProperties("http", "https://ai.example.com", ""), RestClient.builder())).isInstanceOf(IllegalStateException.class);
        assertThat(new HttpAiGateway(new AiProperties("http", "https://ai.example.com", "k"), RestClient.builder()).available()).isTrue();
    }

    private HttpAiGateway generator() {
        return new HttpAiGateway(new AiProperties("http", "http://localhost:" + server.getAddress().getPort(), "secret-key", 7, 9), RestClient.builder());
    }

    private static AiGateway.ActivityDraftInput draft() {
        return new AiGateway.ActivityDraftInput("MCQ", "STANDARD", null, "A1", 9, "vi", "en", "Animals", null, "Cats like milk.", null, null, null);
    }

    @Test
    void generatingForAnExamBankSendsDifficultyAndAtMostThirtyClippedAvoidEntries() throws Exception {
        reply.set("{\"activity\":{\"type\":\"MCQ\",\"title\":\"Cats\",\"points\":10,\"section\":null,\"content\":{\"options\":[]}}}");
        List<String> avoid = new java.util.ArrayList<>();
        for (int i = 0; i < 40; i++) {
            avoid.add(i == 0 ? "x".repeat(500) : "Question " + i);
        }
        generator().generateActivity(UUID.randomUUID(), new AiGateway.ActivityDraftInput("MCQ", "EXAM", null, "A1", 9, "vi", "en", "Animals", null, "Cats like milk.", null, null, null, "HARD", avoid));
        JsonNode sent = json.readTree(new String(seenBody.get(), StandardCharsets.UTF_8));
        assertThat(sent.get("difficulty").asText()).isEqualTo("HARD");
        assertThat(sent.get("avoid")).hasSize(30);
        assertThat(sent.get("avoid").get(0).asText()).hasSize(200);
        // Không gửi hai trường khi ngân hàng chưa có gì: chạy như cũ.
        generator().generateActivity(UUID.randomUUID(), draft());
        JsonNode plain = json.readTree(new String(seenBody.get(), StandardCharsets.UTF_8));
        assertThat(plain.has("difficulty")).isFalse();
        assertThat(plain.has("avoid")).isFalse();
        assertThat(plain.has("writing_guide")).isFalse();
    }

    @Test
    void aWritingActivityOfAnExamTaskSendsTheWritingGuide() throws Exception {
        reply.set("{\"activity\":{\"type\":\"WRITING\",\"title\":\"Letter\",\"points\":0,\"section\":null,\"content\":{\"prompt\":[]}}}");
        generator().generateActivity(UUID.randomUUID(), new AiGateway.ActivityDraftInput("WRITING", "EXAM", null, "B2", 16, "vi", "en", "Travel", null, null, null, null, null, null, null,
                new AiGateway.ExamTask("IELTS_GENERAL", "IELTS_TASK_1")));
        JsonNode sent = json.readTree(new String(seenBody.get(), StandardCharsets.UTF_8));
        assertThat(sent.at("/writing_guide/rubric").asText()).isEqualTo("IELTS_GENERAL");
        assertThat(sent.at("/writing_guide/task_type").asText()).isEqualTo("IELTS_TASK_1");
        assertThat(sent.has("talk_guide")).isFalse();
    }

    @Test
    void aFreeSpeakingActivityOfAnExamTaskSendsTheTalkGuide() throws Exception {
        reply.set("{\"activity\":{\"type\":\"TALK\",\"title\":\"Travel\",\"points\":0,\"section\":null,\"content\":{\"prompt\":[]}}}");
        generator().generateActivity(UUID.randomUUID(), new AiGateway.ActivityDraftInput("TALK", "STANDARD", null, "B2", 16, "vi", "en", "Travel", null, null, null, null, null, null, null,
                new AiGateway.ExamTask("IELTS_ACADEMIC", "IELTS_PART_2")));
        JsonNode sent = json.readTree(new String(seenBody.get(), StandardCharsets.UTF_8));
        assertThat(sent.at("/talk_guide/rubric").asText()).isEqualTo("IELTS_ACADEMIC");
        assertThat(sent.at("/talk_guide/task_type").asText()).isEqualTo("IELTS_PART_2");
        assertThat(sent.has("writing_guide")).isFalse();
    }

    @Test
    void generatingSendsTheAiServiceContractWithTheServiceKeyAndReadsTheActivity() throws Exception {
        reply.set("{\"activity\":{\"type\":\"MCQ\",\"title\":\"Cats\",\"points\":10,\"section\":null,\"content\":{\"options\":[]}},\"meta\":{\"model\":\"m\"}}");
        UUID request = UUID.randomUUID();
        AiGateway.GeneratedActivity activity = generator().generateActivity(request, draft());
        assertThat(seenPath.get()).isEqualTo("/api/moov-app/activities/generate");
        assertThat(seenHeaders.get().getFirst("x-ai-service-key")).isEqualTo("secret-key");
        assertThat(seenHeaders.get().getFirst("X-Request-Id")).isEqualTo(request.toString());
        JsonNode sent = json.readTree(new String(seenBody.get(), StandardCharsets.UTF_8));
        assertThat(sent.get("root_id").asInt()).isEqualTo(7);
        assertThat(sent.get("partner_id").asInt()).isEqualTo(9);
        assertThat(sent.get("requested_type").asText()).isEqualTo("MCQ");
        assertThat(sent.get("lesson_kind").asText()).isEqualTo("STANDARD");
        assertThat(sent.get("content_language").asText()).isEqualTo("en");
        assertThat(sent.get("instruction_language").asText()).isEqualTo("vi");
        assertThat(sent.at("/source/kind").asText()).isEqualTo("TEXT");
        assertThat(sent.at("/source/text").asText()).isEqualTo("Cats like milk.");
        // Không định danh học sinh hay trung tâm của Moov App: chỉ tài khoản của Moov ở ai-service.
        assertThat(sent.fieldNames()).toIterable().doesNotContain("center_id", "student_id", "name", "email");
        assertThat(activity.type()).isEqualTo("MCQ");
        assertThat(activity.title()).isEqualTo("Cats");
        assertThat(activity.points()).isEqualTo(10);
        assertThat(activity.section()).isNull();
        assertThat(activity.content().has("options")).isTrue();
    }

    @Test
    void generatingNeedsTheMoovAccountAndOnlyTheErrorCodeOfAFailureSurvives() {
        assertThatThrownBy(() -> gateway().generateActivity(UUID.randomUUID(), draft()))
                .isInstanceOfSatisfying(AiGatewayException.class, e -> assertThat(e.code()).isEqualTo("NOT_CONFIGURED"));
        replyStatus.set(422);
        reply.set("{\"error\":{\"code\":\"ACTIVITY_GENERATION_INVALID\",\"message\":\"secret source text\"}}");
        assertThatThrownBy(() -> generator().generateActivity(UUID.randomUUID(), draft())).isInstanceOfSatisfying(AiGatewayException.class, e -> {
            assertThat(e.code()).isEqualTo("ACTIVITY_GENERATION_INVALID");
            assertThat(e.getMessage()).doesNotContain("secret");
        });
        assertThat(gateway().canGenerate()).isFalse();
        assertThat(generator().canGenerate()).isTrue();
        // Hết credit hay sai khoá: mã riêng (job không thử lại vô ích).
        replyStatus.set(402);
        reply.set("{\"error\":\"Insufficient credits\"}");
        assertThatThrownBy(() -> generator().generateActivity(UUID.randomUUID(), draft()))
                .isInstanceOfSatisfying(AiGatewayException.class, e -> assertThat(e.code()).isEqualTo("NO_CREDIT"));
        replyStatus.set(500);
        reply.set("<html>boom</html>");
        assertThatThrownBy(() -> generator().generateActivity(UUID.randomUUID(), draft()))
                .isInstanceOfSatisfying(AiGatewayException.class, e -> assertThat(e.code()).isEqualTo("UPSTREAM_ERROR"));
        replyStatus.set(200);
        reply.set("{\"activity\":{\"type\":\"MCQ\"}}");
        assertThatThrownBy(() -> generator().generateActivity(UUID.randomUUID(), draft()))
                .isInstanceOfSatisfying(AiGatewayException.class, e -> assertThat(e.code()).isEqualTo("BAD_RESPONSE"));
    }

    /** Job nền chờ rồi gọi lại chỉ khi ai-service không có mặt, không phải khi nó trả lời là nó hỏng. */
    @Test
    void onlyAMissingAiServiceCountsAsUnavailable() {
        reply.set("<html>Bad gateway</html>");
        for (int status : new int[]{502, 503}) {
            replyStatus.set(status);
            assertUnavailable(true);
        }
        reply.set("{\"error\":{\"code\":\"UPSTREAM_ERROR\",\"message\":\"x\"}}");
        assertUnavailable(false);
        reply.set("<html>boom</html>");
        replyStatus.set(500);
        assertUnavailable(false);
        server.stop(0);
        assertUnavailable(true);
    }

    private void assertUnavailable(boolean expected) {
        assertThatThrownBy(() -> generator().generateActivity(UUID.randomUUID(), draft())).isInstanceOfSatisfying(AiGatewayException.class, e -> {
            assertThat(e.code()).isEqualTo("UPSTREAM_ERROR");
            assertThat(e.unavailable()).isEqualTo(expected);
        });
    }

    @Test
    void theReasonAndSuggestionsOfAFailedActivityAreReadButNothingUnexpectedGetsThrough() {
        replyStatus.set(422);
        reply.set("{\"error\":{\"code\":\"SOURCE_NO_CONTENT\",\"message\":\"secret source text\",\"reason\":\"TOPIC_NOT_IN_SOURCE\",\"suggested_types\":[\"MCQ\",\"HACK\",\"MCQ\",7],"
                + "\"suggested_topics\":[\"  Phép nhân\\nvới 2 \",\"\",\"%s\",\"Đo độ dài\",\"Xem giờ\",\"Thừa\"]}}".formatted("a".repeat(200)));
        assertThatThrownBy(() -> generator().generateActivity(UUID.randomUUID(), draft())).isInstanceOfSatisfying(AiGatewayException.class, e -> {
            assertThat(e.help().reason()).isEqualTo("TOPIC_NOT_IN_SOURCE");
            assertThat(e.help().suggestedTypes()).containsExactly("MCQ");
            assertThat(e.help().suggestedTopics()).containsExactly("Phép nhân với 2", "a".repeat(80), "Đo độ dài", "Xem giờ");
            assertThat(e.getMessage()).doesNotContain("secret").doesNotContain("Phép nhân");
        });
        // Bản ai-service cũ (không có reason) hay reason lạ: như chưa có gợi ý.
        for (String body : new String[]{"{\"error\":{\"code\":\"SOURCE_NO_CONTENT\"}}", "{\"error\":{\"code\":\"SOURCE_NO_CONTENT\",\"reason\":\"<b>\",\"suggested_topics\":[\"x\"]}}"}) {
            reply.set(body);
            assertThatThrownBy(() -> generator().generateActivity(UUID.randomUUID(), draft()))
                    .isInstanceOfSatisfying(AiGatewayException.class, e -> assertThat(e.help()).isEqualTo(FailureHelp.NONE));
        }
    }

    // ── TTS đọc to (K8): hợp đồng đề xuất POST /api/moov-app/tts ──────────────────

    @Test
    void speechGoesToTheTtsEndpointAsJsonWithOnlyTheTextAndComesBackAsBytes() throws Exception {
        byte[] wav = new FakeAiGateway().synthesizeSpeech(UUID.randomUUID(), "x", "vi", AiGateway.SpeechOptions.DEFAULT).bytes();
        replyBytes.set(wav);
        replyType.set("audio/wav");
        UUID request = UUID.randomUUID();
        AiGateway.SpeechAudio audio = gateway().synthesizeSpeech(request, "Mèo đi mười bước.", "vi", new AiGateway.SpeechOptions("be-gai", 90));
        assertThat(audio.bytes()).isEqualTo(wav);
        assertThat(audio.contentType()).isEqualTo("audio/wav");
        assertThat(seenPath.get()).isEqualTo("/api/moov-app/tts");
        assertThat(seenHeaders.get().getFirst("Content-Type")).startsWith("application/json");
        assertThat(seenHeaders.get().getFirst("x-ai-service-key")).isEqualTo("secret-key");
        assertThat(seenHeaders.get().getFirst("X-Request-Id")).isEqualTo(request.toString());
        JsonNode sent = json.readTree(seenBody.get());
        assertThat(sent.fieldNames()).toIterable().containsExactlyInAnyOrder("text", "language", "voice", "speed");
        assertThat(sent.get("text").asText()).isEqualTo("Mèo đi mười bước.");
        assertThat(sent.get("language").asText()).isEqualTo("vi");
        assertThat(sent.get("speed").asDouble()).isEqualTo(0.9);
        // Không tuỳ chọn thì không gửi voice, speed: ai-service dùng mặc định.
        gateway().synthesizeSpeech(request, "Hi", "en", AiGateway.SpeechOptions.DEFAULT);
        assertThat(json.readTree(seenBody.get()).fieldNames()).toIterable().containsExactlyInAnyOrder("text", "language");
    }

    @Test
    void aListeningScriptGoesToTheSameTtsEndpointAsLinesAndRetriesOnce() throws Exception {
        byte[] mp3 = new FakeAiGateway().synthesizeLines(UUID.randomUUID(), List.of(new com.moovpark.moovapp.content.ListeningScripts.Line("female", "Hi")), "en", 85, 700).bytes();
        replyBytes.set(mp3);
        replyType.set("audio/mpeg");
        List<com.moovpark.moovapp.content.ListeningScripts.Line> lines = List.of(new com.moovpark.moovapp.content.ListeningScripts.Line("female", "Hello Tom."),
                new com.moovpark.moovapp.content.ListeningScripts.Line("male", "Hi Mai."));
        assertThat(gateway().synthesizeLines(UUID.randomUUID(), lines, "en", 85, 700).bytes()).isEqualTo(mp3);
        assertThat(seenPath.get()).isEqualTo("/api/moov-app/tts");
        JsonNode sent = json.readTree(seenBody.get());
        assertThat(sent.fieldNames()).toIterable().containsExactlyInAnyOrder("language", "speed", "lines", "pause_ms");
        assertThat(sent.get("speed").asDouble()).isEqualTo(0.85);
        assertThat(sent.get("pause_ms").asInt()).isEqualTo(700);
        assertThat(sent.at("/lines/1/voice").asText()).isEqualTo("male");
        assertThat(sent.at("/lines/1/text").asText()).isEqualTo("Hi Mai.");

        replyBytes.set(null);
        replyType.set("application/json");
        replyStatus.set(503);
        reply.set("{\"error\":{\"code\":\"TTS_UNAVAILABLE\"}}");
        calls.set(0);
        assertThatThrownBy(() -> gateway().synthesizeLines(UUID.randomUUID(), lines, "en", 85, 700)).isInstanceOf(AiGatewayException.class);
        assertThat(calls.get()).isEqualTo(2);
    }

    @Test
    void speechRetriesOnceOn502Or503ButNeverOnTtsFailed() {
        reply.set("{\"error\":{\"code\":\"TTS_FAILED\"}}");
        replyStatus.set(422);
        calls.set(0);
        assertThatThrownBy(() -> gateway().synthesizeSpeech(UUID.randomUUID(), "Chào", "vi", AiGateway.SpeechOptions.DEFAULT))
                .isInstanceOfSatisfying(AiGatewayException.class, e -> assertThat(e.code()).isEqualTo("TTS_FAILED"));
        assertThat(calls.get()).isEqualTo(1);
        for (int status : new int[] {502, 503}) {
            replyStatus.set(status);
            reply.set("{\"error\":{\"code\":\"UPSTREAM_ERROR\"}}");
            calls.set(0);
            assertThatThrownBy(() -> gateway().synthesizeSpeech(UUID.randomUUID(), "Chào", "vi", AiGateway.SpeechOptions.DEFAULT)).isInstanceOf(AiGatewayException.class);
            assertThat(calls.get()).as("HTTP %d: đúng 2 lần gọi", status).isEqualTo(2);
        }
    }

    @Test
    void speechWithoutAServiceCodeStillCarriesAnErrorCode() {
        replyStatus.set(502);
        reply.set("<html>Bad Gateway</html>");
        assertThatThrownBy(() -> gateway().synthesizeSpeech(UUID.randomUUID(), "Chào", "vi", AiGateway.SpeechOptions.DEFAULT))
                .isInstanceOfSatisfying(AiGatewayException.class, e -> assertThat(e.code()).isEqualTo("UPSTREAM_ERROR"));
    }

    @Test
    void speechErrorsKeepTheServiceCodeAndAResponseThatIsNotAudioIsRefused() {
        replyStatus.set(400);
        reply.set("{\"error\":{\"code\":\"LANGUAGE_NOT_SUPPORTED\",\"message\":\"nội dung gửi đi\"}}");
        assertThatThrownBy(() -> gateway().synthesizeSpeech(UUID.randomUUID(), "Chào", "vi", AiGateway.SpeechOptions.DEFAULT))
                .isInstanceOfSatisfying(AiGatewayException.class, e -> assertThat(e.code()).isEqualTo("LANGUAGE_NOT_SUPPORTED"))
                .hasMessageNotContaining("nội dung");
        replyStatus.set(402);
        assertThatThrownBy(() -> gateway().synthesizeSpeech(UUID.randomUUID(), "Chào", "vi", AiGateway.SpeechOptions.DEFAULT))
                .isInstanceOfSatisfying(AiGatewayException.class, e -> assertThat(e.code()).isEqualTo("NO_CREDIT"));
        replyStatus.set(200);
        reply.set("{\"ok\":true}");
        assertThatThrownBy(() -> gateway().synthesizeSpeech(UUID.randomUUID(), "Chào", "vi", AiGateway.SpeechOptions.DEFAULT))
                .isInstanceOfSatisfying(AiGatewayException.class, e -> assertThat(e.code()).isEqualTo("BAD_RESPONSE"));
        replyBytes.set(new byte[0]);
        replyType.set("audio/wav");
        assertThatThrownBy(() -> gateway().synthesizeSpeech(UUID.randomUUID(), "Chào", "vi", AiGateway.SpeechOptions.DEFAULT))
                .isInstanceOfSatisfying(AiGatewayException.class, e -> assertThat(e.code()).isEqualTo("BAD_RESPONSE"));
    }

    @Test
    void theFakeGatewayReturnsTheSameTinyValidWavForTheSameTextAndAnotherForAnotherText() {
        FakeAiGateway fake = new FakeAiGateway();
        AiGateway.SpeechAudio a = fake.synthesizeSpeech(UUID.randomUUID(), "Xin chào", "vi", AiGateway.SpeechOptions.DEFAULT);
        AiGateway.SpeechAudio again = fake.synthesizeSpeech(UUID.randomUUID(), "Xin chào", "vi", AiGateway.SpeechOptions.DEFAULT);
        AiGateway.SpeechAudio other = fake.synthesizeSpeech(UUID.randomUUID(), "Tạm biệt", "vi", AiGateway.SpeechOptions.DEFAULT);
        assertThat(a.bytes()).isEqualTo(again.bytes()).isNotEqualTo(other.bytes());
        assertThat(a.bytes()).hasSizeLessThan(4_096);
        assertThat(new String(a.bytes(), 0, 4, StandardCharsets.US_ASCII)).isEqualTo("RIFF");
        assertThat(new String(a.bytes(), 8, 4, StandardCharsets.US_ASCII)).isEqualTo("WAVE");
        assertThat(a.contentType()).isEqualTo("audio/wav");
        assertThat(fake.canSynthesize()).isTrue();
        assertThat(new OffAiGateway().canSynthesize()).isFalse();
        assertThatThrownBy(() -> new OffAiGateway().synthesizeSpeech(UUID.randomUUID(), "Chào", "vi", AiGateway.SpeechOptions.DEFAULT))
                .isInstanceOfSatisfying(AiGatewayException.class, e -> assertThat(e.code()).isEqualTo("AI_OFF"));
        assertThatThrownBy(() -> fake.synthesizeSpeech(UUID.randomUUID(), "this will FAIL", "en", AiGateway.SpeechOptions.DEFAULT)).isInstanceOf(AiGatewayException.class);
    }

    @Test
    void validationDetailKeepsOnlyTheFieldAndTheRuleNeverAnyValue() {
        String ok = "{\"error\":{\"code\":\"INVALID_REQUEST\",\"message\":\"/instructions: Expected string length less or equal to 2000\"}}";
        assertThat(HttpAiGateway.validationDetail(ok)).isEqualTo("/instructions: Expected string length less or equal to 2000");
        // Câu chen giá trị đã gửi (dấu nháy, chữ có dấu) bị bỏ: chỉ giữ dạng "trường: luật" an toàn.
        assertThat(HttpAiGateway.validationDetail("{\"error\":{\"code\":\"INVALID_REQUEST\",\"message\":\"/topic: Expected 'Em hãy tính 2+3'\"}}")).isNull();
        // ASCII không dấu nháy nhưng không mở đầu bằng cách nói của bộ kiểm tra: có thể là giá trị đã gửi, bỏ.
        assertThat(HttpAiGateway.validationDetail("{\"error\":{\"code\":\"INVALID_REQUEST\",\"message\":\"/title: Em hay tinh 2+3\"}}")).isNull();
        assertThat(HttpAiGateway.validationDetail("{\"error\":{\"code\":\"RATE_LIMITED\",\"message\":\"/a: b\"}}")).isNull();
        assertThat(HttpAiGateway.validationDetail("không phải json")).isNull();
    }
}
