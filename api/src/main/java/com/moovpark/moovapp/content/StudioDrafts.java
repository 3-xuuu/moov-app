package com.moovpark.moovapp.content;

import com.fasterxml.jackson.databind.JsonNode;
import com.moovpark.moovapp.content.internal.CourseBuilder;
import com.moovpark.moovapp.content.internal.CourseTextService;
import com.moovpark.moovapp.content.internal.activity.ActivityCodec;
import com.moovpark.moovapp.content.internal.activity.ActivityType;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * API công khai của module {@code content} cho AI ở Studio (B19): thông tin bài học để dựng yêu cầu sinh bài, và kiểm tra nội dung bản nháp bằng đúng
 * {@code ActivityCodec} mà bài tạo tay phải qua. Module {@code ai} không đọc bảng {@code courses} hay {@code lessons} và không dùng codec trực tiếp.
 */
@Service
public class StudioDrafts {

    /**
     * Bài học của một khoá CỦA CHÍNH trung tâm (khoá kho Moov không sửa được).
     *
     * @param kind STANDARD hoặc EXAM; @param teachingLanguage {@code en} hoặc {@code vi}; @param level nhãn cấp độ đầu tiên của khoá, null nếu chưa đặt
     */
    public record LessonInfo(UUID lessonId, String lessonTitle, String kind, String courseTitle, String teachingLanguage, String level, String subject) {
    }

    /** Bài tập của một khoá nguồn để dịch: nội dung ĐẦY ĐỦ (có đáp án), chỉ đi từ server tới AI, không ra học sinh. */
    public record SourceActivity(UUID id, String type, String title, Integer points, String section, boolean hintEnabled, JsonNode content) {
    }

    public record SourceLesson(String title, String kind, Integer timeLimitMinutes, List<SourceActivity> activities) {
    }

    public record SourceModule(UUID id, String title, List<SourceLesson> lessons) {
    }

    /** Cả cây nháp của một khoá của trung tâm. {@code activityCount} là tổng số bài tập (để từ chối khoá quá lớn trước khi tạo job). */
    public record SourceCourse(String title, String description, String world, String teachingLanguage, String subject, List<String> levels, List<SourceModule> modules, int activityCount) {
    }

    /** Một khoá nháp cần dựng ({@link #createCourse}): thứ tự các danh sách là thứ tự hiển thị. */
    public record ActivityDraft(String type, String title, Integer points, String section, boolean hintEnabled, JsonNode content) {
    }

    /** @param plan gợi ý của mẫu khoá học ({@code [{type, topic}]}, đã qua {@link CourseOutlines#normalize}); null nếu không có */
    public record LessonDraft(String title, String kind, Integer timeLimitMinutes, JsonNode plan, List<ActivityDraft> activities, String examRole) {

        public LessonDraft(String title, String kind, Integer timeLimitMinutes, JsonNode plan, List<ActivityDraft> activities) {
            this(title, kind, timeLimitMinutes, plan, activities, null);
        }
    }

    public record ModuleDraft(String title, List<LessonDraft> lessons) {
    }

    /**
     * Luật thi của một đề AI tạo (Nhóm 12): cùng nghĩa với {@code ExamRuleSet} của Studio, kiểm bằng cùng bộ kiểm khi lưu. null là đề không có luật (thi lại thoải mái).
     *
     * @param passMode PERCENT hay CORRECT_COUNT; @param showAnswers AFTER_SUBMIT, AFTER_PASS, AFTER_LAST_ATTEMPT hay NEVER; @param scoreCounts BEST hay LAST;
     * @param minLessonsDone số bài học phải xong trước khi thi, null là không đòi; @param requiresMock đòi đã nộp một đề thi thử của khoá (khung của đề chứng chỉ khoá bán lẻ)
     */
    public record ExamRulesDraft(int passScore, Integer maxAttempts, int waitHours, String passMode, Integer passCount, boolean shuffleQuestions, boolean shuffleOptions, String showAnswers,
                                 String scoreCounts, Integer minLessonsDone, boolean requiresMock) {

        /** Luật của đề AI tạo (không có khung khoá bán lẻ): không đòi số bài đã học hay thi thử. */
        public ExamRulesDraft(int passScore, Integer maxAttempts, int waitHours, String passMode, Integer passCount, boolean shuffleQuestions, boolean shuffleOptions, String showAnswers,
                              String scoreCounts) {
            this(passScore, maxAttempts, waitHours, passMode, passCount, shuffleQuestions, shuffleOptions, showAnswers, scoreCounts, null, false);
        }
    }

