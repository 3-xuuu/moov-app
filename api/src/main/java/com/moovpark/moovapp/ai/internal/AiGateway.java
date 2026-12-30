package com.moovpark.moovapp.ai.internal;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import com.moovpark.moovapp.ai.ParentPulseAi;

import com.moovpark.moovapp.content.ListeningScripts;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Cổng tới dịch vụ AI (hợp đồng ở plan GĐ2 mục 6). Ba bản: {@code off} (mặc định, prod cho tới khi có engine thật: ẩn mọi nút AI), {@code fake} (dev, test) và
 * {@code http} (dịch vụ AI thật). Không bản nào được gửi dữ liệu cá nhân: chỉ câu mẫu, giọng nói của lượt chấm, đề bài đã bỏ định dạng và đáp án. Mọi lỗi và timeout
 * là {@link AiGatewayException}: người gọi hoàn credit.
 *
 * <p>Sinh bài (B19, Studio) đi tới {@code POST /api/moov-app/activities/generate} của {@code moovpark-ai-service}: MỘT lần gọi cho MỘT bài. Gợi ý đi tới
 * {@code POST /api/moov-app/activities/hint} (26/11). Chấm phát âm đi tới {@code POST /api/moov-app/speaking/pronunciation} (API 12, 24/12). Chấm nói tự do đi tới
 * {@code POST /api/moov-app/speaking/grade} (26/12).</p>
 */
interface AiGateway {

    record PhonemeScore(String ipa, int score) {
    }

    /** @param errorType {@code OMISSION} (em đọc sót từ này), {@code MISPRONUNCIATION} (có âm sai chắc chắn), null khi không có gì đáng nói */
    record WordScore(String text, int score, List<PhonemeScore> phonemes, String errorType) {
    }

    record PronunciationTip(String word, String ipa, String text) {
    }

    /** @param score 0 đến 100 */
    /** Mọi điểm theo thang 0 đến 100. {@code accuracy} đúng âm, {@code fluency} trôi chảy, {@code completeness} đọc đủ từ: null khi engine không trả (và ở lượt chấm lưu trước moov-ai-be#11). */
    record PronunciationResult(int score, Integer accuracy, Integer fluency, Integer completeness, List<WordScore> words, List<PronunciationTip> tips) {
    }

    /**
     * Đầu vào một bước gợi ý ({@code POST /api/moov-app/activities/hint} của ai-service: nó tự chấm lại câu trả lời và kiểm gợi ý không lộ đáp án).
     *
     * @param content nội dung đầy đủ CÓ đáp án ({@code ActivityContent}): chỉ gửi cho AI ở server, học sinh không bao giờ nhận
     * @param studentAnswer câu trả lời sai gần nhất của em, đúng dạng nộp bài của moov-app ({@code optionIds}, {@code answers}, {@code value})
     * @param previousHints các gợi ý trước của bài này, theo thứ tự; @param step bước 1 đến 3
     */
    record HintInput(String language, String activityType, String title, JsonNode content, JsonNode studentAnswer, List<String> previousHints, int step) {
    }

    /**
     * Dạng đề của một kỳ thi tiếng Anh, chỉ dạng không có hình: bài WRITING gửi thành {@code writing_guide} (các dạng của {@code content.WritingGuide}), bài TALK thành {@code talk_guide}
     * ({@code content.TalkTasks}).
     */
    record ExamTask(String rubric, String taskType) {
    }

