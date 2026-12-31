package com.moovpark.moovapp.content;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.shared.text.UiLanguages;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Phần giới thiệu khoá dùng chung cho trang phụ huynh và trang giới thiệu trong app (V139): chủ đề, "sau chặng này bé có thể" của từng chặng và ba
 * danh sách có cấu trúc của khoá. Chữ này không nằm trong bản xuất bản (không versioned): sửa có hiệu lực ngay.
 *
 * <p>Mọi con số được TÍNH từ cây khoá đã xuất bản ({@link #stats}); chữ chỉ chứa chỗ giữ chỗ. Phần tử còn chỗ giữ chỗ không điền được (khoá không có
 * bài thi chứng chỉ thì không có {@code {passScore}}) bị bỏ, không hiện số trống.</p>
 */
@Service
public class CourseOverviews {

    public record IntroItem(String title, String body) {
    }

    public record IntroStage(UUID moduleId, String theme, String outcome) {
    }

    /** Số liệu tính từ cây khoá: số bài, số dự án (bài thường có bài tập dự án) và luật của bài thi chứng chỉ. null là khoá không có. */
    public record IntroStats(int lessonsTotal, int projectsTotal, List<String> projects, Integer minLessons, Integer passScore, Integer maxAttempts, Integer waitHours) {
    }

    public record IntroOverview(List<IntroItem> badges, List<IntroItem> skills, List<IntroItem> certificate, List<IntroItem> parentTools, List<IntroStage> stages, IntroStats stats) {
    }

    private static final java.util.Set<String> PROJECT_TYPES = java.util.Set.of("BLOCK_JR", "BLOCK_STAGE", "APP_BUILDER");
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{(\\w+)}");

    private final JdbcClient jdbc;
    private final ObjectMapper json;

    CourseOverviews(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /** Dự án = bài thường (không phải đề thi) có bài tập dự án; đề thi có bài thực hành riêng nên không tính. */
    public static IntroStats stats(PublishedCourses.Outline outline) {
        int lessons = 0;
        int required = 0;
        List<String> projects = new ArrayList<>();
        PublishedCourses.ExamRules cert = null;
        for (PublishedCourses.ModuleOutline module : outline.modules()) {
            for (PublishedCourses.LessonOutline lesson : module.lessons()) {
                lessons++;
                // Thi chứng chỉ đòi xong mọi bài học thường (trừ dự án tốt nghiệp), cùng luật với {@code ExamService.certGate}.
                if (!"EXAM".equals(lesson.kind()) && !lesson.capstone() && !lesson.activities().isEmpty()) {
                    required++;
                }
                PublishedCourses.ExamConfig exam = lesson.examConfig();
                if (exam != null && "CERT".equals(exam.role()) && exam.rules() != null) {
                    cert = exam.rules();
                }
                if (!"EXAM".equals(lesson.kind()) && lesson.activities().stream().anyMatch(a -> PROJECT_TYPES.contains(a.type()))) {
                    projects.add(lesson.title());
                }
            }
        }
        return new IntroStats(lessons, projects.size(), List.copyOf(projects), cert == null ? null : required, cert == null ? null : cert.passScore(),
                cert == null ? null : cert.maxAttempts(), cert == null ? null : cert.waitHours());
    }

    /** @param lang ngôn ngữ của chữ; thiếu bản dịch (hay khác số phần tử) thì dùng tiếng Anh, rồi chữ gốc (cùng luật với {@link CourseCatalog.Localized}) */
    public IntroOverview overview(PublishedCourses.Outline outline, String lang) {
        UUID courseId = outline.courseId();
        IntroStats stats = stats(outline);
        JsonNode base = read("SELECT overview::text FROM courses WHERE id = :id", courseId, null);
        // Đang phát chữ gốc thì không lùi về tiếng Anh; tiếng Anh chỉ tính khi đã xuất bản.
        List<String> published = outline.languages();
        boolean translating = lang != null && !published.isEmpty() && !lang.equals(published.get(0));
        String fallback = translating && !UiLanguages.EN.equals(lang) && published.indexOf(UiLanguages.EN) > 0 ? UiLanguages.EN : null;
        JsonNode own = translating ? read("SELECT overview::text FROM course_texts WHERE course_id = :id AND lang = :lang", courseId, lang) : null;
        JsonNode english = fallback == null ? null : read("SELECT overview::text FROM course_texts WHERE course_id = :id AND lang = :lang", courseId, fallback);
        Map<String, Object> values = new HashMap<>();
        values.put("lessonsTotal", stats.lessonsTotal());
        values.put("projectsTotal", stats.projectsTotal());
        values.put("minLessons", stats.minLessons());
        values.put("passScore", stats.passScore());
        values.put("maxAttempts", stats.maxAttempts());
        values.put("waitHours", stats.waitHours());
        List<IntroStage> stages = jdbc.sql("""
                        SELECT m.id, COALESCE(t.theme, e.theme, m.theme) AS theme, COALESCE(t.outcome, e.outcome, m.outcome) AS outcome
                          FROM course_modules m LEFT JOIN module_texts t ON t.module_id = m.id AND t.lang = :lang
                          LEFT JOIN module_texts e ON e.module_id = m.id AND e.lang = :fallback
                         WHERE m.course_id = :id ORDER BY m.position""")
                .param("id", courseId).param("lang", translating ? lang : "").param("fallback", fallback == null ? "" : fallback)
                .query((rs, i) -> new IntroStage(rs.getObject("id", UUID.class), blank(rs.getString("theme")), blank(rs.getString("outcome"))))
                .list();
        return new IntroOverview(items(base, pick(base, own, english, "badges"), "badges", values), items(base, pick(base, own, english, "skills"), "skills", values),
                items(base, pick(base, own, english, "certificate"), "certificate", values), items(base, pick(base, own, english, "parentTools"), "parentTools", values), stages, stats);
    }

    /** Bản dịch dùng cho một danh sách: bản của người xem nếu khớp số phần tử với bản gốc, không thì bản tiếng Anh ({@link #items} tự kiểm lại nó). */
    private static JsonNode pick(JsonNode base, JsonNode own, JsonNode english, String key) {
        return base != null && own != null && own.path(key).isArray() && own.path(key).size() == base.path(key).size() ? own : english;
    }

    private JsonNode read(String sql, UUID courseId, String lang) {
        var spec = jdbc.sql(sql).param("id", courseId);
        if (lang != null) {
            spec = spec.param("lang", lang);
        }
        String text = spec.query(String.class).optional().orElse(null);
        if (text == null) {
            return null;
        }
        try {
            return json.readTree(text);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            return null;
        }
    }

    static List<IntroItem> items(JsonNode base, JsonNode translated, String key, Map<String, Object> values) {
        JsonNode source = base == null ? null : base.get(key);
        if (source == null || !source.isArray()) {
            return List.of();
        }
        JsonNode other = translated == null ? null : translated.get(key);
        JsonNode use = other != null && other.isArray() && other.size() == source.size() ? other : source;
        List<IntroItem> out = new ArrayList<>();
        for (JsonNode node : use) {
            String title = fill(node.path("title").asText(""), values);
            String body = fill(node.path("body").asText(""), values);
            if (title != null && body != null && !title.isBlank()) {
                out.add(new IntroItem(title, body));
            }
        }
        return out;
    }

    /** Điền chỗ giữ chỗ; null nếu còn chỗ giữ chỗ không có giá trị. */
    static String fill(String text, Map<String, Object> values) {
        Matcher matcher = PLACEHOLDER.matcher(text);
        StringBuilder out = new StringBuilder();
        while (matcher.find()) {
            Object value = values.get(matcher.group(1));
            if (value == null) {
                return null;
            }
            matcher.appendReplacement(out, Matcher.quoteReplacement(String.valueOf(value)));
        }
        matcher.appendTail(out);
        return out.toString();
    }

    private static String blank(String text) {
        return text == null || text.isBlank() ? null : text.trim();
    }
}
