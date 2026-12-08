package com.moovpark.moovapp.content.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Xuất bản: chụp cả cây nháp thành một dòng {@code course_versions} bất biến (plan mục 4.8). Học sinh (tuần 4) chỉ đọc
 * bản này, nên bản đang sửa dở không bao giờ lộ ra ngoài.
 */
@Service
class CoursePublishService {

    /** Phiên bản của chính định dạng snapshot, để player sau này đọc được cả bản cũ khi định dạng đổi. */
    // 2: mỗi bài học có danh sách `activities` kèm nội dung đầy đủ (có đáp án). Bản 1 chưa có bài tập.
    /** 11: khoá nhiều ngôn ngữ (V83): {@code languages} (ngôn ngữ gốc trước) ở gốc, và {@code texts: {<ngôn ngữ>: {...}}} ở khoá, chương, bài học (tên) và bài tập (tên, nội dung đầy đủ cùng khung bài gốc, không bản stale); bản cũ coi như chỉ có ngôn ngữ gốc. 10: loại bài {@code APP_BUILDER} (Xưởng App, B28: dự án mẫu, rubric, ảnh và âm thanh của bài). 9: loại bài {@code CODE_TEXT} (lập trình bằng chữ, B27: ngôn ngữ, mã khởi đầu, bộ test, lời giải mẫu). 8: loại bài {@code PASSAGE} và cấu hình đề thi của bài học EXAM ({@code sectionMinutes}, {@code scoreScale}, {@code scoreTable}, B25). 7: loại bài {@code CODE_GRID} (lập trình Robot, B24: lưới, khối cho phép, lời giải mẫu). 6: bài tập có {@code hintEnabled} (Auto-Hint, B18; bài lưu trước đó coi là tắt). 5: thẻ từ vựng có {@code id}, {@code phonetic}, {@code example} (B14; bài lưu trước B14 chưa có id thì id suy từ mặt trước lúc đọc). 4: thêm {@code world} (V27). 3: giờ làm bài và phần của đề thi. */
    /** 14: loại bài {@code BLOCK_JR} (Sân khấu Bé, J1: đề, dự án mẫu {@code starterMediaId}, rubric; snapshot không đổi hình dạng). 13: loại bài {@code BLOCK_STAGE} (Sân khấu Khối, S1: đề, dự án mẫu {@code starterMediaId}, rubric; snapshot không đổi hình dạng). 12: thế giới riêng của trung tâm (V87): {@code customWorldId} ở gốc (chỉ id: học sinh luôn thấy bản xuất bản MỚI NHẤT của thế giới; cảnh không nằm trong snapshot). */
    private static final int SNAPSHOT_SCHEMA = 14;

    record PublishResult(int version, Instant publishedAt) {
    }

    private final JdbcClient jdbc;
    private final CourseTreeService tree;
    private final AuditLog audit;
    private final ObjectMapper json;
    private final CourseTextService texts;

    CoursePublishService(JdbcClient jdbc, CourseTreeService tree, AuditLog audit, ObjectMapper json, CourseTextService texts) {
        this.texts = texts;
        this.jdbc = jdbc;
        this.tree = tree;
        this.audit = audit;
        this.json = json;
    }