    /**
     * Đầu vào sinh một bài (đã bỏ định danh: không tên, email hay id trung tâm). {@code sourceText}, {@code topic}, {@code instructions}: ít nhất một cái có chữ.
     *
     * @param requestedType loại bài (bài học EXAM chỉ MCQ, FILL_BLANK, NUMERIC, MATCH, ORDER, PASSAGE, WRITING; ai-service PR #43; LISTENING từ PR #131); @param lessonKind STANDARD hoặc EXAM; @param section chỉ khi EXAM
     * @param points null là điểm mặc định của loại bài
     * @param difficulty EASY, MEDIUM, HARD hoặc null (ngân hàng đề thi); @param avoid tối đa {@link #MAX_AVOID} câu đã có, mỗi câu tối đa {@link #MAX_AVOID_CHARS} ký tự, hoặc null/rỗng
     * @param examTask chỉ cho WRITING và TALK (tiếng Anh): AI soạn đề đúng dạng đề thi này; null là bài viết thường, hay để AI tự chọn dạng đề nói theo trình độ
     */
    record ActivityDraftInput(String requestedType, String lessonKind, String subject, String level, Integer learnerAge, String instructionLanguage,
                              String contentLanguage, String topic, String objective, String sourceText, String instructions, Integer points, String section,
                              String difficulty, List<String> avoid, ExamTask examTask, List<Media> availableMedia) {

        /** Cùng đầu vào, kèm ảnh AI được phép gắn vào bài (T7). */
        ActivityDraftInput withMedia(List<Media> media) {
            return new ActivityDraftInput(requestedType, lessonKind, subject, level, learnerAge, instructionLanguage, contentLanguage, topic, objective, sourceText, instructions, points,
                    section, difficulty, avoid, examTask, media);
        }

        /** Bản không kèm ảnh. */
        ActivityDraftInput(String requestedType, String lessonKind, String subject, String level, Integer learnerAge, String instructionLanguage,
                           String contentLanguage, String topic, String objective, String sourceText, String instructions, Integer points, String section,
                           String difficulty, List<String> avoid, ExamTask examTask) {
            this(requestedType, lessonKind, subject, level, learnerAge, instructionLanguage, contentLanguage, topic, objective, sourceText, instructions, points, section,
                    difficulty, avoid, examTask, null);
        }

        /** Bản không có dạng đề thi. */
        ActivityDraftInput(String requestedType, String lessonKind, String subject, String level, Integer learnerAge, String instructionLanguage,
                           String contentLanguage, String topic, String objective, String sourceText, String instructions, Integer points, String section,
                           String difficulty, List<String> avoid) {
            this(requestedType, lessonKind, subject, level, learnerAge, instructionLanguage, contentLanguage, topic, objective, sourceText, instructions, points, section,
                    difficulty, avoid, null);
        }

        /** Bản không độ khó và không danh sách tránh (bài học thường): chạy như cũ. */
        ActivityDraftInput(String requestedType, String lessonKind, String subject, String level, Integer learnerAge, String instructionLanguage,
                           String contentLanguage, String topic, String objective, String sourceText, String instructions, Integer points, String section) {
            this(requestedType, lessonKind, subject, level, learnerAge, instructionLanguage, contentLanguage, topic, objective, sourceText, instructions, points, section, null, null, null);
        }
    }

    /** Một ảnh trong thư viện của trung tâm lấy từ tài liệu; {@code sourceRef} là {@code img-k} của dấu {@code [ẢNH img-k]} trong chữ nguồn. */
    record Media(UUID mediaId, String description, String sourceRef) {
    }

    /** Hạn {@code available_media} của ai-service. */
    int MAX_MEDIA = 200;

    /** Một ảnh ai-service lấy ra từ file; {@code id} là {@code img-k} trong phạm vi file đó. */
    record SourceImage(String id, byte[] bytes, String description) {
    }

    /** Chữ của file đọc kèm ảnh: mỗi ảnh để lại dấu {@code [ẢNH img-k]} đúng chỗ. */
    record ImageText(String text, List<SourceImage> images) {
    }

    /** Hạn của {@code avoid} bên ai-service (PR #43). */
    int MAX_AVOID = 30;
    int MAX_AVOID_CHARS = 200;

    /** Một bài AI viết, CHƯA qua {@code ActivityCodec} (việc của người gọi). {@code content} đúng hình dạng {@code ActivityContent} của loại. */
    record GeneratedActivity(String type, String title, Integer points, String section, JsonNode content) {
    }

    /** Một mục kế hoạch bài tập của dàn bài: MỘT bài, {@code topic} là chủ đề riêng của bài đó. */
    record OutlinePlanEntry(String type, String topic) {
    }

