package com.moovpark.moovapp.content.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.content.CourseOutlines;
import com.moovpark.moovapp.content.CourseSubjects;
import com.moovpark.moovapp.content.CourseTemplates;
import com.moovpark.moovapp.content.StudioDrafts;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Mẫu khoá học (C2): khung trống (chương, bài học, mục tiêu, gợi ý loại bài tập) do Moov admin soạn, thay Kho Moov. Trung tâm dùng mẫu để dựng khoá NHÁP của chính mình
 * ({@link #use}, qua {@link CourseBuilder}: mọi luật Studio áp dụng như tạo tay), rồi tự điền bài hoặc nhờ AI điền (module {@code ai}, qua {@link CourseTemplates}).
 *
 * <p>Khung lưu ở {@code course_templates.outline} cùng hình với dàn bài AI và qua cùng {@link CourseOutlines#normalize} (dữ liệu từ Moov admin vẫn là dữ liệu từ ngoài: làm sạch và
 * kiểm trần). Khoá kho cũ ({@code center_courses}) không đổi.</p>
 */
@Service
class TemplateService implements CourseTemplates {

    /** Mọi loại bài đều được gợi ý trong khung (khác dàn bài AI, chỉ năm dạng AI sinh được). */
    private static final Set<String> TYPES = CourseOutlines.ALL_TYPES;
    /** Một khung tối đa 60 bài học (trần của {@link CourseOutlines}) mỗi bài học tối đa 30 gợi ý. */
    private static final int MAX_ACTIVITIES = CourseOutlines.MAX_LESSONS * CourseOutlines.MAX_PER_LEVEL;

    /** @param published null nếu chưa xuất bản (ẩn); @param modules, lessons, activities số chương, bài học, gợi ý bài tập trong khung */
    record TemplateSummary(UUID id, String title, String description, String world, String teachingLanguage, String subject, List<String> levels, int modules, int lessons, int activities,
                   Instant publishedAt, Instant createdAt, Instant updatedAt) {
    }

    record TemplateDetail(TemplateSummary summary, JsonNode outline) {
    }

    /** Nội dung một mẫu khi tạo, sửa (Moov admin). {@code outline.title} và {@code description} lấy từ {@code title}, {@code description}. */
    record TemplateDraft(String title, String description, String world, String teachingLanguage, String subject, List<String> levels, JsonNode outline) {
    }

    private static final String COLUMNS = """
            id, title, description, world, teaching_language, subject, levels,
            jsonb_array_length(outline -> 'modules') AS modules,
            (SELECT count(*) FROM jsonb_array_elements(outline -> 'modules') m, jsonb_array_elements(m -> 'lessons') l) AS lessons,
            (SELECT COALESCE(sum(jsonb_array_length(l -> 'plan')), 0) FROM jsonb_array_elements(outline -> 'modules') m, jsonb_array_elements(m -> 'lessons') l) AS activities,
            published_at, created_at, updated_at""";

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final AuditLog audit;
    private final CourseBuilder builder;
    private final StudioDrafts studioDrafts;

    TemplateService(JdbcClient jdbc, ObjectMapper json, AuditLog audit, CourseBuilder builder, StudioDrafts studioDrafts) {
        this.jdbc = jdbc;
        this.json = json;
        this.audit = audit;
        this.builder = builder;
        this.studioDrafts = studioDrafts;
    }

    // ── Trung tâm (chỉ mẫu đã xuất bản) ───────────────────────────────────────

    @Transactional(readOnly = true)
    List<TemplateSummary> listPublished() {
        return jdbc.sql("SELECT " + COLUMNS + " FROM course_templates WHERE published_at IS NOT NULL ORDER BY title, id").query((rs, i) -> summary(rs)).list();
    }

    @Transactional(readOnly = true)
    TemplateDetail getPublished(UUID id) {
        return detail("SELECT " + COLUMNS + ", outline::text AS outline_json FROM course_templates WHERE id = :id AND published_at IS NOT NULL", id);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Template> published(UUID templateId) {
        return jdbc.sql("SELECT id, title, world, teaching_language, subject, levels, outline::text AS outline_json FROM course_templates WHERE id = :id AND published_at IS NOT NULL")
                .param("id", templateId)
                .query((rs, i) -> new Template(rs.getObject("id", UUID.class), rs.getString("title"), rs.getString("world"), rs.getString("teaching_language"), rs.getString("subject"), levels(rs), read(rs.getString("outline_json"))))
                .optional();
    }

    /**
     * Dựng khoá nháp của trung tâm từ mẫu đã xuất bản: thế giới, ngôn ngữ dạy, cấp độ của mẫu; bài học mang gợi ý ({@code lessons.plan}), chưa có bài tập.
     *
     * @return id khoá mới
     * @throws ApiException 404 {@code TEMPLATE_NOT_FOUND} (không có hay đã ẩn); các lỗi của Studio ({@code CENTER_NOT_EDITABLE}, {@code MODULE_LIMIT}, {@code LESSON_LIMIT})
     */
    @Transactional
    UUID use(UUID centerId, UUID staffId, UUID templateId) {
        Template template = published(templateId).orElseThrow(TemplateService::notFound);
        JsonNode outline = template.outline();
        List<StudioDrafts.ModuleDraft> modules = new ArrayList<>();
        for (JsonNode module : outline.path("modules")) {
            List<StudioDrafts.LessonDraft> lessons = new ArrayList<>();
            for (JsonNode lesson : module.path("lessons")) {
                lessons.add(new StudioDrafts.LessonDraft(lesson.path("title").asText(), "STANDARD", null, lesson.path("plan"), List.of()));
            }
            modules.add(new StudioDrafts.ModuleDraft(module.path("title").asText(), lessons));
        }
        UUID courseId = builder.build(centerId, staffId, new StudioDrafts.CourseDraft(template.title(), outline.path("description").asText(null), template.teachingLanguage(),
                template.subject(), template.levels(), template.world(), modules));
        audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "content.template_use", "course", courseId.toString(), Map.of("templateId", templateId.toString()));
        return courseId;
    }

    // ── Moov admin ────────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    List<TemplateSummary> listAll() {
        return jdbc.sql("SELECT " + COLUMNS + " FROM course_templates ORDER BY title, id").query((rs, i) -> summary(rs)).list();
    }

    @Transactional(readOnly = true)
    TemplateDetail get(UUID id) {
        return detail("SELECT " + COLUMNS + ", outline::text AS outline_json FROM course_templates WHERE id = :id", id);
    }

    @Transactional
    TemplateDetail create(UUID staffId, TemplateDraft draft) {
        Checked c = check(draft);
        UUID id = jdbc.sql("""
                        INSERT INTO course_templates (title, description, world, teaching_language, subject, levels, outline, created_by)
                        VALUES (:title, :description, :world, :language, :subject, CAST(:levels AS text[]), CAST(:outline AS jsonb), :staff) RETURNING id""")
                .param("title", c.title()).param("description", c.description()).param("world", c.world()).param("language", c.language()).param("subject", c.subject())
                .param("levels", c.levels().toArray(String[]::new)).param("outline", c.outline().toString()).param("staff", staffId).query(UUID.class).single();
        audit.record(AuditLog.ACTOR_STAFF, staffId, null, "content.template_create", "course_template", id.toString(), summaryPayload(c));
        return get(id);
    }

    @Transactional
    TemplateDetail update(UUID staffId, UUID id, TemplateDraft draft) {
        Checked c = check(draft);
        int updated = jdbc.sql("""
                        UPDATE course_templates SET title = :title, description = :description, world = :world, teaching_language = :language, subject = COALESCE(CAST(:subject AS varchar), subject), levels = CAST(:levels AS text[]),
                                                    outline = CAST(:outline AS jsonb), updated_at = now()
                         WHERE id = :id""")
                .param("title", c.title()).param("description", c.description()).param("world", c.world()).param("language", c.language()).param("subject", draft.subject() == null ? null : c.subject())
                .param("levels", c.levels().toArray(String[]::new)).param("outline", c.outline().toString()).param("id", id).update();
        if (updated == 0) {
            throw notFound();
        }
        audit.record(AuditLog.ACTOR_STAFF, staffId, null, "content.template_update", "course_template", id.toString(), summaryPayload(c));
        return get(id);
    }

    /** Xuất bản (hiện cho trung tâm) hay ẩn; làm lại khi đã ở trạng thái đó thì không đổi gì. Khung rỗng không xuất bản được. */
    @Transactional
    TemplateDetail setPublished(UUID staffId, UUID id, boolean published) {
        if (published) {
            Integer lessons = jdbc.sql("SELECT (SELECT count(*) FROM jsonb_array_elements(outline -> 'modules') m, jsonb_array_elements(m -> 'lessons') l)::int FROM course_templates WHERE id = :id")
                    .param("id", id).query(Integer.class).optional().orElseThrow(TemplateService::notFound);
            if (lessons == 0) {
                throw new ApiException(HttpStatus.CONFLICT, "TEMPLATE_EMPTY", "Mẫu cần ít nhất một bài học trước khi xuất bản.");
            }
        }
        int changed = jdbc.sql("UPDATE course_templates SET published_at = " + (published ? "COALESCE(published_at, now())" : "NULL") + ", updated_at = now() WHERE id = :id "
                        + "AND (published_at IS NULL) = :flip").param("id", id).param("flip", published).update();
        if (changed == 0) {
            get(id);
        } else {
            audit.record(AuditLog.ACTOR_STAFF, staffId, null, published ? "content.template_publish" : "content.template_unpublish", "course_template", id.toString(), Map.of());
        }
        return get(id);
    }

    @Transactional
    void delete(UUID staffId, UUID id) {
        int deleted = jdbc.sql("DELETE FROM course_templates WHERE id = :id").param("id", id).update();
        if (deleted == 0) {
            throw notFound();
        }
        audit.record(AuditLog.ACTOR_STAFF, staffId, null, "content.template_delete", "course_template", id.toString(), Map.of());
    }

    /** Khoá của trung tâm MOOV có thể lấy khung (chưa gỡ). */
    record TemplateSourceCourse(UUID id, String title) {
    }

    @Transactional(readOnly = true)
    List<TemplateSourceCourse> sourceCourses() {
        return jdbc.sql("""
                        SELECT c.id, c.title FROM courses c JOIN centers ce ON ce.id = c.center_id
                         WHERE ce.kind = 'MOOV' AND c.removed_at IS NULL ORDER BY c.title, c.id""")
                .query((rs, i) -> new TemplateSourceCourse(rs.getObject("id", UUID.class), rs.getString("title"))).list();
    }

    /**
     * "Lấy khung từ khoá của trung tâm MOOV" (chuyển khoá kho cũ sang mẫu): tên chương, tên bài học, loại và tên bài tập thành gợi ý. KHÔNG lưu: trả bản nháp để Moov admin xem,
     * sửa rồi lưu. Chương hay bài học rỗng bị bỏ (khung phải có bài học trong chương); gợi ý quá trần bị cắt.
     */
    @Transactional(readOnly = true)
    TemplateDraft fromCourse(UUID courseId) {
        UUID moov = jdbc.sql("SELECT id FROM centers WHERE kind = 'MOOV'").query(UUID.class).optional().orElseThrow(TemplateService::notFound);
        StudioDrafts.SourceCourse course = studioDrafts.course(moov, courseId).orElseThrow(TemplateService::notFound);
        ObjectNode outline = json.createObjectNode();
        outline.put("title", course.title());
        outline.put("description", course.description());
        ArrayNode modules = outline.putArray("modules");
        int lessonCount = 0;
        for (StudioDrafts.SourceModule module : course.modules()) {
            if (module.lessons().isEmpty() || lessonCount >= CourseOutlines.MAX_LESSONS) {
                continue;
            }
            ObjectNode m = modules.addObject().put("title", module.title());
            ArrayNode lessons = m.putArray("lessons");
            for (StudioDrafts.SourceLesson lesson : module.lessons()) {
                if (lessonCount >= CourseOutlines.MAX_LESSONS) {
                    break;
                }
                lessonCount++;
                ObjectNode l = lessons.addObject().put("title", lesson.title());
                l.putNull("objective");
                ArrayNode plan = l.putArray("plan");
                for (StudioDrafts.SourceActivity a : lesson.activities()) {
                    if (plan.size() >= CourseOutlines.MAX_PER_LEVEL) {
                        break;
                    }
                    String topic = a.title() == null || a.title().isBlank() ? a.type() : a.title();
                    plan.addObject().put("type", a.type()).put("topic", topic.length() > 300 ? topic.substring(0, 300) : topic);
                }
            }
        }
        return new TemplateDraft(course.title(), course.description(), course.world(), course.teachingLanguage(), course.subject(), course.levels(), outline);
    }

    // ── nội bộ ────────────────────────────────────────────────────────────────

    private record Checked(String title, String description, String world, String language, String subject, List<String> levels, ObjectNode outline) {
    }

    private Checked check(TemplateDraft draft) {
        String title = draft.title() == null ? "" : draft.title().strip();
        if (title.isEmpty() || title.length() > CourseOutlines.MAX_TITLE) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "TEMPLATE_INVALID", "Tên mẫu từ 1 đến " + CourseOutlines.MAX_TITLE + " ký tự.");
        }
        String description = draft.description() == null ? "" : draft.description().strip();
        if (description.length() > 2_000) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "TEMPLATE_INVALID", "Mô tả tối đa 2.000 ký tự.");
        }
        if (!"en".equals(draft.teachingLanguage()) && !"vi".equals(draft.teachingLanguage())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "TEMPLATE_INVALID", "Ngôn ngữ dạy là en hoặc vi.");
        }
        List<String> levels = new ArrayList<>();
        for (String level : draft.levels() == null ? List.<String>of() : draft.levels()) {
            String clean = level == null ? "" : level.strip();
            if (!clean.isEmpty() && !levels.contains(clean)) {
                levels.add(clean.length() > 20 ? clean.substring(0, 20) : clean);
            }
        }
        if (levels.size() > 6) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "TEMPLATE_INVALID", "Tối đa 6 cấp độ.");
        }
        Boolean worldOk = jdbc.sql("SELECT EXISTS (SELECT 1 FROM worlds WHERE slug = :slug)").param("slug", draft.world() == null ? "" : draft.world()).query(Boolean.class).single();
        if (!worldOk) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "TEMPLATE_INVALID", "Thế giới không có.");
        }
        if (draft.outline() == null || !draft.outline().isObject()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "TEMPLATE_INVALID", "Thiếu khung khoá học.");
        }
        // Tên và mô tả của khung lấy từ mẫu, không từ outline người gửi.
        ObjectNode raw = draft.outline().deepCopy();
        raw.put("title", title);
        raw.put("description", description);
        ObjectNode outline;
        try {
            outline = CourseOutlines.normalize(json, raw, TYPES, MAX_ACTIVITIES, false);
        } catch (CourseOutlines.Invalid e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, e.code(), e.getMessage());
        }
        return new Checked(title, description.isEmpty() ? null : description, draft.world(), draft.teachingLanguage(), CourseSubjects.of(draft.subject()), levels, outline);
    }

    private static Map<String, Object> summaryPayload(Checked c) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("title", c.title());
        payload.put("world", c.world());
        payload.put("modules", c.outline().path("modules").size());
        return payload;
    }

    private TemplateDetail detail(String sql, UUID id) {
        return jdbc.sql(sql).param("id", id).query((rs, i) -> new TemplateDetail(summary(rs), read(rs.getString("outline_json")))).optional().orElseThrow(TemplateService::notFound);
    }

    private static TemplateSummary summary(ResultSet rs) throws SQLException {
        return new TemplateSummary(rs.getObject("id", UUID.class), rs.getString("title"), rs.getString("description"), rs.getString("world"), rs.getString("teaching_language"), rs.getString("subject"), levels(rs),
                rs.getInt("modules"), rs.getInt("lessons"), rs.getInt("activities"), instant(rs.getObject("published_at", OffsetDateTime.class)),
                instant(rs.getObject("created_at", OffsetDateTime.class)), instant(rs.getObject("updated_at", OffsetDateTime.class)));
    }

    private static List<String> levels(ResultSet rs) throws SQLException {
        Array array = rs.getArray("levels");
        List<String> out = new ArrayList<>();
        if (array != null) {
            for (Object level : (Object[]) array.getArray()) {
                out.add((String) level);
            }
            array.free();
        }
        return out;
    }

    private static Instant instant(OffsetDateTime time) {
        return time == null ? null : time.toInstant();
    }

    private JsonNode read(String text) {
        try {
            return json.readTree(text);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("outline của mẫu không phải JSON", e);
        }
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "TEMPLATE_NOT_FOUND", "Không tìm thấy mẫu khoá học.");
    }
}
