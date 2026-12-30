package com.moovpark.moovapp.ai.internal;

import com.moovpark.moovapp.shared.text.UiLanguages;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.moovpark.moovapp.content.CourseSubjects;
import com.moovpark.moovapp.content.ProjectTexts;
import com.moovpark.moovapp.content.StudioDrafts;
import com.moovpark.moovapp.content.TalkTasks;
import com.moovpark.moovapp.content.WritingGuide;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.quota.AiRunKind;
import com.moovpark.moovapp.quota.CenterQuotas;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * AI sinh bài cho Studio (B19, V6-04): nhận yêu cầu của giáo viên, ghi một job rồi trả 202; {@link StudioJobProcessor} gọi AI ở nền. Chi phí do Moov trả (không
 * trừ credit trung tâm hay học sinh) nên có hạn mức theo ngày cho mỗi trung tâm và mỗi trung tâm một job chạy một lúc. Trung tâm lấy từ HOST: job của trung tâm khác là 404.
 */
@Service
class StudioJobService {

    /** Năm dạng cũ: dàn bài của môn GENERAL bỏ trống {@code activityTypes} thì dùng tập này (như ai-service mặc định). */
    static final Set<String> DEFAULT_OUTLINE_TYPES = Set.of("MCQ", "FILL_BLANK", "MATCH", "ORDER", "FLASHCARD");

    /**
     * Dạng ai-service dịch được (3/12: thêm CONTENT, PASSAGE, DIALOGUE, NUMERIC, WRITING, SPEAKING; SPEAKING chỉ dịch lời dặn, câu đọc to giữ nguyên). ai-service chỉ đổi CHỮ, không đổi id, cờ
     * đúng hay số mục, nên bản dịch qua được {@code ActivitySkeletons}. Dạng khác (CODE_GRID, CODE_TEXT) chưa có bản dịch: học sinh thấy chữ gốc.
     * K9b (10/12): thêm ba loại dự án BLOCK_STAGE, BLOCK_JR, APP_BUILDER với phạm vi CHỈ HƯỚNG DẪN ({@link ProjectTexts}: đề bài và lời giải thích; dự án mẫu, rubric, id, media KHÔNG bao giờ đi qua AI).
     */
    static final Set<String> TRANSLATE_TYPES = Set.of("MCQ", "FILL_BLANK", "MATCH", "ORDER", "FLASHCARD", "CONTENT", "PASSAGE", "LISTENING", "DIALOGUE", "NUMERIC", "WRITING", "SPEAKING",
            "BLOCK_STAGE", "BLOCK_JR", "APP_BUILDER");

    /** Bài học EXAM chỉ nhận 8 loại này (ai-service PR #43, #131; loại khác trả 400 {@code ACTIVITY_TYPE_NOT_SUPPORTED}). */
    static final Set<String> EXAM_TYPES = Set.of("MCQ", "FILL_BLANK", "NUMERIC", "MATCH", "ORDER", "PASSAGE", "LISTENING", "WRITING");

    /**
     * Loại bài ai-service sinh được: đủ 18 dạng (SPEAKING và TALK mở 27/12, moov-ai-be#17). Dạng mới của {@code ActivityType} phải thêm tay ở đây khi ai-service soạn được. Từ chối sớm để khỏi
     * tạo job vô ích; dạng nào hợp với loại bài học nào xem {@link #allowedFor}.
     */
    static final Set<String> TYPES = Set.of("MCQ", "FILL_BLANK", "MATCH", "ORDER", "FLASHCARD", "CONTENT", "NUMERIC", "PASSAGE", "LISTENING", "DIALOGUE", "WRITING", "SPEAKING", "TALK", "CODE_GRID",
            "CODE_TEXT", "APP_BUILDER", "BLOCK_STAGE", "BLOCK_JR");

    /** Dạng luôn soạn bằng tiếng Anh, dù khoá dạy tiếng gì: máy chấm phát âm và máy chấm nói chỉ chấm tiếng Anh (TALK gửi {@code content_language} khác là 400). */
    private static final Set<String> ENGLISH_ONLY = Set.of("SPEAKING", "TALK");

    /** Dạng không tự chọn sẵn khi giáo viên không nói gì: em chỉ có điểm bài nói khi Moov bật chấm, bài nghe tốn thêm việc đọc âm thanh, bài viết không tự chấm. */
    static final Set<String> OPT_IN_OUTLINE = Set.of("SPEAKING", "TALK", "LISTENING", "WRITING");

    /** Dạng bài AI sinh được khi tạo cả khoá: mọi bài học của khoá AI tạo đều là STANDARD. */
    static final Set<String> COURSE_TYPES = TYPES.stream().filter(t -> allowedFor(t, "STANDARD")).collect(java.util.stream.Collectors.toUnmodifiableSet());

    /** Dạng bài AI sinh được ở bài học loại {@code lessonKind}: EXAM chỉ {@link #EXAM_TYPES}; STANDARD là mọi dạng (bài viết trong bài học thường là luyện tập). */
    static boolean allowedFor(String type, String lessonKind) {
        return TYPES.contains(type) && (!"EXAM".equals(lessonKind) || EXAM_TYPES.contains(type));
    }

    /** Ngôn ngữ của một bài trong job: ngôn ngữ của job, trừ các dạng {@link #ENGLISH_ONLY}. */
    static String contentLanguage(String type, JsonNode params) {
        return ENGLISH_ONLY.contains(type) ? "en" : params.path("contentLanguage").asText("en");
    }

    /**
     * Có nên TỰ đưa dạng này vào khoá không (khung mẫu, lời mời đổi dạng): bài nói tiếng Anh lạc lõng trong khoá dạy bằng tiếng Việt không phải môn ngôn ngữ. Giáo viên tự chọn dạng thì không xét.
     */
    static boolean suitsCourse(String type, String contentLanguage, String subject) {
        return !ENGLISH_ONLY.contains(type) || "en".equals(contentLanguage) || CourseSubjects.LANGUAGE.equals(subject);
    }

    private static final Duration DAY = Duration.ofDays(1);
    /** Thời gian đọc file tối đa của một lượt (trần kỹ thuật, không phải con số nghiệp vụ); file đang đọc dở vẫn được đọc xong. */
    private static final Duration SOURCE_READ_BUDGET = Duration.ofMinutes(5);

