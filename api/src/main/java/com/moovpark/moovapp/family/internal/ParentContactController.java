package com.moovpark.moovapp.family.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.tenant.CurrentTenant;
import com.moovpark.moovapp.student.ParentContacts;
import com.moovpark.moovapp.student.ParentMode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Email của phụ huynh cho Parent Pulse (Nhóm 11, K7a). Cùng luật các endpoint phụ huynh khác: mở đầu bằng {@link ParentMode#requireUnlocked}, học sinh từ phiên, trung tâm từ host. Phụ huynh TỰ nhập
 * email: lưu là đồng ý nhận thư, xoá là rút đồng ý. Email chỉ trả về dạng che.
 */
@RestController
@RequestMapping("/api/student/parent/contact")
class ParentContactController {

    record ParentContactRequest(@NotNull @Size(min = 1, max = 300) String email, @NotNull @Size(min = 2, max = 5) String locale) {
    }

    record ParentContactView(boolean configured, String maskedEmail, String locale, Instant consentAt) {
    }

    private final ParentMode parentMode;
    private final ParentContacts contacts;
    private final CurrentTenant tenant;
    private final CenterLookup centers;
    private final RateLimiter limiter;
    private final PlatformSettings settings;
    private final AuditLog audit;
    private final com.moovpark.moovapp.workshop.ProjectShares shares;

    ParentContactController(ParentMode parentMode, ParentContacts contacts, CurrentTenant tenant, CenterLookup centers, RateLimiter limiter, PlatformSettings settings, AuditLog audit,
                            com.moovpark.moovapp.workshop.ProjectShares shares) {
        this.shares = shares;
        this.parentMode = parentMode;
        this.contacts = contacts;
        this.tenant = tenant;
        this.centers = centers;
        this.limiter = limiter;
        this.settings = settings;
        this.audit = audit;
    }

    private UUID centerId() {
        return centers.findBySlug(tenant.requireCenterSlug()).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm.")).id();
    }

    private static ParentContactView view(java.util.Optional<ParentContacts.Contact> contact) {
        return contact.map(c -> new ParentContactView(true, c.maskedEmail(), c.locale(), c.consentAt())).orElse(new ParentContactView(false, null, null, null));
    }

    @GetMapping
    ResponseEntity<ParentContactView> get(HttpServletRequest request) {
        UUID student = parentMode.requireUnlocked(request);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(view(contacts.get(student)));
    }

    // Việc đặt và nhật ký cùng một transaction (AuditLog đòi transaction có sẵn). Bộ đếm hạn mức ghi cùng transaction nên lượt bị từ chối (400, 409, 429) cũng rollback bộ đếm: hạn mức chặn chủ yếu các lượt thành công.
    @PutMapping
    @Transactional
    ResponseEntity<ParentContactView> put(HttpServletRequest request, @Valid @RequestBody ParentContactRequest body) {
        UUID student = parentMode.requireUnlocked(request);
        limiter.check(RateLimiter.key("parent-contact:student", student.toString()), settings.getInt("parent.contact_changes_per_hour"), Duration.ofHours(1));
        ParentContacts.Contact saved = contacts.set(student, body.email(), body.locale());
        // Nhật ký không ghi email (kể cả dạng che): chỉ ghi việc đã đặt.
        audit.record(AuditLog.ACTOR_STUDENT, student, centerId(), "parent.contact_set", "student", student.toString(), Map.of("locale", saved.locale()));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(view(java.util.Optional.of(saved)));
    }

    @DeleteMapping
    @Transactional
    ResponseEntity<Void> delete(HttpServletRequest request) {
        UUID student = parentMode.requireUnlocked(request);
        contacts.clear(student);
        // Rút đồng ý thì link chạy thử đã gửi cũng chết ngay.
        shares.revokeAll(student, centerId());
        audit.record(AuditLog.ACTOR_STUDENT, student, centerId(), "parent.contact_clear", "student", student.toString(), Map.of());
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }
}
