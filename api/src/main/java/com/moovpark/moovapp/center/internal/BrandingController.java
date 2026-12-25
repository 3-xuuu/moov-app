package com.moovpark.moovapp.center.internal;

import com.moovpark.moovapp.platform.ImageLimits;
import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.web.UploadedFile;
import com.moovpark.moovapp.staff.CenterRole;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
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

    // Hạn mức tải logo và ảnh bìa là setting `branding.uploads_per_hour` (mỗi loại một bộ đếm riêng): mỗi lần tải là một lượt giải mã và nén ảnh trên VM 1 vCPU (plan mục 4.12).
    private static final String UPLOADS_PER_HOUR = "branding.uploads_per_hour";

    private final CenterAccess access;
    private final BrandingService branding;
    private final RateLimiter limiter;
    private final PlatformSettings settings;
    private final ImageLimits imageLimits;

    BrandingController(CenterAccess access, BrandingService branding, RateLimiter limiter, PlatformSettings settings, ImageLimits imageLimits) {
        this.imageLimits = imageLimits;
        this.access = access;
        this.branding = branding;
        this.limiter = limiter;
        this.settings = settings;
    }

    /**
     * @param appName null = chưa đặt, app dùng tên trung tâm. @param icons null nếu chưa có logo
     * @param accentColor, backgroundColor, font, coverUrl, greeting, mascot null = mặc định của Moov. @param cornerStyle ROUNDED, SOFT hoặc SQUARE
     * @param mapNodeShape ROUND, HEX, KEY, hoặc null là nhân vật của từng thế giới. @param mapNodeColor null = xanh Moov
     */
    record BrandingResponse(String appName, String primaryColor, String accentColor, String backgroundColor, String cornerStyle, String font, String coverUrl, String greeting, String mascot,
                            // Bắt buộc: PUT này ghi đè TOÀN BỘ trường trang trí, nên thân thiếu trường này là client cũ (tab mở từ trước khi deploy) hay thân đơn lẻ: từ chối (400) thay vì lặng lẽ xoá sạch thương hiệu.
            @jakarta.validation.constraints.NotNull(message = "Gửi đủ các trường thương hiệu (hideMoovBadge).") Boolean hideMoovBadge, String logoUrl, IconUrls icons, String billingCountry, String locale, String mapNodeShape, String mapNodeColor) {

        static BrandingResponse of(BrandingService.Branding b) {
            return new BrandingResponse(b.appName(), b.primaryColor(), b.accentColor(), b.backgroundColor(), b.cornerStyle(), b.font(), b.coverUrl(), b.greeting(), b.mascot(),
                    b.hideMoovBadge(), b.logoUrl(), IconUrls.of(b.logoUrl()), b.billingCountry(), b.locale(), b.mapNodeShape(), b.mapNodeColor());
        }
    }

    /**
     * Gửi TOÀN BỘ các trường trang trí mỗi lần: trường để trống là về mặc định. Nước thanh toán và ngôn ngữ để trống là giữ nguyên.
     * {@code mapNodeShape}, {@code mapNodeColor}: VẮNG là giữ nguyên, chuỗi rỗng là về mặc định. Danh sách giá trị cho phép nằm ở
     * {@link BrandingService} (một chỗ, trùng CHECK của bảng); controller chỉ chặn dạng sai.
     */
    record UpdateBrandingRequest(
            @Size(max = 100) String appName,
            @Pattern(regexp = "(#[0-9a-fA-F]{6})?", message = "Màu dạng #rrggbb.") String primaryColor,
            @Pattern(regexp = "(#[0-9a-fA-F]{6})?", message = "Màu dạng #rrggbb.") String accentColor,
            @Pattern(regexp = "(#[0-9a-fA-F]{6})?", message = "Màu dạng #rrggbb.") String backgroundColor,
            @Size(max = 8) String cornerStyle,
            @Size(max = 20) String font,
            @Size(max = 200) String greeting,
            @Size(max = 20) String mascot,
            // Bắt buộc: PUT này ghi đè TOÀN BỘ trường trang trí, nên thân thiếu trường này là client cũ (tab mở từ trước khi deploy) hay thân đơn lẻ: từ chối (400) thay vì lặng lẽ xoá sạch thương hiệu.
            @jakarta.validation.constraints.NotNull(message = "Gửi đủ các trường thương hiệu (hideMoovBadge).") Boolean hideMoovBadge,
            @Pattern(regexp = "[A-Z]{2}", message = "Quốc gia dùng mã ISO 3166-1 alpha-2 viết hoa.") String billingCountry,
            // Không kiểm bằng regexp ở đây: BrandingService kiểm theo CenterLanguages.SUPPORTED (một chỗ duy nhất, B29 chỉ thêm ở đó).
            @Size(max = 5) String locale,
            @Size(max = 8) String mapNodeShape,
            @Pattern(regexp = "(#[0-9a-fA-F]{6})?", message = "Màu dạng #rrggbb.") String mapNodeColor) {
    }

    @GetMapping
    BrandingResponse get() {
        CenterAccess.Context center = access.require(CenterRole.OWNER);
        return BrandingResponse.of(branding.get(center.centerId()));
    }

    @PutMapping
    BrandingResponse update(@Valid @RequestBody UpdateBrandingRequest request) {
        CenterAccess.Context center = access.require(CenterRole.OWNER);
        return BrandingResponse.of(branding.update(center, new BrandingService.Update(request.appName(), request.primaryColor(), request.accentColor(), request.backgroundColor(),
                request.cornerStyle(), request.font(), request.greeting(), request.mascot(), request.hideMoovBadge(), request.billingCountry(), request.locale(),
                request.mapNodeShape(), request.mapNodeColor())));
    }

    /** File lớn hơn setting {@code image.logo_max_bytes} bị chặn ở đây (413 {@code IMAGE_TOO_LARGE}); {@link LogoProcessor} kiểm số điểm ảnh. */
    @PutMapping("/logo")
    BrandingResponse uploadLogo(HttpServletRequest request) {
        CenterAccess.Context center = access.require(CenterRole.OWNER);
        limiter.check(RateLimiter.key("logo:center", center.centerId().toString()), settings.getInt(UPLOADS_PER_HOUR), Duration.ofHours(1));
        // Lấy file sau quyền và hạn mức: multipart phân tích lười (xem UploadedFile).
        MultipartFile file = UploadedFile.require(request, "file");
        // Spring chỉ chặn từ 20MB (giới hạn chung với audio): kiểm tra trước khi getBytes() để file lớn không vào heap.
        imageLimits.check(ImageLimits.Kind.LOGO, file.getSize());
        try {
            return BrandingResponse.of(branding.replaceLogo(center, file.getBytes()));
        } catch (IOException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_IMAGE", "Không đọc được ảnh tải lên.");
        }
    }

    /** Ảnh bìa trang chủ học sinh. Cùng luật multipart với logo (file lấy SAU quyền và hạn mức, đo kích thước trước khi {@code getBytes}); hạn mức `branding.uploads_per_hour` mỗi giờ mỗi trung tâm. */
    @PutMapping("/cover")
    BrandingResponse uploadCover(HttpServletRequest request) {
        CenterAccess.Context center = access.require(CenterRole.OWNER);
        limiter.check(RateLimiter.key("cover:center", center.centerId().toString()), settings.getInt(UPLOADS_PER_HOUR), Duration.ofHours(1));
        MultipartFile file = UploadedFile.require(request, "file");
        imageLimits.check(ImageLimits.Kind.COVER, file.getSize());
        try {
            return BrandingResponse.of(branding.replaceCover(center, file.getBytes()));
        } catch (IOException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_IMAGE", "Không đọc được ảnh tải lên.");
        }
    }

    @DeleteMapping("/cover")
    BrandingResponse removeCover() {
        return BrandingResponse.of(branding.removeCover(access.require(CenterRole.OWNER)));
    }
}