    /**
     * Yêu cầu sinh bài. Cần ít nhất một trong {@code topic}, {@code instructions}, {@code sourceText}, {@code sourceUrl}, {@code file}. Nếu có nhiều nguồn chữ
     * thì ghép theo thứ tự file, link, chữ dán.
     *
     * @param types mỗi phần tử là MỘT bài (lặp loại để lấy nhiều bài cùng loại); @param section chỉ cho bài học EXAM
     * @param writingTask dạng đề thi cho các bài WRITING ({@code RUBRIC/TASK_TYPE}, không có hình); null là bài viết thường
     * @param talkTask dạng đề thi cho các bài TALK (cùng kiểu, không có tranh); null là AI tự chọn theo trình độ
     */
    record Command(UUID courseId, UUID lessonId, List<String> types, String topic, String objective, String instructions, String sourceText, String sourceUrl,
                   SourceFile file, String subject, Integer learnerAge, String instructionLanguage, String contentLanguage, Integer points, String section,
                   String writingTask, String talkTask) {
    }

    /** File giáo án giáo viên tải lên: tên và loại do trình duyệt khai, chỉ để ai-service đoán loại khi nội dung không tự nói (TXT, MD, CSV). */
    record SourceFile(Resource content, long size, String name, String contentType) {

        /** File của request: chỉ đọc được trong lúc request còn chạy. */
        static SourceFile of(MultipartFile file) {
            return new SourceFile(file.getResource(), file.getSize(), file.getOriginalFilename(), file.getContentType());
        }
    }

    /** Một bản nháp giáo viên có thể lưu bằng {@code activities/batch}: đã qua {@code ActivityCodec}, CHƯA lưu. */
    record Draft(int index, String type, String title, Integer points, String section, JsonNode content) {
    }

    /**
     * Một bài không tạo được (không có trong {@code drafts}). @param errorCode mã lỗi chung; @param retryable còn bấm "Soạn lại" được ({@link #retry})
     * @param retryTypes các dạng đổi được khi soạn lại ({@link #retryTypes}); rỗng khi không soạn lại được
     * @param errorReason lý do cụ thể của AI ({@link FailureHelp}), null khi không có; @param suggestedTypes các dạng AI gợi ý, đã lọc theo {@code retryTypes}
     * @param suggestedTopics chủ đề tài liệu có dạy: chọn một khi soạn lại, hay điền vào form nếu cả job hỏng
     */
    record Failure(int index, String type, String errorCode, boolean retryable, List<String> retryTypes, String errorReason, List<String> suggestedTypes, List<String> suggestedTopics) {
    }

    /** Giáo viên đổi gì cho các bài sắp soạn lại, theo số thứ tự bài: dạng mới, chủ đề mới (một trong {@code suggestedTopics} của bài), hay soạn không dùng tài liệu. */
    record RetryChanges(Map<Integer, String> types, Map<Integer, String> topics, Set<Integer> dropSource) {
    }

    /**
     * Dạng bài giáo viên đổi được khi soạn lại một bài lỗi (nguồn không hợp với dạng cũ): AI sinh được, đúng môn của khoá, hợp loại bài học. Câu của bài kiểm tra cuối chương (job tạo khoá) phải chấm
     * tự động được nên không có WRITING. Job GENERATE tạo trước khi có tính năng này không ghi {@code params.courseSubject}: không lọc theo môn (như môn GENERAL).
     */
    static List<String> retryTypes(JsonNode params, JsonNode item) {
        // Đề thi (job EXAM) và bài kiểm tra cuối chương: chỉ dạng của đề, không WRITING (dạng này cần chọn dạng đề theo phần).
        boolean chapterExam = params.has("exam") || params.path("lessons").path(item.path("lesson").asInt(-1)).path("exam").asBoolean(false);
        String lessonKind = chapterExam ? "EXAM" : params.path("lessonKind").asText("STANDARD");
        String courseSubject = params.path("courseSubject").asText(null);
        Set<String> subject = CourseSubjects.typesFor(courseSubject);
        String language = params.path("contentLanguage").asText("en");
        return TYPES.stream().filter(t -> allowedFor(t, lessonKind) && subject.contains(t) && !(chapterExam && "WRITING".equals(t)) && suitsCourse(t, language, courseSubject)).sorted().toList();
    }

    /** Dạng đổi được của một bài: bài có tài liệu không nói về chủ đề thì đổi dạng không giúp được nên không mời đổi. */
    static List<String> offeredTypes(JsonNode params, JsonNode item) {
        return FailureHelp.TOPIC_NOT_IN_SOURCE.equals(item.path("errorReason").asText()) ? List.of() : retryTypes(params, item);
    }

    static List<String> strings(JsonNode array) {
        List<String> out = new ArrayList<>();
        array.forEach(node -> out.add(node.asText()));
        return List.copyOf(out);
    }

    /**
     * Một nguồn chỉ đọc được một phần: {@code used} trên {@code total} ký tự được gửi tới AI. @param name tên file hay link; null là chữ giáo viên dán
     * @param skippedPages số trang scan không đọc được (không tính trong {@code total} vì chữ của chúng chưa từng đọc ra)
     * @param partial trang web lớn quá, phần cuối không được tải (nên {@code total} chỉ là phần đã tải)
     */
    record SourceCut(String name, int used, int total, int skippedPages, boolean partial) {
    }

    /** Chữ nguồn đã ghép trong trần (null khi không có nguồn) và những nguồn bị cắt, để báo giáo viên. */
    record Source(String text, List<SourceCut> cuts, List<SourcePart> parts) {
    }

    /** Một nguồn trước khi ghép, các file đứng đầu theo đúng thứ tự tải lên: job đọc lại file kèm ảnh rồi ghép lại ({@link SourceImages}). */
    record SourcePart(String header, String text) {
    }

    /** {@code params.sourceCut} của một job. */
    static List<SourceCut> cuts(JsonNode params) {
        List<SourceCut> cuts = new ArrayList<>();
        for (JsonNode c : params.path("sourceCut")) {
            cuts.add(new SourceCut(c.path("name").isTextual() ? c.path("name").asText() : null, c.path("used").asInt(), c.path("total").asInt(), c.path("skippedPages").asInt(), c.path("partial").asBoolean()));
        }
        return cuts;
    }

