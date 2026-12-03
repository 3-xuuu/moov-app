package com.moovpark.moovapp.ai.internal;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;
import java.util.UUID;

/**
 * Cổng tới dịch vụ AI (hợp đồng ở plan GĐ2 mục 6). Ba bản: {@code off} (mặc định, prod cho tới khi có engine thật: ẩn mọi nút AI), {@code fake} (dev, test) và
 * {@code http} (dịch vụ AI thật). Không bản nào được gửi dữ liệu cá nhân: chỉ câu mẫu, giọng nói của lượt chấm, đề bài đã bỏ định dạng và đáp án. Mọi lỗi và timeout
 * là {@link AiGatewayException}: người gọi hoàn credit.
 *
 * <p>Sinh bài (B19, Studio) đi tới {@code POST /api/moov-app/activities/generate} của {@code moovpark-ai-service}: MỘT lần gọi cho MỘT bài. Gợi ý đi tới
 * {@code POST /api/moov-app/activities/hint} (26/11). Chấm phát âm vẫn theo hợp đồng {@code /v1/pronunciation} (ai-service chưa có).</p>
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
     * Đầu vào sinh một bài (đã bỏ định danh: không tên, email hay id trung tâm). {@code sourceText}, {@code topic}, {@code instructions}: ít nhất một cái có chữ.
     *
     * @param requestedType loại bài (ai-service hiện làm MCQ, FILL_BLANK, MATCH, ORDER, FLASHCARD); @param lessonKind STANDARD hoặc EXAM; @param section chỉ khi EXAM
     * @param points null là điểm mặc định của loại bài
     */
    record ActivityDraftInput(String requestedType, String lessonKind, String subject, String level, Integer learnerAge, String instructionLanguage,
                              String contentLanguage, String topic, String objective, String sourceText, String instructions, Integer points, String section) {
    }

    /** Một bài AI viết, CHƯA qua {@code ActivityCodec} (việc của người gọi). {@code content} đúng hình dạng {@code ActivityContent} của loại. */
    record GeneratedActivity(String type, String title, Integer points, String section, JsonNode content) {
    }

    /** Một mục kế hoạch bài tập của dàn bài: MỘT bài, {@code topic} là chủ đề riêng của bài đó. */
    record OutlinePlanEntry(String type, String topic) {
    }

    record OutlineLesson(String title, String objective, List<OutlinePlanEntry> plan) {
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

    /**
     * @param requestId mã mờ của lượt (uuid, không gắn với học sinh)
     * @throws AiGatewayException AI lỗi, quá giờ hay trả sai định dạng
     */
    PronunciationResult pronounce(UUID requestId, String text, String language, byte[] audio, String contentType);

    /** @return lời gợi ý (chưa qua kiểm tra lộ đáp án: việc của người gọi) */
    String hint(UUID requestId, HintInput input);

    /**
     * Đầu vào AI Code Debugger ({@code POST /api/moov-app/code/debug} của ai-service). KHÔNG có lời giải mẫu: AI chỉ nhận đề, mã của em và lỗi em gặp.
     *
     * @param language PYTHON hoặc JAVASCRIPT; @param task đề bài (chữ); @param error thông báo lỗi lúc chạy, hoặc rỗng khi mã chạy được mà đầu ra sai;
     *                 @param failedTests các test KHÔNG ẨN em đang trượt (không bao giờ có test ẩn), tối đa {@link CodeDebugService#MAX_FAILED_TESTS}; rỗng nếu chưa có
     */
    record CodeDebugInput(String language, String task, String code, String error, List<FailedTest> failedTests) {
    }

    /** Một test không ẩn em đang trượt: đầu vào, đầu ra mong đợi (cả hai học sinh đã thấy) và đầu ra thật của mã em. */
    record FailedTest(String input, String expected, String actual) {
    }

    /** @param explanation giải thích lỗi bằng lời (không đưa lời giải); @param line dòng lỗi (từ 1) hoặc null nếu không chỉ ra được */
    record CodeDebugResult(String explanation, Integer line) {
    }

    /** @return giải thích lỗi và dòng lỗi (chưa qua kiểm tra lộ lời giải: việc của người gọi) */
    CodeDebugResult codeDebug(UUID requestId, CodeDebugInput input);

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
    GeneratedActivity translateActivity(UUID requestId, String targetLanguage, String type, String title, JsonNode content);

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
     * @return chữ đã chuẩn hoá, KHÔNG rỗng, đã cắt theo trần của ai-service
     * @throws AiGatewayException mã {@code FILE_TYPE_NOT_SUPPORTED}, {@code FILE_UNREADABLE}, {@code FILE_NO_TEXT}, {@code FILE_TOO_LARGE} (lỗi của file), còn lại là lỗi dịch vụ
     */
    String extractText(UUID requestId, byte[] file, String fileName, String contentType);
}