    /**
     * Cùng khoá với mọi thao tác sửa cây ({@link CourseTreeService#lockCourse}): đang xuất bản thì không ai sửa được, và
     * hai lần xuất bản song song đi lần lượt (lần hai thấy "không có gì mới").
     *
     * @throws ApiException 409 {@code COURSE_EMPTY} (chưa có module), 409 {@code MODULE_EMPTY} (module chưa có bài),
     *                      409 {@code LESSON_EMPTY} (bài học chưa có bài tập), 409 {@code NOTHING_TO_PUBLISH} (cây nháp
     *                      giống hệt bản đã xuất bản)
     */
    @Transactional
    PublishResult publish(UUID centerId, UUID courseId, UUID actorStaffId) {
        tree.lockCourse(centerId, courseId);
        CourseTreeService.CourseTree draft = tree.load(centerId, courseId);

        if (draft.modules().isEmpty()) {
            throw new ApiException(HttpStatus.CONFLICT, "COURSE_EMPTY", "Khoá chưa có module nào để xuất bản.");
        }
        for (CourseTreeService.ModuleNode module : draft.modules()) {
            if (module.lessons().isEmpty()) {
                throw new ApiException(HttpStatus.CONFLICT, "MODULE_EMPTY", "Module \"" + module.title() + "\" chưa có bài học. Thêm bài hoặc xoá module.");
            }
            for (CourseTreeService.LessonNode lesson : module.lessons()) {
                // Bài học không có bài tập thì học sinh mở ra một trang trống.
                if (lesson.activities().isEmpty()) {
                    throw new ApiException(HttpStatus.CONFLICT, "LESSON_EMPTY", "Bài học \"" + lesson.title() + "\" chưa có bài tập. Thêm bài tập hoặc xoá bài học.");
                }
                // Phần (kỹ năng) và bài viết chỉ có trong đề thi. ActivityService và updateLesson đã giữ luật này lúc ghi; kiểm tra lại ở đây
                // vì CHECK của DB không đọc được bảng khác, và một bản xuất bản sai thì không sửa được (course_versions bất biến).
                if (!"EXAM".equals(lesson.kind()) && lesson.activities().stream().anyMatch(a -> a.section() != null || "WRITING".equals(a.type()))) {
                    throw new ApiException(HttpStatus.CONFLICT, "LESSON_INVALID", "Bài học \"" + lesson.title() + "\" có bài viết hoặc phần của đề thi nhưng không phải đề thi.");
                }
            }
        }
        Map<UUID, ExamConfigService.Config> examConfigs = loadExamConfigs(courseId);
        checkExamConfigs(draft, examConfigs);
        checkCustomWorld(centerId, draft);
        if (!draft.hasUnpublishedChanges()) {
            throw new ApiException(HttpStatus.CONFLICT, "NOTHING_TO_PUBLISH", "Không có thay đổi nào chưa xuất bản.");
        }

        int version = jdbc.sql("SELECT COALESCE(max(version), 0) + 1 FROM course_versions WHERE course_id = :course")
                .param("course", courseId).query(Integer.class).single();
        UUID versionId = jdbc.sql("""
                        INSERT INTO course_versions (center_id, course_id, version, snapshot, published_by)
                        VALUES (:center, :course, :version, CAST(:snapshot AS jsonb), :actor)
                        RETURNING id""")
                .param("center", centerId).param("course", courseId).param("version", version)
                .param("snapshot", snapshotJson(draft, loadActivities(courseId), examConfigs, texts.snapshotTexts(courseId))).param("actor", actorStaffId).query(UUID.class).single();
        // Media của bản này: xoá media đang nằm trong bản MỚI NHẤT bị chặn (MEDIA_IN_USE), media chỉ còn ở bản cũ thì xoá được.
        jdbc.sql("""
                        INSERT INTO course_version_media (version_id, media_id)
                        SELECT DISTINCT :version, am.media_id FROM activity_media am JOIN activities a ON a.id = am.activity_id
                         WHERE a.course_id = :course""")
                .param("version", versionId).param("course", courseId).update();
        // clock_timestamp(): xem CourseTreeService.touch. Lần sửa nào sau đây cũng có updated_at lớn hơn published_at.
        Instant publishedAt = jdbc.sql("UPDATE courses SET published_at = clock_timestamp() WHERE id = :id RETURNING published_at")
                .param("id", courseId).query((rs, i) -> rs.getObject("published_at", OffsetDateTime.class).toInstant()).single();

        audit.record(AuditLog.ACTOR_STAFF, actorStaffId, centerId, "content.course_publish", "course", courseId.toString(),
                Map.of("version", version, "modules", draft.modules().size(),
                        "lessons", draft.modules().stream().mapToInt(m -> m.lessons().size()).sum(),
                        "activities", draft.modules().stream().flatMap(m -> m.lessons().stream()).mapToInt(l -> l.activities().size()).sum()));
        return new PublishResult(version, publishedAt);
    }

