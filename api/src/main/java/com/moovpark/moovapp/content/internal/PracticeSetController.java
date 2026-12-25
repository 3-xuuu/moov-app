package com.moovpark.moovapp.content.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.content.PracticeSet;
import com.moovpark.moovapp.staff.CenterRole;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Đề luyện nói, luyện viết ở Studio (Nhóm 15): hệ thi của bài học, tạo đề từ mẫu, chỗ còn thiếu. TEACHER, trung tâm từ host; khoá của trung tâm khác là 404. */
@RestController
@RequestMapping("/api/admin")
class PracticeSetController {

    /**
     * @param needsImage giáo viên phải tải hình và mô tả hình
     * @param activityType {@code WRITING}, {@code TALK} hay {@code SPEAKING} (đọc to)
     * @param prepSeconds, talkSeconds chỉ câu {@code TALK}, còn lại null
     */
    record TemplateQuestion(String taskType, Integer minWords, boolean needsImage, int weight, Integer suggestedMinutes, String activityType, Integer prepSeconds, Integer talkSeconds) {
    }

    record TemplateSection(String name, Integer minutes, List<TemplateQuestion> questions) {
    }

    /** @param totalMinutes null với bài học thường (không tính giờ) */
    record TemplateView(String template, String skill, String system, String variant, String lessonKind, Integer totalMinutes, String scoreScale, List<TemplateSection> sections) {
    }

    record PracticeLessonRequest(@NotBlank @Size(max = 40) String template, @NotBlank @Size(max = 200) String title) {

        PracticeLessonRequest {
            title = title == null ? null : title.trim();
        }
    }

    private final CenterAccess access;
    private final PracticeSetService practiceSets;
    private final PracticeTemplateService templates;

    PracticeSetController(CenterAccess access, PracticeSetService practiceSets, PracticeTemplateService templates) {
        this.access = access;
        this.practiceSets = practiceSets;
        this.templates = templates;
    }

    @GetMapping("/courses/{courseId}/lessons/{lessonId}/practice-set")
    PracticeSet get(@PathVariable UUID courseId, @PathVariable UUID lessonId) {
        return practiceSets.get(access.require(CenterRole.TEACHER).centerId(), courseId, lessonId);
    }

    @PutMapping("/courses/{courseId}/lessons/{lessonId}/practice-set")
    PracticeSet put(@PathVariable UUID courseId, @PathVariable UUID lessonId, @RequestBody(required = false) PracticeSet set) {
        return practiceSets.put(access.require(CenterRole.TEACHER).centerId(), courseId, lessonId, set);
    }

    @GetMapping("/courses/{courseId}/lessons/{lessonId}/practice-gaps")
    List<PracticeGaps.Gap> gaps(@PathVariable UUID courseId, @PathVariable UUID lessonId) {
        return practiceSets.gaps(access.require(CenterRole.TEACHER).centerId(), courseId, lessonId);
    }

    @GetMapping("/practice-templates")
    List<TemplateView> templates() {
        access.require(CenterRole.TEACHER);
        return PracticeTemplates.ALL.stream().map(t -> new TemplateView(t.key(), t.practiceSet().skill(), t.practiceSet().system(), t.practiceSet().variant(), t.lessonKind(), t.totalMinutes(), t.scoreScale(),
                t.sections().stream().map(s -> new TemplateSection(s.name(), s.minutes(),
                        s.questions().stream().map(q -> new TemplateQuestion(q.taskType(), q.minWords(), q.picture(), q.weight(), q.suggestedMinutes(), q.type().name(), q.prepSeconds(), q.talkSeconds())).toList())).toList())).toList();
    }

    @PostMapping("/courses/{courseId}/modules/{moduleId}/lessons/from-practice-template")
    @ResponseStatus(HttpStatus.CREATED)
    CourseTreeService.LessonNode fromTemplate(@PathVariable UUID courseId, @PathVariable UUID moduleId, @Valid @RequestBody PracticeLessonRequest request) {
        return templates.create(access.require(CenterRole.TEACHER).centerId(), courseId, moduleId, request.template(), request.title());
    }
}
