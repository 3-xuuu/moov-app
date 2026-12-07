package com.moovpark.moovapp.workshop.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.learning.StudentCards;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.staff.CenterRole;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Giáo viên xem dự án Sân khấu Khối của học sinh (S1), CHỈ ĐỌC. Trung tâm từ host: trung tâm khác thì 404 như chưa có. Học sinh hiện bằng biệt danh, không tên thật, SĐT hay email.
 */
@RestController
@RequestMapping("/api/admin/stage-projects")
class StageProjectAdminController {

    /** @param blocks số khối; @param sprites số sprite (không gồm sân khấu) */
    record StageProjectEntry(UUID studentId, String nickname, int version, long sizeBytes, Instant updatedAt, int blocks, int sprites) {
    }

    private final CenterAccess access;
    private final StageProjectService service;
    private final StudentCards cards;

    StageProjectAdminController(CenterAccess access, StageProjectService service, StudentCards cards) {
        this.access = access;
        this.service = service;
        this.cards = cards;
    }

    /** Học sinh đã lưu dự án cho bài này (mới sửa nhất trước, tối đa 200). */
    @GetMapping("/{activityId}")
    List<StageProjectEntry> list(@PathVariable UUID activityId) {
        UUID centerId = access.require(CenterRole.TEACHER).centerId();
        List<StageProjectStore.Entry> entries = service.entries(centerId, activityId);
        Map<UUID, StudentCards.Card> names = cards.cards(centerId, entries.stream().map(StageProjectStore.Entry::studentId).toList());
        return entries.stream().map(e -> new StageProjectEntry(e.studentId(), names.get(e.studentId()) == null ? null : names.get(e.studentId()).nickname(), e.version(), e.sizeBytes(),
                e.updatedAt(), e.facts().path("blocks").asInt(0), sprites(e.facts()))).toList();
    }

    @GetMapping("/{activityId}/students/{studentId}/project.sb3")
    void download(HttpServletResponse response, @PathVariable UUID activityId, @PathVariable UUID studentId) throws IOException {
        UUID centerId = access.require(CenterRole.TEACHER).centerId();
        StageProjectService.ProjectFile file = service.teacherFile(centerId, studentId, activityId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "PROJECT_NOT_FOUND", "Học sinh chưa lưu dự án cho bài này."));
        response.setHeader("X-Project-Version", String.valueOf(file.version()));
        StageFiles.write(response, file, "project.sb3");
    }

    private static int sprites(JsonNode facts) {
        return facts.path("sprites").size();
    }
}
