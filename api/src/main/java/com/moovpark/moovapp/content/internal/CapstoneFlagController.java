package com.moovpark.moovapp.content.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.staff.CenterRole;
import jakarta.validation.constraints.NotNull;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Đánh dấu một bài học là dự án tốt nghiệp của khoá (Nhóm 11, K5c). TEACHER, trung tâm từ host; khoá của trung tâm khác là 404. */
@RestController
@RequestMapping("/api/admin/courses/{courseId}/lessons/{lessonId}/capstone")
class CapstoneFlagController {

    record CapstoneFlag(@NotNull Boolean capstone) {
    }

    private final CenterAccess access;
    private final CapstoneFlagService service;

    CapstoneFlagController(CenterAccess access, CapstoneFlagService service) {
        this.access = access;
        this.service = service;
    }

    @GetMapping
    CapstoneFlag get(@PathVariable UUID courseId, @PathVariable UUID lessonId) {
        return new CapstoneFlag(service.get(access.require(CenterRole.TEACHER).centerId(), courseId, lessonId));
    }

    @PutMapping
    CapstoneFlag put(@PathVariable UUID courseId, @PathVariable UUID lessonId, @RequestBody CapstoneFlag request) {
        return new CapstoneFlag(service.set(access.require(CenterRole.TEACHER).centerId(), courseId, lessonId, Boolean.TRUE.equals(request.capstone())));
    }
}
