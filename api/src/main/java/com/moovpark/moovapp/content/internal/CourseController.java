package com.moovpark.moovapp.content.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.content.CourseSubjects;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import com.moovpark.moovapp.staff.CenterRole;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Khoá học tối thiểu (chỉ có tên) để gắn mã ở tuần 2. Studio (tuần 3) thêm cây Module, Lesson, Activity.
 * Giáo viên là người soạn bài, nên TEACHER tạo được khoá.
 */
@RestController
@RequestMapping("/api/admin/courses")
class CourseController {

    private final CenterAccess access;
    private final CourseService courses;

    CourseController(CenterAccess access, CourseService courses) {
        this.access = access;
        this.courses = courses;
    }

    /** @param subject môn (V82); bỏ trống là GENERAL, form web luôn bắt chọn @param teachingLanguage {@code en} hoặc {@code vi}; bỏ trống là {@code en} */
    record CreateCourseRequest(@NotBlank @Size(max = 200) String title,
                               @Pattern(regexp = CourseSubjects.PATTERN, message = "Môn không hợp lệ.") String subject,
                               @Pattern(regexp = "en|vi", message = "Ngôn ngữ dạy không hợp lệ.") String teachingLanguage) {

        CreateCourseRequest {
            title = title == null ? null : title.trim();
        }
    }

    @GetMapping
    PageResponse<CourseService.CourseView> list(@RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size,
                                                @RequestParam(defaultValue = "false") boolean includeLibrary,
                                                @RequestParam(defaultValue = "false") boolean details) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return courses.list(context.centerId(), includeLibrary, details, Paging.of(page, size));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    CourseService.CourseView create(@Valid @RequestBody CreateCourseRequest request) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return courses.create(context.centerId(), request.title(), context.staffId(), request.subject(), request.teachingLanguage());
    }
}
