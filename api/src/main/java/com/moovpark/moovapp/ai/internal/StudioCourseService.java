package com.moovpark.moovapp.ai.internal;

import com.moovpark.moovapp.shared.text.UiLanguages;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.content.CourseOutlines;
import com.moovpark.moovapp.content.CourseSubjects;
import com.moovpark.moovapp.content.CourseTemplates;
import com.moovpark.moovapp.content.StudioDrafts;
import com.moovpark.moovapp.content.WritingGuide;
import com.moovpark.moovapp.content.WritingRubrics;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.quota.AiRunKind;
import com.moovpark.moovapp.quota.CenterQuotas;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * AI tạo cả khoá và dịch khoá cho Studio (B19b). Ba loại job dùng chung bảng, worker và chỉ mục "mỗi trung tâm một job một lúc" với sinh bài ({@link StudioJobService}); chi phí do Moov trả nên có trần riêng
 * ({@code ai.studio_course_jobs_per_day}, {@code ai.studio_course_max_activities}).
 * <ol>
 *   <li>Tạo cả khoá: {@link #requestOutline} (job OUTLINE, MỘT lần gọi AI) → giáo viên sửa dàn bài → {@link #requestContent} (job COURSE, mỗi bài tập một lần gọi) → {@link #apply} dựng khoá nháp.</li>
 *   <li>Dịch khoá: {@link #requestTranslate} (job TRANSLATE: tên khoá, mô tả, chương, bài học theo lượt, rồi mỗi bài một lần gọi) → {@link #apply} ghi bản dịch vào chính khoá đó.</li>
 * </ol>
 * Khoá luôn là NHÁP của chính trung tâm (khoá kho Moov chỉ đọc); giáo viên sửa và xuất bản bằng Studio như khoá tạo tay. Trung tâm lấy từ HOST: job của trung tâm khác là 404.
 */
@Service
class StudioCourseService {


    /**
     * Yêu cầu lập dàn bài. Cần ít nhất một trong {@code topic}, {@code instructions}, {@code sourceText}, {@code sourceUrl}, {@code file}.
     *
     * @param modules, lessonsPerModule, activitiesPerLesson quy mô đều cho mọi chương (cả ba, khi không có {@code moduleSizes})
     * @param moduleSizes quy mô từng chương theo thứ tự; có thì dùng thay ba trường trên ({@code modules}, nếu có, phải bằng số mục)
     * @param activityTypes null hay rỗng là năm dạng cũ (MCQ, FILL_BLANK, MATCH, ORDER, FLASHCARD)
     * @param courseId có thì soạn TIẾP vào khoá này (môn, tên khoá lấy từ khoá; ngôn ngữ và cấp độ cũng vậy khi bỏ trống), null là tạo khoá mới
     * @param moduleId chỉ cùng {@code courseId}: thêm bài học vào chương này (khi đó đúng một chương trong quy mô), null là thêm chương mới
     */
    record OutlineCommand(String subject, String level, Integer learnerAge, String instructionLanguage, String contentLanguage, String topic, String objective, String instructions,
                          String sourceText, String sourceUrl, List<StudioJobService.SourceFile> files, Integer modules, Integer lessonsPerModule, Integer activitiesPerLesson,
                          List<AiGateway.ModuleSize> moduleSizes, List<String> activityTypes, String title, String priorKnowledge, Integer lessonMinutes, UUID courseId, UUID moduleId) {

        /** Quy mô từng chương, đã gộp hai cách gửi. */
        List<AiGateway.ModuleSize> sizes() {
            if (moduleSizes != null && !moduleSizes.isEmpty()) {
                if (modules != null && modules != moduleSizes.size()) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Số chương không khớp với quy mô từng chương.");
                }
                return List.copyOf(moduleSizes);
            }
            if (modules == null || lessonsPerModule == null || activitiesPerLesson == null) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Cần quy mô khoá: số chương, bài học mỗi chương, bài tập mỗi bài học (hoặc quy mô từng chương).");
            }
            return java.util.Collections.nCopies(modules, new AiGateway.ModuleSize(lessonsPerModule, activitiesPerLesson));
        }
    }

    /**
     * Yêu cầu AI tạo trọn một đề thi (Nhóm 12, lát X): ngân hàng câu gấp {@code bankFactor} lần số câu mỗi lần thi, chia theo độ khó, kèm luật thi và luật bốc. Chỉ loại bài chấm tự động.
     *
     * @param perAttempt số câu mỗi lần thi (1 đến 100); @param bankFactor 1 đến 3 (mặc định 2): ngân hàng có {@code perAttempt * bankFactor} câu
     * @param easyPercent, mediumPercent, hardPercent tỉ lệ độ khó (cộng lại 100); null cả ba là 30, 50, 20
     * @param rules null là đề không có luật (thi lại thoải mái); @param minutes giờ làm bài (1 đến 300)
     * @param parts chia đề theo phần (Nghe, Đọc, Viết, Nói...), theo thứ tự làm bài; rỗng là đề không chia phần. Có phần thì {@code perAttempt} và {@code activityTypes} bị bỏ qua: số câu là tổng các phần
     */
    record ExamCommand(UUID courseId, UUID moduleId, String title, Integer learnerAge, String instructionLanguage, String contentLanguage, String level, String topic, String objective, String instructions,
                       String sourceText, String sourceUrl, List<StudioJobService.SourceFile> files, int perAttempt, Integer bankFactor, Integer easyPercent, Integer mediumPercent, Integer hardPercent,
                       List<String> activityTypes, int minutes, StudioDrafts.ExamRulesDraft rules, List<UUID> moduleIds, boolean certificate, List<ExamPart> parts) {
    }

    /**
     * Một phần của đề: {@code questions} câu mỗi lần thi thuộc các loại {@code types}; {@code minutes} là giờ riêng của phần (mọi phần cùng có hoặc cùng không).
     * {@code writingTask} ({@code "<rubric>/<taskType>"}) là dạng đề của câu Viết: có nó thì AI chấm nháp được ngay khi em nộp; bỏ trống thì giáo viên chấm tay.
     */
    record ExamPart(String name, List<String> types, int questions, Integer minutes, String writingTask) {
    }

    /** Mỗi phần có luật bốc cho ba độ khó nên 6 phần là 18 luật, dưới trần 20 của {@code ExamConfigService}. */
    static final int MAX_EXAM_PARTS = 6;

    /** Một bài tập của job cả khoá, KHÔNG kèm nội dung (xem ở khoá đã tạo): {@code module}, {@code lesson} là số thứ tự (từ 0) trong {@code structure}; {@code retryable}: bài lỗi còn sinh lại được ({@link StudioJobService#retry}), đổi được sang một trong {@code retryTypes}. */
    record Item(int index, int module, int lesson, String type, String title, String status, String errorCode, boolean retryable, List<String> retryTypes,
                String errorReason, List<String> suggestedTypes, List<String> suggestedTopics) {
    }

    /**
     * @param kind OUTLINE, COURSE hay TRANSLATE; @param status PENDING, RUNNING, DONE hay FAILED
     * @param outline chỉ job OUTLINE đã xong: dàn bài AI lập ({@code title}, {@code description}, {@code modules[].lessons[].plan[]})
     * @param structure chỉ COURSE và TRANSLATE: tên chương và bài học để nhóm các {@code items}
     * @param total, done, failed số bài tập; {@code done} tính cả bài "giữ nguyên" của job dịch
     * @param courseId khoá nháp đã tạo bằng {@link #apply}, null nếu chưa; @param sourceCourseId chỉ job dịch; @param targetLanguage chỉ job dịch
     * @param titles, titlesDone chỉ job dịch: số ô tên (tên khoá, mô tả, chương, bài học) cần dịch và số ô AI đã dịch
     * @param errorCode chỉ khi FAILED
     * @param lessonId chỉ job EXAM đã áp dụng: bài học đề vừa tạo (cùng {@code courseId} là khoá đích)
     * @param targetCourseId chỉ OUTLINE và COURSE soạn tiếp vào khoá đã có: khoá đó; @param targetModuleId chương nhận bài học, null là thêm chương mới
     */
    record CourseJob(UUID id, String kind, String status, JsonNode outline, JsonNode structure, int total, int done, int failed, List<Item> items, UUID sourceCourseId, String targetLanguage,
                     int titles, int titlesDone, UUID courseId, String errorCode, Instant createdAt, Instant finishedAt, UUID lessonId, UUID targetCourseId, UUID targetModuleId,
                     List<StudioJobService.SourceCut> sourceCut) {
    }

    /**
     * @param activities số bài tập đã tạo; @param skipped bài không tạo được: COURSE bỏ hẳn, TRANSLATE giữ bản gốc chưa dịch
     * @param titles chỉ TRANSLATE: số ô tên đã ghi (chỉ ô còn trống lúc áp dụng)
     */
    record Applied(UUID courseId, int activities, int skipped, int titles, UUID lessonId) {

        Applied(UUID courseId, int activities, int skipped, int titles) {
            this(courseId, activities, skipped, titles, null);
        }
    }

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final PlatformSettings settings;
    private final CenterQuotas quotas;
    private final AuditLog audit;
    private final AiGateway gateway;
    private final StudioDrafts drafts;
    private final StudioJobService jobs;
    private final CourseTemplates templates;
    private final TransactionTemplate tx;
    private final SourceImages sourceImages;

    StudioCourseService(JdbcClient jdbc, ObjectMapper json, PlatformSettings settings, CenterQuotas quotas, AuditLog audit, AiGateway gateway, StudioDrafts drafts, StudioJobService jobs,
                        CourseTemplates templates, TransactionTemplate tx, SourceImages sourceImages) {
        this.sourceImages = sourceImages;
        this.jdbc = jdbc;
        this.json = json;
        this.settings = settings;
        this.quotas = quotas;
        this.audit = audit;
        this.gateway = gateway;
        this.drafts = drafts;
        this.jobs = jobs;
        this.templates = templates;
        this.tx = tx;
    }

    // ── Yêu cầu ───────────────────────────────────────────────────────────────

    /** Trần {@code instructions} của ai-service, cũng là trần ô "Yêu cầu thêm" của form. */
    private static final int MAX_NOTES = 2000;

    /**
     * Tên khoá, điều học sinh đã biết và thời lượng mỗi bài tới AI như lời dặn (ai-service chưa có trường riêng), đặt TRƯỚC lời dặn của giáo viên: lúc sinh bài lời dặn bị cắt ở ĐUÔI khi ghép thêm ghi chú.
     */
    private static String outlineNotes(String title, String priorKnowledge, Integer lessonMinutes, String instructions, boolean english) {
        List<String> lines = new java.util.ArrayList<>();
        if (title != null) {
            lines.add((english ? "Course title: " : "Tên khoá: ") + title);
        }
        if (priorKnowledge != null) {
            lines.add((english ? "Students already know this, do not teach it again: " : "Học sinh đã biết, không dạy lại: ") + priorKnowledge);
        }
        if (lessonMinutes != null) {
            lines.add(english ? "Each lesson lasts about " + lessonMinutes + " minutes; fit the amount of content to that." : "Mỗi bài học khoảng " + lessonMinutes + " phút; chia lượng nội dung cho vừa.");
        }
        if (instructions != null) {
            lines.add(instructions);
        }
        return lines.isEmpty() ? null : String.join("\n", lines);
    }

    /**
     * @throws ApiException 503 {@code AI_OFF}; 400 {@code INVALID_REQUEST}, {@code OUTLINE_TOO_LARGE}, {@code OUTLINE_NOTES_TOO_LONG}, {@code ACTIVITY_TYPE_NOT_SUPPORTED}, {@code FILE_INVALID}, {@code FILE_TYPE_UNSUPPORTED},
     *                      {@code SOURCE_URL_INVALID}, {@code SOURCE_EMPTY}; 409 {@code STUDIO_JOB_IN_PROGRESS}; 429 {@code AI_QUOTA_EXCEEDED}; 502 {@code SOURCE_FETCH_FAILED}, {@code FILE_EXTRACT_FAILED}
     */
    CourseJob requestOutline(UUID centerId, UUID staffId, OutlineCommand c) {
        requireAi();
        List<AiGateway.ModuleSize> sizes = c.sizes();
        int lessons = sizes.stream().mapToInt(AiGateway.ModuleSize::lessons).sum();
        int activities = sizes.stream().mapToInt(m -> m.lessons() * m.activitiesPerLesson()).sum();
        int max = settings.getInt("ai.studio_course_max_activities");
        if (lessons > CourseOutlines.MAX_LESSONS || activities > max) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "OUTLINE_TOO_LARGE", "Một lần tạo khoá tối đa " + CourseOutlines.MAX_LESSONS + " bài học và " + max + " bài tập (đang yêu cầu " + lessons
                    + " bài học, " + activities + " bài tập).");
        }
        StudioDrafts.CourseFrame frame = c.courseId() == null ? null : drafts.frame(centerId, c.courseId());
        if (frame == null && c.moduleId() != null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Chọn chương thì phải chọn khoá.");
        }
        StudioDrafts.FrameModule module = frame == null ? null : requireRoom(frame, c.moduleId(), sizes.stream().map(AiGateway.ModuleSize::lessons).toList(), activities);
        String courseSubject = CourseSubjects.of(frame == null ? c.subject() : frame.subject());
        List<String> types = types(c.activityTypes(), courseSubject);
        if (StudioJobService.isBlank(c.topic()) && StudioJobService.isBlank(c.instructions()) && StudioJobService.isBlank(c.sourceText()) && StudioJobService.isBlank(c.sourceUrl()) && c.files().isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Cần chủ đề, hướng dẫn hoặc nguồn (chữ, link, file).");
        }
        String title = frame == null ? StudioJobService.trimToNull(c.title(), 200) : frame.title();
        // Soạn thêm: "tự động" là theo ngôn ngữ dạy của khoá, không theo nguồn. Khoá mới môn tiếng Anh thì luôn là tiếng Anh: giáo trình cho người Việt có lời dặn và nghĩa từ bằng tiếng Việt.
        String chosen = "en".equals(c.contentLanguage()) || "vi".equals(c.contentLanguage()) ? c.contentLanguage() : frame != null ? frame.teachingLanguage()
                : CourseSubjects.LANGUAGE.equals(courseSubject) ? "en" : null;
        boolean english = "en".equals(!StudioJobService.isBlank(c.instructionLanguage()) ? UiLanguages.viOrEn(c.instructionLanguage()) : chosen);
        String notes = outlineNotes(title, StudioJobService.trimToNull(c.priorKnowledge(), 500), c.lessonMinutes(), StudioJobService.trimToNull(c.instructions(), MAX_NOTES), english);
        // Soạn tiếp thì danh sách bài đã có nằm chung ô instructions của ai-service: chừa cho nó ít nhất EXISTING_MIN ký tự, lời dặn ngắn thì nó được tới EXISTING_CHARS.
        String whole = frame == null ? null : existing(frame, module, english, EXISTING_CHARS);
        int maxNotes = whole == null ? MAX_NOTES : MAX_NOTES - Math.min(whole.length(), EXISTING_MIN) - 1;
        if (notes != null && notes.length() > maxNotes) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "OUTLINE_NOTES_TOO_LONG", "Yêu cầu thêm cùng tên khoá và điều học sinh đã biết tối đa " + maxNotes + " ký tự.", Map.of("max", maxNotes));
        }
        if (jobs.active(centerId)) {
            throw StudioJobService.inProgress();
        }
        // Dàn bài là MỘT lần gọi: tính chung hạn mức sinh bài; hạn mức riêng của cả khoá tính khi sinh bài tập (requestContent).
        CenterQuotas.AiRun run = quotas.reserveAiRun(centerId, AiRunKind.LESSON);
        StudioJobService.Source read = jobs.readSources(run, c.files(), c.sourceUrl(), c.sourceText(), settings.getInt("ai.studio_source_max_chars"));
        String source = read.text();

        Map<String, Object> params = new LinkedHashMap<>();
        // subject là môn của khoá (V82): khoá AI tạo mang môn này, và tên môn bằng chữ đi tới ai-service.
        params.put("courseSubject", courseSubject);
        params.put("subject", CourseSubjects.aiLabel(courseSubject));
        String level = StudioJobService.trimToNull(c.level(), 20);
        params.put("level", level != null || frame == null || frame.levels().isEmpty() ? level : frame.levels().get(0));
        params.put("learnerAge", c.learnerAge());
        String content = chosen != null ? chosen
                : StudioJobService.detectLanguage(source != null ? source : String.join(" ", nonNull(title), nonNull(c.topic()), nonNull(c.instructions())), "en");
        params.put("contentLanguage", content);
        params.put("instructionLanguage", StudioJobService.isBlank(c.instructionLanguage()) ? content : UiLanguages.viOrEn(c.instructionLanguage()));
        params.put("topic", StudioJobService.trimToNull(c.topic(), 300));
        params.put("objective", StudioJobService.trimToNull(c.objective(), 1000));
        params.put("courseTitle", title);
        params.put("instructions", notes);
        if (!read.cuts().isEmpty()) {
            params.put("sourceCut", read.cuts());
        }
        params.put("moduleSizes", sizes);
        params.put("activityTypes", types);
        Object images = sourceImages.stash(centerId, c.files(), read.parts(), settings.getInt("ai.studio_source_max_chars"));
        if (images != null) {
            params.put("imageSources", images);
        }
        if (frame != null) {
            params.put("existing", existing(frame, module, english, Math.min(EXISTING_CHARS, MAX_NOTES - (notes == null ? 0 : notes.length() + 1))));
            Map<String, Object> target = new LinkedHashMap<>();
            target.put("courseId", c.courseId());
            target.put("moduleId", module == null ? null : module.id());
            target.put("moduleTitle", module == null ? null : module.title());
            params.put("target", target);
        }
        UUID id = insert(run, staffId, "OUTLINE", c.courseId(), params, source, json.createObjectNode(), "ai.studio_outline",
                Map.of("modules", sizes.size(), "lessons", lessons, "activities", activities, "sourceChars", source == null ? 0 : source.length()));
        return get(centerId, id);
    }

    /** Độ dài nhiều nhất của danh sách chương đã có khi soạn tiếp vào một khoá, và phần luôn chừa cho nó trong {@link #MAX_NOTES} dù lời dặn dài. */
    static final int EXISTING_CHARS = 800;
    static final int EXISTING_MIN = 400;

    /**
     * Chương và bài học đã có, để AI soạn phần TIẾP THEO mà không dạy lại, dài không quá {@code max}. Thêm vào một chương thì chương đó đứng đầu và giữ đủ tên bài (dài quá thì cắt đều từng tên, không dưới 16 ký tự để còn đọc được, vẫn không
     * vừa thì bỏ các bài ĐẦU), vì đó là chỗ dễ viết trùng nhất; các chương khác lấy phần còn lại, giữ các chương CUỐI (gần phần sắp soạn nhất). Null nếu khoá chưa có chương nào.
     */
    static String existing(StudioDrafts.CourseFrame frame, StudioDrafts.FrameModule target, boolean english, int max) {
        if (frame.modules().isEmpty()) {
            return null;
        }
        String head = target == null ? (english ? "This continues an existing course. Write only the NEXT chapters, do not repeat these: " : "Đây là phần tiếp theo của khoá đã có. Chỉ soạn chương MỚI, không lặp lại: ")
                : english ? "Add more lessons to the chapter \"" + StudioJobService.cut(target.title(), 100) + "\", do not repeat what the course has: "
                : "Soạn thêm bài học cho chương \"" + StudioJobService.cut(target.title(), 100) + "\", không lặp lại những gì khoá đã có: ";
        int room = max - head.length();
        String first = "";
        if (target != null) {
            first = describe(target.title(), target.lessons());
            if (first.length() > room && !target.lessons().isEmpty()) {
                int each = Math.max(16, (room - StudioJobService.cut(target.title(), 100).length() - 3) / target.lessons().size() - 2);
                List<String> names = target.lessons().stream().map(l -> StudioJobService.cut(l, each)).toList();
                List<String> shown = names;
                for (int skipped = 1; skipped < names.size() && describe(StudioJobService.cut(target.title(), 100), shown).length() > room; skipped++) {
                    shown = java.util.stream.Stream.concat(java.util.stream.Stream.of("…"), names.subList(skipped, names.size()).stream()).toList();
                }
                first = describe(StudioJobService.cut(target.title(), 100), shown);
            }
            first = StudioJobService.cut(first, room);
        }
        String rest = frame.modules().stream().filter(m -> target == null || !m.id().equals(target.id())).map(m -> describe(m.title(), m.lessons())).collect(java.util.stream.Collectors.joining(" | "));
        String separator = first.isEmpty() || rest.isEmpty() ? "" : " | ";
        int left = room - first.length() - separator.length();
        if (rest.length() > left) {
            int from = rest.length() - left + 1;
            // Không cắt đôi một ký tự ngoài BMP (emoji trong tên bài).
            rest = left < 20 ? "" : "…" + rest.substring(Character.isLowSurrogate(rest.charAt(from)) ? from + 1 : from);
        }
        return head + first + (rest.isEmpty() ? "" : separator + rest);
    }

    private static String describe(String title, List<String> lessons) {
        return lessons.isEmpty() ? title : title + " (" + String.join("; ", lessons) + ")";
    }

    /**
     * Khoá đích còn chỗ cho phần sắp soạn không: từ chối TRƯỚC khi tốn tiền AI, cùng các trần mà {@link #apply} sẽ gặp.
     *
     * @param lessons số bài học của từng chương sắp soạn
     * @return chương đích, null nếu thêm chương mới
     * @throws ApiException 404 {@code MODULE_NOT_FOUND}; 400 {@code INVALID_REQUEST}; 409 {@code MODULE_LIMIT}, {@code LESSON_LIMIT}, {@code COURSE_ACTIVITY_LIMIT}
     */
    private StudioDrafts.FrameModule requireRoom(StudioDrafts.CourseFrame frame, UUID moduleId, List<Integer> lessons, int activities) {
        StudioDrafts.FrameModule module = null;
        if (moduleId != null) {
            module = frame.modules().stream().filter(m -> m.id().equals(moduleId)).findFirst()
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "MODULE_NOT_FOUND", "Không tìm thấy chương."));
            if (lessons.size() != 1) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Thêm vào một chương có sẵn thì chỉ soạn một chương.");
            }
        } else if (frame.modules().size() + lessons.size() > settings.getInt("content.max_modules_per_course")) {
            throw new ApiException(HttpStatus.CONFLICT, "MODULE_LIMIT", "Mỗi khoá tối đa " + settings.getInt("content.max_modules_per_course") + " chương.");
        }
        int before = module == null ? 0 : module.lessons().size();
        int maxLessons = settings.getInt("content.max_lessons_per_module");
        if (lessons.stream().anyMatch(n -> before + n > maxLessons)) {
            throw new ApiException(HttpStatus.CONFLICT, "LESSON_LIMIT", "Mỗi chương tối đa " + maxLessons + " bài học.");
        }
        int perCourse = settings.getInt("content.max_lessons_per_course");
        int inCourse = frame.modules().stream().mapToInt(m -> m.lessons().size()).sum();
        if (inCourse + lessons.stream().mapToInt(Integer::intValue).sum() > perCourse) {
            throw new ApiException(HttpStatus.CONFLICT, "COURSE_LESSON_LIMIT", "Mỗi khoá tối đa " + perCourse + " bài học (khoá đang có " + inCourse + ").");
        }
        int maxActivities = settings.getInt("content.max_activities_per_course");
        if (frame.activityCount() + activities > maxActivities) {
            throw new ApiException(HttpStatus.CONFLICT, "COURSE_ACTIVITY_LIMIT", "Mỗi khoá tối đa " + maxActivities + " bài tập (khoá đang có " + frame.activityCount() + ").");
        }
        return module;
    }

    /**
     * Sinh bài tập cho dàn bài đã sửa. Mỗi dàn bài dùng được MỘT lần (chữ nguồn chuyển sang job mới và xoá khỏi job dàn bài); muốn làm lại thì lập dàn bài mới.
     *
     * @param outlineJobId job OUTLINE đã xong; @param edited dàn bài giáo viên đã sửa (cùng hình dạng {@link CourseJob#outline})
     * @throws ApiException 404 {@code JOB_NOT_FOUND}; 409 {@code JOB_NOT_READY} (dàn bài chưa xong), {@code OUTLINE_USED}, {@code STUDIO_JOB_IN_PROGRESS}; 400 {@code OUTLINE_INVALID},
     *                      {@code OUTLINE_TOO_LARGE}, {@code ACTIVITY_TYPE_NOT_SUPPORTED}; 429 {@code AI_QUOTA_EXCEEDED}; 503 {@code AI_OFF}
     */
    CourseJob requestContent(UUID centerId, UUID staffId, UUID outlineJobId, JsonNode edited, Integer chapterExamQuestions) {
        requireAi();
        record Row(String status, String params, String source) {
        }
        Row row = jdbc.sql("SELECT status, params::text AS params, source_text FROM ai_studio_jobs WHERE id = :id AND center_id = :center AND kind = 'OUTLINE'")
                .param("id", outlineJobId).param("center", centerId).query((rs, i) -> new Row(rs.getString("status"), rs.getString("params"), rs.getString("source_text"))).optional()
                .orElseThrow(StudioCourseService::notFound);
        JsonNode p = read(row.params());
        if (!"DONE".equals(row.status())) {
            throw new ApiException(HttpStatus.CONFLICT, "JOB_NOT_READY", "Dàn bài chưa xong.");
        }
        if (p.path("used").asBoolean(false)) {
            throw new ApiException(HttpStatus.CONFLICT, "OUTLINE_USED", "Dàn bài này đã dùng để tạo khoá. Hãy lập dàn bài mới.");
        }
        Set<String> allowed = new TreeSet<>();
        p.path("activityTypes").forEach(t -> allowed.add(t.asText()));
        ObjectNode outline;
        try {
            outline = CourseOutlines.normalize(json, edited, allowed, settings.getInt("ai.studio_course_max_activities"));
        } catch (CourseOutlines.Invalid e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, e.code(), e.getMessage());
        }
        if (jobs.active(centerId)) {
            throw StudioJobService.inProgress();
        }
        JsonNode target = p.path("target");
        UUID targetCourse = target.isObject() ? UUID.fromString(target.path("courseId").asText()) : null;
        // Tên bài học đang có ở chương đích: bài kiểm tra cuối chương mới không được trùng tên bài cũ.
        List<String> taken = List.of();
        if (targetCourse != null) {
            // Kiểm lại với dàn bài đã sửa (kèm bài kiểm tra cuối chương) và khoá lúc này: giáo viên có thể đã thêm chương, lưu trữ khoá hay xoá chương đích.
            int perModule = chapterExamQuestions == null ? 0 : 1;
            List<Integer> lessonCounts = new ArrayList<>();
            int planned = 0;
            for (JsonNode module : outline.path("modules")) {
                lessonCounts.add(module.path("lessons").size() + perModule);
                planned += perModule * (chapterExamQuestions == null ? 0 : chapterExamQuestions);
                for (JsonNode lesson : module.path("lessons")) {
                    planned += lesson.path("plan").size();
                }
            }
            StudioDrafts.FrameModule into = requireRoom(drafts.frame(centerId, targetCourse), target.hasNonNull("moduleId") ? UUID.fromString(target.path("moduleId").asText()) : null, lessonCounts, planned);
            taken = into == null ? taken : into.lessons();
        }
        CenterQuotas.AiRun run = quotas.reserveAiRun(centerId, AiRunKind.COURSE);

        String courseSubject = p.path("courseSubject").asText(CourseSubjects.GENERAL);
        ChapterExam chapter = null;
        if (chapterExamQuestions != null) {
            if (chapterExamQuestions < 1 || chapterExamQuestions > 20) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Bài kiểm tra cuối chương có từ 1 đến 20 câu.");
            }
            int maxLessons = settings.getInt("content.max_lessons_per_module");
            for (JsonNode module : outline.path("modules")) {
                if (module.path("lessons").size() + 1 > maxLessons) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "LESSON_LIMIT", "Chương \"" + module.path("title").asText() + "\" đã đủ " + maxLessons + " bài học nên không thêm được bài kiểm tra cuối chương.");
                }
            }
            chapter = new ChapterExam(chapterExamQuestions, chapterExamTypes(allowed, courseSubject), Math.min(300, Math.max(5, chapterExamQuestions * 2)), "vi".equals(p.path("contentLanguage").asText()));
        }
        Plan plan = plan(outline, chapter);
        if (plan.total() > settings.getInt("ai.studio_course_max_activities")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "OUTLINE_TOO_LARGE", "Cả khoá có " + plan.total() + " bài tập kể cả bài kiểm tra cuối chương, vượt trần " + settings.getInt("ai.studio_course_max_activities") + " mỗi lượt.");
        }
        ArrayNode items = plan.items();
        ArrayNode lessons = plan.lessons();
        ObjectNode params = json.createObjectNode();
        for (String key : List.of("subject", "courseSubject", "level", "learnerAge", "instructionLanguage", "contentLanguage", "instructions")) {
            params.set(key, p.path(key));
        }
        params.set("outline", outline);
        params.set("lessons", lessons);
        params.put("sourced", row.source() != null);
        if (p.has("media")) {
            params.set("media", p.path("media"));
        }
        // Lời báo nguồn bị cắt đi theo sang job sinh bài: giáo viên mở lại job này vẫn thấy.
        if (p.has("sourceCut")) {
            params.set("sourceCut", p.path("sourceCut"));
        }
        if (targetCourse != null) {
            params.set("target", target);
        }
        if (chapter != null) {
            ObjectNode info = params.putObject("chapterExam");
            info.put("questions", chapter.questions()).put("minutes", chapter.minutes());
            ArrayNode titles = info.putArray("titles");
            for (JsonNode m : outline.path("modules")) {
                titles.add(chapterExamTitle(m.path("title").asText(), chapter.vi(), taken));
            }
        }
        int total = plan.total();
        UUID id;
        try {
            id = tx.execute(status -> {
                // Câu chiếm: hai lần bấm đồng thời chỉ một bên đánh dấu được dàn bài.
                int marked = jdbc.sql("UPDATE ai_studio_jobs SET params = params || '{\"used\": true}'::jsonb, source_text = NULL WHERE id = :id AND center_id = :center AND params->'used' IS NULL")
                        .param("id", outlineJobId).param("center", centerId).update();
                if (marked == 0) {
                    throw new ApiException(HttpStatus.CONFLICT, "OUTLINE_USED", "Dàn bài này đã dùng để tạo khoá. Hãy lập dàn bài mới.");
                }
                return insertRow(run, staffId, "COURSE", targetCourse, params, row.source(), json.createObjectNode().set("items", items), "ai.studio_course_generate",
                        Map.of("outlineJobId", outlineJobId.toString(), "activities", total));
            });
        } catch (DuplicateKeyException e) {
            throw StudioJobService.inProgress();
        }
        return get(centerId, id);
    }

    /** Danh sách bài tập (để worker sinh từng bài) và thông tin từng bài học, dựng từ dàn bài đã kiểm. */
    private record Plan(ArrayNode items, ArrayNode lessons, int total) {
    }

    /** Bài kiểm tra cuối chương của khoá AI tạo: {@code types} là loại câu chấm tự động được; {@code vi} chọn ngôn ngữ của tên bài. */
    private record ChapterExam(int questions, List<String> types, int minutes, boolean vi) {
    }

    private static String chapterExamTitle(String module, boolean vi, List<String> taken) {
        String title = StudioJobService.cut((vi ? "Kiểm tra cuối chương: " : "Chapter check: ") + module, 200);
        String unique = title;
        for (int n = 2; taken.contains(unique); n++) {
            unique = StudioJobService.cut(title, 190) + " (" + n + ")";
        }
        return unique;
    }

    /** Loại câu của bài kiểm tra cuối chương: dạng dàn bài đã chọn mà đề thi chấm tự động được; không còn dạng nào thì dùng mọi dạng của môn. */
    private List<String> chapterExamTypes(Set<String> outlineTypes, String subject) {
        List<String> picked = examTypes(null, subject).stream().filter(outlineTypes::contains).toList();
        return picked.isEmpty() ? examTypes(null, subject) : picked;
    }

    private Plan plan(ObjectNode outline, ChapterExam chapter) {
        ArrayNode items = json.createArrayNode();
        ArrayNode lessons = json.createArrayNode();
        int index = 0;
        int lessonIndex = 0;
        for (int m = 0; m < outline.path("modules").size(); m++) {
            int slot = 0;
            List<String> titles = new ArrayList<>();
            for (JsonNode lesson : outline.path("modules").get(m).path("lessons")) {
                titles.add(lesson.path("title").asText());
                ObjectNode lessonInfo = lessons.addObject().put("module", m);
                lessonInfo.set("objective", lesson.path("objective"));
                if (lesson.path("source_range").isObject()) {
                    lessonInfo.set("source_range", lesson.path("source_range"));
                }
                for (JsonNode entry : lesson.path("plan")) {
                    // lesson: số thứ tự bài học trong CẢ dàn bài (worker chia nguồn theo nó); slot: số thứ tự trong chương (giao diện nhóm theo nó).
                    items.addObject().put("index", index++).put("module", m).put("lesson", lessonIndex).put("slot", slot).put("type", entry.path("type").asText())
                            .put("topic", entry.path("topic").asText()).put("status", "PENDING");
                }
                lessonIndex++;
                slot++;
            }
            if (chapter != null) {
                // Bài kiểm tra cuối chương: câu hỏi ôn cả chương (tên các bài học là chủ đề), loại câu xoay vòng.
                String moduleTitle = outline.path("modules").get(m).path("title").asText();
                String review = "Review of the whole chapter \"" + moduleTitle + "\": " + String.join("; ", titles);
                lessons.addObject().put("module", m).put("exam", true).put("objective", review.length() > 1000 ? review.substring(0, 1000) : review);
                for (int q = 0; q < chapter.questions(); q++) {
                    items.addObject().put("index", index++).put("module", m).put("lesson", lessonIndex).put("slot", slot).put("type", chapter.types().get(q % chapter.types().size()))
                            .put("topic", review.length() > 300 ? review.substring(0, 300) : review).put("status", "PENDING");
                }
                lessonIndex++;
            }
        }
        return new Plan(items, lessons, index);
    }

    /**
     * "Nhờ AI điền theo mẫu" (C2): tạo thẳng job COURSE từ khung của một mẫu đã xuất bản (hoặc khung giáo viên đã sửa), không cần job OUTLINE và không có chữ nguồn. Giữ đủ cổng của
     * {@link #requestContent}: AI bật, một job một lúc, {@code ai.studio_course_jobs_per_day}, {@code ai.studio_course_max_activities}. AI sinh được mọi dạng ({@link StudioJobService#COURSE_TYPES}):
     * gợi ý ngoài môn, hay bài nói tiếng Anh trong mẫu dạy bằng tiếng Việt ({@link StudioJobService#suitsCourse}), bị tách ra, KHÔNG sinh, và nằm lại ở khoá nháp làm gợi ý "Làm theo mẫu" cho giáo viên tự soạn. Thế giới, ngôn ngữ dạy và cấp độ lấy từ mẫu.
     *
     * @param edited khung đã sửa (cùng hình với {@code outline} của mẫu), null là dùng khung gốc
     * @throws ApiException 503 {@code AI_OFF}; 404 {@code TEMPLATE_NOT_FOUND}; 400 {@code OUTLINE_INVALID}, {@code OUTLINE_TOO_LARGE}; 409 {@code STUDIO_JOB_IN_PROGRESS}; 429 {@code AI_QUOTA_EXCEEDED}
     */
    CourseJob requestFromTemplate(UUID centerId, UUID staffId, UUID templateId, JsonNode edited) {
        requireAi();
        CourseTemplates.Template template = templates.published(templateId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "TEMPLATE_NOT_FOUND", "Không tìm thấy mẫu khoá học."));
        JsonNode source = edited == null || edited.isNull() ? template.outline() : edited;
        int max = settings.getInt("ai.studio_course_max_activities");
        ObjectNode all;
        try {
            // Làm sạch với mọi loại bài (khung có thể gợi ý cả loại AI không sinh được), rồi tách; tên và mô tả của khoá luôn là của mẫu.
            ObjectNode raw = source.isObject() ? ((ObjectNode) source).deepCopy() : json.createObjectNode();
            raw.put("title", template.title());
            raw.set("description", template.outline().path("description"));
            all = CourseOutlines.normalize(json, raw, CourseOutlines.ALL_TYPES, CourseOutlines.MAX_LESSONS * CourseOutlines.MAX_PER_LEVEL, false);
        } catch (CourseOutlines.Invalid e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, e.code(), e.getMessage());
        }
        // AI chỉ sinh dạng của môn (như dàn bài và sinh từng bài): gợi ý ngoài môn nằm lại ở khoá làm gợi ý "Làm theo mẫu" cho giáo viên tự soạn.
        // Bài đọc to cũng nằm lại khi chưa bật chấm phát âm: giáo viên không chọn gì ở đây, mà em nộp bài không có điểm chấm là 0 điểm.
        boolean speakingGraded = settings.getBoolean("ai.pronunciation_enabled");
        java.util.Set<String> templateTypes = StudioJobService.COURSE_TYPES.stream()
                .filter(t -> speakingGraded || !"SPEAKING".equals(t))
                .filter(t -> CourseSubjects.typesFor(template.subject()).contains(t) && StudioJobService.suitsCourse(t, template.teachingLanguage(), template.subject()))
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        ArrayNode leftovers = json.createArrayNode();
        for (JsonNode module : all.path("modules")) {
            for (JsonNode lesson : module.path("lessons")) {
                ArrayNode keep = json.createArrayNode();
                ArrayNode rest = leftovers.addArray();
                for (JsonNode entry : lesson.path("plan")) {
                    (templateTypes.contains(entry.path("type").asText()) ? keep : rest).add(entry);
                }
                ((ObjectNode) lesson).set("plan", keep);
            }
        }
        ObjectNode outline;
        boolean anyAi = false;
        for (JsonNode module : all.path("modules")) {
            for (JsonNode lesson : module.path("lessons")) {
                anyAi |= !lesson.path("plan").isEmpty();
            }
        }
        if (!anyAi) {
            // Khung chỉ gợi ý loại AI không soạn được cho mẫu này: nói rõ thay vì "cần ít nhất một bài tập".
            throw new ApiException(HttpStatus.BAD_REQUEST, "TEMPLATE_NO_AI_ACTIVITIES", "Mẫu này không có gợi ý bài tập nào AI soạn được.");
        }
        try {
            outline = CourseOutlines.normalize(json, all, templateTypes, max);
        } catch (CourseOutlines.Invalid e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, e.code(), e.getMessage());
        }
        if (jobs.active(centerId)) {
            throw StudioJobService.inProgress();
        }
        CenterQuotas.AiRun run = quotas.reserveAiRun(centerId, AiRunKind.COURSE);

        Plan plan = plan(outline, null);
        ObjectNode params = json.createObjectNode();
        String level = template.levels().isEmpty() ? null : template.levels().get(0);
        params.put("courseSubject", template.subject());
        // Tên môn kèm tên mẫu: AI giữ được chủ đề cụ thể của mẫu (ví dụ "Cambridge Starters").
        String label = CourseSubjects.aiLabel(template.subject());
        String subjectText = label == null ? template.title() : label + ": " + template.title();
        params.put("subject", subjectText.length() > 60 ? subjectText.substring(0, 60) : subjectText);
        if (level != null) {
            params.put("level", level.length() > 20 ? level.substring(0, 20) : level);
        }
        params.put("instructionLanguage", template.teachingLanguage());
        params.put("contentLanguage", template.teachingLanguage());
        params.set("outline", outline);
        params.set("lessons", plan.lessons());
        // Thế giới, cấp độ của mẫu và gợi ý còn lại cho `apply` (fromCourseJob).
        ObjectNode fromTemplate = params.putObject("template");
        fromTemplate.put("id", templateId.toString()).put("world", template.world());
        template.levels().forEach(l -> fromTemplate.withArray("levels").add(l));
        params.set("templatePlans", leftovers);
        params.put("sourced", false);
        UUID id;
        try {
            id = tx.execute(status -> insertRow(run, staffId, "COURSE", null, params, null, json.createObjectNode().set("items", plan.items()), "ai.studio_course_from_template",
                    Map.of("templateId", templateId.toString(), "activities", plan.total())));
        } catch (DuplicateKeyException e) {
            throw StudioJobService.inProgress();
        }
        return get(centerId, id);
    }

    /**
     * Yêu cầu AI tạo trọn một đề thi vào một chương của khoá nháp (Nhóm 12, lát X). Job nền EXAM sinh ngân hàng câu (mỗi câu một lần gọi AI, kèm độ khó), xong thì {@link #apply} dựng bài học đề kèm luật
     * thi và luật bốc. Chi phí do Moov trả nên tính chung hạn mức {@code ai.studio_course_jobs_per_day} và {@code ai.studio_course_max_activities} với tạo cả khoá.
     *
     * @throws ApiException 503 {@code AI_OFF}; 404 {@code COURSE_NOT_FOUND}, {@code MODULE_NOT_FOUND}; 400 {@code INVALID_REQUEST}, {@code EXAM_TOO_LARGE}, {@code ACTIVITY_TYPE_NOT_SUPPORTED},
     *                      {@code EXAM_CONFIG_INVALID}, các lỗi nguồn như sinh bài; 409 {@code STUDIO_JOB_IN_PROGRESS}; 429 {@code AI_QUOTA_EXCEEDED}
     */
    CourseJob requestExam(UUID centerId, UUID staffId, ExamCommand c) {
        requireAi();
        StudioDrafts.SourceCourse course = drafts.course(centerId, c.courseId()).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Không tìm thấy khoá học."));
        // Đề chứng chỉ: mỗi khoá một đề, luôn đặt ở cuối chương cuối và ra đề từ mọi chương có chữ, bất kể client chọn gì.
        if (c.certificate() && drafts.hasCertExam(centerId, c.courseId())) {
            throw new ApiException(HttpStatus.CONFLICT, "CERT_EXAM_EXISTS", "Khoá đã có đề chứng chỉ. Bỏ vai trò của đề cũ hoặc xoá nó trước khi tạo đề mới.");
        }
        UUID moduleId = c.certificate() && !course.modules().isEmpty() ? course.modules().getLast().id() : c.moduleId();
        List<UUID> moduleIds = !c.certificate() ? c.moduleIds()
                : course.modules().stream().filter(m -> !ExamChapterSource.of(m, CourseJobRunner.CHAPTER_SOURCE_MAX).isEmpty()).map(StudioDrafts.SourceModule::id).toList();
        int room = drafts.examRoom(centerId, c.courseId(), moduleId);
        String title = StudioJobService.trimToNull(c.title(), 200);
        List<ExamPart> parts = parts(c.parts(), course.subject());
        boolean timed = !parts.isEmpty() && parts.get(0).minutes() != null;
        int perAttempt = parts.isEmpty() ? c.perAttempt() : parts.stream().mapToInt(ExamPart::questions).sum();
        // Phần có giờ riêng thì giờ cả đề là tổng các phần, như lúc soạn tay.
        int minutes = timed ? parts.stream().mapToInt(ExamPart::minutes).sum() : c.minutes();
        if (title == null || perAttempt < 1 || perAttempt > 100 || minutes < 1 || minutes > 300) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Cần tên đề, số câu mỗi lần thi từ 1 đến 100 và giờ làm bài từ 1 đến 300 phút.");
        }
        int factor = c.bankFactor() == null ? 2 : c.bankFactor();
        if (factor < 1 || factor > 3) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Ngân hàng câu gấp từ 1 đến 3 lần số câu mỗi lần thi.");
        }
        int total = perAttempt * factor;
        // Trần của lượt AI VÀ chỗ còn lại của một bài học trong khoá: ngân hàng quá lớn thì apply sẽ bị từ chối sau khi đã tốn tiền AI.
        int max = Math.min(settings.getInt("ai.studio_course_max_activities"), room);
        if (total > max) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "EXAM_TOO_LARGE", "Một đề tối đa " + max + " câu (ngân hàng đang yêu cầu " + total + " câu): giảm số câu mỗi lần thi hay hệ số.", Map.of("max", max));
        }
        int[] mix = mix(c.easyPercent(), c.mediumPercent(), c.hardPercent());
        // Đề chia phần thì mỗi phần đã mang loại câu riêng.
        List<String> types = parts.isEmpty() ? examTypes(c.activityTypes(), course.subject()) : List.of();
        List<StudioJobService.SourceCut> cuts = new ArrayList<>();
        ArrayNode chapters = chapters(course, moduleIds, cuts);
        if (chapters.isEmpty() && StudioJobService.isBlank(c.topic()) && StudioJobService.isBlank(c.instructions()) && StudioJobService.isBlank(c.sourceText()) && StudioJobService.isBlank(c.sourceUrl())
                && c.files().isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Cần chủ đề, hướng dẫn, nguồn (chữ, link, file) hoặc chọn chương đã có bài.");
        }
        if (c.rules() != null) {
            drafts.validateExamRules(c.rules());
            if ("CORRECT_COUNT".equals(c.rules().passMode()) && c.rules().passCount() != null && c.rules().passCount() > perAttempt) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "EXAM_CONFIG_INVALID", "Số câu đúng để đạt (" + c.rules().passCount() + ") lớn hơn số câu mỗi lần thi (" + perAttempt + ").");
            }
        }
        if (jobs.active(centerId)) {
            throw StudioJobService.inProgress();
        }
        CenterQuotas.AiRun run = quotas.reserveAiRun(centerId, AiRunKind.COURSE);
        StudioJobService.Source read = jobs.readSources(run, c.files(), c.sourceUrl(), c.sourceText(), settings.getInt("ai.studio_source_max_chars"));
        String source = read.text();

        ObjectNode params = json.createObjectNode();
        params.put("courseSubject", course.subject());
        params.put("subject", CourseSubjects.aiLabel(course.subject()));
        String level = StudioJobService.trimToNull(c.level(), 20);
        params.put("level", level != null ? level : course.levels().isEmpty() ? null : course.levels().get(0));
        if (c.learnerAge() != null) {
            params.put("learnerAge", c.learnerAge());
        }
        String content = "en".equals(c.contentLanguage()) || "vi".equals(c.contentLanguage()) ? c.contentLanguage()
                : CourseSubjects.LANGUAGE.equals(course.subject()) ? "en" : course.teachingLanguage();
        params.put("contentLanguage", content);
        params.put("instructionLanguage", StudioJobService.isBlank(c.instructionLanguage()) ? content : UiLanguages.viOrEn(c.instructionLanguage()));
        params.put("topic", StudioJobService.trimToNull(c.topic(), 300));
        params.put("objective", StudioJobService.trimToNull(c.objective(), 1000));
        params.put("instructions", StudioJobService.trimToNull(c.instructions(), 1000));
        params.put("sourced", source != null);
        Object images = sourceImages.stash(centerId, c.files(), read.parts(), settings.getInt("ai.studio_source_max_chars"));
        if (images != null) {
            params.set("imageSources", json.valueToTree(images));
        }
        cuts.addAll(read.cuts());
        if (!cuts.isEmpty()) {
            params.set("sourceCut", json.valueToTree(cuts));
        }
        ObjectNode exam = params.putObject("exam");
        exam.put("certificate", c.certificate()).put("moduleId", moduleId.toString()).put("title", title).put("minutes", minutes).put("perAttempt", perAttempt).put("bankFactor", factor);
        if (c.rules() != null) {
            exam.set("rules", json.valueToTree(c.rules()));
        }
        // Chụp chữ của chương lúc nhận job: giáo viên sửa bài giữa chừng không làm các câu của một ngân hàng lệch nhau.
        if (!chapters.isEmpty()) {
            exam.set("chapters", chapters);
        }
        ArrayNode items = json.createArrayNode();
        if (parts.isEmpty()) {
            planQuestions(exam, items, types, perAttempt, factor, mix, chapters.size(), null);
        } else {
            ArrayNode planned = exam.putArray("parts");
            for (int i = 0; i < parts.size(); i++) {
                ExamPart part = parts.get(i);
                ObjectNode node = planned.addObject().put("name", part.name()).put("questions", part.questions());
                if (timed) {
                    node.put("minutes", part.minutes());
                }
                planQuestions(node, items, part.types(), part.questions(), factor, mix, chapters.size(), i);
                if (part.writingTask() != null) {
                    node.put("writingTask", part.writingTask());
                }
            }
        }
        UUID id;
        try {
            id = tx.execute(status -> insertRow(run, staffId, "EXAM", c.courseId(), params, source, json.createObjectNode().set("items", items), "ai.studio_exam",
                    Map.of("courseId", c.courseId().toString(), "questions", total, "perAttempt", perAttempt, "sourceChars", source == null ? 0 : source.length())));
        } catch (DuplicateKeyException e) {
            throw StudioJobService.inProgress();
        }
        return get(centerId, id);
    }

    /**
     * Xếp kế hoạch câu của cả đề, hay của MỘT phần: ghi số câu mỗi độ khó (ngân hàng và một lần bốc, phần dư dồn vào nhóm vừa) vào {@code plan}, thêm các câu chờ sinh vào {@code items}.
     */
    private void planQuestions(ObjectNode plan, ArrayNode items, List<String> types, int questions, int factor, int[] mix, int chapters, Integer part) {
        ObjectNode draw = plan.putObject("draw");
        ObjectNode bank = plan.putObject("bank");
        int[] drawCounts = split(questions, mix);
        // Phần ít câu: ngân hàng phải là bội của số câu bốc, không thì nhóm độ khó có câu mà không được bốc câu nào sẽ bị bỏ khỏi đề sau khi đã tốn tiền AI.
        int[] bankCounts = part == null ? split(questions * factor, mix) : java.util.Arrays.stream(drawCounts).map(count -> count * factor).toArray();
        for (int i = 0; i < DIFFICULTIES.size(); i++) {
            bank.put(DIFFICULTIES.get(i), bankCounts[i]);
            draw.put(DIFFICULTIES.get(i), drawCounts[i]);
        }
        List<String> order = interleave(bankCounts);
        // Loại câu xoay vòng RIÊNG trong từng độ khó: xoay theo vị trí chung thì hai thứ có thể gắn chặt vào nhau (mỗi nhóm khó chỉ còn một loại câu).
        int[] perDifficulty = new int[DIFFICULTIES.size()];
        // Câu chia theo chương: xoay như loại câu, nhưng lệch thêm một nấc sau mỗi chu kỳ chung (loại, chương), nếu không 2 loại và 2 chương thì chương 1 chỉ có loại 1.
        int cycle = chapters == 0 ? 1 : lcm(types.size(), chapters);
        for (int i = 0; i < order.size(); i++) {
            int d = DIFFICULTIES.indexOf(order.get(i));
            int nth = perDifficulty[d]++;
            ObjectNode item = items.addObject().put("index", items.size() - 1).put("module", 0).put("lesson", 0).put("type", types.get(nth % types.size())).put("difficulty", order.get(i)).put("status", "PENDING");
            if (part != null) {
                item.put("part", part.intValue());
            }
            if (chapters > 0) {
                // Đếm tiếp qua các độ khó: chương nào cũng được số câu bằng nhau (lệch tối đa 1), cả chung lẫn trong từng độ khó.
                int start = java.util.Arrays.stream(bankCounts, 0, d).map(count -> count + count / cycle).sum();
                // Phần sau bắt đầu lệch đi một chương, để đề nhiều phần ít câu không dồn hết vào chương đầu.
                item.put("chapter", (start + nth + nth / cycle + (part == null ? 0 : part)) % chapters);
            }
        }
    }

    /** Kiểm và làm sạch các phần của đề. Ngoài loại chấm tự động, phần nhận WRITING (giáo viên chấm) và SPEAKING (đọc to, máy chấm phát âm) khi môn của khoá có. */
    private List<ExamPart> parts(List<ExamPart> requested, String subject) {
        if (requested == null || requested.isEmpty()) {
            return List.of();
        }
        if (requested.size() > MAX_EXAM_PARTS) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Một đề tối đa " + MAX_EXAM_PARTS + " phần.");
        }
        Set<String> allowed = new TreeSet<>(examTypes(null, subject));
        StudioJobService.TYPES.stream().filter(t -> PART_ONLY_TYPES.contains(t) && CourseSubjects.typesFor(subject).contains(t)).forEach(allowed::add);
        allowed.add("LISTENING");
        allowed.retainAll(CourseSubjects.typesFor(subject));
        Set<String> names = new java.util.HashSet<>();
        List<ExamPart> parts = new ArrayList<>();
        for (ExamPart part : requested) {
            String name = StudioJobService.trimToNull(part.name(), PART_NAME_MAX);
            boolean oneTimed = part.minutes() != null;
            if (name == null || !names.add(name) || part.questions() < 1 || oneTimed != (requested.get(0).minutes() != null) || oneTimed && part.minutes() < 1) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Mỗi phần cần tên riêng và ít nhất 1 câu; giờ riêng thì điền cho mọi phần hoặc bỏ trống hết.");
            }
            List<String> types = part.types() == null ? List.of() : new ArrayList<>(new TreeSet<>(part.types()));
            if (types.isEmpty() || !allowed.containsAll(types)) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "ACTIVITY_TYPE_NOT_SUPPORTED", "Phần \"" + name + "\" cần loại câu trong số: " + String.join(", ", allowed) + ".");
            }
            String task = StudioJobService.trimToNull(part.writingTask(), 81);
            if (task != null && !(types.contains("WRITING") && aiCanWrite(task))) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "ACTIVITY_TYPE_NOT_SUPPORTED", "Phần \"" + name + "\": AI chưa soạn được dạng đề viết này.");
            }
            parts.add(new ExamPart(name, types, part.questions(), part.minutes(), task));
        }
        checkOneScale(parts);
        return parts;
    }

    /** Đề thi AI soạn không có ảnh: chỉ dạng đề không hình. */
    private static boolean aiCanWrite(String task) {
        String[] pair = task.split("/", 2);
        return pair.length == 2 && Boolean.FALSE.equals(WritingGuide.picture(pair[0], pair[1]));
    }

    /**
     * Một đề chỉ có MỘT thang điểm: không trộn dạng đề IELTS, TOEIC, Cambridge. Thang TOEIC điểm thô còn đòi mọi phần có câu viết chọn dạng TOEIC (bài không dạng thì không biết
     * điểm tối đa). Cùng luật với {@code CoursePublishService.checkWritingScales}, chặn ở đây trước khi tốn tiền AI.
     */
    private static void checkOneScale(List<ExamPart> parts) {
        Set<String> scales = parts.stream().filter(p -> p.writingTask() != null).map(p -> WritingRubrics.examScale(p.writingTask().split("/", 2)[0])).collect(java.util.stream.Collectors.toSet());
        boolean unmarked = parts.stream().anyMatch(p -> p.types().contains("WRITING") && p.writingTask() == null);
        if (scales.size() > 1 || (scales.contains("TOEIC_RAW") && unmarked)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "EXAM_WRITING_SCALE_MIXED", "Một đề chỉ dùng một hệ chấm viết: đừng trộn IELTS, TOEIC, Cambridge; đề TOEIC thì mọi phần viết chọn dạng TOEIC.");
        }
    }

    private static final Set<String> PART_ONLY_TYPES = Set.of("WRITING", "SPEAKING");
    private static final int PART_NAME_MAX = 40;

    private static int lcm(int a, int b) {
        return a / java.math.BigInteger.valueOf(a).gcd(java.math.BigInteger.valueOf(b)).intValue() * b;
    }

    /** Các chương được chọn làm nguồn, theo thứ tự trong khoá, chụp chữ để hỏi. Id không thuộc khoá này là 404 (khoá đã lọc theo trung tâm); chương không có chữ là 400 kèm tên chương, không lặng lẽ bỏ; chương dài quá trần thì thêm vào {@code cuts}. */
    private ArrayNode chapters(StudioDrafts.SourceCourse course, List<UUID> moduleIds, List<StudioJobService.SourceCut> cuts) {
        ArrayNode chapters = json.createArrayNode();
        if (moduleIds == null || moduleIds.isEmpty()) {
            return chapters;
        }
        java.util.Set<UUID> wanted = new java.util.HashSet<>(moduleIds);
        if (!course.modules().stream().map(StudioDrafts.SourceModule::id).collect(java.util.stream.Collectors.toSet()).containsAll(wanted)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "MODULE_NOT_FOUND", "Không tìm thấy chương.");
        }
        for (StudioDrafts.SourceModule module : course.modules()) {
            if (wanted.contains(module.id())) {
                String text = ExamChapterSource.of(module, CourseJobRunner.CHAPTER_SOURCE_MAX);
                if (text.isEmpty()) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "CHAPTER_NO_TEXT", "Chương này không có chữ để ra câu hỏi. Bỏ chọn chương đó.", Map.of("chapter", module.title()));
                }
                int total = ExamChapterSource.of(module, Integer.MAX_VALUE).length();
                if (total > text.length()) {
                    cuts.add(new StudioJobService.SourceCut(module.title(), text.length(), total, 0, false));
                }
                chapters.addObject().put("title", module.title()).put("text", text);
            }
        }
        return chapters;
    }

    static final List<String> DIFFICULTIES = List.of("easy", "medium", "hard");

    /** Tỉ lệ độ khó dễ, vừa, khó (cộng lại 100). Cả ba null là 30, 50, 20; chỉ điền một phần hay cộng khác 100 là 400. */
    static int[] mix(Integer easy, Integer medium, Integer hard) {
        if (easy == null && medium == null && hard == null) {
            return new int[]{30, 50, 20};
        }
        if (easy == null || medium == null || hard == null || easy < 0 || medium < 0 || hard < 0 || easy + medium + hard != 100) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Tỉ lệ dễ, vừa, khó phải đủ cả ba và cộng lại bằng 100.");
        }
        return new int[]{easy, medium, hard};
    }

    /** Chia {@code total} câu theo tỉ lệ: nhóm dễ và khó làm tròn, nhóm vừa nhận phần dư (không âm). */
    static int[] split(int total, int[] mix) {
        int easy = (int) Math.round(total * mix[0] / 100.0);
        int hard = (int) Math.round(total * mix[2] / 100.0);
        if (easy + hard > total) {
            hard = total - easy;
        }
        return new int[]{easy, total - easy - hard, hard};
    }

    /** Xếp độ khó xen kẽ theo tỉ lệ (nhóm còn thiếu nhiều nhất đi trước): job làm hỏng giữa chừng vẫn giữ gần đúng tỉ lệ độ khó. */
    static List<String> interleave(int[] counts) {
        int total = counts[0] + counts[1] + counts[2];
        int[] left = counts.clone();
        List<String> order = new ArrayList<>(total);
        for (int i = 0; i < total; i++) {
            int best = -1;
            double bestDeficit = -1;
            for (int d = 0; d < 3; d++) {
                if (left[d] == 0) {
                    continue;
                }
                double deficit = (double) left[d] / (total - i);
                if (deficit > bestDeficit) {
                    bestDeficit = deficit;
                    best = d;
                }
            }
            left[best]--;
            order.add(DIFFICULTIES.get(best));
        }
        return order;
    }

    /**
     * Dạng bài cho đề: AI sinh được cho đề thi ({@link StudioJobService#EXAM_TYPES}) VÀ chấm tự động được (không WRITING) VÀ thuộc môn; bỏ trống là mọi dạng như vậy TRỪ LISTENING:
     * bài nghe còn phải tạo âm thanh (tốn ký tự) mới xuất bản được, nên chỉ soạn khi giáo viên chọn.
     */
    private List<String> examTypes(List<String> requested, String subject) {
        Set<String> allowed = new TreeSet<>();
        StudioJobService.TYPES.stream().filter(t -> StudioJobService.allowedFor(t, "EXAM") && !"WRITING".equals(t) && CourseSubjects.typesFor(subject).contains(t)).forEach(allowed::add);
        List<String> types = requested == null || requested.isEmpty() ? new ArrayList<>(allowed.stream().filter(t -> !"LISTENING".equals(t)).toList()) : new ArrayList<>(new TreeSet<>(requested));
        if (types.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "ACTIVITY_TYPE_NOT_SUPPORTED", "AI chưa sinh được loại câu nào cho đề thi của môn này.");
        }
        for (String type : types) {
            if (!allowed.contains(type)) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "ACTIVITY_TYPE_NOT_SUPPORTED", "AI chưa sinh loại " + type + " cho đề thi. Hiện có: " + String.join(", ", allowed) + ".");
            }
        }
        return types;
    }

    /**
     * @throws ApiException 503 {@code AI_OFF}; 404 {@code COURSE_NOT_FOUND}; 400 {@code SAME_LANGUAGE}, {@code COURSE_EMPTY}, {@code COURSE_TOO_LARGE}; 409 {@code STUDIO_JOB_IN_PROGRESS}; 429 {@code AI_QUOTA_EXCEEDED}
     */
    CourseJob requestTranslate(UUID centerId, UUID staffId, UUID courseId, String targetLanguage) {
        requireAi();
        StudioDrafts.SourceCourse course = drafts.course(centerId, courseId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Không tìm thấy khoá học."));
        if (targetLanguage.equals(course.teachingLanguage())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "SAME_LANGUAGE", "Đây là ngôn ngữ gốc của khoá. Chọn ngôn ngữ khác để thêm.");
        }
        int max = settings.getInt("ai.studio_course_max_activities");
        if (course.activityCount() == 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "COURSE_EMPTY", "Khoá chưa có bài tập nào để dịch.");
        }
        if (course.activityCount() > max) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "COURSE_TOO_LARGE", "Mỗi lần dịch tối đa " + max + " bài tập (khoá có " + course.activityCount() + ").");
        }
        if (jobs.active(centerId)) {
            throw StudioJobService.inProgress();
        }
        CenterQuotas.AiRun run = quotas.reserveAiRun(centerId, AiRunKind.COURSE);

        ArrayNode items = json.createArrayNode();
        ObjectNode tree = json.createObjectNode();
        tree.put("title", course.title());
        tree.put("description", course.description());
        tree.put("world", course.world());
        tree.put("subject", course.subject());
        tree.set("levels", json.valueToTree(course.levels()));
        ArrayNode modules = tree.putArray("modules");
        int index = 0;
        for (int m = 0; m < course.modules().size(); m++) {
            ObjectNode module = modules.addObject().put("title", course.modules().get(m).title());
            ArrayNode lessons = module.putArray("lessons");
            for (StudioDrafts.SourceLesson lesson : course.modules().get(m).lessons()) {
                ObjectNode l = lessons.addObject().put("title", lesson.title()).put("kind", lesson.kind()).put("first", index).put("count", lesson.activities().size());
                if (lesson.timeLimitMinutes() == null) {
                    l.putNull("timeLimitMinutes");
                } else {
                    l.put("timeLimitMinutes", lesson.timeLimitMinutes());
                }
                for (StudioDrafts.SourceActivity a : lesson.activities()) {
                    ObjectNode source = json.createObjectNode().put("type", a.type()).put("title", a.title()).put("hintEnabled", a.hintEnabled());
                    if (a.points() == null) {
                        source.putNull("points");
                    } else {
                        source.put("points", a.points());
                    }
                    source.put("section", a.section());
                    source.set("content", a.content());
                    items.addObject().put("index", index).put("module", m).put("lesson", lessons.size() - 1).put("activityId", a.id().toString()).put("type", a.type()).put("status", "PENDING").set("source", source);
                    index++;
                }
            }
        }
        ObjectNode params = json.createObjectNode().put("targetLanguage", targetLanguage).put("sourceLanguage", course.teachingLanguage());
        // Khoá ngoại ngữ: chữ em học giữ nguyên, chỉ dịch phần hướng dẫn (tên và lời giải thích). Môn khác dịch toàn bộ.
        params.put("scope", CourseSubjects.LANGUAGE.equals(course.subject()) ? "INSTRUCTIONS" : "ALL");
        params.set("tree", tree);
        // Cùng lượt dịch: tên, lời mở đầu và giới thiệu khoá còn trống (ngôn ngữ mới: mọi ô). Ô giáo viên đã dịch tay không gửi AI và không bị ghi đè.
        StudioDrafts.TitleGap gap = drafts.titleGaps(centerId, courseId, targetLanguage);
        ArrayNode titles = params.putArray("titles");
        if (gap.courseTitle() != null) {
            titles.addObject().put("key", "course").put("text", gap.courseTitle()).put("max", 200);
        }
        if (gap.description() != null) {
            titles.addObject().put("key", "description").put("text", gap.description()).put("max", 2000);
        }
        gap.modules().forEach(n -> titles.addObject().put("key", "m:" + n.id()).put("text", n.title()).put("max", 200));
        gap.lessons().forEach(n -> titles.addObject().put("key", "l:" + n.id()).put("text", n.title()).put("max", 200));
        gap.texts().forEach(t -> titles.addObject().put("key", t.key()).put("text", t.text()).put("max", t.max()));
        UUID id;
        try {
            id = tx.execute(status -> {
                UUID created = insertRow(run, staffId, "TRANSLATE", courseId, params, null, json.createObjectNode().set("items", items), "ai.studio_translate",
                        Map.of("courseId", courseId.toString(), "targetLanguage", targetLanguage, "activities", course.activityCount(), "titles", titles.size()));
                return created;
            });
        } catch (DuplicateKeyException e) {
            throw StudioJobService.inProgress();
        }
        return get(centerId, id);
    }

    // ── Đọc ───────────────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    CourseJob get(UUID centerId, UUID jobId) {
        return jdbc.sql("""
                        SELECT id, kind, status, course_id, params::text AS params, result::text AS result, source_text IS NOT NULL AS has_source, error_code, created_at, finished_at
                          FROM ai_studio_jobs WHERE id = :id AND center_id = :center AND kind IN ('OUTLINE', 'COURSE', 'TRANSLATE', 'EXAM')""")
                .param("id", jobId).param("center", centerId).query(this::map).optional().orElseThrow(StudioCourseService::notFound);
    }

    private CourseJob map(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        String kind = rs.getString("kind");
        JsonNode params = read(rs.getString("params"));
        JsonNode result = read(rs.getString("result"));
        java.sql.Timestamp finished = rs.getTimestamp("finished_at");
        boolean over = finished != null;
        String jobStatus = rs.getString("status");
        boolean course = "COURSE".equals(kind) || "EXAM".equals(kind);
        List<Item> items = new ArrayList<>();
        int done = 0;
        int failed = 0;
        int maxRetries = settings.getInt(StudioJobStore.ITEM_RETRIES_SETTING);
        for (JsonNode item : result.path("items")) {
            // Bài còn PENDING trong job tạo khoá ĐÃ XONG: lượt sinh lại bị dừng trước khi tới nó, với giáo viên nó vẫn là bài lỗi.
            String status = course && "DONE".equals(jobStatus) && "PENDING".equals(item.path("status").asText()) ? "FAILED" : item.path("status").asText();
            if ("DONE".equals(status) || "KEPT".equals(status)) {
                done++;
            } else if ("FAILED".equals(status)) {
                failed++;
            }
            JsonNode shown = item.has("activity") ? item.path("activity") : item.path("source");
            String title = shown.path("title").isTextual() ? shown.path("title").asText() : item.path("topic").asText("");
            boolean retryable = course && StudioJobStore.retryable(jobStatus, params, result, rs.getBoolean("has_source"), item, maxRetries);
            boolean shownFailed = over && "FAILED".equals(status);
            List<String> offered = retryable ? StudioJobService.offeredTypes(params, item) : List.of();
            // Bài chưa xong của job còn chạy không phải lỗi: chỉ hiện lỗi khi job đã kết thúc.
            items.add(new Item(item.path("index").asInt(), item.path("module").asInt(), item.path(item.has("slot") ? "slot" : "lesson").asInt(), item.path("type").asText(), title, status,
                    shownFailed ? StudioJobStore.shownError(item) : null, retryable, offered, shownFailed ? item.path("errorReason").asText(null) : null,
                    StudioJobService.strings(item.path("suggestedTypes")).stream().filter(offered::contains).toList(),
                    shownFailed && (retryable || "FAILED".equals(jobStatus)) ? StudioJobService.strings(item.path("suggestedTopics")) : List.of()));
        }
        JsonNode structure = "COURSE".equals(kind) ? withChapterExams(params) : "TRANSLATE".equals(kind) ? params.path("tree") : null;
        JsonNode outline = "OUTLINE".equals(kind) && result.has("outline") ? result.path("outline") : null;
        String applied = result.path("applied").asText(null);
        JsonNode target = params.path("target");
        return new CourseJob(rs.getObject("id", UUID.class), kind, jobStatus, outline, structure, items.size(), done, over ? failed : 0, items,
                "TRANSLATE".equals(kind) ? rs.getObject("course_id", UUID.class) : null, "TRANSLATE".equals(kind) ? params.path("targetLanguage").asText() : null,
                params.path("titles").size(), result.path("titles").size(),
                applied == null ? null : UUID.fromString(applied), rs.getString("error_code"), StudioJobStore.startedAt(result, rs.getTimestamp("created_at")), over ? finished.toInstant() : null,
                result.hasNonNull("appliedLesson") ? UUID.fromString(result.path("appliedLesson").asText()) : null,
                target.hasNonNull("courseId") ? UUID.fromString(target.path("courseId").asText()) : null, target.hasNonNull("moduleId") ? UUID.fromString(target.path("moduleId").asText()) : null, StudioJobService.cuts(params));
    }

    /** Cấu trúc để nhóm các bài theo chương và bài học: dàn bài kèm bài kiểm tra cuối chương (nếu có) ở cuối mỗi chương, khớp số thứ tự ô {@code slot} của các câu. */
    private JsonNode withChapterExams(JsonNode params) {
        JsonNode outline = params.path("outline");
        JsonNode chapter = params.path("chapterExam");
        if (!chapter.isObject() || !outline.isObject()) {
            return outline;
        }
        ObjectNode copy = ((ObjectNode) outline).deepCopy();
        int m = 0;
        for (JsonNode module : copy.path("modules")) {
            ((ArrayNode) module.path("lessons")).addObject().put("title", chapter.path("titles").path(m++).asText());
        }
        return copy;
    }

    // ── Tạo khoá ──────────────────────────────────────────────────────────────

    /**
     * Dựng khoá nháp từ kết quả job COURSE hay TRANSLATE đã xong, MỘT transaction. Gọi lại thì trả đúng khoá đã tạo (không tạo hai khoá).
     *
     * @throws ApiException 404 {@code JOB_NOT_FOUND}; 409 {@code JOB_NOT_READY}; và các lỗi của Studio ({@code CENTER_NOT_EDITABLE}, {@code MODULE_LIMIT}, {@code LESSON_LIMIT}, {@code ACTIVITY_LIMIT}, {@code ACTIVITY_INVALID})
     */
    Applied apply(UUID centerId, UUID staffId, UUID jobId) {
        Applied result = tx.execute(status -> {
            record Row(String kind, String status, String params, String result) {
            }
            Row row = jdbc.sql("SELECT kind, status, params::text AS params, result::text AS result FROM ai_studio_jobs WHERE id = :id AND center_id = :center AND kind IN ('COURSE', 'TRANSLATE', 'EXAM') FOR UPDATE")
                    .param("id", jobId).param("center", centerId).query((rs, i) -> new Row(rs.getString("kind"), rs.getString("status"), rs.getString("params"), rs.getString("result"))).optional()
                    .orElseThrow(StudioCourseService::notFound);
            if (!"DONE".equals(row.status())) {
                throw new ApiException(HttpStatus.CONFLICT, "JOB_NOT_READY", "Công việc AI chưa xong.");
            }
            JsonNode p = read(row.params());
            ObjectNode r = (ObjectNode) read(row.result());
            if (r.hasNonNull("applied")) {
                return new Applied(UUID.fromString(r.path("applied").asText()), r.path("appliedActivities").asInt(), r.path("appliedSkipped").asInt(), r.path("appliedTitles").asInt(),
                        r.hasNonNull("appliedLesson") ? UUID.fromString(r.path("appliedLesson").asText()) : null);
            }
            int[] counts = new int[3];
            UUID courseId;
            if ("EXAM".equals(row.kind())) {
                UUID target = jdbc.sql("SELECT course_id FROM ai_studio_jobs WHERE id = :id").param("id", jobId).query(UUID.class).single();
                StudioDrafts.ExamCreated created = drafts.addExamLesson(centerId, target, UUID.fromString(p.path("exam").path("moduleId").asText()), examDraft(p, r, counts));
                r.put("applied", target.toString()).put("appliedActivities", counts[0]).put("appliedSkipped", counts[1]).put("appliedTitles", 0).put("appliedLesson", created.lessonId().toString());
                jdbc.sql("UPDATE ai_studio_jobs SET result = CAST(:result AS jsonb) WHERE id = :id").param("result", r.toString()).param("id", jobId).update();
                audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "ai.studio_exam_apply", "ai_studio_job", jobId.toString(),
                        Map.of("courseId", target.toString(), "lessonId", created.lessonId().toString(), "activities", counts[0], "skipped", counts[1]));
                return new Applied(target, counts[0], counts[1], 0, created.lessonId());
            }
            if ("TRANSLATE".equals(row.kind())) {
                // Dịch là THÊM ngôn ngữ vào chính khoá (V83), không tạo khoá mới: ghi bản dịch vào khoá nguồn.
                courseId = applyTranslation(centerId, staffId, jobId, p, r, counts);
            } else if (p.path("target").hasNonNull("courseId")) {
                courseId = UUID.fromString(p.path("target").path("courseId").asText());
                drafts.appendModules(centerId, courseId, p.path("target").hasNonNull("moduleId") ? UUID.fromString(p.path("target").path("moduleId").asText()) : null,
                        fromCourseJob(p, r, counts).modules());
            } else {
                courseId = drafts.createCourse(centerId, staffId, fromCourseJob(p, r, counts));
            }
            r.put("applied", courseId.toString()).put("appliedActivities", counts[0]).put("appliedSkipped", counts[1]).put("appliedTitles", counts[2]);
            // Áp dụng rồi thì không sinh lại nữa: chữ nguồn (giữ cho các bài lỗi) hết việc.
            jdbc.sql("UPDATE ai_studio_jobs SET result = CAST(:result AS jsonb), source_text = NULL WHERE id = :id").param("result", r.toString()).param("id", jobId).update();
            audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "ai.studio_course_apply", "ai_studio_job", jobId.toString(),
                    Map.of("kind", row.kind(), "courseId", courseId.toString(), "activities", counts[0], "skipped", counts[1], "titles", counts[2]));
            return new Applied(courseId, counts[0], counts[1], counts[2]);
        });
        return result;
    }

    /**
     * Đề dựng từ ngân hàng câu AI đã sinh xong: mỗi câu mang thẻ độ khó ({@code easy}, {@code medium}, {@code hard}); luật bốc lấy tối đa số câu đã định mỗi nhóm nhưng không quá số câu SINH ĐƯỢC
     * của nhóm (câu lỗi hay trùng bị bỏ), nhóm không có câu nào thì không có luật. Ngân hàng không lớn hơn số câu mỗi lần thi thì khỏi bốc (mỗi lần thi dùng mọi câu).
     */
    private StudioDrafts.ExamDraft examDraft(JsonNode p, JsonNode result, int[] counts) {
        JsonNode exam = p.path("exam");
        JsonNode parts = exam.path("parts");
        // Đề không chia phần là một khối duy nhất; đề chia phần thì mỗi phần một khối, bốc riêng, thẻ mang số phần.
        int blocks = Math.max(1, parts.size());
        List<StudioDrafts.ExamQuestion> kept = new ArrayList<>();
        List<StudioDrafts.ExamSectionDraft> sections = new ArrayList<>();
        Map<String, Integer> draw = new LinkedHashMap<>();
        int skipped = 0;
        int produced = 0;
        for (int block = 0; block < blocks; block++) {
            JsonNode plan = parts.isEmpty() ? exam : parts.path(block);
            String section = parts.isEmpty() ? null : plan.path("name").asText();
            String prefix = parts.isEmpty() ? "" : "p" + block + "-";
            List<StudioDrafts.ExamQuestion> questions = new ArrayList<>();
            Map<String, Integer> available = new LinkedHashMap<>();
            for (JsonNode item : result.path("items")) {
                if (item.path("part").asInt(0) != block) {
                    continue;
                }
                if ("DONE".equals(item.path("status").asText())) {
                    String difficulty = item.path("difficulty").asText();
                    StudioDrafts.ActivityDraft question = activity(item.path("activity"), false);
                    if (section != null) {
                        question = new StudioDrafts.ActivityDraft(question.type(), question.title(), question.points(), section, question.hintEnabled(), question.content());
                    }
                    questions.add(new StudioDrafts.ExamQuestion(question, prefix + difficulty));
                    available.merge(difficulty, 1, Integer::sum);
                    counts[0]++;
                    produced++;
                } else {
                    counts[1]++;
                }
            }
            Map<String, Integer> take = drawCounts(plan.path(parts.isEmpty() ? "perAttempt" : "questions").asInt(), available, plan.path("draw"));
            take.forEach((difficulty, n) -> draw.put(prefix + difficulty, n));
            // Nhóm không được bốc câu nào thì câu của nó KHÔNG vào đề: câu có thẻ mà không có luật thì lần thi nào cũng lấy hết nhóm (ExamDraw), làm đề dài hơn số câu đã định.
            for (StudioDrafts.ExamQuestion q : questions) {
                if (draw.containsKey(q.tag())) {
                    kept.add(q);
                } else {
                    skipped++;
                }
            }
            // Phần không sinh được câu nào thì không có giờ: giờ của phần phải khớp đúng các phần của bài tập.
            if (section != null && plan.has("minutes") && !take.isEmpty()) {
                sections.add(new StudioDrafts.ExamSectionDraft(section, plan.path("minutes").asInt()));
            }
        }
        if (produced == 0) {
            throw new ApiException(HttpStatus.CONFLICT, "EXAM_EMPTY", "AI chưa tạo được câu nào cho đề này. Hãy thử tạo lại.");
        }
        counts[0] -= skipped;
        counts[1] += skipped;
        int target = draw.values().stream().mapToInt(Integer::intValue).sum();
        // Ngân hàng vừa đúng số câu mỗi lần thi thì khỏi bốc: mỗi lần thi dùng mọi câu.
        boolean drawing = kept.size() > target;
        StudioDrafts.ExamRulesDraft rules = exam.path("rules").isObject() ? examRules(exam.path("rules"), target) : null;
        int minutes = sections.isEmpty() ? exam.path("minutes").asInt() : sections.stream().mapToInt(StudioDrafts.ExamSectionDraft::minutes).sum();
        return new StudioDrafts.ExamDraft(exam.path("title").asText(), minutes, rules, kept, drawing ? draw : Map.of(), null,
                exam.path("certificate").asBoolean(false) ? "CERT" : null, sections);
    }

    /**
     * Số câu bốc mỗi độ khó theo số câu SINH ĐƯỢC: bắt đầu từ kế hoạch ({@code planned}) kẹp theo số câu có, rồi phần thiếu (nhóm sinh thiếu câu) bù cho nhóm còn câu, vừa trước, dễ, khó, mỗi lần một câu,
     * để tổng bằng số câu mỗi lần thi (hoặc toàn bộ câu nếu ít hơn). Nhóm có 0 câu bốc không có mặt trong kết quả.
     */
    static Map<String, Integer> drawCounts(int perAttempt, Map<String, Integer> available, JsonNode planned) {
        int target = Math.min(perAttempt, available.values().stream().mapToInt(Integer::intValue).sum());
        Map<String, Integer> take = new LinkedHashMap<>();
        for (String tag : DIFFICULTIES) {
            take.put(tag, Math.min(planned.path(tag).asInt(0), available.getOrDefault(tag, 0)));
        }
        int missing = target - take.values().stream().mapToInt(Integer::intValue).sum();
        List<String> fillOrder = List.of("medium", "easy", "hard");
        while (missing > 0) {
            boolean moved = false;
            for (String tag : fillOrder) {
                if (missing > 0 && take.get(tag) < available.getOrDefault(tag, 0)) {
                    take.merge(tag, 1, Integer::sum);
                    missing--;
                    moved = true;
                }
            }
            if (!moved) {
                break;
            }
        }
        Map<String, Integer> result = new LinkedHashMap<>();
        take.forEach((tag, n) -> {
            if (n > 0) {
                result.put(tag, n);
            }
        });
        return result;
    }

    /** {@code achievable}: số câu mỗi lần thi THỰC SỰ có; số câu đúng để đạt kẹp theo nó, không thì xuất bản bị từ chối ({@code EXAM_CONFIG_MISMATCH}) khi AI sinh thiếu câu. */
    private static StudioDrafts.ExamRulesDraft examRules(JsonNode r, int achievable) {
        Integer passCount = r.path("passCount").isInt() ? Math.min(r.path("passCount").asInt(), Math.max(1, achievable)) : null;
        return new StudioDrafts.ExamRulesDraft(r.path("passScore").asInt(), r.path("maxAttempts").isInt() ? r.path("maxAttempts").asInt() : null, r.path("waitHours").asInt(0),
                r.path("passMode").asText("PERCENT"), passCount, r.path("shuffleQuestions").asBoolean(false),
                r.path("shuffleOptions").asBoolean(false), r.path("showAnswers").asText("AFTER_SUBMIT"), r.path("scoreCounts").asText("BEST"));
    }

    private StudioDrafts.CourseDraft fromCourseJob(JsonNode p, JsonNode result, int[] counts) {
        Map<Integer, List<StudioDrafts.ActivityDraft>> byLesson = new LinkedHashMap<>();
        for (JsonNode item : result.path("items")) {
            if ("DONE".equals(item.path("status").asText())) {
                byLesson.computeIfAbsent(item.path("lesson").asInt(), k -> new ArrayList<>()).add(activity(item.path("activity"), false));
                counts[0]++;
            } else {
                counts[1]++;
            }
        }
        List<StudioDrafts.ModuleDraft> modules = new ArrayList<>();
        int lessonIndex = 0;
        int moduleIndex = 0;
        JsonNode chapterExam = p.path("chapterExam");
        for (JsonNode module : p.path("outline").path("modules")) {
            List<StudioDrafts.LessonDraft> lessons = new ArrayList<>();
            for (JsonNode lesson : module.path("lessons")) {
                // Job dựng từ mẫu (C2): gợi ý còn lại là các bài AI không soạn được (dạng ngoài năm dạng AI), để giáo viên tự làm trong Studio.
                JsonNode leftover = p.path("templatePlans").path(lessonIndex);
                lessons.add(new StudioDrafts.LessonDraft(lesson.path("title").asText(), "STANDARD", null, leftover.isArray() ? leftover : null,
                        byLesson.getOrDefault(lessonIndex++, List.of())));
            }
            if (chapterExam.isObject()) {
                // Bài kiểm tra cuối chương (CHECKPOINT): chỉ tạo khi AI soạn được ít nhất một câu, không có đề rỗng.
                List<StudioDrafts.ActivityDraft> questions = byLesson.getOrDefault(lessonIndex++, List.of());
                if (!questions.isEmpty()) {
                    lessons.add(new StudioDrafts.LessonDraft(chapterExam.path("titles").path(moduleIndex).asText(), "EXAM", chapterExam.path("minutes").asInt(), null, questions, "CHECKPOINT"));
                }
            }
            moduleIndex++;
            modules.add(new StudioDrafts.ModuleDraft(module.path("title").asText(), lessons));
        }
        List<String> levels = new ArrayList<>();
        if (p.path("template").path("levels").isArray()) {
            p.path("template").path("levels").forEach(l -> levels.add(l.asText()));
        } else if (p.path("level").isTextual()) {
            levels.add(p.path("level").asText());
        }
        String world = p.path("template").path("world").asText(null);
        return new StudioDrafts.CourseDraft(p.path("outline").path("title").asText(), p.path("outline").path("description").asText(null), p.path("contentLanguage").asText("en"), p.path("courseSubject").asText(CourseSubjects.GENERAL), levels, world, modules);
    }

    /**
     * Ghi kết quả job TRANSLATE vào khoá nguồn: mỗi bài DONE là một bản dịch (cùng khung với bài gốc, nếu không bị bỏ qua), bài KEPT hay FAILED không có bản dịch nên phát chữ gốc. Chữ rời AI đã
     * dịch chỉ vào ô còn trống lúc này: ô giáo viên vừa dịch tay trong lúc AI chạy được giữ.
     *
     * @return id khoá nguồn
     */
    private UUID applyTranslation(UUID centerId, UUID staffId, UUID jobId, JsonNode p, JsonNode result, int[] counts) {
        UUID courseId = jdbc.sql("SELECT course_id FROM ai_studio_jobs WHERE id = :id").param("id", jobId).query(UUID.class).single();
        List<StudioDrafts.Translation> items = new ArrayList<>();
        int total = 0;
        boolean followsBase = "INSTRUCTIONS".equals(p.path("scope").asText());
        boolean withIds = false;
        for (JsonNode item : result.path("items")) {
            withIds |= item.path("activityId").isTextual();
        }
        if (result.path("items").size() > 0 && !withIds) {
            // Job dịch tạo trước khi bản dịch ghi vào chính khoá (V83): các bài chưa có id nên không ghi được; báo rõ thay vì "thành công" rỗng.
            throw new ApiException(HttpStatus.CONFLICT, "TRANSLATE_JOB_OUTDATED", "Lượt dịch này tạo từ phiên bản cũ nên không áp dụng được. Hãy dịch lại.");
        }
        for (JsonNode item : result.path("items")) {
            total++;
            if ("DONE".equals(item.path("status").asText()) && item.path("activity").isObject() && item.path("activityId").isTextual()) {
                items.add(new StudioDrafts.Translation(UUID.fromString(item.path("activityId").asText()), item.path("activity").path("title").asText(), item.path("activity").path("content"), followsBase));
            }
        }
        StudioDrafts.TranslationResult applied = drafts.applyTranslation(centerId, staffId, courseId, p.path("targetLanguage").asText(), items);
        counts[0] = applied.applied();
        counts[1] = total - applied.applied();
        Map<String, String> titles = new LinkedHashMap<>();
        result.path("titles").properties().forEach(e -> titles.put(e.getKey(), e.getValue().asText()));
        if (!titles.isEmpty()) {
            Map<String, String> sources = new LinkedHashMap<>();
            p.path("titles").forEach(t -> sources.put(t.path("key").asText(), t.path("text").asText()));
            counts[2] = drafts.fillTitles(centerId, courseId, p.path("targetLanguage").asText(), titles, sources);
        }
        return courseId;
    }

    private static StudioDrafts.ActivityDraft activity(JsonNode a, boolean withHint) {
        return new StudioDrafts.ActivityDraft(a.path("type").asText(), a.path("title").asText(), a.path("points").isInt() ? a.path("points").asInt() : null,
                a.path("section").isTextual() ? a.path("section").asText() : null, withHint && a.path("hintEnabled").asBoolean(false), a.path("content"));
    }

    // ── Dùng chung ────────────────────────────────────────────────────────────

    private void requireAi() {
        if (!jobs.status().available()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "AI_OFF", "Tính năng AI đang tắt.");
        }
    }

    /**
     * Dạng bài cho dàn bài: phải AI sinh được cho khoá STANDARD VÀ thuộc môn. Bỏ trống: môn GENERAL dùng năm dạng cũ (như ai-service mặc định), môn khác dùng mọi dạng của môn TRỪ
     * {@link StudioJobService#OPT_IN_OUTLINE}: chỉ soạn khi giáo viên chọn.
     */
    private List<String> types(List<String> requested, String subject) {
        java.util.Set<String> allowed = new TreeSet<>();
        StudioJobService.COURSE_TYPES.stream().filter(CourseSubjects.typesFor(subject)::contains).forEach(allowed::add);
        List<String> types;
        if (requested == null || requested.isEmpty()) {
            types = CourseSubjects.GENERAL.equals(subject) ? new ArrayList<>(new TreeSet<>(StudioJobService.DEFAULT_OUTLINE_TYPES)) : new ArrayList<>(allowed.stream().filter(t -> !StudioJobService.OPT_IN_OUTLINE.contains(t)).toList());
        } else {
            types = new ArrayList<>(new TreeSet<>(requested));
        }
        for (String type : types) {
            if (!allowed.contains(type)) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "ACTIVITY_TYPE_NOT_SUPPORTED", "AI chưa sinh loại " + type + " cho khoá môn " + subject + ". Hiện có: " + String.join(", ", allowed) + ".");
            }
        }
        return types;
    }

    private UUID insert(CenterQuotas.AiRun run, UUID staffId, String kind, UUID courseId, Map<String, Object> params, String source, ObjectNode result, String action, Map<String, Object> audited) {
        try {
            return tx.execute(status -> insertRow(run, staffId, kind, courseId, json.valueToTree(params), source, result, action, audited));
        } catch (DuplicateKeyException e) {
            throw StudioJobService.inProgress();
        }
    }

    /** Trong transaction của người gọi: lượt AI mua thêm chỉ mất khi job thật sự được tạo. Nhật ký chỉ ghi số liệu, không ghi nội dung nguồn. */
    private UUID insertRow(CenterQuotas.AiRun run, UUID staffId, String kind, UUID courseId, JsonNode params, String source, JsonNode result, String action, Map<String, Object> audited) {
        quotas.spend(run);
        UUID id = jdbc.sql("""
                        INSERT INTO ai_studio_jobs (center_id, requested_by, course_id, kind, params, source_text, result, extra_run)
                        VALUES (:center, :staff, :course, :kind, CAST(:params AS jsonb), :source, CAST(:result AS jsonb), :extra) RETURNING id""")
                .param("extra", run.extra()).param("center", run.centerId()).param("staff", staffId).param("course", courseId).param("kind", kind).param("params", params.toString()).param("source", source)
                .param("result", result.toString()).query(UUID.class).single();
        audit.record(AuditLog.ACTOR_STAFF, staffId, run.centerId(), action, "ai_studio_job", id.toString(), audited);
        return id;
    }

    private JsonNode read(String text) {
        try {
            return json.readTree(text);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("JSON của job AI hỏng", e);
        }
    }

    private static String nonNull(String value) {
        return value == null ? "" : value;
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "JOB_NOT_FOUND", "Không tìm thấy công việc AI.");
    }
}