    /** Một câu của đề AI tạo kèm thẻ nhóm (độ khó) dùng cho luật bốc. */
    public record ExamQuestion(ActivityDraft activity, String tag) {
    }

    /**
     * Một bài học đề thi cần dựng ({@link #addExamLesson}): {@code drawPerTag} là luật bốc "lấy n câu từ nhóm", theo thứ tự thẻ; {@code drawAll} (loại trừ với {@code drawPerTag}) bốc n câu từ cả đề.
     * Cả hai rỗng: mỗi lần thi dùng mọi câu. {@code examRole} null là đề thường, {@code CERT} là đề chứng chỉ.
     */
    public record ExamDraft(String title, int minutes, ExamRulesDraft rules, List<ExamQuestion> questions, Map<String, Integer> drawPerTag, Integer drawAll, String examRole, List<ExamSectionDraft> sections) {
    }

    /** Giờ của một phần trong đề, theo thứ tự làm bài; danh sách rỗng là đề chung một đồng hồ. Tên phải khớp {@code section} của các câu. */
    public record ExamSectionDraft(String name, int minutes) {
    }

    /** @param lessonId bài học đề vừa tạo; @param activities số câu đã lưu */
    public record ExamCreated(UUID lessonId, int activities) {
    }

    /** @param levels tối đa 6 nhãn; @param world null để khoá tự chọn theo id (hay theo môn); @param teachingLanguage en hoặc vi; @param subject môn (V82), null là GENERAL */
    public record CourseDraft(String title, String description, String teachingLanguage, String subject, List<String> levels, String world, List<ModuleDraft> modules) {
    }

    /**
     * Các ô tên chưa dịch ở một ngôn ngữ của khoá (phần tên của lượt AI dịch khoá); chữ gốc nằm trong từng ô. Rỗng ở mọi ô nghĩa là không còn gì để dịch.
     *
     * @param modules, lessons chỉ các ô còn trống, mỗi ô {@code (id, chữ gốc)}
     * @param texts lời mở đầu và giới thiệu khoá còn trống
     */
    public record TitleGap(String courseTitle, String description, List<NodeTitle> modules, List<NodeTitle> lessons, List<TextGap> texts) {

        public boolean isEmpty() {
            return courseTitle == null && description == null && modules.isEmpty() && lessons.isEmpty() && texts.isEmpty();
        }
    }

    /** @param max trần độ dài của bản dịch */
    public record TextGap(String key, String text, int max) {
    }

    public record NodeTitle(UUID id, String title) {
    }

    /**
     * Bản dịch AI của một bài tập ({@code content} đầy đủ, cùng khung với bài gốc) để ghi vào khoá ({@link #applyTranslation}).
     *
     * @param followsBase khoá ngoại ngữ (chỉ dịch phần hướng dẫn): chữ em học THEO bài gốc, bản dịch chỉ giữ tên và lời giải thích riêng
     */
    public record Translation(UUID activityId, String title, JsonNode content, boolean followsBase) {
    }

    /** @param skipped bản dịch bị bỏ qua (không qua codec hay lệch khung với bài gốc): bài đó phát chữ gốc */
    public record TranslationResult(int applied, int skipped) {
    }

    private final JdbcClient jdbc;
    private final ActivityCodec codec;
    private final CourseBuilder builder;
    private final CourseTextService texts;
    private final com.moovpark.moovapp.platform.PlatformSettings settings;

    StudioDrafts(JdbcClient jdbc, ActivityCodec codec, CourseBuilder builder, CourseTextService texts, com.moovpark.moovapp.platform.PlatformSettings settings) {
        this.settings = settings;
        this.jdbc = jdbc;
        this.codec = codec;
        this.builder = builder;
        this.texts = texts;
    }

