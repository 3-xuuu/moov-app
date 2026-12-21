package com.moovpark.moovapp.content.internal;

import com.moovpark.moovapp.content.StudioDrafts;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Dựng cả một khoá nháp từ bản mô tả (B19b: AI tạo cả khoá, dịch khoá), đi qua ĐÚNG các dịch vụ mà Studio dùng cho từng thao tác tay ({@link CourseService#create}, {@link CourseTreeService#addModule},
 * {@code addLesson}, {@link ActivityService#createBatch}): hạn mức chương, bài học, bài tập, luật đề thi, kiểm tra media và {@code ActivityCodec} không bị bỏ qua. MỘT transaction cho cả khoá: một bài sai thì không có khoá nào
 * được tạo. Public chỉ để {@link StudioDrafts} (cổng của module cho {@code ai}) gọi; module khác không dùng trực tiếp.
 *
 * <p>Mỗi {@code addModule}/{@code addLesson} đọc lại cả cây (câu SELECT cố định mỗi lần), nên dựng khoá lớn tốn O(số chương + số bài học) lần đọc: chấp nhận được vì trần là 60 bài học mỗi lượt và việc chạy hiếm
 * (vài lượt mỗi ngày mỗi trung tâm).</p>
 */
@Service
public class CourseBuilder {

    private final JdbcClient jdbc;
    private final CourseService courses;
    private final CourseTreeService tree;
    private final ActivityService activities;
    private final ExamConfigService examConfigs;

    CourseBuilder(JdbcClient jdbc, CourseService courses, CourseTreeService tree, ActivityService activities, ExamConfigService examConfigs) {
        this.jdbc = jdbc;
        this.courses = courses;
        this.tree = tree;
        this.activities = activities;
        this.examConfigs = examConfigs;
    }

    /** Kiểm luật thi bằng ĐÚNG bộ kiểm khi lưu tay ({@link ExamConfigService#validate}), để từ chối sớm lúc xếp job AI, trước khi tốn tiền. */
    public static void checkExamRules(StudioDrafts.ExamRulesDraft r) {
        ExamConfigService.ExamRuleSet rules = new ExamConfigService.ExamRuleSet(r.passScore(), r.maxAttempts(), r.waitHours(), r.minLessonsDone(), r.requiresMock(), r.passMode(), r.passCount(), r.shuffleQuestions(),
                r.shuffleOptions(), r.showAnswers(), r.scoreCounts());
        ExamConfigService.validate(new ExamConfigService.Config(List.of(), "NONE", java.util.Map.of(), null, rules, null));
    }

    /**
     * Dựng một đề thi nháp (Nhóm 12, lát X) vào chương đã có: bài học EXAM với giờ làm bài, các câu, rồi cấu hình đề (luật thi, luật bốc theo thẻ hoặc bốc cả đề) qua {@link ExamConfigService#put}, nên
     * luật kiểm cấu hình như khi lưu tay. MỘT transaction: câu sai hay cấu hình sai thì không còn bài học nào được tạo.
     */
    @Transactional
    public StudioDrafts.ExamCreated addExam(UUID centerId, UUID courseId, UUID moduleId, StudioDrafts.ExamDraft draft) {
        List<CourseTreeService.ModuleNode> after = tree.addLesson(centerId, courseId, moduleId, draft.title(), "EXAM", draft.minutes()).modules();
        List<CourseTreeService.LessonNode> lessons = after.stream().filter(m -> m.id().equals(moduleId)).findFirst().orElseThrow().lessons();
        UUID lessonId = lessons.get(lessons.size() - 1).id();
        List<ActivityService.NewActivity> items = new ArrayList<>();
        for (StudioDrafts.ExamQuestion q : draft.questions()) {
            StudioDrafts.ActivityDraft a = q.activity();
            items.add(new ActivityService.NewActivity(a.type(), a.title(), a.points(), a.section(), a.content(), false));
        }
        CourseTreeService.CourseTree saved = activities.createBatch(centerId, courseId, lessonId, items);
        List<CourseTreeService.ActivityNode> nodes = saved.modules().stream().flatMap(m -> m.lessons().stream()).filter(l -> l.id().equals(lessonId)).findFirst().orElseThrow().activities();
        ExamConfigService.ExamDrawConfig draw = null;
        if (draft.drawAll() != null) {
            draw = new ExamConfigService.ExamDrawConfig(java.util.Map.of(), List.of(), draft.drawAll());
        } else if (draft.drawPerTag() != null && !draft.drawPerTag().isEmpty()) {
            java.util.Map<UUID, String> tags = new java.util.LinkedHashMap<>();
            for (int i = 0; i < nodes.size() && i < draft.questions().size(); i++) {
                tags.put(nodes.get(i).id(), draft.questions().get(i).tag());
            }
            List<ExamConfigService.ExamDrawRule> rules = new ArrayList<>();
            draft.drawPerTag().forEach((tag, count) -> rules.add(new ExamConfigService.ExamDrawRule(tag, count)));
            draw = new ExamConfigService.ExamDrawConfig(tags, rules, null);
        }
        StudioDrafts.ExamRulesDraft r = draft.rules();
        ExamConfigService.ExamRuleSet rules = r == null ? null : new ExamConfigService.ExamRuleSet(r.passScore(), r.maxAttempts(), r.waitHours(), r.minLessonsDone(), r.requiresMock(), r.passMode(), r.passCount(),
                r.shuffleQuestions(), r.shuffleOptions(), r.showAnswers(), r.scoreCounts());
        examConfigs.put(centerId, courseId, lessonId, new ExamConfigService.Config(List.of(), "NONE", java.util.Map.of(), null, rules, draw));
        return new StudioDrafts.ExamCreated(lessonId, nodes.size());
    }

    /**
     * @return id khoá nháp mới (chưa xuất bản)
     * @throws com.moovpark.moovapp.shared.error.ApiException trung tâm không ACTIVE ({@code CENTER_NOT_EDITABLE}), vượt hạn mức ({@code MODULE_LIMIT}, {@code LESSON_LIMIT}, {@code ACTIVITY_LIMIT}), bài sai ({@code ACTIVITY_INVALID}
     *         kèm số thứ tự trong bài học)
     */
    @Transactional
    public UUID build(UUID centerId, UUID staffId, StudioDrafts.CourseDraft draft) {
        UUID courseId = courses.create(centerId, draft.title(), staffId, draft.subject(), draft.teachingLanguage()).id();
        jdbc.sql("""
                        UPDATE courses SET description = :description, levels = CAST(:levels AS text[]), world = COALESCE(:world, world)
                         WHERE id = :id""")
                .param("description", draft.description()).param("levels", draft.levels().toArray(String[]::new))
                .param("world", draft.world()).param("id", courseId).update();
        for (StudioDrafts.ModuleDraft module : draft.modules()) {
            List<CourseTreeService.ModuleNode> modules = tree.addModule(centerId, courseId, module.title()).modules();
            UUID moduleId = modules.get(modules.size() - 1).id();
            for (StudioDrafts.LessonDraft lesson : module.lessons()) {
                List<CourseTreeService.ModuleNode> after = tree.addLesson(centerId, courseId, moduleId, lesson.title(), lesson.kind(), lesson.timeLimitMinutes()).modules();
                List<CourseTreeService.LessonNode> lessons = after.stream().filter(m -> m.id().equals(moduleId)).findFirst().orElseThrow().lessons();
                UUID lessonId = lessons.get(lessons.size() - 1).id();
                if (lesson.plan() != null && lesson.plan().isArray() && !lesson.plan().isEmpty()) {
                    jdbc.sql("UPDATE lessons SET plan = CAST(:plan AS jsonb) WHERE id = :id").param("plan", lesson.plan().toString()).param("id", lessonId).update();
                }
                if (!lesson.activities().isEmpty()) {
                    List<ActivityService.NewActivity> items = new ArrayList<>();
                    for (StudioDrafts.ActivityDraft a : lesson.activities()) {
                        items.add(new ActivityService.NewActivity(a.type(), a.title(), a.points(), a.section(), a.content(), a.hintEnabled()));
                    }
                    activities.createBatch(centerId, courseId, lessonId, items);
                }
                // Đề của khoá AI tạo mang vai trò trong khung khoá (bài kiểm tra cuối chương: CHECKPOINT); không luật riêng nên thi lại thoải mái như đề thường.
                if ("EXAM".equals(lesson.kind()) && lesson.examRole() != null) {
                    examConfigs.put(centerId, courseId, lessonId, new ExamConfigService.Config(List.of(), "NONE", java.util.Map.of(), lesson.examRole(), null, null));
                }
            }
        }
        return courseId;
    }
}
