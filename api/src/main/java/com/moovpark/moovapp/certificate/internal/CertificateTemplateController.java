package com.moovpark.moovapp.certificate.internal;

import com.moovpark.moovapp.platform.ImageLimits;
import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.staff.CenterRole;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.web.UploadedFile;
import com.moovpark.moovapp.shared.AppUrls;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;

/** Mẫu chứng chỉ của trung tâm (chỉ OWNER, trung tâm lấy từ host). */
@RestController
class CertificateTemplateController {

    record CertificateTemplateRequest(@Size(max = 60) String titleEn, @Size(max = 60) String titleVi, @Size(max = 120) String statementEn, @Size(max = 120) String statementVi,
                                      @Size(max = 7) String primaryColor, @Size(max = 7) String accentColor, boolean showLogo, boolean showScore,
                                      @Size(max = 80) String signerName, @Size(max = 80) String signerTitle) {
    }

    record CertificateTemplateView(String titleEn, String titleVi, String statementEn, String statementVi, String primaryColor, String accentColor, boolean showLogo, boolean showScore,
                                   String signerName, String signerTitle, boolean hasSignature, boolean hasStamp, boolean hasLogo) {
    }

    private final CertificateTemplateService templates;
    private final CenterAccess access;
    private final RateLimiter limiter;
    private final PlatformSettings settings;
    private final AppUrls urls;
    private final ImageLimits imageLimits;

    CertificateTemplateController(CertificateTemplateService templates, CenterAccess access, RateLimiter limiter, PlatformSettings settings, AppUrls urls, ImageLimits imageLimits) {
        this.imageLimits = imageLimits;
        this.templates = templates;
        this.access = access;
        this.limiter = limiter;
        this.settings = settings;
        this.urls = urls;
    }

    @GetMapping("/api/admin/certificates/template")
    CertificateTemplateView get() {
        return view(access.require(CenterRole.OWNER));
    }

    @PutMapping("/api/admin/certificates/template")
    CertificateTemplateView save(@Valid @RequestBody CertificateTemplateRequest body) {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        templates.save(context.centerId(), context.staffId(), body);
        return view(context);
    }

    /** Multipart phần {@code file}; không khai {@code @RequestParam} (AGENTS.md: file chỉ được đọc sau kiểm quyền và hạn mức). */
    @PutMapping(value = "/api/admin/certificates/template/images/{slot}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    CertificateTemplateView upload(@PathVariable String slot, HttpServletRequest request) {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        limiter.check(RateLimiter.key("certificate-image:center", context.centerId().toString()), settings.getInt("branding.uploads_per_hour"), Duration.ofHours(1));
        MultipartFile file = UploadedFile.require(request, "file");
        imageLimits.check(ImageLimits.Kind.CERTIFICATE, file.getSize(), "CERTIFICATE_IMAGE_TOO_LARGE");
        try {
            templates.setImage(context.centerId(), context.staffId(), slot, file.getBytes());
        } catch (IOException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "CERTIFICATE_IMAGE_INVALID", "Không đọc được ảnh.");
        }
        return view(context);
    }

    @DeleteMapping("/api/admin/certificates/template/images/{slot}")
    CertificateTemplateView remove(@PathVariable String slot) {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        templates.setImage(context.centerId(), context.staffId(), slot, null);
        return view(context);
    }

    /** PDF mẫu của những gì ĐANG gõ trên form (chưa cần lưu), kèm ảnh đã tải lên, với một tên dài có dấu để thấy chỗ chật. */
    @PostMapping("/api/admin/certificates/template/preview")
    ResponseEntity<byte[]> preview(@Valid @RequestBody CertificateTemplateRequest body, @RequestParam(required = false) String lang) {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        limiter.check(RateLimiter.key("certificate-pdf:center", context.centerId().toString()), settings.getInt("certificate.pdfs_per_hour"), Duration.ofHours(1));
        CertificateTemplate template = templates.withCurrentLogo(context.centerId(), templates.from(templates.current(context.centerId()), body));
        CertificatePdf.Content sample = new CertificatePdf.Content("Nguyễn Hoàng Phương Quỳnh Anh", "Lập trình Scratch cho bé: kể chuyện và làm trò chơi", context.name(),
                "EXCELLENT", 96, Instant.now(), "MP-DEMO-DEMO-DEMO");
        byte[] bytes = CertificatePdf.render(sample, urls.platform("/verify/" + sample.publicCode()), template, templates.images(template), CertificatePdf.Language.of(lang));
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF).cacheControl(CacheControl.noStore()).header("X-Content-Type-Options", "nosniff").body(bytes);
    }

    private CertificateTemplateView view(CenterAccess.Context context) {
        CertificateTemplate t = templates.current(context.centerId());
        return new CertificateTemplateView(t.titleEn(), t.titleVi(), t.statementEn(), t.statementVi(), t.primaryColor(), t.accentColor(), t.showLogo(), t.showScore(), t.signerName(), t.signerTitle(),
                t.signatureKey() != null, t.stampKey() != null, templates.hasLogo(context.centerId()));
    }
}
