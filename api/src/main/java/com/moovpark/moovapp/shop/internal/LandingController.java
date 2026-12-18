package com.moovpark.moovapp.shop.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.security.CurrentStaff;
import com.moovpark.moovapp.shared.web.UploadedFile;
import com.moovpark.moovapp.staff.CenterRole;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.Duration;
import java.util.UUID;

/**
 * Trang giới thiệu khoá, phía trung tâm: chỉ OWNER, trung tâm từ host. Ảnh theo luật multipart của dự án (AGENTS.md, mục Đăng nhập nhân sự): file lấy SAU quyền và hạn mức,
 * kiểm cỡ trước {@code getBytes()}, không khai {@code @RequestParam}; Caddy cho cả {@code /api/admin/shop/landings/*} nhận tới 32MB nên cỡ tối đa của ảnh do code này chặn.
 */
@RestController
@RequestMapping("/api/admin/shop/landings/{courseId}")
class LandingController {

    private final LandingService landings;
    private final CenterAccess access;
    private final CurrentStaff currentStaff;
    private final RateLimiter limiter;
    private final PlatformSettings settings;

    LandingController(LandingService landings, CenterAccess access, CurrentStaff currentStaff, RateLimiter limiter, PlatformSettings settings) {
        this.landings = landings;
        this.access = access;
        this.currentStaff = currentStaff;
        this.limiter = limiter;
        this.settings = settings;
    }

    @GetMapping
    LandingService.ShopLandingView get(@PathVariable UUID courseId) {
        return landings.view(access.require(CenterRole.OWNER).centerId(), courseId);
    }

    @PutMapping
    LandingService.ShopLandingView save(@PathVariable UUID courseId, @RequestBody LandingService.ShopLandingInput body) {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        limiter.check(RateLimiter.key("shop-landing:edit", context.centerId().toString()), settings.getInt("shop.landing_edits_per_hour"), Duration.ofHours(1));
        return landings.save(context.centerId(), courseId, currentStaff.requireId(), body);
    }

    @PutMapping("/images/{slot}")
    LandingService.ShopLandingView putImage(@PathVariable UUID courseId, @PathVariable String slot, HttpServletRequest request) {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        limiter.check(RateLimiter.key("shop-landing:image", context.centerId().toString()), settings.getInt("shop.landing_uploads_per_hour"), Duration.ofHours(1));
        MultipartFile file = UploadedFile.require(request, "file");
        if (file.getSize() > LandingImageProcessor.MAX_BYTES) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "IMAGE_TOO_LARGE", "Ảnh tối đa " + LandingImageProcessor.MAX_BYTES / (1024 * 1024) + " MB.");
        }
        try {
            return landings.putImage(context.centerId(), courseId, slot, file.getBytes(), currentStaff.requireId());
        } catch (IOException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_IMAGE", "Không đọc được ảnh tải lên.");
        }
    }

    @DeleteMapping("/images/{slot}")
    LandingService.ShopLandingView removeImage(@PathVariable UUID courseId, @PathVariable String slot) {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        return landings.removeImage(context.centerId(), courseId, slot, currentStaff.requireId());
    }
}
