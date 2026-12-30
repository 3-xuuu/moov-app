package com.moovpark.moovapp.content.internal;

import com.moovpark.moovapp.shared.text.UiLanguages;
import com.fasterxml.jackson.databind.JsonNode;
import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.staff.CenterRole;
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
 * Khoá nhiều ngôn ngữ ở Studio (V83): thêm, gỡ ngôn ngữ, sửa chữ khoá, chương, bài học và bài tập ở ngôn ngữ thêm. TEACHER làm được hết, như sửa cây khoá. Trung tâm lấy từ host.
 * Ngôn ngữ gốc không có bản dịch riêng: sửa thẳng bằng các endpoint của {@link CourseTreeController}.
 */
@RestController
@RequestMapping("/api/admin/courses/{courseId}")
class CourseTextController {

    record LanguageRequest(@NotNull @Pattern(regexp = UiLanguages.PATTERN, message = "Ngôn ngữ không được hỗ trợ.") String language) {
    }

    record TitlesRequest(@Size(max = 200) String title, @Size(max = 2000) String description, @Size(max = 1000) List<@Valid TitleItem> modules, @Size(max = 1000) List<@Valid TitleItem> lessons,
                          @Size(max = 4) List<@Size(max = 160) String> intro) {
    }

    record TitleItem(@NotNull UUID id, @Size(max = 200) String title) {
    }

    record ActivityTextRequest(@NotBlank @Size(max = 200) String title, @NotNull JsonNode content) {
    }

    private final CenterAccess access;
    private final CourseTextService texts;

    CourseTextController(CenterAccess access, CourseTextService texts) {
        this.access = access;
        this.texts = texts;
    }

    @PostMapping("/languages")
    @ResponseStatus(HttpStatus.CREATED)
    CourseTreeService.CourseTree addLanguage(@PathVariable UUID courseId, @Valid @RequestBody LanguageRequest request) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return texts.addLanguage(context.centerId(), courseId, request.language(), context.staffId());
    }

    @DeleteMapping("/languages/{language}")
    CourseTreeService.CourseTree removeLanguage(@PathVariable UUID courseId, @PathVariable String language) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return texts.removeLanguage(context.centerId(), courseId, language, context.staffId());
    }

    @GetMapping("/texts/{language}")
    CourseTextService.TextsView getTexts(@PathVariable UUID courseId, @PathVariable String language) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return texts.texts(context.centerId(), courseId, language);
    }

    @PutMapping("/texts/{language}")
    CourseTextService.TextsView putTexts(@PathVariable UUID courseId, @PathVariable String language, @Valid @RequestBody TitlesRequest request) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return texts.putTitles(context.centerId(), courseId, language, request.title(), request.description(),
                request.modules() == null ? null : request.modules().stream().map(i -> new CourseTextService.TitleEntry(i.id(), i.title())).toList(),
                request.lessons() == null ? null : request.lessons().stream().map(i -> new CourseTextService.TitleEntry(i.id(), i.title())).toList(),
                request.intro());
    }

    @GetMapping("/activities/{activityId}/texts/{language}")
    CourseTextService.ActivityText getActivityText(@PathVariable UUID courseId, @PathVariable UUID activityId, @PathVariable String language) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return texts.activity(context.centerId(), courseId, activityId, language);
    }

    @PutMapping("/activities/{activityId}/texts/{language}")
    CourseTextService.ActivityText putActivityText(@PathVariable UUID courseId, @PathVariable UUID activityId, @PathVariable String language, @Valid @RequestBody ActivityTextRequest request) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return texts.putActivity(context.centerId(), courseId, activityId, language, request.title(), request.content(), "TEACHER");
    }
}