    /** Vị trí ký tự (bắt đầu tính từ 0, kết thúc không tính) của bài học trong nguồn chữ giáo viên gửi lên. */
    record SourceRange(int start, int end) {
    }

    record OutlineLesson(String title, String objective, List<OutlinePlanEntry> plan,
                         @JsonProperty("source_range") SourceRange sourceRange) {

        OutlineLesson(String title, String objective, List<OutlinePlanEntry> plan) {
            this(title, objective, plan, null);
        }
    }

    record OutlineModule(String title, List<OutlineLesson> lessons) {
    }

    /** Dàn bài cả khoá do AI lập (chưa tạo gì): chương, bài học (chỉ STANDARD), kế hoạch bài tập. Chưa qua kiểm tra của người gọi. */
    record GeneratedOutline(String title, String description, List<OutlineModule> modules) {
    }

    /** Quy mô một chương của dàn bài: số bài học, và số bài tập mỗi bài học của chương đó. */
    record ModuleSize(int lessons, int activitiesPerLesson) {
    }

    /**
     * Đầu vào lập dàn bài (đã bỏ định danh). Cần ít nhất một trong {@code topic}, {@code instructions}, {@code sourceText}.
     *
     * @param activityTypes dạng bài cho phép; @param modules quy mô từng chương, theo thứ tự (số phần tử là số chương)
     */
    record OutlineInput(String subject, String level, Integer learnerAge, String instructionLanguage, String contentLanguage, String topic, String objective,
                        String sourceText, String instructions, List<ModuleSize> modules, List<String> activityTypes) {

        int lessons() {
            return modules.stream().mapToInt(ModuleSize::lessons).sum();
        }

        int activities() {
            return modules.stream().mapToInt(m -> m.lessons() * m.activitiesPerLesson()).sum();
        }
    }

    /** Bản này có gọi được AI không ({@code off} là không): cùng công tắc {@code ai.enabled} quyết định nút AI có hiện hay không. */
    boolean available();

    /** Tóm tắt tiến độ cho phụ huynh (Parent Pulse, pilot có cờ tắt); vào {@code POST /api/moov-app/parent-pulse}. */
    ParentPulseAi.Result parentPulse(UUID requestId, ParentPulseAi.Request input);

    /**
     * @param requestId mã mờ của lượt (uuid, không gắn với học sinh)
     * @throws AiGatewayException AI lỗi, quá giờ hay trả sai định dạng
     */
    PronunciationResult pronounce(UUID requestId, String text, String language, byte[] audio, String contentType);

    /** @param unsupportedWords các từ máy chấm không đọc được, viết như trong câu (có thể rỗng khi cả câu bị từ chối, ví dụ quá dài) */
    record SentenceCheck(boolean supported, List<String> unsupportedWords) {
    }

    /**
     * Máy chấm phát âm có chấm được câu này không (API 12, `speaking/pronunciation/check`). Chỉ gửi chữ của câu giáo viên soạn; không chạy model, không tốn tiền.
     *
     * @throws AiGatewayException máy chấm chưa nối, lỗi hay quá giờ
     */
    SentenceCheck checkSentence(String text, String language);

    /** @return lời gợi ý (chưa qua kiểm tra lộ đáp án: việc của người gọi) */
    String hint(UUID requestId, HintInput input);

    /**
     * Đầu vào AI Code Debugger ({@code POST /api/moov-app/code/debug} của ai-service). KHÔNG có lời giải mẫu: AI chỉ nhận đề, mã của em và lỗi em gặp.
     *
     * @param language PYTHON hoặc JAVASCRIPT; @param task đề bài (chữ); @param error thông báo lỗi lúc chạy, hoặc rỗng khi mã chạy được mà đầu ra sai;
     *                 @param failedTests các test KHÔNG ẨN em đang trượt (không bao giờ có test ẩn), tối đa {@link CodeDebugService#MAX_FAILED_TESTS}; rỗng nếu chưa có
     */
    record CodeDebugInput(String language, String task, String code, String error, List<FailedTest> failedTests, String answerLanguage) {
    }

