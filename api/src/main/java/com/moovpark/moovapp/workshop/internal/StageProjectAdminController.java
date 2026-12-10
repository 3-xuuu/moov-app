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

    /** Một bản trong dòng thời gian (H2): {@code current} là bản đang lưu, các bản khác là bản cũ, mới nhất trước. */
    record StageHistoryEntry(int version, Instant savedAt, long sizeBytes, int blocks, int sprites, boolean current) {
    }

    private final CenterAccess access;
    private final StageProjectService service;
    private final StudentCards cards;
    private final ProjectHistoryService history;

    StageProjectAdminController(CenterAccess access, StageProjectService service, StudentCards cards, ProjectHistoryService history) {
        this.history = history;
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

    /** Dòng thời gian bản lưu của một em (H2): bản đang lưu rồi các bản cũ. */
    @GetMapping("/{activityId}/students/{studentId}/history")
    List<StageHistoryEntry> history(@PathVariable UUID activityId, @PathVariable UUID studentId) {
        UUID centerId = access.require(CenterRole.TEACHER).centerId();
        return history.timeline(ProjectHistoryStore.Kind.STAGE, centerId, activityId, studentId).stream()
                .map(e -> new StageHistoryEntry(e.version(), e.savedAt(), e.sizeBytes(), e.facts().path("blocks").asInt(0), sprites(e.facts()), e.current())).toList();
    }

    /** File {@code .sb3} của một bản bất kỳ trong dòng thời gian (chỉ đọc). */
    @GetMapping("/{activityId}/students/{studentId}/history/{version}/project.sb3")
    void historyFile(HttpServletResponse response, @PathVariable UUID activityId, @PathVariable UUID studentId, @PathVariable int version) throws IOException {
        UUID centerId = access.require(CenterRole.TEACHER).centerId();
        StageProjectService.ProjectFile file = history.file(ProjectHistoryStore.Kind.STAGE, centerId, activityId, studentId, version);
        response.setHeader("X-Project-Version", String.valueOf(file.version()));
        StageFiles.write(response, file, "project-v" + version + ".sb3");
    }

    private static int sprites(JsonNode facts) {
        return facts.path("sprites").size();
    }
}