    /** @param status PENDING, RUNNING, DONE hay FAILED; @param errorCode chỉ khi FAILED (mọi bài đều hỏng); @param drafts chỉ có khi đã có bài xong;
     * @param saved bản nháp đã lưu vào bài học ({@link #markSaved}): web không cho lưu lần nữa */
    record Job(UUID id, UUID courseId, UUID lessonId, String status, int total, List<Draft> drafts, List<Failure> failed, String errorCode, Instant createdAt,
               Instant finishedAt, List<SourceCut> sourceCut, boolean saved) {
    }

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final PlatformSettings settings;
    private final RateLimiter limiter;
    private final CenterQuotas quotas;
    private final AuditLog audit;
    private final AiGateway gateway;
    private final StudioDrafts drafts;
    private final StudioSources sources;
    private final TransactionTemplate tx;
    private final SourceImages sourceImages;

    StudioJobService(JdbcClient jdbc, ObjectMapper json, PlatformSettings settings, RateLimiter limiter, CenterQuotas quotas, AuditLog audit, AiGateway gateway, StudioDrafts drafts,
                     StudioSources sources, TransactionTemplate tx, SourceImages sourceImages) {
        this.jdbc = jdbc;
        this.json = json;
        this.settings = settings;
        this.limiter = limiter;
        this.quotas = quotas;
        this.audit = audit;
        this.gateway = gateway;
        this.drafts = drafts;
        this.sources = sources;
        this.tx = tx;
        this.sourceImages = sourceImages;
    }