    /** Một test không ẩn em đang trượt: đầu vào, đầu ra mong đợi (cả hai học sinh đã thấy) và đầu ra thật của mã em. */
    record FailedTest(String input, String expected, String actual) {
    }

    /** @param explanation giải thích lỗi bằng lời (không đưa lời giải); @param line dòng lỗi (từ 1) hoặc null nếu không chỉ ra được */
    record CodeDebugResult(String explanation, Integer line) {
    }

    /** @return giải thích lỗi và dòng lỗi (chưa qua kiểm tra lộ lời giải: việc của người gọi) */
    CodeDebugResult codeDebug(UUID requestId, CodeDebugInput input);

    /** Một lượt hỏi đáp trước đó của bài này (tối đa {@link BuddyService#MAX_HISTORY} lượt gần nhất): câu hỏi của em (đã qua bộ lọc) và câu trả lời của Buddy. */
    record BuddyTurn(String question, String answer) {
    }

    /** Ảnh chụp màn hình (K12, bước 3): đã đọc lại bằng {@code ImageProcessor}, tức bỏ siêu dữ liệu; {@code mediaType} là {@code image/png} hay {@code image/jpeg}. */
    record BuddyImage(String mediaType, byte[] bytes) {
    }

    /**
     * Đầu vào AI Buddy ({@code POST /api/moov-app/code/buddy}, hợp đồng ở plan Nhóm 11 mục 6, ai-service đã cài từ 12/12). CHỈ có: câu hỏi của em (chữ tự do đã qua {@code FreeTextPolicy}), tóm tắt CẤU TRÚC khối
     * (số lần mỗi opcode, loại thành phần, sự kiện; không file dự án, lời giải, tên nhân vật hay thành phần, chữ em gõ), rubric công khai và tối đa 2 lượt trước.
     *
     * @param tool {@code BLOCK_STAGE}, {@code BLOCK_JR} hay {@code APP_BUILDER}; @param language ngôn ngữ trả lời (mã của khoá, vi hay en)
     * @param projectSummary tóm tắt cấu trúc ({@code HintContexts.project}); @param rubric rubric của bài; @param image null trừ khi em gửi ảnh chụp (setting {@code ai.buddy_image_enabled})
     */
    record BuddyInput(String tool, String language, String question, JsonNode projectSummary, JsonNode rubric, List<BuddyTurn> history, BuddyImage image) {
    }

    /** @return câu trả lời của Buddy (chưa qua kiểm tra độ dài và lộ lời giải: việc của người gọi) */
    String buddy(UUID requestId, BuddyInput input);

    /**
     * Chữ em bôi đen ({@code POST /api/moov-app/lookup}, hợp đồng 22/12). CHỈ gửi chữ trong bài học, không dữ liệu của em.
     *
     * @param mode {@code word} hay {@code text}; @param targetLanguage một trong 10 mã của {@link LookupService#TARGETS}; @param context câu chứa từ (chỉ {@code word}), null nếu không có
     * @param fallbackLanguage ngôn ngữ dịch sang khi chữ đã ở {@code targetLanguage}; null thì trả {@code same_language}
     */
    record LookupInput(String text, String mode, String targetLanguage, String context, String fallbackLanguage) {
    }

    /** @param partOfSpeech loại từ (tiếng Anh, viết thường) hoặc null; @param meanings nghĩa ở ngôn ngữ đích */
    record LookupSense(String partOfSpeech, List<String> meanings) {
    }

    record LookupExample(String text, String translation) {
    }

    /** @param phonetic null khi không chắc; @param phoneticSystem ipa, pinyin, kana, romaji, romanization, hoặc null */
    record LookupWord(String headword, String phonetic, String phoneticSystem, List<LookupSense> senses, List<LookupExample> examples) {
    }

