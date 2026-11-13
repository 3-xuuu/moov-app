package com.moovpark.moovapp.code.internal;

import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.web.ClientIp;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;

/**
 * Ô Pass Code ở trang chủ app.moovpark.com (frame V0-07 của Figma v3): học sinh gõ mã trên thẻ, web hỏi mã thuộc trung tâm
 * nào rồi chuyển sang {@code <slug>.app.moovpark.com/activate?code=...}. Không cần đăng nhập, không theo host. Việc kích
 * hoạt vẫn chỉ làm ở app của trung tâm ({@link ActivationController}).
 */
@RestController
class CodeLookupController {

    private static final String SETTING_LOOKUPS_PER_MINUTE = "code.lookups_per_minute";

    private final ActivationService activation;
    private final RateLimiter limiter;
    private final ClientIp clientIp;
    private final PlatformSettings settings;

    CodeLookupController(ActivationService activation, RateLimiter limiter, ClientIp clientIp, PlatformSettings settings) {
        this.activation = activation;
        this.limiter = limiter;
        this.clientIp = clientIp;
        this.settings = settings;
    }

    /** @param code chấp nhận có gạch, khoảng trắng, chữ thường như ô kích hoạt */
    record LookupRequest(@NotBlank @Size(max = 40) String code) {
    }

    record LookupResult(String slug) {
    }

    @PostMapping("/api/public/codes/lookup")
    LookupResult lookup(@Valid @RequestBody LookupRequest request, HttpServletRequest http) {
        limiter.check(RateLimiter.key("code-lookup:ip", clientIp.of(http)), settings.getInt(SETTING_LOOKUPS_PER_MINUTE), Duration.ofMinutes(1));
        return new LookupResult(activation.centerSlugOf(request.code()));
    }
}
