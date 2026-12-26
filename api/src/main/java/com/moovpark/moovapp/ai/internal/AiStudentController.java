package com.moovpark.moovapp.ai.internal;

import com.moovpark.moovapp.ai.AiRequestLog;
import com.moovpark.moovapp.aicredit.AiWallets;
import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.tenant.CurrentTenant;
import com.moovpark.moovapp.shared.web.ClientIp;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import com.moovpark.moovapp.student.CurrentStudent;
import com.moovpark.moovapp.student.ParentMode;
import com.moovpark.moovapp.student.ParentSettings;
import com.moovpark.moovapp.student.StudentDevices;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.util.UriUtils;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * AI cho học sinh (plan GĐ2 B18). Học sinh từ phiên đăng nhập, trung tâm từ host: không có id học sinh hay trung tâm nào trong URL hay body. Gợi ý và chấm phát âm
 * qua {@link StudentDevices#requireActive} như nộp bài ("máy đang học"); trạng thái AI chỉ cần đăng nhập; nhật ký AI (V4-04) cần phụ huynh mở khoá bằng PIN.
 */
@RestController
@RequestMapping("/api/student")
class AiStudentController {

    /** @param enabled hệ thống đang bật AI (công tắc tổng và cổng). @param hintEnabled gợi ý đang bật (đã tính cả {@code enabled}); app ẨN nút gợi ý khi false. @param pronunciationEnabled chấm phát âm đang bật (đã tính cả {@code enabled}); app chỉ cho nghe mẫu khi false. @param parentAllowed phụ huynh cho phép; @param balance AI Credit của em ở trung tâm này; @param audioMaxSeconds độ dài tối đa một lần đọc (setting {@code ai.audio_max_seconds}), app tự dừng thu âm trước mốc này @param cooldownSeconds thời gian chờ giữa hai lượt AI của một em (`ai.cooldown_seconds`): app đếm ngược ở nút xin gợi ý @param freeTurnsEnabled đang bật "lượt miễn phí trước, Kim cương sau"; @param freeDaily lượt miễn phí mỗi ngày; @param freeLeft lượt gợi ý, tìm lỗi mã, Buddy còn dùng được (số nhỏ hơn của lượt ngày và tổng theo mã; 0 khi tắt) @param rereadFreeLeft lượt ngày còn, cho đọc lại (0 khi tắt); @param freePoolLeft tổng theo mã còn (tra từ, nút Nghe theo số này cả khi tắt); @param speakingPracticeEnabled chấm nói tự do đang bật (đã tính cả {@code enabled}); @param speakingPracticeIeltsToeicEnabled bật cả cho IELTS, TOEIC */
    record AiStatusView(boolean enabled, boolean hintEnabled, boolean pronunciationEnabled, boolean parentAllowed, int balance, int hintCost, int pronunciationCost, int hintMaxSteps, int audioMaxSeconds, int audioLongMaxSeconds, boolean codeDebugEnabled, int codeDebugCost,
                         int cooldownSeconds, boolean buddyEnabled, int buddyCost, boolean buddyImageEnabled, int buddyImageUses, int buddyQuestionMaxChars, boolean buddyIncluded, Integer buddyUsesLeft,
                         Integer buddyDailyCap, boolean lookupEnabled, int lookupFreeDaily, int lookupFreeLeft, int lookupCost, int lookupDailyCap,
                        boolean freeTurnsEnabled, int freeDaily, int freeLeft, int rereadFreeLeft, int freePoolLeft, boolean speakingPracticeEnabled, boolean speakingPracticeIeltsToeicEnabled) {
    }

    /** @param requestId mã do app sinh mỗi lần bấm (gửi lại khi mạng lỗi thì không trừ credit lần hai); @param step bước gợi ý em xin (1 là bước đầu, kế tiếp là số bước đã nhận cộng 1) */
    record AiHintBody(@NotNull UUID requestId, @Min(1) @Max(10) int step, @Min(0) @Max(MAX_ACCEPTED_COST) Integer acceptedCost) {
    }

    /**
     * @param requestId mã do app sinh mỗi lần bấm; @param code mã Python hay JavaScript em đang viết (tối đa 20 000 ký tự); @param error thông báo lỗi lúc chạy, bỏ trống khi mã
     *                  chạy được mà đầu ra sai; @param failedTests các test không ẩn em đang trượt (tuỳ chọn, tối đa 5): chỉ mã test và đầu ra thật, đầu vào và đầu ra mong đợi do server tự tra
     */
    record AiCodeDebugBody(@NotNull UUID requestId, @NotNull @Size(max = CodeDebugService.MAX_CODE) String code, @Size(max = CodeDebugService.MAX_ERROR) String error,
                           @Size(max = CodeDebugService.MAX_FAILED_TESTS) List<@NotNull @Valid AiFailedRun> failedTests, @Min(0) @Max(MAX_ACCEPTED_COST) Integer acceptedCost) {
    }

    /** @param testId mã test của bài; @param output đầu ra thật của mã em ở test đó (server cắt còn {@link CodeDebugService#MAX_ACTUAL} ký tự) */
    record AiFailedRun(@NotBlank @Size(max = 40) String testId, @Size(max = CodeDebugService.MAX_RUN_OUTPUT) String output) {
    }

    /** @param line dòng lỗi trong mã của em (từ 1) hoặc null; @param balance AI Credit còn lại */
    record AiCodeDebugView(UUID requestId, String explanation, Integer line, int balance) {
    }

    /** @param hints các gợi ý em đã nhận cho bài, theo thứ tự (bước 1 trước); @param stepsLeft số bước còn lại */
    record AiHintsGivenView(List<String> hints, int stepsLeft) {
    }

    /** @param requestId mã do app sinh mỗi lần bấm; @param question câu hỏi của em (tối đa `ai.buddy_question_max_chars` ký tự; đường tải file và ảnh chụp đưa nó ở query string) */
    record AiBuddyBody(@NotNull UUID requestId, @NotNull @Size(max = 1_000) String question, @Min(0) @Max(MAX_ACCEPTED_COST) Integer acceptedCost) {
    }

    /** @param balance AI Credit còn lại; @param usesLeft trường tương thích app cũ, luôn null vì Buddy tính Kim cương */
    record AiBuddyView(UUID requestId, String answer, int balance, Integer usesLeft) {
    }

    /**
     * @param requestId mã do app sinh mỗi lần tra; @param text chữ em bôi đen; @param mode {@code word} (một từ) hay {@code text}; @param context câu chứa từ, chỉ dùng với {@code word}
     * @param allowPaid em đã đồng ý dùng Kim cương khi hết lượt miễn phí; @param acceptedCost giá em thấy lúc đồng ý (giá thật cao hơn thì hỏi lại), null là không kiểm
     */
    record AiLookupBody(@NotNull UUID requestId, @NotBlank @Size(max = LookupService.MAX_TEXT) String text, @NotNull @jakarta.validation.constraints.Pattern(regexp = "word|text") String mode,
                        @NotNull @jakarta.validation.constraints.Pattern(regexp = LookupService.TARGETS) String targetLanguage, @Size(max = LookupService.MAX_CONTEXT) String context,
                        @jakarta.validation.constraints.Pattern(regexp = LookupService.TARGETS) String fallbackLanguage, boolean allowPaid, @jakarta.validation.constraints.Min(0) Integer acceptedCost) {
    }

    /** @param language ngôn ngữ của {@code text} */
    record AiLookupSpeechBody(@NotBlank @Size(max = LookupSpeechService.MAX_TEXT) String text, @NotNull @jakarta.validation.constraints.Pattern(regexp = LookupService.TARGETS) String language) {
    }

    /**
     * @param targetLanguage ngôn ngữ của nghĩa và bản dịch: khác ngôn ngữ em chọn khi chữ vốn đã ở ngôn ngữ đó và em gửi {@code fallbackLanguage}
     * @param kind {@code word} (có {@code word}), {@code text} (có {@code translation}) hay {@code same_language}; @param paid lượt này có trừ Kim cương
     * @param freeLeft lượt miễn phí còn lại hôm nay; @param usedToday tổng lượt hôm nay; @param balance Kim cương còn lại
     */
    record AiLookupView(UUID requestId, String kind, String sourceLanguage, String text, AiGateway.LookupWord word, String translation, String targetLanguage, boolean paid, int freeLeft, int usedToday, int balance) {
    }

    /** @param stepsLeft số bước gợi ý còn lại của bài; @param balance AI Credit còn lại */
    record AiHintView(UUID requestId, int step, String hint, int stepsLeft, int balance) {
    }

    /**
     * Kết quả chấm một bài viết luyện tập cho em xem: không có cờ cảnh báo và độ tin cậy (dành cho giáo viên).
     *
     * @param total điểm ai-service trả, IELTS chưa làm tròn band, TOEIC là điểm của một câu; @param rubric dạng đề đã chấm để app biết hệ, null là kết quả Cambridge cũ
     */
    record AiStudentWriting(String status, String notRateableReason, List<AiGateway.WritingCriterion> criteria, Double total, Double totalMax, String cefr,
                            List<AiGateway.WritingCorrection> corrections, String summary, List<String> strengths, List<String> nextSteps, String rubric) {

        static AiStudentWriting of(AiGateway.AiWritingGrade grade, String rubric) {
            return new AiStudentWriting(grade.status(), grade.notRateableReason(), grade.criteria(), grade.total(), grade.totalMax(), grade.cefr(), grade.corrections(), grade.summary(),
                    grade.strengths(), grade.nextSteps(), rubric);
        }
    }

    /** @param available nút "AI chấm bài" có hiện không; @param cost giá theo hệ của đề; @param result lượt chấm gần nhất của bài, null nếu chưa chấm lần nào; @param freeLeft số bài viết miễn phí còn */
    record AiWritingPracticeView(boolean available, int cost, int balance, AiStudentWriting result, int freeLeft) {
    }

    /** @param requestId mã do app sinh mỗi lần bấm (gửi lại khi mạng lỗi thì không trừ Kim cương lần hai); @param language ngôn ngữ nhận xét: vi hay en */
    record AiWritingPracticeRequest(@NotNull UUID requestId, @NotNull @Size(max = 6000) String text, @Size(max = 5) String language,
                                    @Min(0) @Max(MAX_ACCEPTED_COST) Integer acceptedCost) {
    }

    /**
     * Kết quả chấm một câu nói cho em xem: không có cờ cảnh báo và độ tin cậy. {@code transcript} và {@code words} là lời của em, chỉ em nhận được.
     *
     * @param criteria {@code score} null là tiêu chí chưa chấm được, {@code reason} nói vì sao; khi đó {@code total} luôn null
     */
    record AiStudentSpeaking(String status, String notRateableReason, List<AiGateway.SpeakingCriterion> criteria, Double total, Double totalMax, String cefr,
                             String transcript, List<AiGateway.SpokenWord> words, List<AiGateway.SpeakingCorrection> corrections, String summary, List<String> strengths,
                             List<String> nextSteps, String rubric) {

        static AiStudentSpeaking of(AiGateway.AiSpeakingGrade grade, String rubric) {
            return new AiStudentSpeaking(grade.status(), grade.notRateableReason(), grade.criteria(), grade.total(), grade.totalMax(), grade.cefr(), grade.transcript(), grade.words(),
                    grade.corrections(), grade.summary(), grade.strengths(), grade.nextSteps(), rubric);
        }
    }

    /** @param available nút "AI chấm bài nói" có hiện không; @param cost giá theo hệ của đề; @param result lượt chấm được gần nhất của câu, null nếu chưa có; @param freeLeft số bài nói miễn phí còn */
    record AiSpeakingPracticeView(boolean available, int cost, int balance, AiStudentSpeaking result, int freeLeft) {
    }

    /**
     * Mọi điểm theo thang 0 đến 100.
     *
     * @param score điểm câu vừa đọc; @param accuracy đúng âm; @param fluency trôi chảy; @param completeness đọc đủ từ (ba điểm này null khi máy chấm không trả)
     * @param best điểm tốt nhất của câu (điểm này được tính khi nộp bài); @param attempts số lần đã chấm câu này
     */
    record AiPronunciationView(UUID requestId, int score, Integer accuracy, Integer fluency, Integer completeness, int best, int attempts, List<AiGateway.WordScore> words, List<AiGateway.PronunciationTip> tips, int balance) {
    }

    /** @param itemIds các câu đã có điểm trong ngữ cảnh đó: đọc lại thì không còn là lần đầu */
    record AiSpeakingReadsView(List<String> itemIds) {
    }

    /** Trần của {@code acceptedCost}, trùng trần giá của Cài đặt. */
    static final int MAX_ACCEPTED_COST = 1_000;

    /** Trùng {@code ActivityContent.Speaking.Sentence.id}. */
    private static final String ITEM_ID_REGEX = "[a-z0-9]{1,12}";
    private static final Pattern ITEM_ID = Pattern.compile(ITEM_ID_REGEX);

    private final StudentDevices devices;
    private final CurrentStudent currentStudent;
    private final CurrentTenant tenant;
    private final CenterLookup centers;
    private final AiPipeline pipeline;
    private final HintService hints;
    private final PronunciationService pronunciation;
    private final CodeDebugService codeDebug;
    private final WritingPracticeService writingPractice;
    private final SpeakingPracticeService speakingPractice;
    private final LookupService lookups;
    private final LookupSpeechService lookupSpeech;
    private final AiRequestLog log;
    private final ParentMode parentMode;
    private final ParentSettings parentSettings;
    private final PlatformSettings settings;
    private final AiWallets wallets;
    private final ClientIp clientIp;

    AiStudentController(StudentDevices devices, CurrentStudent currentStudent, CurrentTenant tenant, CenterLookup centers, AiPipeline pipeline, HintService hints,
                        PronunciationService pronunciation, CodeDebugService codeDebug, WritingPracticeService writingPractice,
                        SpeakingPracticeService speakingPractice, LookupService lookups, LookupSpeechService lookupSpeech, AiRequestLog log, ParentMode parentMode, ParentSettings parentSettings, PlatformSettings settings,
                        AiWallets wallets, ClientIp clientIp) {
        this.devices = devices;
        this.currentStudent = currentStudent;
        this.tenant = tenant;
        this.centers = centers;
        this.pipeline = pipeline;
        this.hints = hints;
        this.pronunciation = pronunciation;
        this.codeDebug = codeDebug;
        this.writingPractice = writingPractice;
        this.speakingPractice = speakingPractice;
        this.lookups = lookups;
        this.lookupSpeech = lookupSpeech;
        this.log = log;
        this.parentMode = parentMode;
        this.parentSettings = parentSettings;
        this.settings = settings;
        this.wallets = wallets;
        this.clientIp = clientIp;
    }

    /** Nút AI hiện hay ẩn, giá mỗi lượt và số dư. Các trường quyền Buddy cũ luôn trả false/null để tương thích app cũ. */
    @GetMapping("/ai/status")
    AiStatusView status(@RequestParam(required = false) UUID courseId) {
        UUID studentId = currentStudent.requireId();
        centerId();
        // Công tắc tổng đọc MỘT lần: các cờ từng tính năng luôn khớp nó (không có `enabled=true` mà `hintEnabled` lệch vì admin vừa đổi), và bớt hai câu SELECT.
        boolean master = pipeline.enabled();
        boolean buddyOn = master && pipeline.featureOn("BUDDY");
        boolean parentAllowed = parentSettings.rules(studentId).aiEnabled();
        boolean lookupOn = master && parentAllowed && pipeline.featureOn(LookupService.FEATURE);
        boolean freeOn = pipeline.freeTurnsOn();
        int reread = freeOn ? pipeline.dailyLeft(studentId) : 0;
        int pool = pipeline.poolLeft(studentId);
        boolean speakingOn = master && pipeline.featureOn(SpeakingPracticeService.FEATURE);
        return new AiStatusView(master, master && pipeline.featureOn("HINT"), master && pipeline.featureOn("PRONUNCIATION"), parentAllowed, wallets.balance(studentId), settings.getInt("ai.cost_hint"),
                settings.getInt("ai.cost_pronunciation"), settings.getInt("ai.hint_max_steps"), settings.getInt("ai.audio_max_seconds"), PronunciationService.LONG_MAX_SECONDS, master && pipeline.featureOn("CODE_DEBUG"), settings.getInt("ai.cost_code_debug"), settings.getInt("ai.cooldown_seconds"),
                buddyOn, settings.getInt("ai.cost_buddy"), buddyOn && settings.getBoolean("ai.buddy_image_enabled"), settings.getInt("ai.buddy_image_uses"), settings.getInt("ai.buddy_question_max_chars"),
                false, null, null, lookupOn, settings.getInt("ai.lookup_free_daily"), lookupOn ? lookups.usage(studentId).freeLeft() : 0, settings.getInt("ai.cost_lookup"),
                settings.getInt("ai.lookup_daily_cap"), freeOn, settings.getInt("ai.free_daily"), Math.min(reread, pool), reread, pool,
                speakingOn, speakingOn && settings.getBoolean(SpeakingPracticeService.IELTS_TOEIC_SWITCH));
    }

    /** Tra từ hoặc dịch chữ em bôi đen ở trang học (V152). */
    @PostMapping("/ai/lookup")
    AiLookupView lookupText(HttpServletRequest request, @Valid @RequestBody AiLookupBody body) {
        UUID studentId = devices.requireActive(request);
        return lookups.lookup(studentId, centerId(), body, clientIp.of(request));
    }

    /** Nút Nghe của popup tra từ (V157). Trả BYTE audio, không lưu ở đâu. */
    @PostMapping("/ai/lookup/speak")
    ResponseEntity<byte[]> speakLookup(HttpServletRequest request, @Valid @RequestBody AiLookupSpeechBody body) {
        UUID studentId = devices.requireActive(request);
        LookupSpeechService.Speech speech = lookupSpeech.speak(studentId, centerId(), body.text(), body.language(), clientIp.of(request));
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(speech.contentType())).cacheControl(CacheControl.noStore()).header("X-Content-Type-Options", "nosniff").body(speech.bytes());
    }

    /** Gợi ý em đã nhận cho bài tập này, để màn học hiện lại sau khi làm lại bài. */
    @GetMapping("/courses/{courseId}/activities/{activityId}/hints")
    AiHintsGivenView hintsGiven(HttpServletRequest request, @PathVariable UUID courseId, @PathVariable UUID activityId) {
        UUID studentId = devices.requireActive(request);
        return hints.given(studentId, centerId(), courseId, activityId);
    }

    /** Xin gợi ý cho một bài tập em vừa làm sai. */
    @PostMapping("/courses/{courseId}/activities/{activityId}/hints")
    AiHintView hint(HttpServletRequest request, @PathVariable UUID courseId, @PathVariable UUID activityId, @Valid @RequestBody AiHintBody body) {
        UUID studentId = devices.requireActive(request);
        return hints.hint(studentId, centerId(), courseId, activityId, body.requestId(), body.step(), body.acceptedCost(), clientIp.of(request));
    }

    /** AI Code Debugger (B27): giải thích lỗi trong mã của em và chỉ ra dòng lỗi. Không đưa lời giải. */
    @PostMapping("/courses/{courseId}/activities/{activityId}/debug")
    AiCodeDebugView debug(HttpServletRequest request, @PathVariable UUID courseId, @PathVariable UUID activityId, @Valid @RequestBody AiCodeDebugBody body) {
        UUID studentId = devices.requireActive(request);
        return codeDebug.debug(studentId, centerId(), courseId, activityId, body.requestId(), body.code(), body.error(), body.failedTests(), body.acceptedCost(), clientIp.of(request));
    }

    /** Nút "AI chấm bài" của một bài viết luyện tập: có hiện không, giá, số dư và kết quả lần chấm gần nhất. */
    @GetMapping("/courses/{courseId}/activities/{activityId}/writing-grade")
    AiWritingPracticeView writingGradeState(HttpServletRequest request, @PathVariable UUID courseId, @PathVariable UUID activityId) {
        UUID studentId = devices.requireActive(request);
        return writingPractice.view(studentId, centerId(), courseId, activityId);
    }

    /** AI chấm bài em đang viết (chỉ để tham khảo, không ghi vào điểm). */
    @PostMapping("/courses/{courseId}/activities/{activityId}/writing-grade")
    AiWritingPracticeView writingGrade(HttpServletRequest request, @PathVariable UUID courseId, @PathVariable UUID activityId, @Valid @RequestBody AiWritingPracticeRequest body) {
        UUID studentId = devices.requireActive(request);
        return writingPractice.grade(studentId, centerId(), courseId, activityId, body.requestId(), body.text(), body.language(), body.acceptedCost(), clientIp.of(request));
    }

    /** Nút "AI chấm bài nói" của một câu nói tự do: có hiện không, giá, số dư và kết quả lần chấm gần nhất. */
    @GetMapping("/courses/{courseId}/activities/{activityId}/speaking-grade")
    AiSpeakingPracticeView speakingGradeState(HttpServletRequest request, @PathVariable UUID courseId, @PathVariable UUID activityId) {
        UUID studentId = devices.requireActive(request);
        return speakingPractice.view(studentId, centerId(), courseId, activityId);
    }

    /**
     * AI chấm câu em vừa nói (chỉ để tham khảo, không ghi vào điểm; âm thanh không lưu). Multipart chỉ có phần {@code audio}; tham số ở QUERY và đọc tay như {@link #pronunciation},
     * để thân request không bị phân tích trước các cổng quyền và hạn mức.
     */
    @PostMapping("/courses/{courseId}/activities/{activityId}/speaking-grade")
    @Operation(parameters = {
            @Parameter(name = "requestId", in = ParameterIn.QUERY, required = true, description = "Mã do app sinh mỗi lần bấm (uuid)", schema = @Schema(type = "string", format = "uuid")),
            @Parameter(name = "durationMs", in = ParameterIn.QUERY, description = "Độ dài giọng nói app đo", schema = @Schema(type = "integer", format = "int32")),
            @Parameter(name = "language", in = ParameterIn.QUERY, description = "Ngôn ngữ nhận xét: vi (mặc định) hay en"),
            @Parameter(name = "acceptedCost", in = ParameterIn.QUERY, description = "Số Kim cương em đồng ý dùng khi hết lượt miễn phí", schema = @Schema(type = "integer", format = "int32"))})
    AiSpeakingPracticeView speakingGrade(HttpServletRequest request, @PathVariable UUID courseId, @PathVariable UUID activityId) {
        UUID studentId = devices.requireActive(request);
        Map<String, String> query = query(request);
        UUID requestId = uuid(query, "requestId", true);
        return speakingPractice.grade(request, studentId, centerId(), courseId, activityId, requestId, durationMs(query), query.get("language"), acceptedCost(query), clientIp.of(request));
    }

    /** Các câu của bài nói đã có điểm, để app biết câu nào còn được đọc miễn phí. */
    @GetMapping("/courses/{courseId}/activities/{activityId}/speaking-reads")
    AiSpeakingReadsView speakingReads(HttpServletRequest request, @PathVariable UUID courseId, @PathVariable UUID activityId, @RequestParam(required = false) UUID attemptId) {
        UUID studentId = devices.requireActive(request);
        return new AiSpeakingReadsView(pronunciation.reads(studentId, centerId(), courseId, activityId, attemptId));
    }

    /**
     * Chấm phát âm một câu. Thân là multipart chỉ có phần {@code audio} (webm, m4a hoặc wav, tối đa theo {@code ai.audio_max_bytes}). Các tham số nằm ở QUERY và
     * được đọc tay từ query string, KHÔNG khai {@code @RequestParam}: với multipart lazy, Spring phân tích (và ghi ra đĩa tạm) cả thân request ngay khi một tham số
     * được giải quyết, tức trước các cổng quyền và hạn mức (AGENTS.md, mục multipart). File chỉ được lấy trong {@code PronunciationService} sau các cổng.
     */
    @PostMapping("/ai/pronunciation")
    @Operation(parameters = {
            @Parameter(name = "requestId", in = ParameterIn.QUERY, required = true, description = "Mã do app sinh mỗi lần bấm (uuid)", schema = @Schema(type = "string", format = "uuid")),
            @Parameter(name = "courseId", in = ParameterIn.QUERY, required = true, schema = @Schema(type = "string", format = "uuid")),
            @Parameter(name = "activityId", in = ParameterIn.QUERY, required = true, description = "Bài luyện nói", schema = @Schema(type = "string", format = "uuid")),
            @Parameter(name = "itemId", in = ParameterIn.QUERY, required = true, description = "Id câu trong bài luyện nói"),
            @Parameter(name = "examAttemptId", in = ParameterIn.QUERY, description = "Lần thi đang mở, nếu đây là câu Nói của đề thi", schema = @Schema(type = "string", format = "uuid")),
            @Parameter(name = "durationMs", in = ParameterIn.QUERY, description = "Độ dài giọng nói app đo", schema = @Schema(type = "integer", format = "int32")),
            @Parameter(name = "acceptedCost", in = ParameterIn.QUERY, description = "Số Kim cương em đồng ý dùng khi hết lượt miễn phí", schema = @Schema(type = "integer", format = "int32"))})
    AiPronunciationView pronunciation(HttpServletRequest request) {
        UUID studentId = devices.requireActive(request);
        Map<String, String> query = query(request);
        UUID requestId = uuid(query, "requestId", true);
        UUID courseId = uuid(query, "courseId", true);
        UUID activityId = uuid(query, "activityId", true);
        String itemId = query.get("itemId");
        if (itemId == null || !ITEM_ID.matcher(itemId).matches()) {
            throw badParam("itemId");
        }
        UUID examAttemptId = uuid(query, "examAttemptId", false);
        return pronunciation.pronounce(request, studentId, centerId(), requestId, courseId, activityId, itemId, examAttemptId, durationMs(query), acceptedCost(query), clientIp.of(request));
    }

    /** Nhật ký dùng AI của con (mới nhất trước, có cả lượt bị chặn), sau khi phụ huynh mở khoá bằng PIN. */
    @GetMapping("/parent/ai-log")
    PageResponse<AiRequestLog.AiLogEntry> parentAiLog(HttpServletRequest request, @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        UUID studentId = parentMode.requireUnlocked(request);
        return log.history(studentId, centerId(), Paging.of(page, size));
    }

    /** Query string thành map (giá trị đầu tiên của mỗi khoá), không đụng tới {@code getParameter} (sẽ kích hoạt việc phân tích multipart). */
    static Map<String, String> query(HttpServletRequest request) {
        Map<String, String> out = new HashMap<>();
        UriComponentsBuilder.newInstance().query(request.getQueryString()).build().getQueryParams().forEach((key, values) -> {
            String value = values.isEmpty() ? null : values.getFirst();
            if (value != null) {
                // `+` là dấu cách của query string dạng form (URLSearchParams, URLEncoder); UriUtils.decode giữ nguyên `+`, nên đổi trước khi giải mã (`%2B` vẫn ra dấu cộng).
                out.putIfAbsent(UriUtils.decode(key.replace('+', ' '), StandardCharsets.UTF_8), UriUtils.decode(value.replace('+', ' '), StandardCharsets.UTF_8));
            }
        });
        return out;
    }

    private static Integer durationMs(Map<String, String> query) {
        String value = query.get("durationMs");
        if (value == null) {
            return null;
        }
        try {
            return Integer.valueOf(value);
        } catch (NumberFormatException e) {
            throw badParam("durationMs");
        }
    }

    /** {@code acceptedCost} của các lượt multipart, đọc tay từ query như mọi tham số khác. */
    static Integer acceptedCost(Map<String, String> query) {
        String value = query.get("acceptedCost");
        if (value == null) {
            return null;
        }
        try {
            int cost = Integer.parseInt(value);
            if (cost >= 0 && cost <= MAX_ACCEPTED_COST) {
                return cost;
            }
        } catch (NumberFormatException e) {
            // Rơi xuống lỗi tham số.
        }
        throw badParam("acceptedCost");
    }

    static UUID uuid(Map<String, String> query, String name, boolean required) {
        String value = query.get(name);
        if (value == null) {
            if (required) {
                throw badParam(name);
            }
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            throw badParam(name);
        }
    }

    static ApiException badParam(String name) {
        return new ApiException(HttpStatus.BAD_REQUEST, "HTTP_400", "Thiếu hoặc sai tham số " + name + ".");
    }

    private UUID centerId() {
        return centers.findBySlug(tenant.requireCenterSlug())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm."))
                .id();
    }
}