    /**
     * @param kind {@code word} (có {@code word}), {@code text} (có {@code translation}) hay {@code same_language} (cả hai null)
     * @param sourceLanguage mã ISO 639-1, {@code und} khi không nhận ra; @param text chữ đã tra (ai-service có thể nới cho trọn từ)
     * @param targetLanguage ngôn ngữ thật của kết quả: ngôn ngữ em chọn, hoặc {@link LookupInput#fallbackLanguage}
     */
    record LookupResult(String kind, String sourceLanguage, String text, LookupWord word, String translation, String targetLanguage) {
    }

    /** @throws AiGatewayException AI lỗi, quá giờ (đọc 15 giây) hay trả sai định dạng */
    LookupResult lookup(UUID requestId, LookupInput input);

    /** Sinh bài được không: {@link #available()} và (bản http) đã cấu hình tài khoản của Moov ở ai-service. Thiếu thì từ chối ngay, khỏi tạo job rồi mới lỗi. */
    default boolean canGenerate() {
        return available();
    }

    /**
     * @param requestId mã mờ của lượt
     * @throws AiGatewayException AI lỗi, quá giờ, loại chưa hỗ trợ hay trả sai định dạng
     */
    GeneratedActivity generateActivity(UUID requestId, ActivityDraftInput input);

    /**
     * Lập dàn bài cả khoá ({@code POST /api/moov-app/courses/outline}). Một lượt gọi lâu (ai-service cho tới 90 giây): chỉ gọi từ job nền.
     *
     * @throws AiGatewayException AI lỗi, quá giờ, dàn bài quá lớn hay trả sai định dạng
     */
    GeneratedOutline generateOutline(UUID requestId, OutlineInput input);

    /**
     * Dịch MỘT bài sang {@code targetLanguage} ({@code vi} hay {@code en}; {@code POST /api/moov-app/activities/translate}). Chỉ chữ được dịch: ai-service giữ
     * id, đáp án đúng, điểm và mọi trường khác. Chỉ gọi từ job nền. Trả bài đã dịch (chưa qua {@code ActivityCodec}; {@code points}, {@code section} luôn null: người gọi giữ của bài gốc).
     *
     * @throws AiGatewayException AI lỗi, quá giờ, loại bài chưa hỗ trợ hay trả sai định dạng
     */
    GeneratedActivity translateActivity(UUID requestId, String targetLanguage, String sourceLanguage, String type, String title, JsonNode content);

    /** Một ô chữ rời cần dịch: {@code key} do bên gọi đặt (id chương...), {@code max} là trần độ dài của bản dịch. */
    record TextItem(String key, String text, int max) {
    }

    record TranslatedText(String key, String text) {
    }

    /**
     * Dịch chữ RỜI của khoá (tên khoá, mô tả, tên chương, tên bài học) sang {@code targetLanguage} ({@code POST /api/moov-app/texts/translate}). Chỉ trả các ô DỊCH ĐƯỢC (theo thứ tự đã gửi); ô ai-service
     * không dịch được vắng mặt, người gọi để trống cho giáo viên. Mỗi bản dịch đã cắt theo {@code max}. Một lượt gọi ngắn, gọi trong request của giáo viên, nên mỗi lượt chỉ vài chục ô.
     *
     * @throws AiGatewayException AI lỗi, quá giờ hay trả sai định dạng
     */
    List<TranslatedText> translateTexts(UUID requestId, String targetLanguage, List<TextItem> texts);

    /**
     * Chữ của một file giáo án ({@code POST /api/moov-app/sources/extract} của ai-service: PDF, DOCX, PPTX, XLSX, HTML, TXT, MD, CSV; không gọi AI nên không tốn token).
     * Ai-service nhận dạng loại file theo nội dung rồi mới theo {@code fileName} và {@code contentType}. File chỉ đi qua bộ nhớ, không bên nào lưu. Gọi trong request của
     * giáo viên (không phải job nền), nên đọc tối đa 20 giây.
     *
     * @return chữ đã chuẩn hoá, KHÔNG rỗng, đã cắt theo trần của ai-service, kèm phần không đọc được (xem {@link ExtractedText})
     * @throws AiGatewayException mã {@code FILE_TYPE_NOT_SUPPORTED}, {@code FILE_UNREADABLE}, {@code FILE_NO_TEXT}, {@code FILE_TOO_LARGE} (lỗi của file), còn lại là lỗi dịch vụ
     */
    ExtractedText extractText(UUID requestId, org.springframework.core.io.Resource file, String fileName, String contentType);

