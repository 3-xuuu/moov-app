package com.moovpark.moovapp.content.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.moovpark.moovapp.content.CourseSubjects;
import com.moovpark.moovapp.shared.security.CurrentStaff;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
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

/**
 * Moov admin soạn mẫu khoá học (C2). Quyền do {@code SecurityConfig} quy định một chỗ ({@code /api/moov-admin/**}), controller không kiểm lại. Mọi thay đổi ghi
 * {@code audit_log} {@code content.template_*}. Khung được kiểm bằng {@link com.moovpark.moovapp.content.CourseOutlines} ở service, không tin dữ liệu gửi lên.
 */
@RestController
@RequestMapping("/api/moov-admin/templates")
class MoovTemplateController {

    record TemplateRequest(@NotBlank @Size(max = 200) String title, @Size(max = 2000) String description, @NotBlank @Size(max = 20) String world,
                           @NotBlank @Size(min = 2, max = 2) String teachingLanguage,
                           @Pattern(regexp = CourseSubjects.PATTERN, message = "Môn không hợp lệ.") String subject,
                           @Size(max = 6) List<@Size(max = 20) String> levels, @NotNull JsonNode outline) {

        TemplateService.TemplateDraft toDraft() {
            return new TemplateService.TemplateDraft(title, description, world, teachingLanguage, subject, levels, outline);
        }
    }

    private final TemplateService templates;
    private final CurrentStaff staff;

    MoovTemplateController(TemplateService templates, CurrentStaff staff) {
        this.templates = templates;
        this.staff = staff;
    }

    @GetMapping
    List<TemplateService.TemplateSummary> list() {
        return templates.listAll();
    }

    @GetMapping("/{id}")
    TemplateService.TemplateDetail get(@PathVariable UUID id) {
        return templates.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    TemplateService.TemplateDetail create(@Valid @RequestBody TemplateRequest request) {
        return templates.create(staff.requireId(), request.toDraft());
    }

    @PutMapping("/{id}")
    TemplateService.TemplateDetail update(@PathVariable UUID id, @Valid @RequestBody TemplateRequest request) {
        return templates.update(staff.requireId(), id, request.toDraft());
    }

    @PostMapping("/{id}/publish")
    TemplateService.TemplateDetail publish(@PathVariable UUID id) {
        return templates.setPublished(staff.requireId(), id, true);
    }

    @PostMapping("/{id}/unpublish")
    TemplateService.TemplateDetail unpublish(@PathVariable UUID id) {
        return templates.setPublished(staff.requireId(), id, false);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable UUID id) {
        templates.delete(staff.requireId(), id);
    }

    /** Khoá của trung tâm MOOV có thể lấy khung. */
    @GetMapping("/source-courses")
    List<TemplateService.TemplateSourceCourse> sourceCourses() {
        return templates.sourceCourses();
    }

    /** Khung lấy từ một khoá của trung tâm MOOV, CHƯA lưu: giao diện nạp vào bộ soạn để Moov admin sửa rồi lưu. */
    @GetMapping("/from-course/{courseId}")
    TemplateService.TemplateDraft fromCourse(@PathVariable UUID courseId) {
        return templates.fromCourse(courseId);
    }
}
