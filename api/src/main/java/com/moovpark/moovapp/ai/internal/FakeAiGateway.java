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

    /** Dev, test: tóm tắt giả cố định để kiểm thư Parent Pulse có phần AI. */
    @Override
    public com.moovpark.moovapp.ai.ParentPulseAi.Result parentPulse(UUID requestId, com.moovpark.moovapp.ai.ParentPulseAi.Request input) {
        String lang = input.language() == null ? "vi" : input.language();
        return "en".equals(lang)
                ? new com.moovpark.moovapp.ai.ParentPulseAi.Result("Your child is making steady progress.", List.of("Finished the stage"), List.of("Review the hardest part together"))
                : new com.moovpark.moovapp.ai.ParentPulseAi.Result("Con đang tiến bộ đều.", List.of("Hoàn thành chặng"), List.of("Cùng con xem lại phần khó nhất"));
    }

    /** Bản giả: chỉ từ có chữ số là không đọc được (máy thật còn từ chối từ lạ). */
    @Override
    public SentenceCheck checkSentence(String text, String language) {
        List<String> digits = java.util.Arrays.stream(text.split("\\s+")).filter(word -> word.chars().anyMatch(Character::isDigit)).toList();
        return new SentenceCheck(digits.isEmpty(), digits);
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
            words.add(new WordScore(word, score, List.of(new PhonemeScore("/" + word.toLowerCase() + "/", score)), null));
            if (score < 80 && tips.isEmpty()) {
                tips.add(new PronunciationTip(word, "/" + word.toLowerCase() + "/", "Đọc chậm và rõ âm cuối của từ này."));
            }
        }
        return new PronunciationResult(score, Math.min(100, score + 5), Math.max(0, score - 5), 100, words, tips);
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

    /**
     * Dev, test: câu trả lời giả đếm được từ đầu vào (để test thấy Buddy nhận gì). Câu hỏi chứa {@code fake-fail} thì lỗi AI, {@code fake-leak:} thì trả phần chữ sau đó (đường chặn lộ lời giải),
     * {@code fake-long} thì trả câu dài quá trần, {@code fake-empty} thì trả rỗng.
     */
    /** Dev, test: điểm giả cố định (CONTENT 4, LANGUAGE 3 trên 5). */
    @Override
    public AiWritingGrade gradeWriting(UUID requestId, WritingInput input) {
        return new AiWritingGrade("GRADED", null, List.of(
                new WritingCriterion("CONTENT", 4, 5, "Đủ ý chính.", List.of()), new WritingCriterion("LANGUAGE", 3, 5, "Còn lỗi động từ.", List.of())),
                7.0, 10.0, "A2", "HIGH", List.of(), List.of(), "Bài giả để thử.", List.of(), List.of());
    }

    /** Cambridge như ai-service thật: tiêu chí giao tiếp luôn chưa chấm nên không có tổng. Một từ máy nghe không chắc và một lỗi để màn kết quả có đủ thứ. */
    @Override
    public AiSpeakingGrade gradeSpeaking(UUID requestId, SpeakingInput input) {
        String transcript = "I like go to the beach.";
        return new AiSpeakingGrade("GRADED", null, List.of(
                new SpeakingCriterion("GRAMMAR_VOCABULARY", 3, 5, "Còn sai dạng động từ."), new SpeakingCriterion("PRONUNCIATION", 4, 5, "Dễ nghe."),
                new SpeakingCriterion("INTERACTIVE_COMMUNICATION", null, 5, "Ghi âm một chiều, không có người đối thoại.")),
                null, null, null, "MEDIUM", List.of(), transcript,
                List.of(new SpokenWord("I", 0.95), new SpokenWord("like", 0.95), new SpokenWord("go", 0.9), new SpokenWord("to", 0.9), new SpokenWord("the", 0.9), new SpokenWord("beach.", 0.3)),
                List.of(new SpeakingCorrection(2, 9, "like go", "like going", "Sau \"like\" dùng động từ thêm -ing.")),
                "Em nói dễ nghe.", List.of("Em trả lời đúng câu hỏi."), List.of("Tập nói like going."));
    }

    /** Chữ chứa "fake-fail" thì lỗi; đích là tiếng Anh thì {@code same_language}; còn lại là mẫu của hợp đồng. */
    @Override
    public LookupResult lookup(UUID requestId, LookupInput input) {
        if (input.text().contains("fake-fail")) {
            throw new AiGatewayException("UPSTREAM_ERROR", "Giả lập AI lỗi");
        }
        // Mọi chữ coi là tiếng Anh: đích "en" thì dịch sang ngôn ngữ dự phòng như ai-service.
        boolean same = "en".equals(input.targetLanguage());
        String target = same ? input.fallbackLanguage() : input.targetLanguage();
        if (target == null || "en".equals(target)) {
            return new LookupResult("same_language", "en", input.text(), null, null, "en");
        }
        if ("word".equals(input.mode())) {
            return new LookupResult("word", "en", input.text(), new LookupWord(input.text(), "/ˈbjuː.tɪ.fəl/", "ipa", List.of(new LookupSense("adjective", List.of("xinh đẹp", "tuyệt đẹp"))),
                    List.of(new LookupExample("She has a beautiful voice.", "Cô ấy có một giọng hát tuyệt đẹp."))), null, target);
        }
        return new LookupResult("text", "en", input.text(), null, "[" + target + "] " + input.text(), target);
    }

    @Override
    public String buddy(UUID requestId, BuddyInput input) {
        String question = input.question() == null ? "" : input.question();
        if (question.contains("fake-fail")) {
            throw new AiGatewayException("UPSTREAM_ERROR", "Giả lập AI lỗi");
        }
        if (question.contains("fake-empty")) {
            return "";
        }
        int leak = question.indexOf("fake-leak:");
        if (leak >= 0) {
            return question.substring(leak + "fake-leak:".length());
        }
        if (question.contains("fake-long")) {
            return "Dài ".repeat(2_000);
        }
        return "Giả lập Buddy (" + input.tool() + "): em thử nhìn lại các khối của em nhé." + (input.image() != null ? " Buddy đã xem ảnh." : "");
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
        if ("EXAM".equals(input.lessonKind()) && input.instructions() != null) {
            // Đề thi cần ngân hàng nhiều câu khác nhau từ cùng một chủ đề: chỉ dẫn có danh sách câu đã tạo (và độ khó) nên băm nó cho mỗi câu một dấu riêng.
            word = word + " #" + Math.floorMod(input.instructions().hashCode(), 100_000);
        }
        // Chỉ ở đề thi (word có dấu "#n"): MATCH và ORDER cũng mang dấu riêng, không thì mọi câu của hai loại này giống hệt nhau và bị coi là câu trùng.
        String tag = word.contains(" #") ? word.substring(word.lastIndexOf(" #")) : "";
        String json = switch (input.requestedType()) {
            case "MCQ" -> "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Câu hỏi về " + esc(word) + "?\"}],\"options\":[{\"id\":\"a\",\"text\":\"Đúng\",\"correct\":true},{\"id\":\"b\",\"text\":\"Sai\",\"correct\":false}],\"multiple\":false,\"explanation\":\"Giải thích.\"}";
            case "FILL_BLANK" -> "{\"text\":\"" + esc(word) + " là {{1}}.\",\"blanks\":[{\"answers\":[\"đáp án\"],\"caseSensitive\":false}],\"explanation\":\"Giải thích.\"}";
            case "MATCH" -> "{\"pairs\":[{\"id\":\"p1\",\"left\":\"Một"+tag+"\",\"leftImageMediaId\":null,\"right\":\"One\"},{\"id\":\"p2\",\"left\":\"Hai\",\"leftImageMediaId\":null,\"right\":\"Two\"}],\"explanation\":\"Giải thích.\"}";
            case "ORDER" -> "{\"items\":[{\"id\":\"w1\",\"text\":\"The\"},{\"id\":\"w2\",\"text\":\"cat\"},{\"id\":\"w3\",\"text\":\"sleeps"+tag+"\"}],\"explanation\":\"Giải thích.\"}";
            case "NUMERIC" -> "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Đáp số của câu hỏi về " + esc(word) + "?\"}],\"answer\":42,\"tolerance\":0,\"explanation\":\"Giải thích.\"}";
            case "FLASHCARD" -> "{\"cards\":[{\"front\":\"" + esc(word) + "\",\"back\":\"nghĩa\",\"imageMediaId\":null,\"audioMediaId\":null}]}";
            case "WRITING" -> "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Write about " + esc(word) + ".\"}],\"maxWords\":null"
                    + (input.examTask() == null ? "" : ",\"aiGuide\":{\"rubric\":\"" + input.examTask().rubric() + "\",\"taskType\":\"" + input.examTask().taskType() + "\",\"contentPoints\":[\"Say why\"]}") + "}";
            case "SPEAKING" -> "{\"prompt\":null,\"sentences\":[{\"id\":\"s1\",\"text\":\"I like " + esc(word) + ".\",\"audioMediaId\":null},{\"id\":\"s2\",\"text\":\"She has a red ball.\",\"audioMediaId\":null}]}";
            case "TALK" -> "{\"rubric\":\"" + (input.examTask() == null ? "CAMBRIDGE_A2_KEY" : input.examTask().rubric()) + "\",\"taskType\":\"" + (input.examTask() == null ? "DISCUSSION" : input.examTask().taskType())
                    + "\",\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Say what you think and why.\"},{\"type\":\"TEXT\",\"markdown\":\"What do you like about " + esc(word) + "?\"}],\"prepSeconds\":0,\"talkSeconds\":45}";
            case "LISTENING" -> "{\"script\":[{\"id\":\"l1\",\"speaker\":\"Mai\",\"voice\":\"female\",\"text\":\"Hi Tom, what are you doing about " + esc(word) + "?\"},"
                    + "{\"id\":\"l2\",\"speaker\":\"Tom\",\"voice\":\"male\",\"text\":\"I am making a cake for my mum.\"}],\"audioMediaId\":null,\"maxPlays\":2,\"questions\":["
                    + "{\"id\":\"q1\",\"kind\":\"MCQ\",\"prompt\":\"What is Tom making?\",\"options\":[{\"id\":\"a\",\"text\":\"A card\",\"correct\":false},{\"id\":\"b\",\"text\":\"A cake\",\"correct\":true}],\"multiple\":false,\"answer\":null,\"answers\":null,\"caseSensitive\":false},"
                    + "{\"id\":\"q2\",\"kind\":\"FILL\",\"prompt\":\"The cake is for his ___.\",\"options\":null,\"multiple\":false,\"answer\":null,\"answers\":[\"mum\"],\"caseSensitive\":false}],"
                    + "\"explanation\":\"Tom says: I am making a cake for my mum.\"}";
            default -> throw new AiGatewayException("ACTIVITY_TYPE_NOT_SUPPORTED", "Chưa hỗ trợ loại " + input.requestedType());
        };
        try {
            JsonNode content = JSON.readTree(json);
            return new GeneratedActivity(input.requestedType(), "Bài " + input.requestedType() + ": " + word, "FLASHCARD".equals(input.requestedType()) || "TALK".equals(input.requestedType()) ? Integer.valueOf(0) : input.points(),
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
    public GeneratedActivity translateActivity(UUID requestId, String targetLanguage, String sourceLanguage, String type, String title, JsonNode content) {
        if (title.toLowerCase().contains("fail")) {
            throw new AiGatewayException("UPSTREAM_ERROR", "Giả lập AI lỗi");
        }
        String translated = "[" + targetLanguage + "] " + title;
        JsonNode out = content;
        if ("LISTENING".equals(type)) {
            // Như ai-service: dịch lời băng và câu hỏi, giữ tên người nói, bỏ file. Trường riêng của moov-app (băm) không được gửi.
            if (content.has("audioScriptHash")) {
                throw new AiGatewayException("INVALID_REQUEST", "Giả lập: không gửi audioScriptHash");
            }
            com.fasterxml.jackson.databind.node.ObjectNode copy = content.deepCopy();
            for (JsonNode line : copy.path("script")) {
                ((com.fasterxml.jackson.databind.node.ObjectNode) line).put("text", "[" + targetLanguage + "] " + line.path("text").asText());
            }
            for (JsonNode question : copy.path("questions")) {
                ((com.fasterxml.jackson.databind.node.ObjectNode) question).put("prompt", "[" + targetLanguage + "] " + question.path("prompt").asText());
            }
            copy.putNull("audioMediaId");
            out = copy;
        } else if (com.moovpark.moovapp.content.ProjectTexts.isProjectType(type)) {
            // Bài dự án (K9b): nhận CHỈ {prompt, explanation}; dịch giả thêm tiền tố vào chữ để test thấy đề bài thật sự được dịch. Có trường nào khác là lỗi hợp đồng.
            if (content.has("design") || content.has("blocks") || content.has("rubric") || content.has("starterMediaId")) {
                throw new AiGatewayException("INVALID_REQUEST", "Giả lập: bài dự án chỉ được gửi prompt và explanation");
            }
            com.fasterxml.jackson.databind.node.ObjectNode copy = content.deepCopy();
            for (JsonNode block : copy.path("prompt")) {
                if ("TEXT".equals(block.path("type").asText())) {
                    ((com.fasterxml.jackson.databind.node.ObjectNode) block).put("markdown", "[" + targetLanguage + "] " + block.path("markdown").asText());
                }
            }
            if (copy.path("explanation").isTextual()) {
                copy.put("explanation", "[" + targetLanguage + "] " + copy.path("explanation").asText());
            }
            // Bí kíp (Nhóm 13): chỉ chữ {say, hints}, không có khối hay media.
            if (copy.path("guide") instanceof com.fasterxml.jackson.databind.node.ObjectNode guide) {
                guide.put("say", "[" + targetLanguage + "] " + guide.path("say").asText());
                com.fasterxml.jackson.databind.node.ArrayNode hints = guide.putArray("hints");
                content.path("guide").path("hints").forEach(hint -> hints.add("[" + targetLanguage + "] " + hint.asText()));
            }
            out = copy;
        }
        return new GeneratedActivity(type, translated.length() > 200 ? translated.substring(0, 200) : translated, null, null, out);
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
    public ExtractedText extractText(UUID requestId, org.springframework.core.io.Resource file, String fileName, String contentType) {
        String name = fileName == null ? "" : fileName.toLowerCase(java.util.Locale.ROOT);
        boolean text = name.endsWith(".txt") || name.endsWith(".md") || name.endsWith(".csv") || (contentType != null && contentType.toLowerCase(java.util.Locale.ROOT).startsWith("text/"));
        if (!text) {
            throw new AiGatewayException("FILE_TYPE_NOT_SUPPORTED", "Giả lập: chỉ đọc file chữ");
        }
        String content;
        try {
            content = file.getContentAsString(java.nio.charset.StandardCharsets.UTF_8).strip();
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        if (content.isEmpty()) {
            throw new AiGatewayException("FILE_NO_TEXT", "Giả lập: file không có chữ");
        }
        return ExtractedText.all(content);
    }

    /**
     * TTS giả: file WAV hợp lệ rất nhỏ (PCM 16 bit mono 8 kHz, 0,1 giây), mẫu suy từ chữ và ngôn ngữ nên cùng chữ thì cùng file và chữ khác thì khác file (test không cần mạng).
     * Chữ chứa {@code fail} giả lỗi AI; chứa {@code notaudio} trả byte không phải audio (test đường nhận diện loại); chứa {@code bigaudio} trả file WAV lớn (test trần dung lượng).
     */
    @Override
    public SpeechAudio synthesizeSpeech(UUID requestId, String text, String language, SpeechOptions options) {
        String lower = text.toLowerCase(java.util.Locale.ROOT);
        if (lower.contains("fail")) {
            throw new AiGatewayException("UPSTREAM_ERROR", "Giả lập AI lỗi");
        }
        if (lower.contains("notaudio")) {
            return new SpeechAudio("<html>not audio</html>".getBytes(java.nio.charset.StandardCharsets.UTF_8), "audio/wav");
        }
        int samples = lower.contains("bigaudio") ? 200_000 : 800;
        int seed = (language + ":" + text).hashCode();
        java.nio.ByteBuffer wav = java.nio.ByteBuffer.allocate(44 + samples * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        wav.put("RIFF".getBytes(java.nio.charset.StandardCharsets.US_ASCII)).putInt(36 + samples * 2).put("WAVE".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        wav.put("fmt ".getBytes(java.nio.charset.StandardCharsets.US_ASCII)).putInt(16).putShort((short) 1).putShort((short) 1).putInt(8000).putInt(16000).putShort((short) 2).putShort((short) 16);
        wav.put("data".getBytes(java.nio.charset.StandardCharsets.US_ASCII)).putInt(samples * 2);
        for (int i = 0; i < samples; i++) {
            wav.putShort((short) (Math.sin(i * 0.05 * (1 + Math.floorMod(seed, 7))) * 3000));
        }
        return new SpeechAudio(wav.array(), "audio/wav");
    }

    /**
     * Bài nghe giả: MP3 im lặng hợp lệ (MPEG-1 Layer III, 32 kbps, 32 kHz mono, mỗi khung 36 ms), phát được trên trình duyệt. Thẻ ID3 đầu file mang băm lời băng nên lời khác thì file khác.
     * Dòng chứa {@code fail} giả lỗi AI, chứa {@code notaudio} trả byte không phải audio.
     */
    @Override
    public SpeechAudio synthesizeLines(UUID requestId, List<com.moovpark.moovapp.content.ListeningScripts.Line> lines, String language, int speedPercent, int pauseMs) {
        String all = lines.stream().map(com.moovpark.moovapp.content.ListeningScripts.Line::text).collect(java.util.stream.Collectors.joining(" ")).toLowerCase(java.util.Locale.ROOT);
        if (all.contains("fail")) {
            throw new AiGatewayException("UPSTREAM_ERROR", "Giả lập AI lỗi");
        }
        if (all.contains("notaudio")) {
            return new SpeechAudio("<html>not audio</html>".getBytes(java.nio.charset.StandardCharsets.UTF_8), "audio/mpeg");
        }
        byte[] mark = ("fake\0" + language + ":" + com.moovpark.moovapp.content.ListeningScripts.hash(lines)).getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        int frames = Math.min(280, 28 * lines.size());
        int frameSize = 144;
        java.nio.ByteBuffer mp3 = java.nio.ByteBuffer.allocate(20 + mark.length + frames * frameSize);
        // ID3v2.3: phần đầu 10 byte, một khung PRIV. Độ dài thẻ ghi 7 bit mỗi byte.
        int tag = 10 + mark.length;
        mp3.put(new byte[] {'I', 'D', '3', 3, 0, 0, 0, 0, (byte) (tag >> 7 & 0x7F), (byte) (tag & 0x7F)});
        mp3.put("PRIV".getBytes(java.nio.charset.StandardCharsets.US_ASCII)).putInt(mark.length).putShort((short) 0).put(mark);
        for (int i = 0; i < frames; i++) {
            int at = mp3.position();
            mp3.put((byte) 0xFF).put((byte) 0xFB).put((byte) 0x18).put((byte) 0xC4);
            mp3.position(at + frameSize);
        }
        return new SpeechAudio(mp3.array(), "audio/mpeg");
    }

    private static String esc(String text) {
        return text.replace("\\", "").replace("\"", "'").replaceAll("[\\p{Cntrl}{}]", " ");
    }
}