    /** {@code sources/extract?images=1}: chậm (tới 300 giây), chỉ gọi từ job nền. Rỗng khi cổng này không lấy được ảnh. */
    default Optional<ImageText> extractImages(UUID requestId, org.springframework.core.io.Resource file, String fileName, String contentType) {
        return Optional.empty();
    }

    /**
     * @param totalChars độ dài chữ của cả file trước khi cắt; bằng độ dài {@code text} khi không cắt
     * @param skippedPages số trang scan không đọc được: quá số trang mỗi lần của ai-service, hay lỗi nhận chữ
     */
    record ExtractedText(String text, int totalChars, int skippedPages) {
        static ExtractedText all(String text) {
            return new ExtractedText(text, text.length(), 0);
        }
    }

    /**
     * Dịch MỘT câu ngắn (extension {@code translate} của Sân khấu Khối, khối {@code Translator} của Xưởng App; K9). Dùng lại {@code POST /api/moov-app/texts/translate} (một ô chữ, ai-service tự nhận ra ngôn ngữ
     * nguồn): không cần endpoint mới. CHỈ chữ và ngôn ngữ đích được gửi. Người gọi đã lọc chữ (trẻ em) và đã kiểm trần độ dài.
     *
     * @param max trần độ dài bản dịch (ký tự); @return bản dịch đã cắt theo {@code max}
     * @throws AiGatewayException AI lỗi, quá giờ, hay không dịch được câu này (ai-service bỏ ô đó)
     */
    default String translateShort(UUID requestId, String targetLanguage, String text, int max) {
        List<TranslatedText> out = translateTexts(requestId, targetLanguage, List.of(new TextItem("t", text, max)));
        if (out.isEmpty() || out.getFirst().text().isBlank()) {
            throw new AiGatewayException("BAD_RESPONSE", "AI không dịch được câu này");
        }
        return out.getFirst().text();
    }

    /**
     * Audio TTS ai-service trả về. {@code contentType} là điều ai-service KHAI: người gọi không tin nó, loại thật nhận từ NỘI DUNG file khi lưu ({@code MediaSniffer}).
     */
    record SpeechAudio(byte[] bytes, String contentType) {
    }

    /**
     * Tuỳ chọn tối thiểu của TTS: {@code voice} null là giọng mặc định của ai-service; {@code speedPercent} null hay 100 là tốc độ thường (trẻ nhỏ: chậm hơn một chút).
     */
    record SpeechOptions(String voice, Integer speedPercent) {
        static final SpeechOptions DEFAULT = new SpeechOptions(null, null);
    }

    /** Dựng audio đọc to được không (K8): {@code off} là không. Không thì tính năng bị bỏ qua, em chỉ nghe được audio đã dựng. */
    default boolean canSynthesize() {
        return available();
    }

    /**
     * Đọc một đoạn chữ thành audio ({@code POST /api/moov-app/tts} của ai-service, đề xuất ở plan Nhóm 11 mục 6). CHỈ chữ đề bài và câu hỏi của khoá được gửi, không dữ liệu của em hay trung tâm.
     * Một lượt gọi tới 30 giây: chỉ gọi từ job nền, NGOÀI transaction.
     *
     * @param language mã ngôn ngữ của khoá (vi, en...); @param requestId mã mờ của lượt
     * @throws AiGatewayException AI lỗi, quá giờ, ngôn ngữ chưa hỗ trợ, hoặc phản hồi không phải audio
     */
    SpeechAudio synthesizeSpeech(UUID requestId, String text, String language, SpeechOptions options);

