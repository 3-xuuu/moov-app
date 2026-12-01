package com.moovpark.moovapp.center.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.web.UploadedFile;
import com.moovpark.moovapp.staff.CenterRole;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.Duration;

/** Chủ trung tâm đổi tên app, màu chính và logo. Trung tâm luôn lấy từ host ({@link CenterAccess}). */
@RestController
@RequestMapping("/api/admin/branding")
class BrandingController {

    // Mỗi lần tải logo là một lượt giải mã và nén 5 ảnh trên VM 1 vCPU (plan mục 4.12).
    private static final int LOGO_UPLOADS_PER_HOUR = 10;

    private final CenterAccess access;
    private final BrandingService branding;
    private final RateLimiter limiter;

    BrandingController(CenterAccess access, BrandingService branding, RateLimiter limiter) {
        this.access = access;
        this.branding = branding;
        this.limiter = limiter;
    }

    /** @param appName null = chưa đặt, app dùng tên trung tâm. @param icons null nếu chưa có logo */
    record BrandingResponse(String appName, String primaryColor, String logoUrl, IconUrls icons, String billingCountry, String locale) {

        static BrandingResponse of(BrandingService.Branding b) {
            return new BrandingResponse(b.appName(), b.primaryColor(), b.logoUrl(), IconUrls.of(b.logoUrl()), b.billingCountry(), b.locale());
        }
    }

    /** Gửi cả hai trường mỗi lần; trường để trống nghĩa là về mặc định. */
    record UpdateBrandingRequest(
            @Size(max = 100) String appName,
            @Pattern(regexp = "#[0-9a-fA-F]{6}", message = "Màu dạng #rrggbb.") String primaryColor,
            @Pattern(regexp = "[A-Z]{2}", message = "Quốc gia dùng mã ISO 3166-1 alpha-2 viết hoa.") String billingCountry,
            // Không kiểm bằng regexp ở đây: BrandingService kiểm theo CenterLanguages.SUPPORTED (một chỗ duy nhất, B29 chỉ thêm ở đó).
            @Size(max = 5) String locale) {
    }

    @GetMapping
    BrandingResponse get() {
        CenterAccess.Context center = access.require(CenterRole.OWNER);
        return BrandingResponse.of(branding.get(center.centerId()));
    }

    @PutMapping
    BrandingResponse update(@Valid @RequestBody UpdateBrandingRequest request) {
        CenterAccess.Context center = access.require(CenterRole.OWNER);
        return BrandingResponse.of(branding.update(center, request.appName(), request.primaryColor(), request.billingCountry(), request.locale()));
    }

    /** File lớn hơn 2MB bị chặn ở đây (413 {@code IMAGE_TOO_LARGE}); {@link LogoProcessor} kiểm tra lại cùng giới hạn đó. */
    @PutMapping("/logo")
    BrandingResponse uploadLogo(HttpServletRequest request) {
        CenterAccess.Context center = access.require(CenterRole.OWNER);
        limiter.check(RateLimiter.key("logo:center", center.centerId().toString()), LOGO_UPLOADS_PER_HOUR, Duration.ofHours(1));
        // Lấy file sau quyền và hạn mức: multipart phân tích lười (xem UploadedFile).
        MultipartFile file = UploadedFile.require(request, "file");
        // Spring chỉ chặn từ 20MB (giới hạn chung với audio): kiểm tra trước khi getBytes() để file lớn không vào heap.
        if (file.getSize() > LogoProcessor.MAX_BYTES) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "IMAGE_TOO_LARGE", "Ảnh tối đa " + LogoProcessor.MAX_BYTES / (1024 * 1024) + " MB.");
        }
        try {
            return BrandingResponse.of(branding.replaceLogo(center, file.getBytes()));
        } catch (IOException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_IMAGE", "Không đọc được ảnh tải lên.");
        }
    }
}
