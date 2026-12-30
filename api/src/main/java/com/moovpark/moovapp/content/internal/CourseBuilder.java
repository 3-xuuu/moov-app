package com.moovpark.moovapp.content.internal;

import com.moovpark.moovapp.content.CourseImports;
import com.moovpark.moovapp.content.StudioDrafts;
import com.moovpark.moovapp.content.WritingRubrics;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Dựng cả một khoá nháp từ bản mô tả (B19b: AI tạo cả khoá, dịch khoá; mẫu khoá học) và một đề thi vào chương có sẵn: chuyển bản mô tả sang kiểu của lát I4 rồi đi qua {@link CourseImportBuilder},
 * đường dựng DUY NHẤT (cùng đường với nhập khoá do AI dựng sẵn). Mọi luật của Studio áp dụng như tạo tay; MỘT transaction cho cả khoá: một bài sai thì không có khoá nào được tạo. Public chỉ để
 * {@link StudioDrafts} (cổng của module cho {@code ai}) gọi; module khác không dùng trực tiếp.
 */
@Service
public class CourseBuilder {

    private final CourseImportBuilder importer;

    CourseBuilder(CourseImportBuilder importer) {
        this.importer = importer;
    }

    /** Kiểm luật thi bằng ĐÚNG bộ kiểm khi lưu tay ({@link ExamConfigService#validate}), để từ chối sớm lúc xếp job AI, trước khi tốn tiền. */
    public static void checkExamRules(StudioDrafts.ExamRulesDraft r) {
        ExamConfigService.validate(new ExamConfigService.Config(List.of(), "NONE", java.util.Map.of(), null, CourseImportBuilder.ruleSet(r), null));
    }

    /**
     * Dựng một đề thi nháp (Nhóm 12, lát X) vào chương đã có: bài học EXAM với giờ làm bài, các câu, rồi cấu hình đề (luật thi, luật bốc theo thẻ hoặc bốc cả đề), nên luật kiểm cấu hình như khi
     * lưu tay. MỘT transaction: câu sai hay cấu hình sai thì không còn bài học nào được tạo.
     */
    @Transactional
    public StudioDrafts.ExamCreated addExam(UUID centerId, UUID courseId, UUID moduleId, StudioDrafts.ExamDraft draft) {
        List<CourseImports.ActivityImport> questions = new ArrayList<>();
        draft.questions().forEach(q -> questions.add(new CourseImports.ActivityImport(new StudioDrafts.ActivityDraft(q.activity().type(), q.activity().title(), q.activity().points(),
                q.activity().section(), false, q.activity().content()), q.tag(), null)));
        List<CourseImports.DrawRule> rules = new ArrayList<>();
        if (draft.drawAll() == null && draft.drawPerTag() != null) {
            draft.drawPerTag().forEach((tag, count) -> rules.add(new CourseImports.DrawRule(tag, count)));
        }
        CourseImports.LessonImport lesson = new CourseImports.LessonImport(draft.title(), "EXAM", draft.minutes(), null, draft.examRole(), false, null,
                new CourseImports.ExamSpec(draft.sections().stream().map(s -> new CourseImports.ExamSection(s.name(), s.minutes())).toList(), draft.rules(), rules, draft.drawAll(), scaleOf(draft)), questions);
        CourseImportBuilder.Added added = importer.addLesson(centerId, courseId, moduleId, lesson);
        return new StudioDrafts.ExamCreated(added.lessonId(), added.activityIds().size());
    }

    /** Đề có bài viết IELTS hay TOEIC thì phải mang đúng thang của bộ đó, không thì xuất bản bị chặn ({@code CoursePublishService.checkWritingScales}). */
    private static String scaleOf(StudioDrafts.ExamDraft draft) {
        return draft.questions().stream().map(StudioDrafts.ExamQuestion::activity).filter(a -> "WRITING".equals(a.type()))
                .map(a -> a.content().path("aiGuide").path("rubric").asText(""))
                .map(WritingRubrics::examScale).filter(scale -> scale != null && !"NONE".equals(scale)).findFirst().orElse(null);
    }

    /**
     * @return id khoá nháp mới (chưa xuất bản)
     * @throws com.moovpark.moovapp.shared.error.ApiException trung tâm không ACTIVE ({@code CENTER_NOT_EDITABLE}), vượt hạn mức ({@code MODULE_LIMIT}, {@code LESSON_LIMIT}, {@code ACTIVITY_LIMIT}), bài sai ({@code ACTIVITY_INVALID},
     *         kèm số thứ tự trong bài học)
     */
    @Transactional
    public UUID build(UUID centerId, UUID staffId, StudioDrafts.CourseDraft draft) {
        return importer.build(centerId, staffId, new CourseImports.Draft(null, draft.title(), draft.description(), draft.teachingLanguage(), draft.subject(), draft.levels(), draft.world(),
                imports(draft.modules()), List.of(), java.util.Map.of()), null, false);
    }

    /** Thêm chương (hay bài học vào chương {@code moduleId}) vào khoá nháp đã có; xem {@link StudioDrafts#appendModules}. */
    @Transactional
    public void append(UUID centerId, UUID courseId, UUID moduleId, List<StudioDrafts.ModuleDraft> modules) {
        importer.append(centerId, courseId, moduleId, imports(modules));
    }

    private static List<CourseImports.ModuleImport> imports(List<StudioDrafts.ModuleDraft> drafts) {
        List<CourseImports.ModuleImport> modules = new ArrayList<>();
        for (StudioDrafts.ModuleDraft module : drafts) {
            List<CourseImports.LessonImport> lessons = new ArrayList<>();
            for (StudioDrafts.LessonDraft lesson : module.lessons()) {
                List<CourseImports.ActivityImport> items = new ArrayList<>();
                lesson.activities().forEach(a -> items.add(new CourseImports.ActivityImport(a, null, null)));
                // Đề của khoá AI tạo mang vai trò trong khung khoá (bài kiểm tra cuối chương: CHECKPOINT); không luật riêng nên thi lại thoải mái như đề thường.
                lessons.add(new CourseImports.LessonImport(lesson.title(), lesson.kind(), lesson.timeLimitMinutes(), lesson.plan(), lesson.examRole(), false, null, null, items));
            }
            modules.add(new CourseImports.ModuleImport(module.title(), lessons));
        }
        return modules;
    }
}