    /** Cấu hình của các bài học EXAM của khoá (một câu SELECT). */
    private Map<UUID, ExamConfigService.Config> loadExamConfigs(UUID courseId) {
        Map<UUID, ExamConfigService.Config> out = new LinkedHashMap<>();
        jdbc.sql("SELECT id, section_minutes::text AS minutes, score_scale, score_table::text AS tbl FROM lessons WHERE course_id = :course AND kind = 'EXAM'")
                .param("course", courseId)
                .query((rs, i) -> {
                    try {
                        List<ExamConfigService.SectionTime> minutes = rs.getString("minutes") == null ? List.of()
                                : json.readValue(rs.getString("minutes"), new com.fasterxml.jackson.core.type.TypeReference<List<ExamConfigService.SectionTime>>() {
                                });
                        Map<String, List<ExamConfigService.Row>> table = rs.getString("tbl") == null ? Map.of()
                                : json.readValue(rs.getString("tbl"), new com.fasterxml.jackson.core.type.TypeReference<LinkedHashMap<String, List<ExamConfigService.Row>>>() {
                                });
                        out.put(rs.getObject("id", UUID.class), new ExamConfigService.Config(minutes, rs.getString("score_scale"), table));
                    } catch (JsonProcessingException e) {
                        throw new IllegalStateException("Cấu hình đề thi đã lưu không đọc được", e);
                    }
                    return null;
                }).list();
        return out;
    }

