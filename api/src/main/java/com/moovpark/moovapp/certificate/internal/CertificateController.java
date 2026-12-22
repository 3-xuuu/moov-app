package com.moovpark.moovapp.certificate.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.shared.AppUrls;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.tenant.CurrentTenant;
import com.moovpark.moovapp.shared.web.ClientIp;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import com.moovpark.moovapp.staff.CenterRole;
import com.moovpark.moovapp.student.ParentMode;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Chứng chỉ (Nhóm 11, K6). Phụ huynh (chế độ phụ huynh, {@code /api/student/parent/**} vì cookie phiên phụ huynh chỉ đi tới đó): xem điều kiện, nhập tên và gửi yêu cầu cấp, sửa tên một lần, tải PDF.
 * Chủ trung tâm duyệt hay trả lại yêu cầu (V155).
 * Trang xác thực công khai ({@code /api/public/certificates/{code}}) không đăng nhập, hạn mức theo IP, không lộ tuổi, trường, email, ảnh. Chủ trung tâm (OWNER) xem và thu hồi chứng chỉ của trung tâm mình.
 */
@RestController
class CertificateController {

    record CertificateIssueRequest(@NotNull @Size(min = 1, max = 200) String holderName, boolean showProject, boolean nameConfirmed) {
    }

    record CertificateEditRequest(@Size(max = 200) String holderName, Boolean showProject) {
    }

    /** @param holderName tên người duyệt đang nhìn thấy, để không duyệt nhầm tên phụ huynh vừa sửa */
    record CertificateApproveRequest(@NotNull @Size(min = 1, max = 200) String holderName) {
    }

    record CertificateRevokeRequest(@NotNull @Size(min = 1, max = 600) String reason) {
    }

    record CertificateRenameRequest(@NotNull @Size(min = 1, max = 200) String holderName, @NotNull @Size(min = 1, max = 600) String reason) {
    }

    private static final Pattern CODE = Pattern.compile("MP-[A-Z0-9]{4}-[A-Z0-9]{4}-[A-Z0-9]{4}");

    private final CertificateService service;
    private final ParentMode parentMode;
    private final CurrentTenant tenant;
    private final CenterLookup centers;
    private final CenterAccess access;
    private final ClientIp clientIp;
    private final RateLimiter limiter;
    private final PlatformSettings settings;
    private final AppUrls urls;
    private final CertificateTemplateService templates;

    CertificateController(CertificateService service, ParentMode parentMode, CurrentTenant tenant, CenterLookup centers, CenterAccess access, ClientIp clientIp, RateLimiter limiter,
                          PlatformSettings settings, AppUrls urls, CertificateTemplateService templates) {
        this.templates = templates;
        this.service = service;
        this.parentMode = parentMode;
        this.tenant = tenant;
        this.centers = centers;
        this.access = access;
        this.clientIp = clientIp;
        this.limiter = limiter;
        this.settings = settings;
        this.urls = urls;
    }

    private UUID centerId() {
        return centers.findBySlug(tenant.requireCenterSlug()).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm.")).id();
    }

    @GetMapping("/api/student/parent/certificates")
    ResponseEntity<List<CertificateService.CertificateCourseView>> mine(HttpServletRequest request) {
        UUID student = parentMode.requireUnlocked(request);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.forStudent(student, centerId()));
    }

    @PostMapping("/api/student/parent/certificates/{courseId}")
    ResponseEntity<CertificateService.CertificateRequestView> request(HttpServletRequest request, @PathVariable UUID courseId, @Valid @RequestBody CertificateIssueRequest body) {
        UUID student = parentMode.requireUnlocked(request);
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(service.request(student, centerId(), courseId, body.holderName(), body.showProject(), body.nameConfirmed()));
    }

    @PatchMapping("/api/student/parent/certificates/{id}")
    ResponseEntity<CertificateService.CertificateView> edit(HttpServletRequest request, @PathVariable UUID id, @Valid @RequestBody CertificateEditRequest body) {
        UUID student = parentMode.requireUnlocked(request);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.edit(id, student, centerId(), body.holderName(), body.showProject()));
    }

    @GetMapping("/api/student/parent/certificates/{id}/pdf")
    ResponseEntity<byte[]> pdf(HttpServletRequest request, @PathVariable UUID id, @RequestParam(required = false) String lang) {
        UUID student = parentMode.requireUnlocked(request);
        limiter.check(RateLimiter.key("certificate-pdf:student", student.toString()), settings.getInt("certificate.pdfs_per_hour"), Duration.ofHours(1));
        CertificateService.Printable printable = service.printable(id, student, centerId());
        CertificatePdf.Content content = printable.content();
        CertificatePdf.Language language = CertificatePdf.Language.of(lang);
        byte[] bytes = CertificatePdf.render(content, urls.platform("/verify/" + content.publicCode()), printable.template(), templates.images(printable.template()), language);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF).cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename("certificate-" + content.publicCode() + "-" + language.suffix() + ".pdf").build().toString())
                .header("X-Content-Type-Options", "nosniff").body(bytes);
    }

    /** Công khai, không theo host: trang xác thực luôn ở {@code app.moovpark.com}. Mã sai định dạng và mã không có đều là cùng 404. */
    @GetMapping("/api/public/certificates/{code}")
    ResponseEntity<CertificateService.CertificateVerifyView> verify(HttpServletRequest request, @PathVariable String code) {
        limiter.check(RateLimiter.key("certificate-verify:ip", clientIp.of(request)), settings.getInt("certificate.verifies_per_minute"), Duration.ofMinutes(1));
        String normalized = code == null ? "" : code.strip().toUpperCase(java.util.Locale.ROOT);
        if (!CODE.matcher(normalized).matches()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "CERTIFICATE_NOT_FOUND", "Không tìm thấy chứng chỉ.");
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header("X-Robots-Tag", "noindex, nofollow").body(service.verify(normalized));
    }

    @GetMapping("/api/admin/certificates")
    PageResponse<CertificateService.CertificateAdminItem> list(@RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        Paging paging = Paging.of(page, size);
        return service.list(context.centerId(), paging.page(), paging.size());
    }

    /** Yêu cầu cấp đang chờ duyệt (chỉ chủ trung tâm). */
    @GetMapping("/api/admin/certificates/requests")
    PageResponse<CertificateService.CertificateRequestItem> requests(@RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        Paging paging = Paging.of(page, size);
        return service.requests(context.centerId(), paging.page(), paging.size());
    }

    @PostMapping("/api/admin/certificates/requests/{id}/approve")
    CertificateService.CertificateAdminItem approve(@PathVariable UUID id, @Valid @RequestBody CertificateApproveRequest body) {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        return service.approve(context.centerId(), context.staffId(), id, body.holderName());
    }

    @PostMapping("/api/admin/certificates/requests/{id}/return")
    ResponseEntity<Void> sendBack(@PathVariable UUID id, @Valid @RequestBody CertificateRevokeRequest body) {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        service.sendBack(context.centerId(), context.staffId(), id, body.reason());
        return ResponseEntity.noContent().build();
    }

    @PatchMapping("/api/admin/certificates/{id}/name")
    CertificateService.CertificateAdminItem rename(@PathVariable UUID id, @Valid @RequestBody CertificateRenameRequest body) {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        return service.rename(context.centerId(), context.staffId(), id, body.holderName(), body.reason());
    }

    @PostMapping("/api/admin/certificates/{id}/revoke")
    CertificateService.CertificateAdminItem revoke(@PathVariable UUID id, @Valid @RequestBody CertificateRevokeRequest body) {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        return service.revoke(context.centerId(), context.staffId(), id, body.reason());
    }
}
