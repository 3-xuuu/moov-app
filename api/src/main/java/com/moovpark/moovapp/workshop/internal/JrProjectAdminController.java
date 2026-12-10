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
 * Giáo viên xem dự án Sân khấu Bé của học sinh (S1), CHỈ ĐỌC. Trung tâm từ host: trung tâm khác thì 404 như chưa có. Học sinh hiện bằng biệt danh, không tên thật, SĐT hay email.
 */
@RestController
@RequestMapping("/api/admin/jr-projects")
class JrProjectAdminController {

    /** @param blocks số khối; @param sprites số nhân vật của trang đông nhất; @param pages số trang */
    record JrProjectEntry(UUID studentId, String nickname, int version, long sizeBytes, Instant updatedAt, int blocks, int sprites, int pages) {
    }

    /** Một bản trong dòng thời gian (H2): {@code current} là bản đang lưu, các bản khác là bản cũ, mới nhất trước. */
    record JrHistoryEntry(int version, Instant savedAt, long sizeBytes, int blocks, int sprites, int pages, boolean current) {
    }

    private final CenterAccess access;
    private final JrProjectService service;
    private final StudentCards cards;
    private final ProjectHistoryService history;

    JrProjectAdminController(CenterAccess access, JrProjectService service, StudentCards cards, ProjectHistoryService history) {
        this.history = history;
        this.access = access;
        this.service = service;
        this.cards = cards;
    }

    /** Học sinh đã lưu dự án cho bài này (mới sửa nhất trước, tối đa 200). */
    @GetMapping("/{activityId}")
    List<JrProjectEntry> list(@PathVariable UUID activityId) {
        UUID centerId = access.require(CenterRole.TEACHER).centerId();
        List<JrProjectStore.Entry> entries = service.entries(centerId, activityId);
        Map<UUID, StudentCards.Card> names = cards.cards(centerId, entries.stream().map(JrProjectStore.Entry::studentId).toList());
        return entries.stream().map(e -> new JrProjectEntry(e.studentId(), names.get(e.studentId()) == null ? null : names.get(e.studentId()).nickname(), e.version(), e.sizeBytes(),
                e.updatedAt(), e.facts().path("blocks").asInt(0), sprites(e.facts()), e.facts().path("pages").asInt(0))).toList();
    }

    @GetMapping("/{activityId}/students/{studentId}/project.json")
    void download(HttpServletResponse response, @PathVariable UUID activityId, @PathVariable UUID studentId) throws IOException {
        UUID centerId = access.require(CenterRole.TEACHER).centerId();
        StageProjectService.ProjectFile file = service.teacherFile(centerId, studentId, activityId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "PROJECT_NOT_FOUND", "Học sinh chưa lưu dự án cho bài này."));
        response.setHeader("X-Project-Version", String.valueOf(file.version()));
        StageFiles.write(response, file, "project.json");
    }

    /** Dòng thời gian bản lưu của một em (H2): bản đang lưu rồi các bản cũ. */
    @GetMapping("/{activityId}/students/{studentId}/history")
    List<JrHistoryEntry> history(@PathVariable UUID activityId, @PathVariable UUID studentId) {
        UUID centerId = access.require(CenterRole.TEACHER).centerId();
        return history.timeline(ProjectHistoryStore.Kind.JR, centerId, activityId, studentId).stream()
                .map(e -> new JrHistoryEntry(e.version(), e.savedAt(), e.sizeBytes(), e.facts().path("blocks").asInt(0), sprites(e.facts()), e.facts().path("pages").asInt(0), e.current())).toList();
    }

    /** File của một bản bất kỳ trong dòng thời gian (chỉ đọc). */
    @GetMapping("/{activityId}/students/{studentId}/history/{version}/project.json")
    void historyFile(HttpServletResponse response, @PathVariable UUID activityId, @PathVariable UUID studentId, @PathVariable int version) throws IOException {
        UUID centerId = access.require(CenterRole.TEACHER).centerId();
        StageProjectService.ProjectFile file = history.file(ProjectHistoryStore.Kind.JR, centerId, activityId, studentId, version);
        response.setHeader("X-Project-Version", String.valueOf(file.version()));
        StageFiles.write(response, file, "project-v" + version + ".json");
    }

    private static int sprites(JsonNode facts) {
        return facts.path("sprites").size();
    }
}