    /** Ô tên còn trống ở ngôn ngữ {@code language} của khoá; ngôn ngữ khoá chưa thêm là mọi ô (404 nếu khoá không của trung tâm, 400 nếu là ngôn ngữ gốc). */
    @Transactional(readOnly = true)
    public TitleGap titleGaps(UUID centerId, UUID courseId, String language) {
        CourseTextService.TitleGap gap = texts.titleGaps(centerId, courseId, language);
        return new TitleGap(gap.courseTitle(), gap.description(), gap.modules().stream().map(n -> new NodeTitle(n.id(), n.baseTitle())).toList(),
                gap.lessons().stream().map(n -> new NodeTitle(n.id(), n.baseTitle())).toList(), gap.texts().stream().map(t -> new TextGap(t.key(), t.text(), t.max())).toList());
    }

    /** Ghi chữ rời AI đã dịch (tên, lời mở đầu, giới thiệu), chỉ vào ô còn trống (xem {@link CourseTextService#fillTitles}). */
    @Transactional
    public int fillTitles(UUID centerId, UUID courseId, String language, java.util.Map<String, String> byKey, java.util.Map<String, String> sources) {
        return texts.fillTitles(centerId, courseId, language, byKey, sources);
    }

    /**
     * Ghi kết quả AI dịch vào CHÍNH khoá đó (khoá nhiều ngôn ngữ, V83): thêm ngôn ngữ đích nếu khoá chưa có rồi ghi từng bản dịch. Không tạo khoá mới. Gọi lặp ghi đè cùng bản dịch.
     *
     * @throws com.moovpark.moovapp.shared.error.ApiException 404 {@code COURSE_NOT_FOUND}, 400 {@code LANGUAGE_IS_BASE}
     */
    @Transactional
    public TranslationResult applyTranslation(UUID centerId, UUID staffId, UUID courseId, String language, List<Translation> items) {
        CourseTextService.TranslationResult result = texts.applyTranslation(centerId, courseId, language,
                items.stream().map(t -> new CourseTextService.Translation(t.activityId(), t.title(), t.content(), t.followsBase())).toList(), staffId);
        return new TranslationResult(result.applied(), result.skipped());
    }

