package com.moovpark.moovapp.ai.internal;

import com.moovpark.moovapp.shared.text.UiLanguages;
import com.fasterxml.jackson.databind.JsonNode;
import com.moovpark.moovapp.content.ListeningScripts;
import com.moovpark.moovapp.ai.ParentPulseAi;
import com.moovpark.moovapp.shared.web.OutboundHttp;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.AbstractResource;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;
import java.util.Base64;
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

    /** Đoạn đọc dài có tới 150 từ; thiếu từ thì app dựng lại đoạn bị cụt. */
    private static final int MAX_WORDS = com.moovpark.moovapp.content.ReadingText.MAX_WORDS;
    private static final int MAX_PHONEMES = 20;
    private static final int MAX_TIPS = 10;
    private static final int MAX_TEXT = 200;
    private static final int MAX_HINT = 1_000;

    /** Sinh một bài: đọc 60 giây (hợp đồng plan GĐ2 mục 6), chỉ gọi từ job nền. */
    private static final java.time.Duration GENERATE_READ_TIMEOUT = java.time.Duration.ofSeconds(60);
    private static final String GENERATE_PATH = "/api/moov-app/activities/generate";
    /** Gợi ý: ai-service tự cắt ở {@code HINT_DEADLINE_MS} 15 giây (kể cả một lần thử lại khi gợi ý lộ đáp án), nên chờ lâu hơn chút để nhận được mã lỗi của nó. */
    private static final java.time.Duration HINT_READ_TIMEOUT = java.time.Duration.ofSeconds(20);
    private static final String HINT_PATH = "/api/moov-app/activities/hint";
    private static final String CODE_DEBUG_PATH = "/api/moov-app/code/debug";
    private static final String BUDDY_PATH = "/api/moov-app/code/buddy";
    /** Tra từ: ai-service tự dừng sau 12 giây ({@code LOOKUP_DEADLINE_MS}). */
    private static final java.time.Duration LOOKUP_READ_TIMEOUT = java.time.Duration.ofSeconds(15);
    private static final String LOOKUP_PATH = "/api/moov-app/lookup";
    private static final int MAX_LOOKUP_TRANSLATION = 8_000;
    private static final java.util.Set<String> LOOKUP_POS = java.util.Set.of("noun", "verb", "adjective", "adverb", "pronoun", "preposition", "conjunction", "interjection", "determiner", "numeral",
            "particle", "classifier", "phrase");
    private static final java.util.Set<String> LOOKUP_PHONETICS = java.util.Set.of("ipa", "pinyin", "kana", "romaji", "romanization");
    /** Chấm viết: ai-service tự dừng sau 40 giây (hợp đồng 23/12). */
    private static final java.time.Duration WRITING_READ_TIMEOUT = java.time.Duration.ofSeconds(45);
    private static final String WRITING_GRADE_PATH = "/api/moov-app/writing/grade";
    /** Chấm nói tự do: ai-service tự dừng sau 100 giây (hợp đồng 23/12 mục 4.3). */
    private static final java.time.Duration SPEAKING_READ_TIMEOUT = java.time.Duration.ofSeconds(110);
    private static final String SPEAKING_GRADE_PATH = "/api/moov-app/speaking/grade";
    private static final int MAX_TRANSCRIPT = 8_000;
    private static final int MAX_SPOKEN_WORDS = 1_500;
    private static final String PARENT_PULSE_PATH = "/api/moov-app/parent-pulse";
    /** Trần độ dài câu trả lời Buddy (ký tự): phản hồi là dữ liệu không tin cậy. Cắt ở đây là lớp thứ nhất, {@link BuddyService} cắt lớp thứ hai. */
    private static final int MAX_BUDDY_ANSWER = 1_500;
    /** Giới hạn độ dài lời giải thích AI trả về (ký tự). */
    private static final int MAX_EXPLANATION = 1_200;
    /** Dàn bài cả khoá: ai-service cắt ở {@code COURSE_OUTLINE_DEADLINE_MS} 180 giây (BE phải chờ lâu hơn). */
    private static final java.time.Duration OUTLINE_READ_TIMEOUT = java.time.Duration.ofSeconds(480); // tới 500 bài học; phải dưới khoá 10 phút của job
    private static final java.time.Duration EXTRACT_READ_TIMEOUT = java.time.Duration.ofSeconds(180); // file tới 400MB
    private static final String OUTLINE_PATH = "/api/moov-app/courses/outline";
    private static final String TRANSLATE_PATH = "/api/moov-app/activities/translate";
    private static final String TEXTS_TRANSLATE_PATH = "/api/moov-app/texts/translate";
    private static final String EXTRACT_PATH = "/api/moov-app/sources/extract";
    /** Chữ ai-service trả về tối đa (nó đã tự cắt ở {@code SOURCE_MAX_CHARS}); thêm một trần ở đây vì phản hồi là dữ liệu không tin cậy. */
    private static final int MAX_EXTRACT_CHARS = 500_000;
    private static final int MAX_OUTLINE_TEXT = 1_000;
    /** TTS một đoạn chữ ngắn nhưng engine có thể đọc chậm: 30 giây (hợp đồng đề xuất, plan Nhóm 11 mục 6), chỉ gọi từ job nền. */
    private static final java.time.Duration IMAGES_READ_TIMEOUT = java.time.Duration.ofSeconds(320); // ai-service tự dừng ở 300 giây (SOURCE_JOB_DEADLINE_MS)
    private static final java.time.Duration TTS_READ_TIMEOUT = java.time.Duration.ofSeconds(30);
    private static final String TTS_PATH = "/api/moov-app/tts";
    /** Bài nghe ({@code lines}): ai-service tự dừng ở 55 giây. */
    private static final java.time.Duration LINES_READ_TIMEOUT = java.time.Duration.ofSeconds(65);
    private static final long LINES_RETRY_DELAY_MS = 2_000;
    /** Chỉ gọi lại khi lượt đầu hỏng sớm: gọi lại sau một lượt dài thì giáo viên chờ quá hai phút. */
    private static final long LINES_RETRY_WINDOW_MS = 10_000;
    /** Chấm đọc to: ai-service cắt câu ngắn ở 12 giây, đoạn dài ở 50 giây; moov-app chờ 55 giây cho mọi lượt (hợp đồng 4.2). */
    private static final java.time.Duration PRONUNCIATION_READ_TIMEOUT = java.time.Duration.ofSeconds(55);
    private static final String PRONUNCIATION_PATH = "/api/moov-app/speaking/pronunciation";
    private static final String PRONUNCIATION_CHECK_PATH = PRONUNCIATION_PATH + "/check";
    private static final int MAX_UNSUPPORTED_WORDS = 20;
    private static final long PRONUNCIATION_RETRY_DELAY_MS = 2_000;
    /** Máy chấm làm một đoạn dài mỗi lúc (tới 16 giây một đoạn): cả lớp cùng nộp thì chờ tới lượt, hết hạn này mới báo em gửi lại. */
    private static final long LONG_READING_WAIT_MS = 45_000;
    private static final long LONG_READING_RETRY_DELAY_MS = 3_000;
    private static final java.util.Set<String> WORD_ERRORS = java.util.Set.of("OMISSION", "MISPRONUNCIATION");
    /** Phản hồi TTS đọc tối đa ngần này byte (phản hồi là dữ liệu không tin cậy: không để một engine lỗi đổ cả file lớn vào bộ nhớ). Trần lưu thật là setting {@code read_aloud.max_audio_bytes} (tối đa 5 MiB). */
    /** Nghỉ trước lần thử lại duy nhất của TTS (502/503 thường là dịch vụ đang khởi động lại: gọi lại ngay thì vẫn lỗi). */
    private static final long TTS_RETRY_DELAY_MS = 500;
    private static final int MAX_SPEECH_BYTES = 6 * 1024 * 1024;

    private final RestClient hintClient;
    private final RestClient outlineClient;
    private final RestClient extractClient;
    private final RestClient imagesClient;
    private final RestClient slowClient;
    private final RestClient speechClient;
    private final RestClient linesClient;
    private final RestClient lookupClient;
    private final RestClient writingClient;
    private final RestClient speakingClient;
    private final RestClient pronunciationClient;
    private final int rootId;
    private final int partnerId;
    private final long longReadingWaitMs;
    private final long longReadingDelayMs;

    /** Có hai hàm khởi tạo nên phải chỉ rõ hàm Spring dùng: thiếu {@code @Autowired} thì api không khởi động được khi {@code moovapp.ai.mode=http} (sự cố prod 26/12). */
    @Autowired
    HttpAiGateway(AiProperties properties, RestClient.Builder builder) {
        this(properties, builder, LONG_READING_WAIT_MS, LONG_READING_RETRY_DELAY_MS);
    }

    /** @param longReadingWaitMs, longReadingDelayMs test rút ngắn thời gian chờ máy chấm bận */
    HttpAiGateway(AiProperties properties, RestClient.Builder builder, long longReadingWaitMs, long longReadingDelayMs) {
        this.longReadingWaitMs = longReadingWaitMs;
        this.longReadingDelayMs = longReadingDelayMs;
        // Dev chạy engine cục bộ được qua http://localhost; ngoài ra bắt buộc https. Prod còn bị ProductionConfigGuard chặn từ trước.
        if (!secure(properties.baseUrl()) || properties.apiKey().isEmpty()) {
            throw new IllegalStateException("moovapp.ai.mode=http cần moovapp.ai.base-url (https) và moovapp.ai.api-key");
        }
        // Cùng một khoá cho cả hai tên header: X-Api-Key (hợp đồng plan) và x-ai-service-key (cổng của moovpark-ai-service).
        RestClient.Builder slow = builder.clone();
        RestClient.Builder hints = builder.clone();
        RestClient.Builder outlines = builder.clone();
        this.outlineClient = outlines.requestFactory(OutboundHttp.requestFactory(OUTLINE_READ_TIMEOUT)).baseUrl(properties.baseUrl())
                .defaultHeader("X-Api-Key", properties.apiKey()).defaultHeader("x-ai-service-key", properties.apiKey()).build();
        this.extractClient = builder.clone().requestFactory(OutboundHttp.requestFactory(EXTRACT_READ_TIMEOUT)).baseUrl(properties.baseUrl())
                .defaultHeader("X-Api-Key", properties.apiKey()).defaultHeader("x-ai-service-key", properties.apiKey()).build();
        this.imagesClient = builder.clone().requestFactory(OutboundHttp.requestFactory(IMAGES_READ_TIMEOUT)).baseUrl(properties.baseUrl())
                .defaultHeader("X-Api-Key", properties.apiKey()).defaultHeader("x-ai-service-key", properties.apiKey()).build();
        this.hintClient = hints.requestFactory(OutboundHttp.requestFactory(HINT_READ_TIMEOUT)).baseUrl(properties.baseUrl())
                .defaultHeader("X-Api-Key", properties.apiKey()).defaultHeader("x-ai-service-key", properties.apiKey()).build();
        this.slowClient = slow.requestFactory(OutboundHttp.requestFactory(GENERATE_READ_TIMEOUT)).baseUrl(properties.baseUrl())
                .defaultHeader("X-Api-Key", properties.apiKey()).defaultHeader("x-ai-service-key", properties.apiKey()).build();
        this.speechClient = builder.clone().requestFactory(OutboundHttp.requestFactory(TTS_READ_TIMEOUT)).baseUrl(properties.baseUrl())
                .defaultHeader("X-Api-Key", properties.apiKey()).defaultHeader("x-ai-service-key", properties.apiKey()).build();
        this.linesClient = builder.clone().requestFactory(OutboundHttp.requestFactory(LINES_READ_TIMEOUT)).baseUrl(properties.baseUrl())
                .defaultHeader("X-Api-Key", properties.apiKey()).defaultHeader("x-ai-service-key", properties.apiKey()).build();
        this.lookupClient = builder.clone().requestFactory(OutboundHttp.requestFactory(LOOKUP_READ_TIMEOUT)).baseUrl(properties.baseUrl())
                .defaultHeader("X-Api-Key", properties.apiKey()).defaultHeader("x-ai-service-key", properties.apiKey()).build();
        this.writingClient = builder.clone().requestFactory(OutboundHttp.requestFactory(WRITING_READ_TIMEOUT)).baseUrl(properties.baseUrl())
                .defaultHeader("X-Api-Key", properties.apiKey()).defaultHeader("x-ai-service-key", properties.apiKey()).build();
        this.speakingClient = builder.clone().requestFactory(OutboundHttp.requestFactory(SPEAKING_READ_TIMEOUT)).baseUrl(properties.baseUrl())
                .defaultHeader("X-Api-Key", properties.apiKey()).defaultHeader("x-ai-service-key", properties.apiKey()).build();
        this.pronunciationClient = builder.clone().requestFactory(OutboundHttp.requestFactory(PRONUNCIATION_READ_TIMEOUT)).baseUrl(properties.baseUrl())
                .defaultHeader("X-Api-Key", properties.apiKey()).defaultHeader("x-ai-service-key", properties.apiKey()).build();
        this.rootId = properties.rootId();
        this.partnerId = properties.partnerId();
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
        boolean longText = com.moovpark.moovapp.content.ReadingText.isLong(text);
        JsonNode response = sendRetryingBusy(pronunciationClient, PRONUNCIATION_PATH, requestId, body, longText ? longReadingWaitMs : 0, longText ? longReadingDelayMs : PRONUNCIATION_RETRY_DELAY_MS);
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
            String errorType = word.path("error_type").asText("");
            words.add(new WordScore(text(word.path("text")), clamp(word.path("score")), phonemes, WORD_ERRORS.contains(errorType) ? errorType : null));
        }
        List<PronunciationTip> tips = new ArrayList<>();
        for (JsonNode tip : limited(response.path("tips"), MAX_TIPS)) {
            tips.add(new PronunciationTip(text(tip.path("word")), text(tip.path("ipa")), text(tip.path("text"))));
        }
        return new PronunciationResult(clamp(score), partScore(response, "accuracy"), partScore(response, "fluency"), partScore(response, "completeness"), words, tips);
    }

    /** Điểm phụ: thiếu hay không phải số thì null (web ẩn đi), không phải 0. */
    private static Integer partScore(JsonNode response, String field) {
        JsonNode value = response.path(field);
        return value.isNumber() ? clamp(value) : null;
    }

    @Override
    public SentenceCheck checkSentence(String text, String language) {
        JsonNode response = post(lookupClient, PRONUNCIATION_CHECK_PATH, UUID.randomUUID(), Map.of("text", text, "language", language));
        JsonNode supported = response.path("supported");
        if (!supported.isBoolean()) {
            throw new AiGatewayException("BAD_RESPONSE", "Phản hồi kiểm câu thiếu supported");
        }
        List<String> words = new ArrayList<>();
        for (JsonNode word : limited(response.path("unsupported_words"), MAX_UNSUPPORTED_WORDS)) {
            String value = text(word);
            if (!value.isBlank()) {
                words.add(value);
            }
        }
        return new SentenceCheck(supported.asBoolean(), words);
    }

    /**
     * Máy chấm hết chỗ thì ai-service trả 429 {@code BUSY}: chờ {@code delayMs} rồi gọi lại, ít nhất một lần và tới khi đã chờ đủ {@code waitMs} (hợp đồng 4.2 và 4.3).
     * Lỗi khác không gọi lại.
     */
    private static JsonNode sendRetryingBusy(RestClient target, String path, UUID requestId, MultiValueMap<String, Object> body, long waitMs, long delayMs) {
        long startedAt = System.nanoTime();
        boolean again = true;
        while (true) {
            try {
                return send(target, path, requestId, MediaType.MULTIPART_FORM_DATA, body);
            } catch (AiGatewayException e) {
                if (!"BUSY".equals(e.code()) || !again) {
                    throw e;
                }
            }
            try {
                // Lệch nhau một chút để cả lớp không gọi lại đúng cùng một lúc.
                Thread.sleep(delayMs + java.util.concurrent.ThreadLocalRandom.current().nextLong(delayMs / 3 + 1));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AiGatewayException("BUSY", "Bị ngắt khi chờ gọi lại máy chấm");
            }
            again = (System.nanoTime() - startedAt) / 1_000_000 + delayMs < waitMs;
        }
    }

    /**
     * {@code POST /api/moov-app/activities/hint}: gửi cả bài (có đáp án) và câu trả lời sai; ai-service tự chấm lại, chỉ gợi ý MCQ, FILL_BLANK, NUMERIC, bậc 1 đến 3,
     * tối đa 2 gợi ý trước. Đổi tên trường câu trả lời từ dạng nộp bài của moov-app sang hợp đồng của ai-service.
     */
    @Override
    public String hint(UUID requestId, HintInput input) {
        Map<String, Object> activity = new LinkedHashMap<>();
        activity.put("type", input.activityType());
        activity.put("title", input.title());
        activity.put("content", input.content());
        List<String> previous = input.previousHints();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("activity", activity);
        body.put("student_answer", studentAnswer(input.activityType(), input.studentAnswer()));
        body.put("hint_level", input.step());
        body.put("previous_hints", previous.subList(Math.max(0, previous.size() - 2), previous.size()));
        body.put("language", input.language());
        JsonNode response = post(hintClient, HINT_PATH, requestId, body);
        JsonNode hint = response.path("hint");
        if (!hint.isTextual() || hint.asText().isBlank()) {
            throw new AiGatewayException("BAD_RESPONSE", "Phản hồi gợi ý thiếu hint");
        }
        String value = hint.asText().strip();
        return value.length() > MAX_HINT ? value.substring(0, MAX_HINT) : value;
    }

    /**
     * {@code POST /api/moov-app/code/debug}: vào {@code {language, code, error, task, failedTests}}, ra {@code {explanation, line}}. Không gửi lời giải mẫu và không gửi test ẩn. Dùng cùng client với gợi ý
     * (thời gian chờ như nhau). {@code line} không phải số nguyên dương thì bỏ (null).
     */
    @Override
    public CodeDebugResult codeDebug(UUID requestId, CodeDebugInput input) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("language", input.language().toLowerCase(java.util.Locale.ROOT));
        body.put("code", input.code());
        body.put("error", input.error());
        body.put("task", input.task());
        List<Map<String, String>> failed = new ArrayList<>();
        for (FailedTest test : input.failedTests()) {
            Map<String, String> entry = new LinkedHashMap<>();
            entry.put("input", test.input());
            entry.put("expected", test.expected());
            entry.put("actual", test.actual());
            failed.add(entry);
        }
        body.put("failedTests", failed);
        if (input.answerLanguage() != null) {
            body.put("answer_language", input.answerLanguage());
        }
        JsonNode response = post(hintClient, CODE_DEBUG_PATH, requestId, body);
        JsonNode explanation = response.path("explanation");
        if (!explanation.isTextual() || explanation.asText().isBlank()) {
            throw new AiGatewayException("BAD_RESPONSE", "Phản hồi tìm lỗi mã thiếu explanation");
        }
        String text = explanation.asText().strip();
        JsonNode line = response.path("line");
        return new CodeDebugResult(text.length() > MAX_EXPLANATION ? text.substring(0, MAX_EXPLANATION) : text, line.isInt() && line.asInt() >= 1 ? line.asInt() : null);
    }

    /**
     * {@code POST /api/moov-app/code/buddy} (hợp đồng ở plan Nhóm 11 mục 6; ai-service có từ 12/12, commit {@code a4382ae}, schema ở {@code BuddyRequest} của {@code src/evaluation/buddy.ts}; moov-app chưa gọi nó thật lần nào): vào {@code {tool, language, question, project_summary, rubric, history, image?}}, ra
     * {@code {answer}}. Dùng cùng client và thời gian chờ với gợi ý. {@code image} chỉ có khi em gửi ảnh chụp: {@code {media_type, data}} với {@code data} là base64 của ảnh đã bỏ siêu dữ liệu.
     */
    @Override
    public String buddy(UUID requestId, BuddyInput input) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("tool", input.tool());
        body.put("language", input.language());
        body.put("question", input.question());
        body.put("project_summary", input.projectSummary());
        body.put("rubric", input.rubric());
        List<Map<String, String>> history = new ArrayList<>();
        for (BuddyTurn turn : input.history()) {
            Map<String, String> entry = new LinkedHashMap<>();
            entry.put("question", turn.question());
            entry.put("answer", turn.answer());
            history.add(entry);
        }
        body.put("history", history);
        if (input.image() != null) {
            Map<String, String> image = new LinkedHashMap<>();
            image.put("media_type", input.image().mediaType());
            image.put("data", java.util.Base64.getEncoder().encodeToString(input.image().bytes()));
            body.put("image", image);
        }
        JsonNode answer = post(hintClient, BUDDY_PATH, requestId, body).path("answer");
        if (!answer.isTextual() || answer.asText().isBlank()) {
            throw new AiGatewayException("BAD_RESPONSE", "Phản hồi Buddy thiếu answer");
        }
        String text = answer.asText().strip();
        return text.length() > MAX_BUDDY_ANSWER ? text.substring(0, MAX_BUDDY_ANSWER) : text;
    }

    /**
     * {@code POST /api/moov-app/parent-pulse}: tóm tắt tiến độ cho phụ huynh (Parent Pulse pilot). Chỉ gửi số liệu học tập đã lọc và chữ do giáo viên
     * đặt; không gửi tên thật hay email. Trả {@code {summary, strengths, next_steps}}; dùng chung timeout với gợi ý.
     */
    @Override
    public ParentPulseAi.Result parentPulse(UUID requestId, ParentPulseAi.Request input) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("language", input.language());
        body.put("milestone", input.milestone());
        body.put("course_title", input.courseTitle());
        body.put("stage_title", input.stageTitle());
        List<Map<String, Object>> lessons = new ArrayList<>();
        for (ParentPulseAi.Lesson lesson : input.lessons()) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("title", lesson.title());
            entry.put("passed", lesson.passed());
            entry.put("score_percent", lesson.scorePercent());
            entry.put("attempts", lesson.attempts());
            entry.put("hints", lesson.hints());
            lessons.add(entry);
        }
        body.put("lessons", lessons);
        List<Map<String, Object>> sections = new ArrayList<>();
        for (ParentPulseAi.ExamSection section : input.examSections()) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("name", section.name());
            entry.put("points_earned", section.pointsEarned());
            entry.put("points_possible", section.pointsPossible());
            sections.add(entry);
        }
        body.put("exam_sections", sections);
        body.put("buddy_questions", input.buddyQuestions());
        JsonNode response = post(hintClient, PARENT_PULSE_PATH, requestId, body);
        JsonNode summary = response.path("summary");
        if (!summary.isTextual() || summary.asText().isBlank()) {
            throw new AiGatewayException("BAD_RESPONSE", "Phản hồi Parent Pulse thiếu summary");
        }
        String text = summary.asText().strip();
        if (text.length() > 2_000) {
            text = text.substring(0, 2_000);
        }
        return new ParentPulseAi.Result(text, pulseItems(response.path("strengths"), 3), pulseItems(response.path("next_steps"), 2));
    }

    private static List<String> pulseItems(JsonNode array, int max) {
        List<String> out = new ArrayList<>();
        for (JsonNode item : limited(array, max)) {
            if (item.isTextual() && !item.asText().isBlank()) {
                String text = item.asText().strip();
                out.add(text.length() > 300 ? text.substring(0, 300) : text);
            }
        }
        return out;
    }

    @Override
    public boolean canGenerate() {
        return rootId >= 1 && partnerId >= 1;
    }

    @Override
    public GeneratedActivity generateActivity(UUID requestId, ActivityDraftInput input) {
        if (rootId < 1 || partnerId < 1) {
            throw new AiGatewayException("NOT_CONFIGURED", "Thiếu moovapp.ai.root-id và moovapp.ai.partner-id để sinh bài");
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("root_id", rootId);
        body.put("partner_id", partnerId);
        body.put("requested_type", input.requestedType());
        body.put("lesson_kind", input.lessonKind());
        body.put("subject", input.subject());
        body.put("level", input.level());
        body.put("learner_age", input.learnerAge());
        body.put("instruction_language", input.instructionLanguage());
        body.put("content_language", input.contentLanguage());
        body.put("topic", input.topic());
        body.put("objective", input.objective());
        body.put("source", input.sourceText() == null || input.sourceText().isBlank() ? null : Map.of("kind", "TEXT", "text", input.sourceText()));
        body.put("instructions", input.instructions());
        body.put("points", input.points());
        body.put("section", input.section());
        if (input.difficulty() != null && !input.difficulty().isBlank()) {
            body.put("difficulty", input.difficulty());
        }
        if (input.avoid() != null && !input.avoid().isEmpty()) {
            body.put("avoid", input.avoid().stream().filter(a -> a != null && !a.isBlank()).limit(MAX_AVOID).map(a -> clipCodePoints(a.strip(), MAX_AVOID_CHARS)).toList());
        }
        if (input.availableMedia() != null && !input.availableMedia().isEmpty()) {
            body.put("available_media", input.availableMedia().stream().limit(MAX_MEDIA)
                    .map(m -> Map.of("mediaId", m.mediaId().toString(), "kind", "IMAGE", "description", m.description(), "source_ref", m.sourceRef())).toList());
        }
        if (input.examTask() != null) {
            body.put("TALK".equals(input.requestedType()) ? "talk_guide" : "writing_guide", Map.of("rubric", input.examTask().rubric(), "task_type", input.examTask().taskType()));
        }
        JsonNode response = post(slowClient, GENERATE_PATH, requestId, body);
        JsonNode activity = response.path("activity");
        JsonNode type = activity.path("type");
        JsonNode title = activity.path("title");
        if (!activity.isObject() || !type.isTextual() || !title.isTextual() || !activity.path("content").isObject()) {
            throw new AiGatewayException("BAD_RESPONSE", "Phản hồi sinh bài thiếu activity");
        }
        return new GeneratedActivity(type.asText(), title.asText(), activity.path("points").isInt() ? activity.path("points").asInt() : null,
                activity.path("section").isTextual() ? activity.path("section").asText() : null, activity.path("content"));
    }

    @Override
    public GeneratedOutline generateOutline(UUID requestId, OutlineInput input) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("subject", input.subject());
        body.put("level", input.level());
        body.put("learner_age", input.learnerAge());
        body.put("instruction_language", input.instructionLanguage());
        body.put("content_language", input.contentLanguage());
        body.put("topic", input.topic());
        body.put("objective", input.objective());
        body.put("source", input.sourceText() == null || input.sourceText().isBlank() ? null : Map.of("kind", "TEXT", "text", input.sourceText()));
        body.put("instructions", input.instructions());
        AiGateway.ModuleSize first = input.modules().get(0);
        if (input.modules().stream().allMatch(first::equals)) {
            // Mọi chương cùng cỡ: dạng cũ, ai-service bản nào cũng hiểu.
            body.put("modules", input.modules().size());
            body.put("lessons_per_module", first.lessons());
            body.put("activities_per_lesson", first.activitiesPerLesson());
        } else {
            body.put("module_sizes", input.modules().stream().map(m -> Map.of("lessons", m.lessons(), "activities_per_lesson", m.activitiesPerLesson())).toList());
        }
        body.put("activity_types", input.activityTypes());
        JsonNode outline = post(outlineClient, OUTLINE_PATH, requestId, body).path("outline");
        if (!outline.isObject() || !outline.path("modules").isArray()) {
            throw new AiGatewayException("BAD_RESPONSE", "Phản hồi dàn bài thiếu outline");
        }
        List<OutlineModule> modules = new ArrayList<>();
        for (JsonNode module : outline.path("modules")) {
            List<OutlineLesson> lessons = new ArrayList<>();
            for (JsonNode lesson : module.path("lessons")) {
                List<OutlinePlanEntry> plan = new ArrayList<>();
                for (JsonNode entry : lesson.path("plan")) {
                    plan.add(new OutlinePlanEntry(entry.path("type").asText(""), clip(entry.path("topic"), 300)));
                }
                lessons.add(new OutlineLesson(clip(lesson.path("title"), 200), clip(lesson.path("objective"), MAX_OUTLINE_TEXT), plan, sourceRange(lesson.path("source_range"))));
            }
            modules.add(new OutlineModule(clip(module.path("title"), 200), lessons));
        }
        return new GeneratedOutline(clip(outline.path("title"), 200), clip(outline.path("description"), 2_000), modules);
    }

    /** {@code source_range} tuỳ chọn của một bài trong dàn bài: bỏ nếu thiếu, sai kiểu hay khoảng rỗng/âm. */
    private static AiGateway.SourceRange sourceRange(JsonNode node) {
        if (!node.isObject() || !node.path("start").isIntegralNumber() || !node.path("end").isIntegralNumber()
                || !node.path("start").canConvertToInt() || !node.path("end").canConvertToInt()) {
            return null;
        }
        int start = node.path("start").asInt();
        int end = node.path("end").asInt();
        return start >= 0 && end > start ? new AiGateway.SourceRange(start, end) : null;
    }

    /** Ai-service nhận thêm trường lạ của bài (id, điểm...) và trả nguyên, nhưng bên này chỉ gửi {@code type}, {@code title}, {@code content}: phần còn lại người gọi giữ của bài gốc. */
    @Override
    public GeneratedActivity translateActivity(UUID requestId, String targetLanguage, String sourceLanguage, String type, String title, JsonNode content) {
        Map<String, Object> activity = new LinkedHashMap<>();
        activity.put("type", type);
        activity.put("title", title);
        activity.put("content", content);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("activity", activity);
        body.put("target_language", targetLanguage);
        // ai-service bắt buộc ngôn ngữ nguồn với bốn tiếng mới (nhìn chữ không phân biệt được bài tiếng Anh đang dạy với bài viết bằng tiếng Anh); vi, en gọi như cũ.
        if (sourceLanguage != null && !UiLanguages.VI.equals(targetLanguage) && !UiLanguages.EN.equals(targetLanguage)) {
            body.put("source_language", sourceLanguage);
        }
        JsonNode translated = post(slowClient, TRANSLATE_PATH, requestId, body).path("activity");
        if (!translated.isObject() || !translated.path("title").isTextual() || !translated.path("content").isObject()) {
            throw new AiGatewayException("BAD_RESPONSE", "Phản hồi dịch bài thiếu activity");
        }
        return new GeneratedActivity(type, translated.path("title").asText(), null, null, translated.path("content"));
    }

    /** Chữ rời ngắn: mỗi lượt vài giây, nhưng tới 200 ô thì chia nhiều lượt ở ai-service: dùng client chậm như dịch bài. */
    @Override
    public List<TranslatedText> translateTexts(UUID requestId, String targetLanguage, List<TextItem> texts) {
        List<Map<String, Object>> items = new ArrayList<>();
        for (TextItem item : texts) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("key", item.key());
            entry.put("text", item.text());
            entry.put("max", item.max());
            items.add(entry);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("target_language", targetLanguage);
        body.put("texts", items);
        JsonNode translations = post(slowClient, TEXTS_TRANSLATE_PATH, requestId, body).path("translations");
        // Ai-service chỉ trả ô dịch được (ô hỏng hai lần vắng mặt, giáo viên tự nhập): không đòi đủ số ô, nhưng mỗi ô trả về phải là ô đã gửi, không lặp, có chữ.
        if (!translations.isArray() || translations.size() > texts.size()) {
            throw new AiGatewayException("BAD_RESPONSE", "Phản hồi dịch chữ thiếu hay lệch số ô");
        }
        Map<String, TextItem> asked = new LinkedHashMap<>();
        texts.forEach(item -> asked.put(item.key(), item));
        java.util.Set<String> seen = new java.util.HashSet<>();
        List<TranslatedText> out = new ArrayList<>();
        for (JsonNode node : translations) {
            TextItem item = node.path("key").isTextual() ? asked.get(node.path("key").asText()) : null;
            // Không ghép nhầm chữ vào chương khác: key lạ, key lặp hay chữ rỗng là phản hồi hỏng.
            if (item == null || !seen.add(item.key()) || !node.path("text").isTextual() || node.path("text").asText().isBlank()) {
                throw new AiGatewayException("BAD_RESPONSE", "Phản hồi dịch chữ có ô sai key hay rỗng");
            }
            out.add(new TranslatedText(item.key(), clip(node.path("text"), item.max())));
        }
        return out;
    }

    /** Đọc file là việc nhanh (không gọi AI) nhưng PDF nhiều trang cần vài giây: dùng cùng client với gợi ý (đọc 20 giây). */
    @Override
    public ExtractedText extractText(UUID requestId, Resource file, String fileName, String contentType) {
        JsonNode response = send(extractClient, EXTRACT_PATH, requestId, MediaType.MULTIPART_FORM_DATA, fileBody(file, fileName, contentType));
        JsonNode text = response.path("text");
        if (!text.isTextual() || text.asText().isBlank()) {
            throw new AiGatewayException("BAD_RESPONSE", "Phản hồi đọc file thiếu text");
        }
        String value = text.asText();
        // ai-service cắt ở trần của nó rồi báo độ dài gốc; không báo thì coi như đủ.
        int total = response.path("truncated").asBoolean(false) ? Math.max(value.length(), response.path("total_chars").asInt(0)) : value.length();
        // PDF vừa chữ vừa scan: skipped_pages là trang scan quá trần mỗi lần, failed_pages là trang nhận chữ lỗi.
        int skipped = response.path("ocr").path("skipped_pages").asInt(0) + response.path("ocr").path("failed_pages").asInt(0);
        return new ExtractedText(value.length() > MAX_EXTRACT_CHARS ? value.substring(0, MAX_EXTRACT_CHARS) : value, total, skipped);
    }

    @Override
    public Optional<ImageText> extractImages(UUID requestId, Resource file, String fileName, String contentType) {
        JsonNode response = send(imagesClient, EXTRACT_PATH + "?images=1", requestId, MediaType.MULTIPART_FORM_DATA, fileBody(file, fileName, contentType));
        JsonNode text = response.path("text");
        if (!text.isTextual() || text.asText().isBlank()) {
            throw new AiGatewayException("BAD_RESPONSE", "Phản hồi đọc file thiếu text");
        }
        List<SourceImage> images = new ArrayList<>();
        for (JsonNode image : response.path("images")) {
            String id = image.path("id").asText("");
            String description = clip(image.path("description"), MAX_OUTLINE_TEXT);
            if (!id.matches("img-\\d{1,4}") || description.isBlank() || !image.path("data").isTextual()) {
                continue;
            }
            try {
                images.add(new SourceImage(id, Base64.getDecoder().decode(image.path("data").asText()), description));
            } catch (IllegalArgumentException e) {
                // Một ảnh hỏng không làm mất cả file.
            }
        }
        String value = text.asText();
        return Optional.of(new ImageText(value.length() > MAX_EXTRACT_CHARS ? value.substring(0, MAX_EXTRACT_CHARS) : value, images));
    }

    private static MultiValueMap<String, Object> fileBody(Resource file, String fileName, String contentType) {
        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        HttpHeaders part = new HttpHeaders();
        part.setContentType(parseMediaType(contentType));
        String name = fileName == null || fileName.isBlank() ? "source" : fileName;
        body.add("file", new HttpEntity<>(new NamedResource(file, name), part));
        return body;
    }

    /**
     * {@code POST /api/moov-app/tts} (ai-service có từ 14/12, PR #43): thân JSON {@code {text, language, voice?, speed?}}, phản hồi là BYTE audio với {@code Content-Type: audio/*}; lỗi 4xx/5xx là
     * {@code {"error": {"code"}}} như các endpoint khác. Chỉ chữ được gửi. Phản hồi không phải audio, rỗng hay quá {@value #MAX_SPEECH_BYTES} byte là {@code BAD_RESPONSE}.
     */
    @Override
    public SpeechAudio synthesizeSpeech(UUID requestId, String text, String language, SpeechOptions options) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("text", text);
        body.put("language", language);
        if (options != null && options.voice() != null && !options.voice().isBlank()) {
            body.put("voice", options.voice());
        }
        if (options != null && options.speedPercent() != null) {
            body.put("speed", options.speedPercent() / 100.0);
        }
        // ai-service PR #43: 422 TTS_FAILED không thử lại (chữ đó hỏng, thử lại chỉ tốn tiền); 502/503 thử lại đúng 1 lần.
        java.util.concurrent.atomic.AtomicInteger lastHttp = new java.util.concurrent.atomic.AtomicInteger();
        try {
            return speak(speechClient, requestId, body, lastHttp);
        } catch (AiGatewayException e) {
            if (lastHttp.get() == 502 || lastHttp.get() == 503) {
                try {
                    Thread.sleep(TTS_RETRY_DELAY_MS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
                return speak(speechClient, requestId, body, lastHttp);
            }
            throw e;
        }
    }

    @Override
    public SpeechAudio synthesizeLines(UUID requestId, List<ListeningScripts.Line> lines, String language, int speedPercent, int pauseMs) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("language", language);
        body.put("speed", speedPercent / 100.0);
        body.put("lines", lines.stream().map(line -> Map.of("voice", line.voice(), "text", line.text())).toList());
        body.put("pause_ms", pauseMs);
        java.util.concurrent.atomic.AtomicInteger lastHttp = new java.util.concurrent.atomic.AtomicInteger();
        long started = System.nanoTime();
        try {
            return speak(linesClient, requestId, body, lastHttp);
        } catch (AiGatewayException e) {
            if ((lastHttp.get() == 502 || lastHttp.get() == 503) && System.nanoTime() - started < java.time.Duration.ofMillis(LINES_RETRY_WINDOW_MS).toNanos()) {
                try {
                    Thread.sleep(LINES_RETRY_DELAY_MS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
                return speak(linesClient, requestId, body, lastHttp);
            }
            throw e;
        }
    }

    private SpeechAudio speak(RestClient client, UUID requestId, Map<String, Object> body, java.util.concurrent.atomic.AtomicInteger lastHttp) {
        lastHttp.set(0);
        try {
            return client.post().uri(TTS_PATH).header("X-Request-Id", requestId.toString()).contentType(MediaType.APPLICATION_JSON).accept(MediaType.parseMediaType("audio/*"), MediaType.APPLICATION_JSON)
                    .body(body).exchange((request, response) -> {
                        int http = response.getStatusCode().value();
                        lastHttp.set(http);
                        if (response.getStatusCode().isError()) {
                            // Chỉ lấy MÃ lỗi của ai-service, không lấy thông điệp hay thân (như `send`); 402 và 401/403 thử lại không đổi được gì.
                            String given = http == 402 ? "NO_CREDIT" : http == 401 || http == 403 ? "NOT_CONFIGURED" : errorCode(new String(response.getBody().readNBytes(4_096), java.nio.charset.StandardCharsets.UTF_8));
                            // Máy chủ AI đang khởi động lại: thân không có mã. Không để null, `ReadAloudRunner` đọc null là đã xong.
                            throw new AiGatewayException(given == null ? "UPSTREAM_ERROR" : given, "AI trả lỗi HTTP " + http);
                        }
                        String type = response.getHeaders().getContentType() == null ? "" : response.getHeaders().getContentType().toString();
                        if (!type.toLowerCase(java.util.Locale.ROOT).startsWith("audio/")) {
                            throw new AiGatewayException("BAD_RESPONSE", "Phản hồi TTS không phải audio");
                        }
                        byte[] bytes = response.getBody().readNBytes(MAX_SPEECH_BYTES + 1);
                        if (bytes.length == 0 || bytes.length > MAX_SPEECH_BYTES) {
                            throw new AiGatewayException("BAD_RESPONSE", "Phản hồi TTS rỗng hoặc quá lớn");
                        }
                        return new SpeechAudio(bytes, type);
                    });
        } catch (AiGatewayException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new AiGatewayException("UPSTREAM_ERROR", "Gọi dịch vụ AI lỗi: " + e.getClass().getSimpleName(), e);
        }
    }

    private static MediaType parseMediaType(String contentType) {
        try {
            return contentType == null || contentType.isBlank() ? MediaType.APPLICATION_OCTET_STREAM : MediaType.parseMediaType(contentType);
        } catch (org.springframework.util.InvalidMimeTypeException e) {
            return MediaType.APPLICATION_OCTET_STREAM;
        }
    }

    @Override
    public AiWritingGrade gradeWriting(UUID requestId, WritingInput input) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("rubric", input.rubric());
        body.put("task_type", input.taskType());
        body.put("mode", "EXAM");
        body.put("prompt_text", input.promptText());
        body.put("content_points", input.contentPoints());
        if (input.visualFacts() != null) {
            body.put("visual_facts", input.visualFacts());
        }
        body.put("answer_text", input.answerText());
        if (input.siblingAnswer() != null) {
            body.put("sibling_answer", input.siblingAnswer());
        }
        body.put("content_language", "en");
        body.put("feedback_language", input.feedbackLanguage());
        return writingGrade(post(writingClient, WRITING_GRADE_PATH, requestId, body));
    }

    /** Phản hồi là dữ liệu không tin cậy: chỉ nhận trạng thái, cờ, độ chắc trong danh sách đã biết; cắt độ dài và số phần tử. */
    static AiWritingGrade writingGrade(JsonNode response) {
        String status = response.path("status").asText("");
        if (!status.equals("GRADED") && !status.equals("NOT_RATEABLE")) {
            throw new AiGatewayException("BAD_RESPONSE", "Kết quả chấm viết thiếu status");
        }
        boolean graded = status.equals("GRADED");
        List<WritingCriterion> criteria = new ArrayList<>();
        for (JsonNode item : limited(response.path("criteria"), 8)) {
            String code = item.path("code").asText("");
            int max = item.path("max").asInt(0);
            if (!code.matches("[A-Z_]{1,40}") || max < 1 || max > 9) {
                throw new AiGatewayException("BAD_RESPONSE", "Tiêu chí chấm viết sai khuôn");
            }
            JsonNode score = item.path("score");
            List<String> evidence = new ArrayList<>();
            for (JsonNode quote : limited(item.path("evidence"), 3)) {
                evidence.add(clip(quote.path("quote"), 200));
            }
            criteria.add(new WritingCriterion(code, score.isNumber() ? Math.max(0, Math.min(max, score.asInt())) : null, max, clip(item.path("reason"), 300), evidence));
        }
        if (graded && criteria.isEmpty()) {
            throw new AiGatewayException("BAD_RESPONSE", "Kết quả chấm viết không có tiêu chí");
        }
        JsonNode total = response.path("total");
        Double score = graded && total.path("score").isNumber() ? total.path("score").asDouble() : null;
        Double max = graded && total.path("max").isNumber() ? total.path("max").asDouble() : null;
        if (score == null || max == null || max <= 0 || score < 0 || score > max) {
            score = null;
            max = null;
        }
        List<WritingCorrection> corrections = new ArrayList<>();
        for (JsonNode item : limited(response.path("corrections"), 20)) {
            corrections.add(new WritingCorrection(clip(item.path("original"), 200), clip(item.path("suggestion"), 200), clip(item.path("explanation"), 300)));
        }
        List<String> flags = new ArrayList<>();
        for (JsonNode flag : limited(response.path("flags"), 10)) {
            if (flag.asText("").matches("[A-Z_]{1,40}")) {
                flags.add(flag.asText());
            }
        }
        String reason = response.path("not_rateable_reason").asText("");
        String cefr = response.path("cefr").path("level").asText("");
        String confidence = response.path("confidence").asText("");
        JsonNode feedback = response.path("feedback");
        return new AiWritingGrade(status, !graded && reason.matches("[A-Z_]{1,40}") ? reason : null, criteria, score, max, cefr.matches("[ABC][12]") ? cefr : null,
                confidence.matches("HIGH|MEDIUM|LOW") ? confidence : "LOW", flags, corrections, clip(feedback.path("summary"), 400),
                pulseItems(feedback.path("strengths"), 3), pulseItems(feedback.path("next_steps"), 3));
    }

    @Override
    public AiSpeakingGrade gradeSpeaking(UUID requestId, SpeakingInput input) {
        Map<String, Object> answer = new LinkedHashMap<>();
        answer.put("id", "q1");
        answer.put("task_type", input.taskType());
        answer.put("prompt_text", input.promptText());
        answer.put("visual_facts", input.visualFacts());
        answer.put("audio_field", "audio_q1");
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("rubric", input.rubric());
        payload.put("mode", "PRACTICE");
        payload.put("content_language", "en");
        payload.put("feedback_language", input.feedbackLanguage());
        payload.put("learner_age", null);
        payload.put("responses", List.of(answer));
        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        HttpHeaders payloadHeaders = new HttpHeaders();
        payloadHeaders.setContentType(MediaType.APPLICATION_JSON);
        try {
            body.add("payload", new HttpEntity<>(new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsBytes(payload), payloadHeaders));
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("Không ghi được JSON chấm nói", e);
        }
        HttpHeaders audioHeaders = new HttpHeaders();
        audioHeaders.setContentType(MediaType.parseMediaType(input.contentType()));
        body.add("audio_q1", new HttpEntity<>(new ByteArrayResource(input.audio()) {
            @Override
            public String getFilename() {
                return "audio";
            }
        }, audioHeaders));
        return speakingGrade(sendRetryingBusy(speakingClient, SPEAKING_GRADE_PATH, requestId, body, 0, PRONUNCIATION_RETRY_DELAY_MS));
    }

    /** Phản hồi là dữ liệu không tin cậy: như {@link #writingGrade}, thêm bản chữ và vị trí lỗi phải khớp đúng bản chữ. Chỉ gửi một câu nên chỉ đọc phần {@code q1}. */
    static AiSpeakingGrade speakingGrade(JsonNode response) {
        String status = response.path("status").asText("");
        if (!status.equals("GRADED") && !status.equals("NOT_RATEABLE")) {
            throw new AiGatewayException("BAD_RESPONSE", "Kết quả chấm nói thiếu status");
        }
        JsonNode answer = com.fasterxml.jackson.databind.node.MissingNode.getInstance();
        for (JsonNode item : limited(response.path("responses"), 12)) {
            if ("q1".equals(item.path("id").asText())) {
                answer = item;
            }
        }
        if (status.equals("GRADED") && answer.isMissingNode()) {
            throw new AiGatewayException("BAD_RESPONSE", "Kết quả chấm nói thiếu phần trả lời");
        }
        boolean graded = status.equals("GRADED") && !"NOT_RATEABLE".equals(answer.path("status").asText());
        List<SpeakingCriterion> criteria = new ArrayList<>();
        boolean complete = true;
        for (JsonNode item : limited(response.path("criteria"), 8)) {
            String code = item.path("code").asText("");
            int max = item.path("max").asInt(0);
            if (!code.matches("[A-Z_]{1,40}") || max < 1 || max > 9) {
                throw new AiGatewayException("BAD_RESPONSE", "Tiêu chí chấm nói sai khuôn");
            }
            JsonNode score = item.path("score");
            boolean assessed = !"NOT_ASSESSED".equals(item.path("status").asText()) && score.isNumber();
            complete &= assessed;
            criteria.add(new SpeakingCriterion(code, assessed ? Math.max(0, Math.min(max, score.asInt())) : null, max, clip(item.path("reason"), 300)));
        }
        if (graded && criteria.isEmpty()) {
            throw new AiGatewayException("BAD_RESPONSE", "Kết quả chấm nói không có tiêu chí");
        }
        JsonNode total = response.path("total");
        Double score = graded && complete && total.path("score").isNumber() ? total.path("score").asDouble() : null;
        Double max = graded && complete && total.path("max").isNumber() ? total.path("max").asDouble() : null;
        if (score == null || max == null || max <= 0 || score < 0 || score > max) {
            score = null;
            max = null;
        }
        // Không strip: vị trí lỗi tính trên đúng chuỗi này. jsonb không lưu được U+0000, đổi thành dấu cách để vị trí không lệch.
        String heard = answer.path("transcript").path("text").asText("").replace('\u0000', ' ');
        String transcript = heard.length() > MAX_TRANSCRIPT ? heard.substring(0, MAX_TRANSCRIPT) : heard;
        List<SpokenWord> words = new ArrayList<>();
        for (JsonNode item : limited(answer.path("transcript").path("words"), MAX_SPOKEN_WORDS)) {
            String word = clip(item.path("text"), 60).replace("\u0000", "");
            JsonNode sure = item.path("confidence");
            if (!word.isEmpty()) {
                words.add(new SpokenWord(word, sure.isNumber() ? Math.max(0, Math.min(1, sure.asDouble())) : null));
            }
        }
        List<SpeakingCorrection> corrections = new ArrayList<>();
        for (JsonNode item : limited(answer.path("corrections"), 20)) {
            int start = item.path("start").asInt(-1);
            int end = item.path("end").asInt(-1);
            String original = item.path("original").asText("");
            if (graded && start >= 0 && end > start && end <= transcript.length() && end - start <= 200 && transcript.substring(start, end).equals(original)) {
                corrections.add(new SpeakingCorrection(start, end, original, clip(item.path("suggestion"), 200), clip(item.path("explanation"), 300)));
            }
        }
        List<String> flags = new ArrayList<>();
        for (JsonNode flag : limited(response.path("flags"), 10)) {
            if (flag.asText("").matches("[A-Z_]{1,40}")) {
                flags.add(flag.asText());
            }
        }
        JsonNode why = response.path("not_rateable_reason").isTextual() ? response.path("not_rateable_reason") : answer.path("not_rateable_reason");
        String reason = why.asText("");
        String cefr = response.path("cefr").path("level").asText("");
        String confidence = response.path("confidence").asText("");
        JsonNode feedback = response.path("feedback");
        return new AiSpeakingGrade(graded ? "GRADED" : "NOT_RATEABLE", !graded && reason.matches("[A-Z_]{1,40}") ? reason : null, graded ? criteria : List.of(), score, max,
                graded && complete && cefr.matches("[ABC][12]") ? cefr : null, confidence.matches("HIGH|MEDIUM|LOW") ? confidence : "LOW", flags, transcript, words, corrections,
                clip(feedback.path("summary"), 400), pulseItems(feedback.path("strengths"), 3), pulseItems(feedback.path("next_steps"), 3));
    }

    @Override
    public LookupResult lookup(UUID requestId, LookupInput input) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("text", input.text());
        body.put("mode", input.mode());
        body.put("target_language", input.targetLanguage());
        if (input.context() != null) {
            body.put("context", input.context());
        }
        if (input.fallbackLanguage() != null) {
            body.put("fallback_language", input.fallbackLanguage());
        }
        JsonNode response = post(lookupClient, LOOKUP_PATH, requestId, body);
        String kind = response.path("kind").asText("");
        String language = response.path("source_language").asText("");
        String source = language.matches("[a-z]{2,3}") ? language : "und";
        // Chỉ nhận một trong hai ngôn ngữ đã gửi; bản ai-service cũ chưa trả trường này thì là ngôn ngữ em chọn.
        String target = input.fallbackLanguage() != null && input.fallbackLanguage().equals(response.path("target_language").asText()) ? input.fallbackLanguage() : input.targetLanguage();
        String text = lookupText(response.path("text"), MAX_LOOKUP_TRANSLATION);
        if (text == null) {
            text = input.text().replace("\u0000", "");
        }
        switch (kind) {
            case "word" -> {
                LookupWord word = lookupWord(response.path("word"));
                if (word == null) {
                    throw new AiGatewayException("BAD_RESPONSE", "Kết quả tra từ thiếu từ hoặc nghĩa");
                }
                return new LookupResult(kind, source, text, word, null, target);
            }
            case "text" -> {
                String translation = lookupText(response.path("translation"), MAX_LOOKUP_TRANSLATION);
                if (translation == null) {
                    throw new AiGatewayException("BAD_RESPONSE", "Kết quả tra từ thiếu bản dịch");
                }
                return new LookupResult(kind, source, text, null, translation, target);
            }
            case "same_language" -> {
                return new LookupResult(kind, source, text, null, null, target);
            }
            default -> throw new AiGatewayException("BAD_RESPONSE", "Kết quả tra từ sai kind");
        }
    }

    private static LookupWord lookupWord(JsonNode node) {
        String headword = lookupText(node.path("headword"), MAX_TEXT);
        List<LookupSense> senses = new ArrayList<>();
        for (JsonNode sense : limited(node.path("senses"), 4)) {
            List<String> meanings = new ArrayList<>();
            for (JsonNode meaning : limited(sense.path("meanings"), 4)) {
                String value = lookupText(meaning, MAX_TEXT);
                if (value != null) {
                    meanings.add(value);
                }
            }
            if (!meanings.isEmpty()) {
                String pos = sense.path("part_of_speech").asText("");
                senses.add(new LookupSense(LOOKUP_POS.contains(pos) ? pos : null, meanings));
            }
        }
        if (headword == null || senses.isEmpty()) {
            return null;
        }
        List<LookupExample> examples = new ArrayList<>();
        for (JsonNode example : limited(node.path("examples"), 2)) {
            String sentence = lookupText(example.path("text"), MAX_HINT);
            String translation = lookupText(example.path("translation"), MAX_HINT);
            if (sentence != null && translation != null) {
                examples.add(new LookupExample(sentence, translation));
            }
        }
        String phonetic = lookupText(node.path("phonetic"), MAX_TEXT);
        String system = node.path("phonetic_system").asText("");
        return new LookupWord(headword, phonetic, phonetic != null && LOOKUP_PHONETICS.contains(system) ? system : null, senses, examples);
    }

    /** Chữ đã cắt, null nếu rỗng hay không phải chuỗi. Bỏ ký tự U+0000: jsonb không lưu được. */
    private static String lookupText(JsonNode value, int max) {
        String text = value.isTextual() ? clipCodePoints(value.asText().replace("\u0000", "").strip(), max) : "";
        return text.isEmpty() ? null : text;
    }

    /** Cắt theo ký tự Unicode (không cắt đôi cặp thay thế UTF-16 của emoji). */
    private static String clipCodePoints(String text, int max) {
        return text.codePointCount(0, text.length()) <= max ? text : text.substring(0, text.offsetByCodePoints(0, max));
    }

    private static String clip(JsonNode value, int max) {
        String text = value.isTextual() ? value.asText().strip() : "";
        return text.length() > max ? text.substring(0, max) : text;
    }

    /** POST JSON tới một endpoint của ai-service; lỗi HTTP thành {@link AiGatewayException} mang MÃ lỗi của ai-service. */
    private static JsonNode post(RestClient target, String path, UUID requestId, Map<String, Object> body) {
        return send(target, path, requestId, MediaType.APPLICATION_JSON, body);
    }

    private static JsonNode send(RestClient target, String path, UUID requestId, MediaType contentType, Object body) {
        return call(() -> {
            try {
                return target.post().uri(path).header("X-Request-Id", requestId.toString()).contentType(contentType).body(body)
                        .retrieve().body(JsonNode.class);
            } catch (org.springframework.web.client.RestClientResponseException e) {
                // Chỉ lấy MÃ lỗi của ai-service ({"error": {"code"}}), không lấy thông điệp hay thân: có thể chứa nội dung gửi đi.
                int http = e.getStatusCode().value();
                String given = errorCode(e.getResponseBodyAsString());
                if (given == null && (http == 502 || http == 503)) {
                    // Không có mã lỗi của ai-service: máy chủ đứng trước nó trả lời thay, vì ai-service đang khởi động lại.
                    throw AiGatewayException.unavailable("AI trả lỗi HTTP " + http, null);
                }
                // 402 (hết credit của Moov) và 401/403 (sai khoá) thử lại không đổi được gì: mã riêng để job không giữ chỗ của trung tâm vô ích.
                String code = http == 402 ? "NO_CREDIT" : http == 401 || http == 403 ? "NOT_CONFIGURED" : given == null ? "UPSTREAM_ERROR" : given;
                throw new AiGatewayException(code, "AI trả lỗi HTTP " + http, http == 400 ? validationDetail(e.getResponseBodyAsString()) : null,
                        http == 422 ? failureHelp(e.getResponseBodyAsString()) : FailureHelp.NONE);
            }
        });
    }

    /** Câu trả lời dạng nộp bài của moov-app sang dạng của ai-service: MCQ {@code optionIds} thành {@code selected}, FILL_BLANK {@code answers} thành {@code blanks}; MATCH/ORDER/PASSAGE/DIALOGUE giữ đúng tên trường ai-service chấm. */
    static Map<String, Object> studentAnswer(String type, JsonNode answer) {
        // Chưa làm bài (gợi ý trước khi nộp): ai-service nhận student_answer rỗng.
        if (answer == null || answer.isNull() || answer.isMissingNode()) {
            return Map.of();
        }
        JsonNode value = answer;
        return switch (type) {
            case "MCQ" -> Map.of("selected", value.path("optionIds"));
            case "FILL_BLANK" -> Map.of("blanks", value.path("answers"));
            // Bài dự án (H1): tóm tắt khối và tiêu chí còn thiếu ({@code HintContexts.Project.summary}), không phải câu trả lời thô.
            case "APP_BUILDER", "BLOCK_STAGE", "BLOCK_JR" -> Map.of("project", value);
            case "MATCH" -> Map.of("pairs", value.path("pairs"));
            case "ORDER" -> Map.of("itemIds", value.path("itemIds"));
            case "PASSAGE" -> Map.of("answers", value.path("answers"));
            case "DIALOGUE" -> Map.of("choices", value.path("choices"));
            default -> Map.of("value", value.path("value"));
        };
    }

    /**
     * Câu kiểm tra đầu vào của ai-service ({@code "/instructions: Expected string length less or equal to 2000"}) để biết TRƯỜNG nào bị từ chối. Chỉ nhận đúng dạng
     * "đường dẫn trường: luật" gồm ký tự ASCII an toàn, không dấu nháy: câu có thể chen giá trị đã gửi (nội dung bài) thì bỏ.
     */
    static String validationDetail(String responseBody) {
        try {
            JsonNode error = new com.fasterxml.jackson.databind.ObjectMapper().readTree(responseBody).path("error");
            if (!"INVALID_REQUEST".equals(error.path("code").asText())) {
                return null;
            }
            String message = error.path("message").asText("").strip();
            // Phần luật phải mở đầu bằng cách nói của bộ kiểm tra (TypeBox "Expected ...", "Required property", Ajv "must ..."), không phải một giá trị tuỳ ý.
            return message.matches("[A-Za-z0-9_./\\[\\]-]{1,80}: (Expected |Required property|must )[A-Za-z0-9 ,.<>=_()/-]{0,120}") ? message : null;
        } catch (java.io.IOException | RuntimeException e) {
            return null;
        }
    }

    /** Trần số chủ đề gợi ý và độ dài mỗi chủ đề (hợp đồng ai-service 23/12). */
    private static final int MAX_SUGGESTED_TOPICS = 4;
    private static final int MAX_TOPIC_CHARS = 80;

    /**
     * {@code reason}, {@code suggested_types}, {@code suggested_topics} của lỗi 422 sinh bài. Chỉ nhận đúng khuôn: mã lạ và dạng bài api không biết thì bỏ, chủ đề bỏ ký tự điều khiển và cắt
     * độ dài (chữ này sẽ hiện cho giáo viên và gửi lại AI khi soạn lại). Thân hỏng là {@link FailureHelp#NONE}: mã lỗi vẫn dùng được như cũ.
     */
    static FailureHelp failureHelp(String responseBody) {
        try {
            JsonNode error = new com.fasterxml.jackson.databind.ObjectMapper().readTree(responseBody).path("error");
            String reason = error.path("reason").asText("");
            if (!reason.matches("[A-Z_]{1,40}")) {
                return FailureHelp.NONE;
            }
            List<String> types = new ArrayList<>();
            for (JsonNode type : error.path("suggested_types")) {
                if (type.isTextual() && StudioJobService.TYPES.contains(type.asText()) && !types.contains(type.asText())) {
                    types.add(type.asText());
                }
            }
            List<String> topics = new ArrayList<>();
            for (JsonNode topic : error.path("suggested_topics")) {
                String text = topic.isTextual() ? clipCodePoints(topic.asText().replaceAll("\\p{Cntrl}+", " ").strip(), MAX_TOPIC_CHARS).strip() : "";
                if (!text.isEmpty() && !topics.contains(text) && topics.size() < MAX_SUGGESTED_TOPICS) {
                    topics.add(text);
                }
            }
            return new FailureHelp(reason, List.copyOf(types), List.copyOf(topics));
        } catch (java.io.IOException | RuntimeException e) {
            return FailureHelp.NONE;
        }
    }

    /** @return mã lỗi ai-service ghi trong thân, null khi thân không phải của ai-service */
    private static String errorCode(String responseBody) {
        try {
            String code = new com.fasterxml.jackson.databind.ObjectMapper().readTree(responseBody).path("error").path("code").asText("");
            return code.matches("[A-Z_]{1,40}") ? code : null;
        } catch (java.io.IOException | RuntimeException e) {
            return null;
        }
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
            String message = "Gọi dịch vụ AI lỗi: " + e.getClass().getSimpleName();
            // Không nối được, hay đang chờ thì bị ngắt. Hết giờ chờ là SocketTimeoutException, KHÔNG thuộc loại này: ai-service còn sống, chỉ là chậm.
            throw e.getCause() instanceof java.net.SocketException ? AiGatewayException.unavailable(message, e) : new AiGatewayException("UPSTREAM_ERROR", message, e);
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

    /** File gửi đi dưới tên giáo viên đặt, đọc từng đoạn từ đĩa tạm thay vì nạp cả vào heap. */
    private static final class NamedResource extends AbstractResource {

        private final Resource file;
        private final String name;

        private NamedResource(Resource file, String name) {
            this.file = file;
            this.name = name;
        }

        @Override
        public InputStream getInputStream() throws IOException {
            return file.getInputStream();
        }

        @Override
        public long contentLength() throws IOException {
            return file.contentLength();
        }

        @Override
        public String getFilename() {
            return name;
        }

        @Override
        public String getDescription() {
            return "file giáo án";
        }
    }

}
