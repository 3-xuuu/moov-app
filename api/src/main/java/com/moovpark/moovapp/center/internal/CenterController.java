package com.moovpark.moovapp.center.internal;

import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.shared.IsoCountries;
import com.moovpark.moovapp.shared.AppUrls;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.tenant.CurrentTenant;
import com.moovpark.moovapp.shared.tenant.Tenant;
import com.moovpark.moovapp.shared.web.ClientIp;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;

/** Đăng ký trung tâm, công khai, chỉ ở trang Moov ({@code app.moovpark.com}). */
@RestController
@RequestMapping("/api/public/centers")
class CenterController {

    private final CenterRegistrationService registration;
    private final CurrentTenant tenant;
    private final RateLimiter limiter;
    private final ClientIp clientIp;
    private final AppUrls urls;
    private final PlatformSettings settings;

    CenterController(CenterRegistrationService registration, CurrentTenant tenant, RateLimiter limiter, ClientIp clientIp, AppUrls urls, PlatformSettings settings) {
        this.settings = settings;
        this.registration = registration;
        this.tenant = tenant;
        this.limiter = limiter;
        this.clientIp = clientIp;
        this.urls = urls;
    }

    record RegisterCenterRequest(
            @NotBlank @Size(max = 200) String centerName,
            @NotBlank @Size(max = 120) String ownerFullName,
            @NotBlank @Email @Size(max = 254) String ownerEmail,
            @NotBlank @Pattern(regexp = "[A-Z]{2}", message = "Quốc gia dùng mã ISO 3166-1 alpha-2 viết hoa.") String billingCountry,
            @AssertTrue(message = "Cần đồng ý Điều khoản và Chính sách bảo mật.") boolean acceptTerms) {

        /** Bàn phím điện thoại hay thêm dấu cách cuối email; bỏ đi trước khi kiểm tra định dạng. */
        RegisterCenterRequest {
            ownerEmail = ownerEmail == null ? null : ownerEmail.trim();
        }
    }

    record RegisteredCenter(String slug, String adminUrl) {
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    RegisteredCenter register(@Valid @RequestBody RegisterCenterRequest request, HttpServletRequest http) {
        if (!(tenant.get() instanceof Tenant.Platform)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy.");
        }
        // Tên kiểm TRƯỚC các bộ đếm: lượt bị từ chối vì tên không được tính vào 5 lần mỗi giờ mỗi IP và 3 lần mỗi ngày mỗi email, nếu
        // không ba lần gõ nhầm tên là khoá người dùng cả ngày (form web cũng kiểm trước khi gửi).
        String centerName = CenterNamePolicy.require(request.centerName());
        String ownerFullName = CenterNamePolicy.requirePerson(request.ownerFullName());
        // Mã quốc gia thật (không chỉ đúng dạng AA): "ZZ" sẽ bị đẩy sang PayPal như một nước bịa.
        if (!IsoCountries.valid(request.billingCountry())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_COUNTRY", "Mã quốc gia không hợp lệ.");
        }
        // Mỗi lượt tạo một trung tâm và gửi một email: giới hạn chặt để không bị dùng làm máy gửi thư rác.
        limiter.check(RateLimiter.key("register:ip", clientIp.of(http)), settings.getInt("center.register_per_ip_per_hour"), Duration.ofHours(1));
        // Đổi IP vẫn không dùng được làm máy gửi thư tới một người: mỗi email tối đa 3 lần đăng ký một ngày.
        limiter.check(RateLimiter.key("register:email", request.ownerEmail().toLowerCase(java.util.Locale.ROOT)), settings.getInt("center.register_per_email_per_day"), Duration.ofDays(1));
        // Slug do hệ thống sinh từ tên (C1), ngôn ngữ theo nước: người đăng ký chỉ chọn nước.
        String slug = registration.register(new CenterRegistrationService.Command(
                centerName, ownerFullName, request.ownerEmail(), request.billingCountry()));
        return new RegisteredCenter(slug, urls.center(slug, "/admin"));
    }
}
