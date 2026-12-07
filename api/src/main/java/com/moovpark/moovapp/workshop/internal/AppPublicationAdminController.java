package com.moovpark.moovapp.workshop.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.learning.StudentCards;
import com.moovpark.moovapp.staff.CenterRole;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Giáo viên xem và chủ trung tâm gỡ app của học sinh (E1). Trung tâm lấy từ host: chỉ thấy và gỡ app của chính trung tâm mình. Học sinh hiện bằng biệt danh; KHÔNG có token hay dự án trong phản hồi
 * (giáo viên xem dự án ở {@code /api/admin/app-projects}).
 */
@RestController
@RequestMapping("/api/admin/app-publications")
class AppPublicationAdminController {

    record AppPublicationEntry(UUID id, UUID activityId, String nickname, String name, String visibility, Instant updatedAt) {
    }

    private final CenterAccess access;
    private final AppPublicationService service;
    private final StudentCards cards;

    AppPublicationAdminController(CenterAccess access, AppPublicationService service, StudentCards cards) {
        this.access = access;
        this.service = service;
        this.cards = cards;
    }

    /** App đã xuất bản của trung tâm (mới nhất trước, tối đa 200). */
    @GetMapping
    List<AppPublicationEntry> list() {
        UUID centerId = access.require(CenterRole.TEACHER).centerId();
        List<WorkshopStore.PublicationEntry> rows = service.listForCenter(centerId);
        Map<UUID, StudentCards.Card> names = cards.cards(centerId, rows.stream().map(WorkshopStore.PublicationEntry::studentId).distinct().toList());
        return rows.stream().map(r -> new AppPublicationEntry(r.id(), r.activityId(), names.get(r.studentId()) == null ? null : names.get(r.studentId()).nickname(), r.name(), r.visibility(), r.updatedAt())).toList();
    }

    @DeleteMapping("/{id}")
    ResponseEntity<Void> takeDown(@PathVariable UUID id) {
        CenterAccess.Context center = access.require(CenterRole.OWNER);
        service.takeDown(center.centerId(), center.staffId(), id);
        return ResponseEntity.noContent().build();
    }
}