    /**
     * Cây nháp của khoá CỦA CHÍNH trung tâm (như {@link #lesson}: khoá kho Moov hay khoá đã gỡ là rỗng), để dịch cả khoá (B19b). Một câu SELECT cho mỗi bảng, không theo số dòng.
     */
    @Transactional(readOnly = true)
    public Optional<SourceCourse> course(UUID centerId, UUID courseId) {
        record Head(String title, String description, String world, String language, String subject, List<String> levels) {
        }
        Optional<Head> head = jdbc.sql("""
                        SELECT title, description, world, teaching_language, subject, levels FROM courses
                         WHERE id = :id AND center_id = :center AND removed_at IS NULL""")
                .param("id", courseId).param("center", centerId)
                .query((rs, i) -> {
                    java.sql.Array array = rs.getArray("levels");
                    List<String> levels = new ArrayList<>();
                    if (array != null) {
                        for (Object level : (Object[]) array.getArray()) {
                            levels.add((String) level);
                        }
                        array.free();
                    }
                    return new Head(rs.getString("title"), rs.getString("description"), rs.getString("world"), rs.getString("teaching_language"), rs.getString("subject"), levels);
                }).optional();
        if (head.isEmpty()) {
            return Optional.empty();
        }
        Map<UUID, List<SourceLesson>> lessonsOfModule = new LinkedHashMap<>();
        Map<UUID, String> moduleTitles = new LinkedHashMap<>();
        jdbc.sql("SELECT id, title FROM course_modules WHERE course_id = :course AND center_id = :center ORDER BY position")
                .param("course", courseId).param("center", centerId)
                .query((rs, i) -> Map.entry(rs.getObject("id", UUID.class), rs.getString("title"))).list()
                .forEach(e -> {
                    moduleTitles.put(e.getKey(), e.getValue());
                    lessonsOfModule.put(e.getKey(), new ArrayList<>());
                });
        Map<UUID, List<SourceActivity>> activitiesOfLesson = new LinkedHashMap<>();
        int[] count = {0};
        jdbc.sql("SELECT id, lesson_id, type, title, points, section, hint_enabled, content::text AS content FROM activities WHERE course_id = :course AND center_id = :center ORDER BY position")
                .param("course", courseId).param("center", centerId)
                .query((rs, i) -> Map.entry(rs.getObject("lesson_id", UUID.class),
                        new SourceActivity(rs.getObject("id", UUID.class), rs.getString("type"), rs.getString("title"), rs.getInt("points"), rs.getString("section"), rs.getBoolean("hint_enabled"), read(rs.getString("content")))))
                .list()
                .forEach(e -> {
                    activitiesOfLesson.computeIfAbsent(e.getKey(), k -> new ArrayList<>()).add(e.getValue());
                    count[0]++;
                });
        jdbc.sql("SELECT id, module_id, title, kind, time_limit_minutes FROM lessons WHERE course_id = :course AND center_id = :center ORDER BY position")
                .param("course", courseId).param("center", centerId)
                .query((rs, i) -> {
                    UUID lessonId = rs.getObject("id", UUID.class);
                    return Map.entry(rs.getObject("module_id", UUID.class), new SourceLesson(rs.getString("title"), rs.getString("kind"), (Integer) rs.getObject("time_limit_minutes"),
                            activitiesOfLesson.getOrDefault(lessonId, List.of())));
                }).list()
                .forEach(e -> lessonsOfModule.get(e.getKey()).add(e.getValue()));
        List<SourceModule> modules = new ArrayList<>();
        moduleTitles.forEach((id, title) -> modules.add(new SourceModule(id, title, lessonsOfModule.get(id))));
        Head h = head.get();
        return Optional.of(new SourceCourse(h.title(), h.description(), h.world(), h.language(), h.subject(), h.levels(), modules, count[0]));
    }

    /**
     * Dựng một khoá nháp mới của trung tâm từ bản mô tả, trong transaction của người gọi (nếu có) hoặc một transaction mới: mọi luật của Studio áp dụng như khi tạo tay
     * ({@link CourseBuilder}).
     *
     * @return id khoá mới
     */
    @Transactional
    public UUID createCourse(UUID centerId, UUID staffId, CourseDraft draft) {
        return builder.build(centerId, staffId, draft);
    }

    /**
     * Dựng MỘT đề thi nháp (bài học EXAM, câu hỏi, luật thi và luật bốc) vào một chương của khoá nháp CỦA CHÍNH trung tâm, MỘT transaction: đi qua đúng các dịch vụ Studio dùng cho thao tác tay
     * ({@link CourseBuilder#addExam}), nên hạn mức, luật đề thi, kiểm tra media, {@code ActivityCodec} và kiểm cấu hình đề đều áp dụng.
     *
     * @throws ApiException các lỗi của Studio ({@code CENTER_NOT_EDITABLE}, {@code LESSON_LIMIT}, {@code ACTIVITY_LIMIT}, {@code ACTIVITY_INVALID}, {@code EXAM_CONFIG_INVALID})
     */
    @Transactional
    public ExamCreated addExamLesson(UUID centerId, UUID courseId, UUID moduleId, ExamDraft draft) {
        return builder.addExam(centerId, courseId, moduleId, draft);
    }

    /** Kiểm luật thi như khi giáo viên lưu tay (400 {@code EXAM_CONFIG_INVALID}); không lưu gì. */
    public void validateExamRules(ExamRulesDraft rules) {
        CourseBuilder.checkExamRules(rules);
    }

    /** Khung của một khoá (chỉ tên, không nội dung bài) để AI soạn TIẾP vào chính khoá đó. */
    public record CourseFrame(String title, String subject, String teachingLanguage, List<String> levels, List<FrameModule> modules, int activityCount) {
    }

    /** @param lessons tên các bài học theo thứ tự */
    public record FrameModule(UUID id, String title, List<String> lessons) {
    }