    /**
     * Thế giới riêng gắn vào khoá phải còn đúng lúc xuất bản: đã xuất bản, chưa lưu trữ và chép từ đúng thế giới mẫu của khoá. Gắn (PATCH) và lưu trữ thế giới đã giữ luật này; kiểm lại vì snapshot
     * không sửa được (course_versions bất biến) và vì khoá DB chỉ bảo đảm thế giới là của trung tâm.
     */
    private void checkCustomWorld(UUID centerId, CourseTreeService.CourseTree draft) {
        if (draft.customWorldId() == null) {
            return;
        }
        boolean valid = jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM center_worlds WHERE id = :id AND center_id = :center AND published_scene IS NOT NULL AND archived_at IS NULL AND base_world = :world)""")
                .param("id", draft.customWorldId()).param("center", centerId).param("world", draft.world()).query(Boolean.class).single();
        if (!valid) {
            throw new ApiException(HttpStatus.CONFLICT, "COURSE_WORLD_INVALID", "Thế giới riêng của khoá chưa xuất bản, đã lưu trữ hoặc khác thế giới mẫu của khoá: chọn lại ở Studio.");
        }
    }

    /**
     * Đề có giờ theo phần: mọi bài tập phải thuộc một phần, và các phần phải khớp đúng với tên phần có giờ (thiếu thì có phần không có đồng hồ, thừa thì có giờ của phần
     * không tồn tại). Bảng quy đổi chỉ cho phần có trong đề. Kiểm lúc xuất bản vì bản xuất bản sai thì không sửa được (course_versions bất biến).
     *
     * @throws ApiException 409 {@code EXAM_CONFIG_MISMATCH}
     */
    private static void checkExamConfigs(CourseTreeService.CourseTree draft, Map<UUID, ExamConfigService.Config> configs) {
        for (CourseTreeService.ModuleNode module : draft.modules()) {
            for (CourseTreeService.LessonNode lesson : module.lessons()) {
                ExamConfigService.Config config = configs.get(lesson.id());
                if (config == null) {
                    continue;
                }
                java.util.Set<String> sections = new java.util.LinkedHashSet<>();
                boolean general = false;
                for (CourseTreeService.ActivityNode activity : lesson.activities()) {
                    if (activity.section() == null) {
                        general = true;
                    } else {
                        sections.add(activity.section());
                    }
                }
                if (!config.sections().isEmpty()) {
                    if (general) {
                        throw mismatch(lesson.title(), "đề có giờ theo phần thì mọi bài tập phải thuộc một phần");
                    }
                    // Đúng cả tên lẫn THỨ TỰ: học sinh làm các phần theo thứ tự của danh sách giờ, còn bài tập hiện theo thứ tự soạn.
                    if (!List.copyOf(sections).equals(config.sections().stream().map(ExamConfigService.SectionTime::name).toList())) {
                        throw mismatch(lesson.title(), "các phần có giờ phải khớp đúng, theo đúng thứ tự, với các phần của bài tập (" + String.join(", ", sections) + ")");
                    }
                }
                if (!sections.containsAll(config.scoreTable().keySet())) {
                    throw mismatch(lesson.title(), "bảng quy đổi có phần không tồn tại trong đề");
                }
            }
        }
    }

    private static ApiException mismatch(String lessonTitle, String detail) {
        return new ApiException(HttpStatus.CONFLICT, "EXAM_CONFIG_MISMATCH", "Đề thi \"" + lessonTitle + "\": " + detail + ".");
    }

    /** Nội dung đầy đủ (có đáp án) của mọi bài tập của khoá, theo bài học. Một câu SELECT cho cả khoá. */
    private Map<UUID, List<Map<String, Object>>> loadActivities(UUID courseId) {
        Map<UUID, List<Map<String, Object>>> byLesson = new LinkedHashMap<>();
        jdbc.sql("SELECT id, lesson_id, type, title, points, section, hint_enabled, content::text AS content FROM activities WHERE course_id = :course ORDER BY position")
                .param("course", courseId)
                .query((rs, i) -> {
                    Map<String, Object> activity = new LinkedHashMap<>();
                    activity.put("id", rs.getObject("id", UUID.class));
                    activity.put("type", rs.getString("type"));
                    activity.put("title", rs.getString("title"));
                    activity.put("points", rs.getInt("points"));
                    activity.put("section", rs.getString("section"));
                    activity.put("hintEnabled", rs.getBoolean("hint_enabled"));
                    try {
                        activity.put("content", json.readTree(rs.getString("content")));
                    } catch (JsonProcessingException e) {
                        throw new IllegalStateException("Nội dung bài đã lưu không phải JSON", e);
                    }
                    byLesson.computeIfAbsent(rs.getObject("lesson_id", UUID.class), k -> new java.util.ArrayList<>()).add(activity);
                    return null;
                }).list();
        return byLesson;
    }

    private String snapshotJson(CourseTreeService.CourseTree draft, Map<UUID, List<Map<String, Object>>> activities, Map<UUID, ExamConfigService.Config> examConfigs,
                                Map<String, Object> texts) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("schema", SNAPSHOT_SCHEMA);
        snapshot.put("courseId", draft.id());
        snapshot.put("title", draft.title());
        snapshot.put("description", draft.description());
        snapshot.put("world", draft.world());
        if (draft.customWorldId() != null) {
            snapshot.put("customWorldId", draft.customWorldId().toString());
        }
        snapshot.put("languages", draft.languages());
        putTexts(snapshot, texts, "course", draft.id());
        snapshot.put("modules", draft.modules().stream().map(m -> module(m, activities, examConfigs, texts)).toList());
        try {
            return json.writeValueAsString(snapshot);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Không dựng được snapshot khoá " + draft.id(), e);
        }
    }

    private static Map<String, Object> module(CourseTreeService.ModuleNode module, Map<UUID, List<Map<String, Object>>> activities, Map<UUID, ExamConfigService.Config> examConfigs,
                                              Map<String, Object> texts) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", module.id());
        out.put("title", module.title());
        putTexts(out, texts, "module", module.id());
        List<Map<String, Object>> lessons = module.lessons().stream().map(lesson -> {
            Map<String, Object> l = new LinkedHashMap<>();
            l.put("id", lesson.id());
            l.put("title", lesson.title());
            l.put("kind", lesson.kind());
            putTexts(l, texts, "lesson", lesson.id());
            l.put("timeLimitMinutes", lesson.timeLimitMinutes());
            ExamConfigService.Config config = examConfigs.get(lesson.id());
            if (config != null) {
                l.put("sectionMinutes", config.sections());
                l.put("scoreScale", config.scoreScale());
                l.put("scoreTable", config.scoreTable());
            }
            List<Map<String, Object>> lessonActivities = activities.getOrDefault(lesson.id(), List.of());
            lessonActivities.forEach(a -> putTexts(a, texts, "activity", (UUID) a.get("id")));
            l.put("activities", lessonActivities);
            return l;
        }).toList();
        out.put("lessons", lessons);
        return out;
    }

    /** {@code texts} của một đối tượng (loại, id) nếu có bản chữ ở ngôn ngữ thêm nào; không có thì không thêm khoá (snapshot không phình với khoá một ngôn ngữ). */
    @SuppressWarnings("unchecked")
    private static void putTexts(Map<String, Object> target, Map<String, Object> texts, String kind, UUID id) {
        Object ofKind = texts.get(kind);
        if (ofKind instanceof Map<?, ?> byId && byId.get(id) instanceof Map<?, ?> byLang && !byLang.isEmpty()) {
            target.put("texts", (Map<String, Object>) byLang);
        }
    }
}
