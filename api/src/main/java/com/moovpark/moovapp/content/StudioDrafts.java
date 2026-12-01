package com.moovpark.moovapp.content;

import com.fasterxml.jackson.databind.JsonNode;
import com.moovpark.moovapp.content.internal.CourseBuilder;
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
    public record LessonInfo(UUID lessonId, String lessonTitle, String kind, String courseTitle, String teachingLanguage, String level) {
    }

    /** Bài tập của một khoá nguồn để dịch: nội dung ĐẦY ĐỦ (có đáp án), chỉ đi từ server tới AI, không ra học sinh. */
    public record SourceActivity(String type, String title, Integer points, String section, boolean hintEnabled, JsonNode content) {
    }

    public record SourceLesson(String title, String kind, Integer timeLimitMinutes, List<SourceActivity> activities) {
    }

    public record SourceModule(String title, List<SourceLesson> lessons) {
    }

    /** Cả cây nháp của một khoá của trung tâm. {@code activityCount} là tổng số bài tập (để từ chối khoá quá lớn trước khi tạo job). */
    public record SourceCourse(String title, String description, String world, String teachingLanguage, List<String> levels, List<SourceModule> modules, int activityCount) {
    }

    /** Một khoá nháp cần dựng ({@link #createCourse}): thứ tự các danh sách là thứ tự hiển thị. */
    public record ActivityDraft(String type, String title, Integer points, String section, boolean hintEnabled, JsonNode content) {
    }

    /** @param plan gợi ý của mẫu khoá học ({@code [{type, topic}]}, đã qua {@link CourseOutlines#normalize}); null nếu không có */
    public record LessonDraft(String title, String kind, Integer timeLimitMinutes, JsonNode plan, List<ActivityDraft> activities) {
    }

    public record ModuleDraft(String title, List<LessonDraft> lessons) {
    }

    /** @param levels tối đa 6 nhãn; @param world null để khoá tự chọn theo id; @param teachingLanguage en hoặc vi */
    public record CourseDraft(String title, String description, String teachingLanguage, List<String> levels, String world, List<ModuleDraft> modules) {
    }

    private final JdbcClient jdbc;
    private final ActivityCodec codec;
    private final CourseBuilder builder;

    StudioDrafts(JdbcClient jdbc, ActivityCodec codec, CourseBuilder builder) {
        this.jdbc = jdbc;
        this.codec = codec;
        this.builder = builder;
    }

    /**
     * Cây nháp của khoá CỦA CHÍNH trung tâm (như {@link #lesson}: khoá kho Moov hay khoá đã gỡ là rỗng), để dịch cả khoá (B19b). Một câu SELECT cho mỗi bảng, không theo số dòng.
     */
    @Transactional(readOnly = true)
    public Optional<SourceCourse> course(UUID centerId, UUID courseId) {
        record Head(String title, String description, String world, String language, List<String> levels) {
        }
        Optional<Head> head = jdbc.sql("""
                        SELECT title, description, world, teaching_language, levels FROM courses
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
                    return new Head(rs.getString("title"), rs.getString("description"), rs.getString("world"), rs.getString("teaching_language"), levels);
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
        jdbc.sql("SELECT lesson_id, type, title, points, section, hint_enabled, content::text AS content FROM activities WHERE course_id = :course AND center_id = :center ORDER BY position")
                .param("course", courseId).param("center", centerId)
                .query((rs, i) -> Map.entry(rs.getObject("lesson_id", UUID.class),
                        new SourceActivity(rs.getString("type"), rs.getString("title"), rs.getInt("points"), rs.getString("section"), rs.getBoolean("hint_enabled"), read(rs.getString("content")))))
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
        moduleTitles.forEach((id, title) -> modules.add(new SourceModule(title, lessonsOfModule.get(id))));
        Head h = head.get();
        return Optional.of(new SourceCourse(h.title(), h.description(), h.world(), h.language(), h.levels(), modules, count[0]));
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
                        SELECT l.id, l.title, l.kind, c.title AS course_title, c.teaching_language, c.levels[1] AS level
                          FROM lessons l JOIN courses c ON c.id = l.course_id
                         WHERE l.id = :lesson AND c.id = :course AND c.center_id = :center AND c.removed_at IS NULL""")
                .param("lesson", lessonId).param("course", courseId).param("center", centerId)
                .query((rs, i) -> new LessonInfo(rs.getObject("id", UUID.class), rs.getString("title"), rs.getString("kind"), rs.getString("course_title"),
                        rs.getString("teaching_language"), rs.getString("level")))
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
