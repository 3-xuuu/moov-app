package com.moovpark.moovapp.content.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.staff.CenterRole;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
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
 * Studio: soạn cây khoá và xuất bản (plan mục 4.8, tuần 3). Giáo viên là người soạn bài nên TEACHER làm được mọi việc
 * ở đây, kể cả xuất bản; chủ trung tâm không phải duyệt. Mọi thao tác trả về cả cây mới để giao diện thay thế một lần.
 *
 * <p>Id khoá nằm trong đường dẫn nhưng chỉ để chọn khoá: trung tâm luôn lấy từ host, và service lọc mọi câu SQL theo
 * trung tâm đó, nên id của trung tâm khác trả 404.</p>
 */
@RestController
@RequestMapping("/api/admin/courses/{courseId}")
class CourseTreeController {

    private static final String LESSON_KIND = "STANDARD|EXAM";

    private final CenterAccess access;
    private final CourseTreeService tree;
    private final CoursePublishService publisher;

    CourseTreeController(CenterAccess access, CourseTreeService tree, CoursePublishService publisher) {
        this.access = access;
        this.tree = tree;
        this.publisher = publisher;
    }

    record UpdateCourseRequest(@NotBlank @Size(max = 200) String title, @Size(max = 2000) String description) {

        UpdateCourseRequest {
            title = title == null ? null : title.trim();
            description = description == null || description.isBlank() ? null : description.trim();
        }
    }

    record TitleRequest(@NotBlank @Size(max = 200) String title) {

        TitleRequest {
            title = title == null ? null : title.trim();
        }
    }

    record LessonRequest(@NotBlank @Size(max = 200) String title, @NotNull @Pattern(regexp = LESSON_KIND) String kind) {

        LessonRequest {
            title = title == null ? null : title.trim();
        }
    }

    /** Danh sách id theo thứ tự mới. Trần 1.000 vì setting trần module, bài đều nhỏ hơn. */
    record OrderRequest(@NotEmpty @Size(max = 1000) List<@NotNull UUID> ids) {
    }

    @GetMapping
    CourseTreeService.CourseTree get(@PathVariable UUID courseId) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return tree.get(context.centerId(), courseId);
    }

    @PatchMapping
    CourseTreeService.CourseTree update(@PathVariable UUID courseId, @Valid @RequestBody UpdateCourseRequest request) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return tree.updateCourse(context.centerId(), courseId, request.title(), request.description());
    }

    @PostMapping("/modules")
    @ResponseStatus(HttpStatus.CREATED)
    CourseTreeService.CourseTree addModule(@PathVariable UUID courseId, @Valid @RequestBody TitleRequest request) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return tree.addModule(context.centerId(), courseId, request.title());
    }

    @PutMapping("/modules/order")
    CourseTreeService.CourseTree reorderModules(@PathVariable UUID courseId, @Valid @RequestBody OrderRequest request) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return tree.reorderModules(context.centerId(), courseId, request.ids());
    }

    @PatchMapping("/modules/{moduleId}")
    CourseTreeService.CourseTree renameModule(@PathVariable UUID courseId, @PathVariable UUID moduleId,
                                              @Valid @RequestBody TitleRequest request) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return tree.renameModule(context.centerId(), courseId, moduleId, request.title());
    }

    @DeleteMapping("/modules/{moduleId}")
    CourseTreeService.CourseTree deleteModule(@PathVariable UUID courseId, @PathVariable UUID moduleId) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return tree.deleteModule(context.centerId(), courseId, moduleId, context.staffId());
    }

    @PostMapping("/modules/{moduleId}/lessons")
    @ResponseStatus(HttpStatus.CREATED)
    CourseTreeService.CourseTree addLesson(@PathVariable UUID courseId, @PathVariable UUID moduleId,
                                           @Valid @RequestBody LessonRequest request) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return tree.addLesson(context.centerId(), courseId, moduleId, request.title(), request.kind());
    }

    @PutMapping("/modules/{moduleId}/lessons/order")
    CourseTreeService.CourseTree reorderLessons(@PathVariable UUID courseId, @PathVariable UUID moduleId,
                                                @Valid @RequestBody OrderRequest request) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return tree.reorderLessons(context.centerId(), courseId, moduleId, request.ids());
    }

    @PatchMapping("/lessons/{lessonId}")
    CourseTreeService.CourseTree updateLesson(@PathVariable UUID courseId, @PathVariable UUID lessonId,
                                              @Valid @RequestBody LessonRequest request) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return tree.updateLesson(context.centerId(), courseId, lessonId, request.title(), request.kind());
    }

    @DeleteMapping("/lessons/{lessonId}")
    CourseTreeService.CourseTree deleteLesson(@PathVariable UUID courseId, @PathVariable UUID lessonId) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return tree.deleteLesson(context.centerId(), courseId, lessonId, context.staffId());
    }

    @PostMapping("/publish")
    CoursePublishService.PublishResult publish(@PathVariable UUID courseId) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return publisher.publish(context.centerId(), courseId, context.staffId());
    }
}
