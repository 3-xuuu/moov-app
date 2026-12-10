package com.moovpark.moovapp.workshop.internal;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.learning.StudentCards;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.staff.CenterRole;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Giáo viên xem dự án Xưởng App của học sinh (B28), CHỈ ĐỌC. Trung tâm lấy từ host: chỉ thấy dự án của chính trung tâm mình (trung tâm khác thì 404 như chưa có). Học sinh hiện
 * bằng biệt danh, không có tên thật, SĐT hay email.
 */
@RestController
@RequestMapping("/api/admin/app-projects")
class WorkshopAdminController {

    record AppProjectEntry(UUID studentId, String nickname) {
    }

    /** Một bản trong dòng thời gian (H2): {@code current} là bản đang lưu, các bản khác là bản cũ, mới nhất trước; {@code sizeBytes} là cỡ JSON của thiết kế và khối. */
    record AppHistoryEntry(int version, Instant savedAt, long sizeBytes, boolean current) {
    }

    private final CenterAccess access;
    private final WorkshopService service;
    private final StudentCards cards;
    private final ProjectHistoryService history;

    WorkshopAdminController(CenterAccess access, WorkshopService service, StudentCards cards, ProjectHistoryService history) {
        this.history = history;
        this.access = access;
        this.service = service;
        this.cards = cards;
    }

    /** Học sinh đã lưu dự án cho bài này (mới sửa nhất trước, tối đa 200). */
    @GetMapping("/{activityId}")
    List<AppProjectEntry> list(@PathVariable UUID activityId) {
        UUID centerId = access.require(CenterRole.TEACHER).centerId();
        List<UUID> ids = service.studentsWithProject(centerId, activityId);
        Map<UUID, StudentCards.Card> names = cards.cards(centerId, ids);
        return ids.stream().map(id -> new AppProjectEntry(id, names.get(id) == null ? null : names.get(id).nickname())).toList();
    }

    @GetMapping("/{activityId}/students/{studentId}")
    ObjectNode project(@PathVariable UUID activityId, @PathVariable UUID studentId) {
        UUID centerId = access.require(CenterRole.TEACHER).centerId();
        ObjectNode view = service.teacherView(centerId, studentId, activityId);
        if (view == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "PROJECT_NOT_FOUND", "Học sinh chưa lưu dự án cho bài này.");
        }
        return view;
    }

    /** Dòng thời gian bản lưu của một em (H2): bản đang lưu rồi các bản cũ. */
    @GetMapping("/{activityId}/students/{studentId}/history")
    List<AppHistoryEntry> history(@PathVariable UUID activityId, @PathVariable UUID studentId) {
        UUID centerId = access.require(CenterRole.TEACHER).centerId();
        return history.timeline(ProjectHistoryStore.Kind.APP, centerId, activityId, studentId).stream()
                .map(e -> new AppHistoryEntry(e.version(), e.savedAt(), e.sizeBytes(), e.current())).toList();
    }

    /** Một bản bất kỳ trong dòng thời gian (chỉ đọc): {@code version}, {@code updatedAt}, {@code design}, {@code blocks}. */
    @GetMapping("/{activityId}/students/{studentId}/history/{version}")
    ObjectNode historyVersion(@PathVariable UUID activityId, @PathVariable UUID studentId, @PathVariable int version) {
        UUID centerId = access.require(CenterRole.TEACHER).centerId();
        return history.app(centerId, activityId, studentId, version);
    }
}