    /**
     * Đọc lời băng của bài nghe, mỗi dòng một giọng ({@code female}, {@code male}), thành MỘT file ({@code POST /api/moov-app/tts} với {@code lines}). Chỉ chữ lời băng được gửi.
     * Một lượt tới 65 giây (ai-service dừng ở 55): gọi NGOÀI transaction.
     *
     * @throws AiGatewayException AI lỗi, quá giờ, ngôn ngữ chưa hỗ trợ, hoặc phản hồi không phải audio
     */
    SpeechAudio synthesizeLines(UUID requestId, List<ListeningScripts.Line> lines, String language, int speedPercent, int pauseMs);

    /**
     * Một bài viết cần chấm ({@code POST /api/moov-app/writing/grade}). KHÔNG có tên, email hay mã học sinh.
     *
     * @param contentPoints ý đề bắt buộc (tối đa 6); @param visualFacts giáo viên tả tranh, null nếu đề không có hình; @param feedbackLanguage một mã trong {@code UiLanguages.SUPPORTED}
     */
    record WritingInput(String rubric, String taskType, String promptText, List<String> contentPoints, String visualFacts, String answerText, String feedbackLanguage, String siblingAnswer) {
    }

    /** @param score null khi tiêu chí không đo được */
    record WritingCriterion(String code, Integer score, int max, String reason, List<String> evidence) {
    }

    record WritingCorrection(String original, String suggestion, String explanation) {
    }

    /**
     * @param status {@code GRADED} hoặc {@code NOT_RATEABLE}; @param total null khi có tiêu chí không đo được hoặc không chấm được; @param cefr cấp ước lượng, có thể null
     */
    record AiWritingGrade(String status, String notRateableReason, List<WritingCriterion> criteria, Double total, Double totalMax, String cefr, String confidence, List<String> flags,
                        List<WritingCorrection> corrections, String summary, List<String> strengths, List<String> nextSteps) {
    }

    /** Chấm một bài viết. Ném {@link AiGatewayException} khi AI lỗi hay trả sai khuôn. */
    AiWritingGrade gradeWriting(UUID requestId, WritingInput input);

    /**
     * Một câu nói tự do cần chấm ({@code POST /api/moov-app/speaking/grade}, hợp đồng 23/12 mục 4.3). KHÔNG có tên, email hay mã học sinh.
     *
     * @param visualFacts giáo viên tả tranh, null nếu đề không có hình; @param audio giọng em, chỉ nằm trong bộ nhớ tới khi gửi; @param feedbackLanguage một mã trong {@code UiLanguages.SUPPORTED}
     */
    record SpeakingInput(String rubric, String taskType, String promptText, String visualFacts, String feedbackLanguage, byte[] audio, String contentType) {
    }

    /** @param score null khi tiêu chí không đo được ({@code NOT_ASSESSED}), lý do ở {@code reason} */
    record SpeakingCriterion(String code, Integer score, int max, String reason) {
    }

    /** @param confidence 0 đến 1, từ 0,4 trở xuống là máy nghe không chắc; null khi máy không trả */
    record SpokenWord(String text, Double confidence) {
    }

    /** Một lỗi trong bản chữ: {@code original} đúng bằng {@code transcript.substring(start, end)}. */
    record SpeakingCorrection(int start, int end, String original, String suggestion, String explanation) {
    }

    /**
     * @param status {@code GRADED} hoặc {@code NOT_RATEABLE}; @param total null khi có tiêu chí không đo được hoặc không chấm được; @param transcript lời em nói như máy nghe được
     */
    record AiSpeakingGrade(String status, String notRateableReason, List<SpeakingCriterion> criteria, Double total, Double totalMax, String cefr, String confidence,
                           List<String> flags, String transcript, List<SpokenWord> words, List<SpeakingCorrection> corrections, String summary, List<String> strengths,
                           List<String> nextSteps) {
    }

    /** Chấm một câu nói tự do (chờ tới 110 giây). Ném {@link AiGatewayException} khi AI lỗi, không nghe được tiếng hay trả sai khuôn. */
    AiSpeakingGrade gradeSpeaking(UUID requestId, SpeakingInput input);
}