    /**
     * Khung của khoá CỦA CHÍNH trung tâm (khoá kho Moov hay khoá đã gỡ là không tồn tại).
     *
     * @throws ApiException 404 {@code COURSE_NOT_FOUND}; 409 {@code COURSE_ARCHIVED}
     */
    @Transactional(readOnly = true)
    public CourseFrame frame(UUID centerId, UUID courseId) {
        record Head(String title, String subject, String language, String level, boolean archived) {
        }
        Head head = jdbc.sql("""
                        SELECT title, subject, teaching_language, levels[1] AS level, archived_at IS NOT NULL AS archived FROM courses
                         WHERE id = :id AND center_id = :center AND removed_at IS NULL""")
                .param("id", courseId).param("center", centerId)
                .query((rs, i) -> new Head(rs.getString("title"), rs.getString("subject"), rs.getString("teaching_language"), rs.getString("level"), rs.getBoolean("archived"))).optional()
                .orElseThrow(() -> new ApiException(org.springframework.http.HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Không tìm thấy khoá học."));
        if (head.archived()) {
            throw new ApiException(org.springframework.http.HttpStatus.CONFLICT, "COURSE_ARCHIVED", "Khoá đã lưu trữ: khôi phục khoá trước khi sửa.");
        }
        Map<UUID, FrameModule> modules = new LinkedHashMap<>();
        jdbc.sql("""
                        SELECT m.id, m.title, l.title AS lesson FROM course_modules m LEFT JOIN lessons l ON l.module_id = m.id
                         WHERE m.course_id = :course ORDER BY m.position, l.position""")
                .param("course", courseId)
                .query(rs -> {
                    UUID id = rs.getObject("id", UUID.class);
                    String title = rs.getString("title");
                    FrameModule module = modules.computeIfAbsent(id, k -> new FrameModule(k, title, new ArrayList<>()));
                    if (rs.getString("lesson") != null) {
                        module.lessons().add(rs.getString("lesson"));
                    }
                });
        int activities = jdbc.sql("SELECT count(*) FROM activities WHERE course_id = :course").param("course", courseId).query(Integer.class).single();
        return new CourseFrame(head.title(), head.subject(), head.language(), head.level() == null ? List.of() : List.of(head.level()), List.copyOf(modules.values()), activities);
    }

    /**
     * Thêm các chương AI soạn vào khoá nháp đã có, MỘT transaction, qua đúng các dịch vụ Studio như {@link #createCourse}.
     *
     * @param moduleId có thì các bài học đi vào chương này (chương đã bị xoá giữa chừng thì thành chương mới: bài đã tốn tiền AI không bị mất); null là thêm chương mới
     * @throws ApiException 404 {@code COURSE_NOT_FOUND}; 409 {@code COURSE_ARCHIVED}, {@code MODULE_LIMIT}, {@code LESSON_LIMIT}, {@code ACTIVITY_LIMIT}
     */
    @Transactional
    public void appendModules(UUID centerId, UUID courseId, UUID moduleId, List<ModuleDraft> modules) {
        builder.append(centerId, courseId, moduleId, modules);
    }

    /** Khoá đã có đề chứng chỉ chưa (mỗi khoá một đề). Người gọi đã kiểm khoá thuộc trung tâm. */
    @Transactional(readOnly = true)
    public boolean hasCertExam(UUID centerId, UUID courseId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM lessons WHERE course_id = :course AND center_id = :center AND exam_role = 'CERT')")
                .param("course", courseId).param("center", centerId).query(Boolean.class).single();
    }

    /**
     * Chương {@code moduleId} có nhận thêm được một đề không, và đề tối đa bao nhiêu câu: từ chối SỚM lúc xếp job AI, trước khi tốn tiền (apply dùng đúng các luật này nên một ngân hàng đã trả tiền
     * không thể bị từ chối ở bước tạo đề vì hạn mức). Số câu tối đa là phần nhỏ hơn của chỗ còn lại trong một bài học và trong cả khoá (đề mới là bài học trống).
     *
     * @throws ApiException 404 {@code MODULE_NOT_FOUND}; 409 {@code COURSE_ARCHIVED}, {@code LESSON_LIMIT}
     */
    @Transactional(readOnly = true)
    public int examRoom(UUID centerId, UUID courseId, UUID moduleId) {
        Boolean archived = jdbc.sql("""
                        SELECT c.archived_at IS NOT NULL FROM course_modules m JOIN courses c ON c.id = m.course_id
                         WHERE m.id = :module AND c.id = :course AND c.center_id = :center AND c.removed_at IS NULL""")
                .param("module", moduleId).param("course", courseId).param("center", centerId).query(Boolean.class).optional().orElse(null);
        if (archived == null) {
            throw new ApiException(org.springframework.http.HttpStatus.NOT_FOUND, "MODULE_NOT_FOUND", "Không tìm thấy chương.");
        }
        if (archived) {
            throw new ApiException(org.springframework.http.HttpStatus.CONFLICT, "COURSE_ARCHIVED", "Khoá đã lưu trữ: khôi phục khoá trước khi thêm đề.");
        }
        int lessons = jdbc.sql("SELECT count(*) FROM lessons WHERE module_id = :module").param("module", moduleId).query(Integer.class).single();
        int maxLessons = settings.getInt("content.max_lessons_per_module");
        if (lessons >= maxLessons) {
            throw new ApiException(org.springframework.http.HttpStatus.CONFLICT, "LESSON_LIMIT", "Mỗi chương tối đa " + maxLessons + " bài học.");
        }
        int perCourse = settings.getInt("content.max_lessons_per_course");
        if (jdbc.sql("SELECT count(*) FROM lessons WHERE course_id = :course").param("course", courseId).query(Integer.class).single() >= perCourse) {
            throw new ApiException(org.springframework.http.HttpStatus.CONFLICT, "COURSE_LESSON_LIMIT", "Mỗi khoá tối đa " + perCourse + " bài học.");
        }
        int inCourse = jdbc.sql("SELECT count(*) FROM activities WHERE course_id = :course").param("course", courseId).query(Integer.class).single();
        return Math.max(0, Math.min(settings.getInt("content.max_activities_per_lesson"), settings.getInt("content.max_activities_per_course") - inCourse));
    }

    private static JsonNode read(String text) {
        try {
            return new com.fasterxml.jackson.databind.ObjectMapper().readTree(text);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("content của bài không phải JSON", e);
        }
    }

    /** Rỗng nếu khoá không phải của trung tâm, đã bị gỡ, hoặc bài học không thuộc khoá: như không tồn tại. */
    @Transactional(readOnly = true)
    public Optional<LessonInfo> lesson(UUID centerId, UUID courseId, UUID lessonId) {
        return jdbc.sql("""
                        SELECT l.id, l.title, l.kind, c.title AS course_title, c.teaching_language, c.levels[1] AS level, c.subject
                          FROM lessons l JOIN courses c ON c.id = l.course_id
                         WHERE l.id = :lesson AND c.id = :course AND c.center_id = :center AND c.removed_at IS NULL""")
                .param("lesson", lessonId).param("course", courseId).param("center", centerId)
                .query((rs, i) -> new LessonInfo(rs.getObject("id", UUID.class), rs.getString("title"), rs.getString("kind"), rs.getString("course_title"),
                        rs.getString("teaching_language"), rs.getString("level"), rs.getString("subject")))
                .optional();
    }

    /**
     * Nội dung đã chuẩn hoá của một bản nháp, hoặc rỗng nếu {@code ActivityCodec} từ chối (sai định dạng, trùng đáp án...). Không lưu gì.
     * Kiểm tra media và hạn mức nằm ở lúc lưu ({@code activities/batch}), không ở đây.
     */
    public Optional<JsonNode> normalize(String type, JsonNode content) {
        ActivityType parsed;
        try {
            parsed = ActivityType.valueOf(type);
        } catch (IllegalArgumentException | NullPointerException e) {
            return Optional.empty();
        }
        try {
            return Optional.of(codec.parse(parsed, content).json());
        } catch (ApiException e) {
            return Optional.empty();
        }
    }
}
