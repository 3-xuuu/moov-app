package com.moovpark.moovapp.content.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.staff.CenterRole;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Studio: soạn phần giới thiệu khoá (V139), theo từng ngôn ngữ của khoá. Giáo viên làm được như mọi việc soạn khoá. */
@RestController
@RequestMapping("/api/admin/courses/{courseId}/overview")
class CourseOverviewController {

    record StageRequest(@NotNull UUID id, String theme, String outcome) {
    }

    record ItemRequest(String title, String body) {
    }

    record PutRequest(List<@Valid StageRequest> stages, List<ItemRequest> badges, List<ItemRequest> skills, List<ItemRequest> certificate, List<ItemRequest> parentTools, String description) {
    }

    private final CenterAccess access;
    private final CourseOverviewService overview;

    CourseOverviewController(CenterAccess access, CourseOverviewService overview) {
        this.access = access;
        this.overview = overview;
    }

    @GetMapping
    CourseOverviewService.View get(@PathVariable UUID courseId, @RequestParam String language) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return overview.get(context.centerId(), courseId, language);
    }

    @PutMapping
    CourseOverviewService.View put(@PathVariable UUID courseId, @RequestParam String language, @Valid @RequestBody PutRequest request) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return overview.put(context.centerId(), courseId, language,
                request.stages() == null ? List.of() : request.stages().stream().map(s -> new CourseOverviewService.Stage(s.id(), null, s.theme(), s.outcome())).toList(),
                new CourseOverviewService.Lists(items(request.badges()), items(request.skills()), items(request.certificate()), items(request.parentTools())), request.description());
    }

    private static List<CourseOverviewService.Item> items(List<ItemRequest> list) {
        return list == null ? List.of() : list.stream().map(i -> new CourseOverviewService.Item(i.title(), i.body())).toList();
    }
}
