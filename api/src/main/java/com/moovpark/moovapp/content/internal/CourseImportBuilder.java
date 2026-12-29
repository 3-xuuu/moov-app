package com.moovpark.moovapp.content.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.content.CourseImports;
import com.moovpark.moovapp.content.StudioDrafts;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Đường DỰNG DUY NHẤT của khoá và đề thi từ bản mô tả (lát I4): nhập khoá do AI dựng sẵn ({@link #build}), AI tạo cả khoá và tạo đề ({@link CourseBuilder}) đều đi qua đây nên không có hai
 * đường lệch nhau. Vẫn đi qua ĐÚNG các dịch vụ của Studio ({@link CourseService}, {@link CourseTreeService}, {@link ActivityService}, {@link ExamConfigService},
 * {@link CapstoneFlagService}), nên hạn mức, luật đề thi, kiểm tra media và {@code ActivityCodec} áp dụng như khi tạo tay; MỘT transaction cho cả khoá (một chỗ sai thì không có khoá nào).
 *
 * <p>Khác đường cũ: không đọc lại cả cây sau mỗi chương, bài học hay lô bài tập (id lấy từ {@code RETURNING}; khoá học khoá MỘT lần, {@code touch} MỘT lần), vì khoá nhập có hàng trăm bài tập.</p>
 *
 * <p>Thứ tự trong một đề (phụ thuộc lẫn nhau, không đảo được): thêm bài học → ghi VAI TRÒ (bài dự án chỉ vào được đề đã là {@code CERT}) → thêm bài tập → ghi cấu hình đầy đủ (phần có giờ,
 * luật thi, luật bốc theo id bài tập vừa có) → đánh dấu dự án tốt nghiệp. Cuối cả khoá: chạy lại luật xuất bản về đề thi và dự án tốt nghiệp ({@link CoursePublishService#checkExamAndCapstoneRules}).</p>
 */
@Service
class CourseImportBuilder {

    /** Chuỗi ĐÚNG dạng {@code frame:<id>} là id media tạm (xem {@link ImportValidator}). */
    private static final Pattern FRAME = Pattern.compile("frame:([A-Za-z0-9._-]{1,64})");

    private final JdbcClient jdbc;
    private final CourseService courses;
    private final CourseTreeService tree;
    private final ActivityService activities;
    private final ExamConfigService examConfigs;
    private final CapstoneFlagService capstones;
    private final CoursePublishService publish;
    private final PracticeSetService practiceSets;

    CourseImportBuilder(JdbcClient jdbc, CourseService courses, CourseTreeService tree, ActivityService activities, ExamConfigService examConfigs, CapstoneFlagService capstones,
                        CoursePublishService publish, PracticeSetService practiceSets) {
        this.practiceSets = practiceSets;
        this.jdbc = jdbc;
        this.courses = courses;
        this.tree = tree;
        this.activities = activities;
        this.examConfigs = examConfigs;
        this.capstones = capstones;
        this.publish = publish;
    }

    /**
     * Dựng khoá nháp mới của trung tâm.
     *
     * @param mediaRows media đã có ở thư viện của trung tâm: id trong {@code media[]} của bản nháp, rồi locale ({@code ""} là ảnh dùng cho mọi ngôn ngữ), ra id {@code media_assets}.
     *                  Ảnh của khoá lấy bản có {@code locale = teachingLanguage}, không có thì bản không locale. {@code null}: bản nháp không dùng id media tạm (đường AI cũ)
     * @return id khoá mới (chưa xuất bản)
     * @throws ApiException các lỗi của Studio ({@code CENTER_NOT_EDITABLE}, {@code MODULE_LIMIT}, {@code LESSON_LIMIT}, {@code ACTIVITY_LIMIT}, {@code ACTIVITY_INVALID},
     *                      {@code EXAM_CONFIG_INVALID}), 400 {@code MEDIA_NOT_IMPORTED}, 409 {@code EXAM_CONFIG_MISMATCH}, {@code CAPSTONE_INVALID}
     */
    @Transactional
    UUID build(UUID centerId, UUID staffId, CourseImports.Draft draft, Map<String, Map<String, UUID>> mediaRows) {
        return build(centerId, staffId, draft, mediaRows, true);
    }

    /**
     * @param checkPublishRules chạy luật xuất bản về đề thi và dự án tốt nghiệp ở cuối (nhập khoá dựng sẵn: có). Đường AI tạo khoá và mẫu khoá học KHÔNG bật: việc dựng đó chưa từng bị từ chối
     *                          vì luật này, và AI đã tốn tiền trước khi tới bước dựng; lỗi đó vẫn lộ ra lúc giáo viên xuất bản như trước.
     */
    @Transactional
    UUID build(UUID centerId, UUID staffId, CourseImports.Draft draft, Map<String, Map<String, UUID>> mediaRows, boolean checkPublishRules) {
        UUID courseId = courses.create(centerId, draft.title(), staffId, draft.subject(), draft.teachingLanguage()).id();
        jdbc.sql("""
                        UPDATE courses SET description = :description, levels = CAST(:levels AS text[]), world = COALESCE(:world, world)
                         WHERE id = :id""")
                .param("description", draft.description()).param("levels", (draft.levels() == null ? List.<String>of() : draft.levels()).toArray(String[]::new))
                .param("world", draft.world()).param("id", courseId).update();
        tree.lockCourse(centerId, courseId);
        Function<String, UUID> frames = mediaRows == null ? null : frameResolver(draft.teachingLanguage(), mediaRows);
        for (CourseImports.ModuleImport module : draft.modules()) {
            lessons(centerId, courseId, tree.insertModule(centerId, courseId, module.title()), module, frames);
        }
        tree.touch(courseId);
        if (checkPublishRules) {
            publish.checkExamAndCapstoneRules(centerId, courseId);
        }
        return courseId;
    }

    private List<UUID> lessons(UUID centerId, UUID courseId, UUID moduleId, CourseImports.ModuleImport module, Function<String, UUID> frames) {
        List<UUID> ids = new ArrayList<>();
        for (CourseImports.LessonImport lesson : module.lessons()) {
            try {
                ids.add(lesson(centerId, courseId, moduleId, lesson, frames).lessonId());
            } catch (ApiException e) {
                // Lỗi của dịch vụ Studio chỉ nói "Bài thứ N" trong một bài học: thêm chương và bài học để biết lỗi nằm ở đâu trong khoá hàng trăm bài tập.
                throw new ApiException(e.status(), e.code(), "Chương \"" + module.title() + "\", bài học \"" + lesson.title() + "\": " + e.getMessage(), e.details());
            }
        }
        return ids;
    }

    /**
     * Thêm các chương vào khoá nháp đã có, hoặc (có {@code targetModule}) thêm bài học của chúng vào chương đó. Chương đích đã bị xoá thì thêm thành chương mới. Đề chứng chỉ vẫn nằm cuối khoá.
     */
    @Transactional
    void append(UUID centerId, UUID courseId, UUID targetModule, List<CourseImports.ModuleImport> modules) {
        tree.lockCourse(centerId, courseId);
        boolean existing = targetModule != null && jdbc.sql("SELECT EXISTS (SELECT 1 FROM course_modules WHERE id = :id AND course_id = :course)")
                .param("id", targetModule).param("course", courseId).query(Boolean.class).single();
        for (CourseImports.ModuleImport module : modules) {
            if (existing) {
                List<UUID> added = lessons(centerId, courseId, targetModule, module, null);
                // Bài kiểm tra cuối chương đang có vẫn ở cuối chương, trừ khi phần thêm mang bài kiểm tra riêng của nó (khi đó mỗi bài kiểm tra đứng sau đúng phần nó ôn).
                if (module.lessons().stream().noneMatch(l -> "CHECKPOINT".equals(l.examRole()))) {
                    tree.placeBeforeCheck(targetModule, added);
                }
                added.forEach(id -> tree.placeByCert(targetModule, id));
            } else {
                UUID added = tree.insertModule(centerId, courseId, module.title());
                lessons(centerId, courseId, added, module, null);
                tree.placeModuleByCert(courseId, added);
            }
        }
        tree.touch(courseId);
    }

    /** Thêm MỘT bài học (cả đề) vào chương của khoá nháp đã có; cùng đường với {@link #build}. */
    @Transactional
    Added addLesson(UUID centerId, UUID courseId, UUID moduleId, CourseImports.LessonImport lesson) {
        tree.lockCourse(centerId, courseId);
        // Kiểm lại dưới khoá khoá học: job AI kiểm lúc xếp việc, giữa đó có thể đã có đề chứng chỉ khác (job thứ hai, hay giáo viên tự đặt vai trò).
        if ("CERT".equals(lesson.examRole())
                && jdbc.sql("SELECT EXISTS (SELECT 1 FROM lessons WHERE course_id = :course AND exam_role = 'CERT')").param("course", courseId).query(Boolean.class).single()) {
            throw new ApiException(HttpStatus.CONFLICT, "CERT_EXAM_EXISTS", "Khoá đã có đề chứng chỉ.");
        }
        Added added = lesson(centerId, courseId, moduleId, lesson, null);
        tree.placeByCert(moduleId, added.lessonId());
        tree.touch(courseId);
        return added;
    }

    /** @param activityIds id các bài tập vừa tạo, đúng thứ tự trong bản mô tả */
    record Added(UUID lessonId, List<UUID> activityIds) {
    }

    private Added lesson(UUID centerId, UUID courseId, UUID moduleId, CourseImports.LessonImport l, Function<String, UUID> frames) {
        boolean exam = "EXAM".equals(l.kind());
        UUID lessonId = tree.insertLesson(centerId, courseId, moduleId, l.title(), l.kind(), l.timeLimitMinutes());
        if (l.plan() != null && l.plan().isArray() && !l.plan().isEmpty()) {
            jdbc.sql("UPDATE lessons SET plan = CAST(:plan AS jsonb) WHERE id = :id").param("plan", l.plan().toString()).param("id", lessonId).update();
        }
        if (l.teacherNote() != null) {
            jdbc.sql("UPDATE lessons SET teacher_note = :note WHERE id = :id").param("note", l.teacherNote()).param("id", lessonId).update();
        }
        if (l.practiceSet() != null) {
            practiceSets.write(lessonId, l.practiceSet());
        }
        // Vai trò TRƯỚC bài tập: bài dự án chỉ vào được đề đã là CERT (ActivityService.checkExamRules).
        if (exam && l.examRole() != null) {
            examConfigs.put(centerId, courseId, lessonId, new ExamConfigService.Config(List.of(), "NONE", Map.of(), l.examRole(), null, null));
        }
        List<ActivityService.NewActivity> items = new ArrayList<>();
        for (CourseImports.ActivityImport a : l.activities()) {
            StudioDrafts.ActivityDraft d = a.activity();
            items.add(new ActivityService.NewActivity(d.type(), d.title(), d.points(), d.section(), frames == null ? d.content() : replaceFrames(d.content(), frames), d.hintEnabled()));
        }
        List<UUID> ids = items.isEmpty() ? List.of() : activities.insertAll(centerId, courseId, lessonId, items);
        for (int i = 0; i < ids.size(); i++) {
            JsonNode meta = l.activities().get(i).meta();
            if (meta != null) {
                jdbc.sql("UPDATE activities SET meta = CAST(:meta AS jsonb) WHERE id = :id").param("meta", meta.toString()).param("id", ids.get(i)).update();
            }
        }
        CourseImports.ExamSpec spec = l.exam();
        if (exam && spec != null) {
            examConfigs.put(centerId, courseId, lessonId, new ExamConfigService.Config(sections(spec), spec.scoreScale() == null ? "NONE" : spec.scoreScale(), Map.of(), l.examRole(), ruleSet(spec.rules()), draw(spec, l.activities(), ids)));
        }
        if (l.capstone()) {
            capstones.set(centerId, courseId, lessonId, true);
        }
        return new Added(lessonId, ids);
    }

    private static List<ExamConfigService.SectionTime> sections(CourseImports.ExamSpec spec) {
        return spec.sections().stream().map(s -> new ExamConfigService.SectionTime(s.name(), s.minutes())).toList();
    }

    static ExamConfigService.ExamRuleSet ruleSet(StudioDrafts.ExamRulesDraft r) {
        return r == null ? null : new ExamConfigService.ExamRuleSet(r.passScore(), r.maxAttempts(), r.waitHours(), r.minLessonsDone(), r.requiresMock(), r.passMode(), r.passCount(),
                r.shuffleQuestions(), r.shuffleOptions(), r.showAnswers(), r.scoreCounts());
    }

    /** Bốc cả đề, hoặc theo nhóm (thẻ của từng câu gắn với id bài tập vừa tạo); không luật thì không ghi luật bốc (câu có thẻ mà không có luật thì lần thi nào cũng lấy hết nhóm). */
    private static ExamConfigService.ExamDrawConfig draw(CourseImports.ExamSpec spec, List<CourseImports.ActivityImport> items, List<UUID> ids) {
        if (spec.drawAll() != null) {
            return new ExamConfigService.ExamDrawConfig(Map.of(), List.of(), spec.drawAll());
        }
        if (spec.drawRules().isEmpty()) {
            return null;
        }
        Map<UUID, String> tags = new LinkedHashMap<>();
        for (int i = 0; i < ids.size(); i++) {
            if (items.get(i).tag() != null) {
                tags.put(ids.get(i), items.get(i).tag());
            }
        }
        return new ExamConfigService.ExamDrawConfig(tags, spec.drawRules().stream().map(r -> new ExamConfigService.ExamDrawRule(r.tag(), r.count())).toList(), null);
    }

    // ── Media tạm ────────────────────────────────────────────────────────────

    /** {@code frame:<id>} thành id media thật theo ngôn ngữ của khoá: bản cùng ngôn ngữ, không có thì bản không locale. */
    private static Function<String, UUID> frameResolver(String language, Map<String, Map<String, UUID>> rows) {
        return id -> {
            Map<String, UUID> byLocale = rows.get(id);
            UUID found = byLocale == null ? null : byLocale.getOrDefault(language, byLocale.get(""));
            if (found == null) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "MEDIA_NOT_IMPORTED", "Media \"" + id + "\" chưa có trong thư viện của trung tâm (hoặc không có bản " + language + ").");
            }
            return found;
        };
    }

    /** Bản sao của nội dung với chuỗi ĐÚNG dạng {@code frame:<id>} thành UUID thật (codec đọc strict, không nhận chuỗi lạ ở trường UUID). */
    static JsonNode replaceFrames(JsonNode node, Function<String, UUID> resolve) {
        if (node == null) {
            return null;
        }
        if (node.isTextual()) {
            Matcher m = FRAME.matcher(node.asText());
            return m.matches() ? JsonNodeFactory.instance.textNode(resolve.apply(m.group(1)).toString()) : node;
        }
        if (node.isObject()) {
            ObjectNode copy = JsonNodeFactory.instance.objectNode();
            node.fields().forEachRemaining(e -> copy.set(e.getKey(), replaceFrames(e.getValue(), resolve)));
            return copy;
        }
        if (node.isArray()) {
            ArrayNode copy = JsonNodeFactory.instance.arrayNode();
            node.forEach(item -> copy.add(replaceFrames(item, resolve)));
            return copy;
        }
        return node;
    }
}