    /**
     * @throws ApiException 503 {@code AI_OFF}; 404 {@code LESSON_NOT_FOUND}; 400 {@code ACTIVITY_TYPE_NOT_SUPPORTED}, {@code INVALID_REQUEST}, {@code FILE_INVALID}, {@code FILE_TYPE_UNSUPPORTED},
     *                      {@code SOURCE_URL_INVALID}, {@code SOURCE_EMPTY}; 409 {@code STUDIO_JOB_IN_PROGRESS}; 429 {@code AI_QUOTA_EXCEEDED}; 502 {@code SOURCE_FETCH_FAILED}, {@code FILE_EXTRACT_FAILED}
     */
    Job request(UUID centerId, UUID staffId, Command command) {
        if (!settings.getBoolean("ai.enabled") || !gateway.canGenerate()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "AI_OFF", "Tính năng AI đang tắt.");
        }
        StudioDrafts.LessonInfo lesson = drafts.lesson(centerId, command.courseId(), command.lessonId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "LESSON_NOT_FOUND", "Không tìm thấy bài học."));
        List<String> types = validTypes(command.types(), lesson.kind(), lesson.subject());
        if (command.section() != null && !"EXAM".equals(lesson.kind())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Phần (section) chỉ dùng cho bài học là đề thi.");
        }
        if (!isBlank(command.writingTask()) && (!types.contains("WRITING") || !writable(command.writingTask()))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Dạng đề viết không hợp lệ: chỉ chọn cho bài viết, và AI chưa soạn được đề có hình.");
        }
        if (!isBlank(command.talkTask()) && (!types.contains("TALK") || !speakable(command.talkTask()))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Dạng đề nói không hợp lệ: chỉ chọn cho bài nói tự do, và AI chưa soạn được đề có tranh.");
        }
        if (isBlank(command.topic()) && isBlank(command.instructions()) && isBlank(command.sourceText()) && isBlank(command.sourceUrl()) && command.file() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Cần chủ đề, hướng dẫn hoặc nguồn (chữ, link, file).");
        }
        // Có job đang chạy thì báo ngay, TRƯỚC hạn mức (như xuất báo cáo): bấm đúp không ăn hạn mức; chỉ mục duy nhất là chốt cuối khi hai yêu cầu đến cùng lúc.
        if (active(centerId)) {
            throw inProgress();
        }
        CenterQuotas.AiRun run = quotas.reserveAiRun(centerId, AiRunKind.LESSON);
        int maxChars = settings.getInt("ai.studio_source_max_chars");
        Source read = readSources(run, command.file() == null ? List.of() : List.of(command.file()), command.sourceUrl(),
                command.sourceText(), maxChars);
        String source = read.text();

        Map<String, Object> params = new LinkedHashMap<>();
        params.put("types", types);
        params.put("lessonKind", lesson.kind());
        params.put("courseSubject", lesson.subject());
        // Môn do giáo viên gõ (nếu có) thắng; không thì lấy theo môn của khoá (V82).
        params.put("subject", command.subject() != null && !command.subject().isBlank() ? trimToNull(command.subject(), 60) : CourseSubjects.aiLabel(lesson.subject()));
        params.put("level", lesson.level());
        params.put("learnerAge", command.learnerAge());
        // Ngôn ngữ bài: giáo viên chọn en hoặc vi; mặc định (auto) là tiếng Anh ở khoá môn tiếng Anh (giáo trình cho người Việt có nhiều chữ Việt), khoá khác theo chữ nguồn, không có chữ thì theo ngôn ngữ giảng dạy của khoá. Nguồn tiếng Việt trong khoá "en" không còn ra bài nửa Anh nửa Việt.
        String content = "en".equals(command.contentLanguage()) || "vi".equals(command.contentLanguage()) ? command.contentLanguage()
                : CourseSubjects.LANGUAGE.equals(lesson.subject()) && isBlank(command.subject()) ? "en"
                : detectLanguage(source == null ? "" : source, lesson.teachingLanguage());
        params.put("contentLanguage", content);
        params.put("instructionLanguage", isBlank(command.instructionLanguage()) ? content : UiLanguages.viOrEn(command.instructionLanguage()));
        params.put("topic", trimToNull(command.topic(), 300));
        params.put("objective", trimToNull(command.objective(), 1000));
        params.put("instructions", trimToNull(command.instructions(), 2000));
        params.put("points", command.points());
        params.put("section", trimToNull(command.section(), 60));
        params.put("sourced", source != null);
        Object images = sourceImages.stash(centerId, command.file() == null ? List.of() : List.of(command.file()), read.parts(), maxChars);
        if (images != null) {
            params.put("imageSources", images);
        }
        if (!isBlank(command.writingTask())) {
            params.put("writingTask", command.writingTask());
        }
        if (!isBlank(command.talkTask())) {
            params.put("talkTask", command.talkTask());
        }
        if (!read.cuts().isEmpty()) {
            params.put("sourceCut", read.cuts());
        }
        ArrayNode items = json.createArrayNode();
        for (int i = 0; i < types.size(); i++) {
            items.add(json.createObjectNode().put("index", i).put("type", types.get(i)).put("status", "PENDING"));
        }
        UUID id;
        try {
            // Giao dịch ngắn chỉ cho INSERT và nhật ký: đọc file hay tải link ở trên là việc chậm, không giữ kết nối DB (AGENTS.md, mục Transaction).
            id = tx.execute(status -> {
                quotas.spend(run);
                UUID created = jdbc.sql("""
                                INSERT INTO ai_studio_jobs (center_id, requested_by, course_id, lesson_id, params, source_text, result, extra_run)
                                VALUES (:center, :staff, :course, :lesson, CAST(:params AS jsonb), :source, CAST(:result AS jsonb), :extra) RETURNING id""")
                        .param("extra", run.extra())
                        .param("center", centerId).param("staff", staffId).param("course", command.courseId()).param("lesson", command.lessonId())
                        .param("params", text(params)).param("source", source).param("result", text(json.createObjectNode().set("items", items)))
                        .query(UUID.class).single();
                // Nhật ký chỉ ghi số liệu, không ghi nội dung nguồn.
                audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "ai.studio_generate", "ai_studio_job", created.toString(),
                        Map.of("lessonId", command.lessonId().toString(), "types", types, "sourceChars", source == null ? 0 : source.length()));
                return created;
            });
        } catch (DuplicateKeyException e) {
            throw inProgress();
        }
        return get(centerId, id);
    }

    /** Dạng đề AI soạn được: nằm trong danh sách chấm được và không có hình (AI không vẽ được tranh của đề). */
    private static boolean writable(String writingTask) {
        AiGateway.ExamTask task = StudioJobProcessor.examTask(writingTask);
        return Boolean.FALSE.equals(WritingGuide.picture(task.rubric(), task.taskType()));
    }

    /** Như {@link #writable}, cho đề nói tự do: cặp của {@code TalkTasks} không dựa trên tranh. */
    private static boolean speakable(String talkTask) {
        AiGateway.ExamTask task = StudioJobProcessor.examTask(talkTask);
        return Boolean.FALSE.equals(TalkTasks.picture(task.rubric(), task.taskType()));
    }

    /**
     * Cho giao diện: có hiện nút "Tạo bằng AI" không, và các trần để form không cho nhập quá. Cùng điều kiện với {@link #request} nên nút hiện thì
     * yêu cầu không bị 503 {@code AI_OFF}.
     *
     * @param examMaxQuestions ngân hàng câu của một đề AI: cả đề nằm trong MỘT bài học, nên không vượt trần bài tập mỗi bài học
     * @param speakingGraded đang bật chấm phát âm; tắt thì AI không tự soạn bài đọc to từ mẫu khoá (em nộp chỉ được 0 điểm)
     */
    record Status(boolean available, int maxItems, int sourceMaxChars, int courseMaxActivities, int examMaxQuestions, boolean speakingGraded) {
    }

    Status status() {
        return new Status(settings.getBoolean("ai.enabled") && gateway.canGenerate(), settings.getInt("ai.studio_max_items"), settings.getInt("ai.studio_source_max_chars"),
                settings.getInt("ai.studio_course_max_activities"), Math.min(settings.getInt("ai.studio_course_max_activities"), settings.getInt("content.max_activities_per_lesson")),
                settings.getBoolean("ai.pronunciation_enabled"));
    }

    @Transactional(readOnly = true)
    Job get(UUID centerId, UUID jobId) {
        return jdbc.sql(SELECT + " WHERE id = :id AND center_id = :center AND kind = 'GENERATE'").param("id", jobId).param("center", centerId).query(this::map).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "JOB_NOT_FOUND", "Không tìm thấy công việc AI."));
    }

    /**
     * Dừng một job AI của trung tâm (mọi loại: sinh bài, dàn bài, tạo cả khoá, dịch khoá) khi giáo viên rời trang hay bấm Dừng. Job đang chờ hay đang chạy thành FAILED với {@code CANCELLED}:
     * worker đang chạy sẽ thấy {@code StudioJobStore.save} cập nhật 0 dòng (không còn RUNNING) và dừng, không gọi AI cho các bài còn lại (chỉ bài đang gọi dở là xong nốt); chỗ "một job một lúc"
     * của trung tâm được trả; chữ nguồn bị xoá. Job đã xong, đã lỗi hay đã dừng thì không đổi gì (gọi lặp vẫn 204). Job của trung tâm khác là 404.
     */
    @Transactional
    void cancel(UUID centerId, UUID jobId) {
        int updated = jdbc.sql("""
                        UPDATE ai_studio_jobs
                           SET error_code = CASE WHEN jsonb_exists(result, 'retrying') THEN NULL ELSE 'CANCELLED' END, last_error = NULL, """ + StudioJobStore.ABANDONED_SET + """

                         WHERE id = :id AND center_id = :center AND status IN ('PENDING', 'RUNNING')""")
                .param("id", jobId).param("center", centerId).update();
        if (updated == 0 && !jdbc.sql("SELECT EXISTS (SELECT 1 FROM ai_studio_jobs WHERE id = :id AND center_id = :center)").param("id", jobId).param("center", centerId).query(Boolean.class).single()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "JOB_NOT_FOUND", "Không tìm thấy công việc AI.");
        }
    }

    /**
     * Sinh lại các bài LỖI của một job sinh bài hay tạo khoá đã xong, giữ nguyên các bài đã soạn: job quay lại hàng đợi, worker chỉ gọi AI cho các bài được chọn. Không tốn lượt (giáo viên chưa nhận được
     * các bài đó) nhưng mỗi bài tối đa {@link StudioJobStore#MAX_ITEM_RETRIES} lần. Dừng giữa chừng thì job về lại DONE ({@link StudioJobStore#RETRYING}).
     *
     * @param only số thứ tự các bài muốn sinh lại; rỗng là mọi bài lỗi
     * @param changes dạng mới cho bài AI không soạn nổi ở dạng cũ ({@link #retryTypes}), chủ đề mới hay bỏ tài liệu; bài không có trong đó giữ như cũ. Đổi KHÔNG đặt lại số lần soạn lại của bài.
     *                Bài {@link FailureHelp#TOPIC_NOT_IN_SOURCE} chỉ được soạn lại khi có chủ đề mới hay bỏ tài liệu: gọi lại y nguyên thì chắc chắn hỏng nữa
     * @throws ApiException 400 {@code ACTIVITY_TYPE_NOT_SUPPORTED}, {@code INVALID_REQUEST} (chủ đề không nằm trong gợi ý của bài); 503 {@code AI_OFF}; 404 {@code JOB_NOT_FOUND}; 409 {@code JOB_NOT_READY}, {@code RETRY_NOT_AVAILABLE} (đã áp dụng, hết lượt, hay nguồn đã xoá), {@code STUDIO_JOB_IN_PROGRESS}
     */
    void retry(UUID centerId, UUID staffId, UUID jobId, Set<Integer> only, RetryChanges changes) {
        if (!status().available()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "AI_OFF", "Tính năng AI đang tắt.");
        }
        record Row(String status, String params, String result, boolean hasSource) {
        }
        try {
            tx.executeWithoutResult(tr -> {
                Row row = jdbc.sql("""
                                SELECT status, params::text AS params, result::text AS result, source_text IS NOT NULL AS has_source FROM ai_studio_jobs
                                 WHERE id = :id AND center_id = :center AND kind IN ('GENERATE', 'COURSE', 'EXAM') FOR UPDATE""")
                        .param("id", jobId).param("center", centerId)
                        .query((rs, i) -> new Row(rs.getString("status"), rs.getString("params"), rs.getString("result"), rs.getBoolean("has_source"))).optional()
                        .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "JOB_NOT_FOUND", "Không tìm thấy công việc AI."));
                if (!"DONE".equals(row.status())) {
                    throw new ApiException(HttpStatus.CONFLICT, "JOB_NOT_READY", "Công việc AI chưa xong.");
                }
                JsonNode params = read(row.params());
                com.fasterxml.jackson.databind.node.ObjectNode result = (com.fasterxml.jackson.databind.node.ObjectNode) read(row.result());
                int picked = 0;
                int retyped = 0;
                int retopiced = 0;
                int unsourced = 0;
                int max = settings.getInt(StudioJobStore.ITEM_RETRIES_SETTING);
                for (JsonNode node : result.path("items")) {
                    com.fasterxml.jackson.databind.node.ObjectNode item = (com.fasterxml.jackson.databind.node.ObjectNode) node;
                    int index = node.path("index").asInt();
                    String topic = changes.topics().get(index);
                    boolean dropSource = changes.dropSource().contains(index);
                    boolean sameAgainIsPointless = FailureHelp.TOPIC_NOT_IN_SOURCE.equals(node.path("errorReason").asText()) && topic == null && !dropSource;
                    if ((only.isEmpty() || only.contains(index)) && !sameAgainIsPointless && StudioJobStore.retryable(row.status(), params, result, row.hasSource(), node, max)) {
                        String type = changes.types().get(index);
                        if (type != null && !type.equals(node.path("type").asText())) {
                            List<String> allowed = retryTypes(params, node);
                            if (!allowed.contains(type)) {
                                throw new ApiException(HttpStatus.BAD_REQUEST, "ACTIVITY_TYPE_NOT_SUPPORTED", "Không đổi được bài này sang dạng đã chọn. Hiện có: " + String.join(", ", allowed) + ".");
                            }
                            item.put("type", type);
                            retyped++;
                        }
                        if (topic != null) {
                            if (!strings(node.path("suggestedTopics")).contains(topic)) {
                                throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Chỉ đổi được sang chủ đề đang được gợi ý cho bài này.");
                            }
                            item.put("topic", topic);
                            retopiced++;
                        }
                        if (dropSource) {
                            item.put("dropSource", true);
                            unsourced++;
                        }
                        StudioJobStore.clearFailure(item);
                        item.put("status", "PENDING");
                        picked++;
                    } else if ("PENDING".equals(item.path("status").asText())) {
                        // Bài còn dở của lượt soạn lại bị dừng: worker làm MỌI bài PENDING, nên bài không được chọn lần này (hay hết lượt) phải thôi là PENDING.
                        item.put("status", "FAILED").put("errorCode", "RETRY_STOPPED");
                    }
                }
                if (picked == 0) {
                    throw new ApiException(HttpStatus.CONFLICT, "RETRY_NOT_AVAILABLE", "Không soạn lại được các bài này nữa: hết lượt soạn lại, đã áp dụng, hoặc tài liệu nguồn đã được xoá.");
                }
                result.put(StudioJobStore.RETRYING, Instant.now().toString());
                jdbc.sql("""
                                UPDATE ai_studio_jobs SET status = 'PENDING', next_attempt_at = now(), finished_at = NULL, error_code = NULL, last_error = NULL, requested_by = :staff,
                                       result = jsonb_set(CAST(:result AS jsonb), '{attemptBase}', to_jsonb(attempts)) WHERE id = :id""")
                        .param("result", result.toString()).param("id", jobId).param("staff", staffId).update(); // người bấm soạn lại là người nhận chuông của lượt này
                audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "ai.studio_retry", "ai_studio_job", jobId.toString(), Map.of("activities", picked, "retyped", retyped, "retopiced", retopiced, "unsourced", unsourced));
            });
        } catch (DuplicateKeyException e) {
            // Chỉ mục "mỗi trung tâm một job một lúc": đang có job khác chạy.
            throw inProgress();
        }
    }

    /**
     * Web báo đã lưu bản nháp của job sinh bài vào bài học: từ đó không soạn lại bài lỗi của job này nữa, vì soạn xong sẽ hiện lại cả các bản nháp đã lưu và lưu lần nữa là nhân đôi bài.
     * Gọi lặp hay job không phải loại sinh bài đã xong thì không đổi gì. Job của trung tâm khác là 404.
     */
    @Transactional
    void markSaved(UUID centerId, UUID jobId) {
        int updated = jdbc.sql("""
                        UPDATE ai_studio_jobs SET result = jsonb_set(result, '{applied}', to_jsonb(coalesce(lesson_id::text, ''))), source_text = NULL
                         WHERE id = :id AND center_id = :center AND kind = 'GENERATE' AND status = 'DONE'""")
                .param("id", jobId).param("center", centerId).update();
        if (updated == 0 && !jdbc.sql("SELECT EXISTS (SELECT 1 FROM ai_studio_jobs WHERE id = :id AND center_id = :center)").param("id", jobId).param("center", centerId).query(Boolean.class).single()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "JOB_NOT_FOUND", "Không tìm thấy công việc AI.");
        }
    }

    /** Các job gần đây của trung tâm, mới nhất trước (tối đa 20). */
    @Transactional(readOnly = true)
    List<Job> list(UUID centerId) {
        return jdbc.sql(SELECT + " WHERE center_id = :center AND kind = 'GENERATE' ORDER BY created_at DESC LIMIT 20").param("center", centerId).query(this::map).list();
    }

    private static final String SELECT = "SELECT id, course_id, lesson_id, status, error_code, params::text AS params, source_text IS NOT NULL AS has_source, result::text AS result, created_at, finished_at FROM ai_studio_jobs";

    private Job map(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        JsonNode result = read(rs.getString("result"));
        JsonNode params = read(rs.getString("params"));
        JsonNode items = result.path("items");
        String jobStatus = rs.getString("status");
        List<Draft> done = new ArrayList<>();
        List<Failure> failed = new ArrayList<>();
        int maxRetries = settings.getInt(StudioJobStore.ITEM_RETRIES_SETTING);
        for (JsonNode item : items) {
            int index = item.path("index").asInt();
            String status = item.path("status").asText();
            if ("DONE".equals(status)) {
                JsonNode a = item.path("activity");
                done.add(new Draft(index, a.path("type").asText(), a.path("title").asText(), a.path("points").isInt() ? a.path("points").asInt() : null,
                        a.path("section").isTextual() ? a.path("section").asText() : null, a.path("content")));
            } else if ("FAILED".equals(status) || "DONE".equals(jobStatus)) {
                boolean retryable = StudioJobStore.retryable(jobStatus, params, result, rs.getBoolean("has_source"), item, maxRetries);
                List<String> offered = retryable ? offeredTypes(params, item) : List.of();
                failed.add(new Failure(index, item.path("type").asText(), StudioJobStore.shownError(item), retryable, offered, item.path("errorReason").asText(null),
                        strings(item.path("suggestedTypes")).stream().filter(offered::contains).toList(),
                        retryable || "FAILED".equals(jobStatus) ? strings(item.path("suggestedTopics")) : List.of()));
            }
        }
        java.sql.Timestamp finished = rs.getTimestamp("finished_at");
        // Bài chưa xong của job còn chạy không phải lỗi: chỉ hiện lỗi khi job đã kết thúc.
        boolean over = finished != null;
        return new Job(rs.getObject("id", UUID.class), rs.getObject("course_id", UUID.class), rs.getObject("lesson_id", UUID.class), jobStatus,
                items.size(), done, over ? failed : List.of(), rs.getString("error_code"), StudioJobStore.startedAt(result, rs.getTimestamp("created_at")), over ? finished.toInstant() : null, cuts(params), result.hasNonNull("applied"));
    }

    /** Trung tâm có job AI soạn bài nào (mọi loại trừ TTS đọc to, K8: job tự chạy sau xuất bản, không chặn giáo viên) đang chờ hay chạy không: mỗi trung tâm một job một lúc. */
    boolean active(UUID centerId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM ai_studio_jobs WHERE center_id = :center AND kind <> 'TTS' AND status IN ('PENDING', 'RUNNING'))").param("center", centerId)
                .query(Boolean.class).single();
    }

    static ApiException inProgress() {
        return new ApiException(HttpStatus.CONFLICT, "STUDIO_JOB_IN_PROGRESS", "Đang có một yêu cầu AI chạy. Đợi nó xong rồi yêu cầu tiếp.");
    }

    private List<String> validTypes(List<String> requested, String lessonKind, String subject) {
        int max = settings.getInt("ai.studio_max_items");
        if (requested == null || requested.isEmpty() || requested.size() > max) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Chọn từ 1 đến " + max + " bài.");
        }
        for (String type : requested) {
            if (!allowedFor(type, lessonKind) || !CourseSubjects.typesFor(subject).contains(type)) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "ACTIVITY_TYPE_NOT_SUPPORTED", "AI chưa sinh loại " + type + " cho bài học " + lessonKind + " của khoá môn " + CourseSubjects.of(subject)
                        + ". Hiện có: " + String.join(", ", TYPES.stream().filter(t -> allowedFor(t, lessonKind) && CourseSubjects.typesFor(subject).contains(t)).sorted().toList()) + ".");
            }
        }
        return List.copyOf(requested);
    }

    /**
     * {@link #joinSources} SAU khi người gọi đã giữ một lượt ({@code run}). Nguồn hỏng thì chưa có job nên trả lại lượt: nhiều file thì một file hỏng rất dễ gặp. Chỉ trả tới trần
     * {@code ai.studio_source_refunds_per_day} mỗi trung tâm; quá trần thì lượt hỏng tính như thường (lượt mua thêm bị trừ), để không ai bắt máy đọc file mãi.
     */
    Source readSources(CenterQuotas.AiRun run, List<SourceFile> files, String url, String text, int maxChars) {
        try {
            return joinSources(files, url, text, maxChars);
        } catch (ApiException e) {
            if (limiter.tryAcquire(RateLimiter.key("ai-studio-source:center", run.centerId().toString()), settings.getInt("ai.studio_source_refunds_per_day"), DAY)) {
                quotas.release(run);
            } else {
                quotas.spend(run);
            }
            throw e;
        }
    }

    /**
     * Đọc các file tải lên của dàn bài và đề thi: TỔNG tới 400MB (trần multipart của api và Caddy tính cả request). Kiểm trước khi nạp byte vào bộ nhớ.
     *
     * @throws ApiException 400 {@code SOURCE_FILES_TOO_LARGE}, {@code FILE_INVALID}
     */
    List<SourceFile> uploads(List<MultipartFile> files) {
        if (files.stream().mapToLong(MultipartFile::getSize).sum() > StudioSources.MAX_FILE_BYTES) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "SOURCE_FILES_TOO_LARGE", "Tổng dung lượng các file tối đa 400MB. Hãy nén PDF (giảm chất lượng ảnh) rồi tải lại.");
        }
        List<SourceFile> out = new ArrayList<>(files.size());
        for (MultipartFile file : files) {
            out.add(SourceFile.of(file));
        }
        return out;
    }

    /**
     * Chữ nguồn theo thứ tự các file, link, chữ dán, trong trần {@code maxChars} ({@link #fitAll}). Từ hai file trở lên mỗi file có một dòng tên để AI biết ranh giới tài liệu. Một file hỏng là từ chối
     * cả lượt, lỗi kèm tên file ({@code details.file}). {@code text} null nếu không có nguồn nào (chỉ chủ đề hay hướng dẫn); nguồn nào chỉ đọc được một phần thì có trong {@code cuts}.
     */
    Source joinSources(List<SourceFile> files, String url, String text, int maxChars) {
        return joinSources(files, url, text, maxChars, SOURCE_READ_BUDGET);
    }

    /** Các file được đọc lần lượt ngay trong request của giáo viên (mỗi file tối đa 3 phút): hết {@code budget} thì không đọc thêm file nào (502 {@code SOURCE_READ_TIMEOUT}), để request không treo nhiều phút. */
    Source joinSources(List<SourceFile> files, String url, String text, int maxChars, Duration budget) {
        List<Part> parts = new ArrayList<>();
        long started = System.nanoTime();
        for (SourceFile file : files) {
            if (!parts.isEmpty() && System.nanoTime() - started >= budget.toNanos()) {
                throw new ApiException(HttpStatus.BAD_GATEWAY, "SOURCE_READ_TIMEOUT", displayName(file) + ": đọc tài liệu quá lâu, hãy bớt file hoặc thử lại sau.", Map.of("file", displayName(file)));
            }
            AiGateway.ExtractedText body;
            try {
                body = readFile(file);
            } catch (ApiException e) {
                throw new ApiException(e.status(), e.code(), displayName(file) + ": " + e.getMessage(), Map.of("file", displayName(file)));
            }
            String header = files.size() > 1 ? "--- " + displayName(file) + " ---\n" : "";
            parts.add(new Part(displayName(file), header, body, false));
        }
        if (!isBlank(url)) {
            // Đọc cả trang rồi mới cắt ở dưới, để biết bỏ mất bao nhiêu.
            StudioSources.Page page = sources.fromUrl(url);
            parts.add(new Part(cut(url.strip(), 200), "", AiGateway.ExtractedText.all(page.text()), page.partial()));
        }
        if (!isBlank(text)) {
            parts.add(new Part(null, "", AiGateway.ExtractedText.all(text.strip()), false));
        }
        if (parts.isEmpty()) {
            return new Source(null, List.of(), List.of());
        }
        List<String> texts = parts.stream().map(part -> part.header() + part.body().text()).toList();
        int[] take = shares(texts, maxChars);
        List<SourceCut> cuts = new ArrayList<>();
        for (int i = 0; i < parts.size(); i++) {
            Part part = parts.get(i);
            int used = Math.max(0, Math.min(take[i] - part.header().length(), part.body().text().length()));
            int total = Math.max(part.body().totalChars(), part.body().text().length());
            if (used < total || part.body().skippedPages() > 0 || part.partial()) {
                cuts.add(new SourceCut(part.name(), used, total, part.body().skippedPages(), part.partial()));
            }
        }
        return new Source(fitAll(texts, maxChars), cuts, parts.stream().map(part -> new SourcePart(part.header(), cut(part.body().text(), maxChars))).toList());
    }

    /** Một nguồn trước khi cắt. {@code name} null là chữ giáo viên dán. */
    private record Part(String name, String header, AiGateway.ExtractedText body, boolean partial) {
    }

    /** Số ký tự mỗi phần được giữ: chia trần công bằng, phần ngắn dùng ít thì phần dư dành cho phần dài. */
    static int[] shares(List<String> parts, int maxChars) {
        int[] take = new int[parts.size()];
        int left = Math.max(0, maxChars - 2 * (parts.size() - 1));
        int remaining = parts.size();
        for (int i : java.util.stream.IntStream.range(0, parts.size()).boxed().sorted(java.util.Comparator.comparingInt(n -> parts.get(n).length())).toList()) {
            take[i] = Math.min(parts.get(i).length(), left / remaining--);
            left -= take[i];
        }
        return take;
    }

    /** Chia trần công bằng ({@link #shares}), nên tài liệu đầu không nuốt hết chỗ của tài liệu sau. Tổng đã vừa trần thì giữ nguyên mọi chữ. */
    static String fitAll(List<String> parts, int maxChars) {
        int[] take = shares(parts, maxChars);
        String joined = java.util.stream.IntStream.range(0, parts.size()).mapToObj(i -> cut(parts.get(i), take[i])).collect(java.util.stream.Collectors.joining("\n\n"));
        return cut(joined, maxChars);
    }

    /** Tên file do trình duyệt khai: bỏ đường dẫn và ký tự điều khiển, cắt ngắn. */
    private static String displayName(SourceFile file) {
        String name = file.name() == null ? "" : file.name().replaceAll("\\p{Cntrl}", " ");
        name = name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\')) + 1).strip();
        if (name.isEmpty()) {
            return "file";
        }
        if (name.length() <= 100) {
            return name;
        }
        // Rút tên dài nhưng giữ đuôi file: ai-service nhận ra dòng tên tài liệu nhờ đuôi.
        int dot = name.lastIndexOf('.');
        String extension = dot > 0 && name.length() - dot <= 10 ? name.substring(dot) : "";
        return cut(name, 100 - extension.length()) + extension;
    }

    /** Chữ của file giáo án, do ai-service đọc (không tốn token). Lỗi của file thành 400 như trước khi việc đọc chuyển sang ai-service; lỗi dịch vụ là 502. */
    private AiGateway.ExtractedText readFile(SourceFile file) {
        if (file.size() == 0 || file.size() > StudioSources.MAX_FILE_BYTES) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "FILE_INVALID", "File phải có dung lượng từ 1 byte tới 400MB.");
        }
        AiGateway.ExtractedText text;
        try {
            text = gateway.extractText(UUID.randomUUID(), file.content(), file.name(), file.contentType());
        } catch (AiGatewayException e) {
            throw switch (e.code()) {
                case "FILE_TYPE_NOT_SUPPORTED" -> new ApiException(HttpStatus.BAD_REQUEST, "FILE_TYPE_UNSUPPORTED",
                        "Chưa đọc được loại file này. Dùng PDF, DOCX, PPTX, XLSX, TXT, MD, CSV hoặc HTML (ảnh và Word, PowerPoint cũ thì lưu lại thành PDF hay DOCX).");
                case "FILE_UNREADABLE", "INVALID_REQUEST" -> new ApiException(HttpStatus.BAD_REQUEST, "FILE_INVALID", "Không đọc được file.");
                // Trần 400MB đã chặn ở trên, nên tới đây là file trên 30MB: ai-service chỉ đọc cỡ đó khi là PDF có chữ.
                case "FILE_TOO_LARGE" -> isPdf(file)
                        ? new ApiException(HttpStatus.BAD_REQUEST, "SOURCE_SCAN_TOO_LARGE", "PDF scan trên 30MB chưa đọc được. Hãy nén PDF (giảm chất lượng ảnh) hoặc tách file xuống dưới 30MB.")
                        : new ApiException(HttpStatus.BAD_REQUEST, "SOURCE_NOT_PDF_TOO_LARGE", "File trên 30MB chỉ nhận PDF. Hãy lưu file thành PDF, hoặc tách thành các file dưới 30MB.");
                case "UPLOAD_TIMEOUT", "EXTRACT_TIMEOUT" -> new ApiException(HttpStatus.BAD_GATEWAY, "SOURCE_READ_TIMEOUT", "Đọc tài liệu quá lâu, hãy tải lại hoặc tách nhỏ file.");
                case "TOO_MANY_PAGES" -> new ApiException(HttpStatus.BAD_REQUEST, "SOURCE_TOO_MANY_PAGES", "PDF scan có quá nhiều trang. Hãy tách file thành các phần nhỏ hơn.");
                case "FILE_NO_TEXT" -> new ApiException(HttpStatus.BAD_REQUEST, "SOURCE_EMPTY", "Không tìm thấy chữ trong nguồn (PDF scan thành ảnh không đọc được).");
                default -> new ApiException(HttpStatus.BAD_GATEWAY, "FILE_EXTRACT_FAILED", "Không đọc được file lúc này, thử lại sau.");
            };
        }
        String clean = text.text().strip();
        if (clean.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "SOURCE_EMPTY", "Không tìm thấy chữ trong nguồn (PDF scan thành ảnh không đọc được).");
        }
        // Khoảng trắng bị strip không phải chữ bị mất: chỉ giữ độ dài gốc khi ai-service đã cắt.
        return new AiGateway.ExtractedText(clean, text.totalChars() > text.text().length() ? text.totalChars() : clean.length(), text.skippedPages());
    }

    /** Theo byte đầu như ai-service, không theo đuôi file. */
    private static boolean isPdf(SourceFile file) {
        try (java.io.InputStream in = file.content().getInputStream()) {
            return new String(in.readNBytes(5), java.nio.charset.StandardCharsets.ISO_8859_1).equals("%PDF-");
        } catch (java.io.IOException e) {
            return false;
        }
    }

    private static String spread(String text) {
        if (text.length() <= 5000) {
            return text;
        }
        StringBuilder out = new StringBuilder(5000);
        for (int i = 0; i < 5; i++) {
            int from = (int) ((long) (text.length() - 1000) * i / 4);
            out.append(text, from, from + 1000);
        }
        return out.toString();
    }

    private static final String VI_LETTERS = "ăâđêôơưáàảãạấầẩẫậắằẳẵặéèẻẽẹếềểễệíìỉĩịóòỏõọốồổỗộớờởỡợúùủũụứừửữựýỳỷỹỵ";

    /**
     * Tiếng Việt khi chữ có từ 10% ký tự chữ cái là chữ Việt có dấu (tiếng Việt thường trên 25%, tiếng Anh gần 0, vài từ mượn như "café" chỉ vài %); ngược lại là en. Không có chữ cái nào để xét thì dùng
     * {@code fallback}. Chỉ xét 5.000 ký tự: đủ để phân biệt và rẻ. Chữ dài hơn thì lấy 5 đoạn rải đều, để khi nối nhiều tài liệu thì tài liệu đầu không quyết định một mình.
     */
    static String detectLanguage(String text, String fallback) {
        // NFC trước: chữ Việt tách dấu (NFD, hay gặp ở file từ macOS, một số PDF) có dấu là ký tự kết hợp, không phải chữ cái, nên không bao giờ khớp VI_LETTERS.
        String sample = java.text.Normalizer.normalize(spread(text), java.text.Normalizer.Form.NFC);
        int letters = 0;
        int vietnamese = 0;
        for (char c : sample.toLowerCase(java.util.Locale.ROOT).toCharArray()) {
            if (Character.isLetter(c)) {
                letters++;
                if (VI_LETTERS.indexOf(c) >= 0) {
                    vietnamese++;
                }
            }
        }
        if (letters < 20) {
            return fallback;
        }
        return vietnamese * 10 >= letters ? "vi" : "en";
    }

    /** Cắt còn tối đa {@code max} ký tự, không tách đôi một ký tự ngoài BMP (emoji, chữ toán). */
    static String cut(String value, int max) {
        if (value.length() <= max) {
            return value;
        }
        return value.substring(0, max > 0 && Character.isHighSurrogate(value.charAt(max - 1)) ? max - 1 : max);
    }

    static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    static String trimToNull(String value, int max) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String t = value.strip();
        return cut(t, max);
    }

    private JsonNode read(String text) {
        try {
            return json.readTree(text);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("result của job AI không phải JSON", e);
        }
    }

    private String text(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
