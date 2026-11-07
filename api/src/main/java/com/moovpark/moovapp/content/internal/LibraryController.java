package com.moovpark.moovapp.content.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.content.PublishedCourses;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import com.moovpark.moovapp.staff.CenterRole;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Kho giáo trình Moov (plan mục 4.8). Quyền:
 * <ul>
 *   <li>Trung tâm MOOV: chỉ OWNER đưa khoá vào kho hay rút ra (khoá kho phát cho mọi trung tâm, như "phát hành").</li>
 *   <li>Trung tâm khác: TEACHER xem kho và xem trước bài (giáo viên chọn giáo trình); chỉ OWNER thêm vào app hay gỡ,
 *       vì khoá trong app là thứ trung tâm bán (phát mã tốn credit), như tạo lô mã.</li>
 * </ul>
 */
@RestController
class LibraryController {

    private final CenterAccess access;
    private final LibraryService library;

    LibraryController(CenterAccess access, LibraryService library) {
        this.access = access;
        this.library = library;
    }

    record ListedRequest(@NotNull Boolean listed) {
    }

    @PutMapping("/api/admin/courses/{courseId}/library")
    CourseTreeService.CourseTree setListed(@PathVariable UUID courseId, @Valid @RequestBody ListedRequest request) {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        return library.setListed(context.centerId(), courseId, request.listed(), context.staffId());
    }

    @GetMapping("/api/admin/library")
    PageResponse<LibraryService.LibraryCourse> list(@RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return library.list(context.centerId(), Paging.of(page, size));
    }

    @GetMapping("/api/admin/library/{courseId}")
    LibraryService.LibraryCourseDetail detail(@PathVariable UUID courseId) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return library.detail(context.centerId(), courseId);
    }

    @GetMapping("/api/admin/library/{courseId}/lessons/{lessonId}")
    PublishedCourses.DeliveredLesson previewLesson(@PathVariable UUID courseId, @PathVariable UUID lessonId) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return library.previewLesson(context.centerId(), courseId, lessonId);
    }

    @PostMapping("/api/admin/library/{courseId}/add")
    LibraryService.LibraryCourse add(@PathVariable UUID courseId) {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        return library.add(context.centerId(), courseId, context.staffId());
    }

    @DeleteMapping("/api/admin/library/{courseId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void remove(@PathVariable UUID courseId) {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        library.remove(context.centerId(), courseId, context.staffId());
    }
}
