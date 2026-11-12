package com.moovpark.moovapp.center.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.security.CurrentStaff;
import com.moovpark.moovapp.shared.web.ClientIp;
import com.moovpark.moovapp.staff.CenterRole;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

/**
 * Danh bạ trung tâm: phần công khai cho trang phụ huynh ở app.moovpark.com (không cần đăng nhập, không theo host) và phần
 * cấu hình của chủ trung tâm (trung tâm lấy từ host, {@link CenterAccess}).
 */
@RestController
class DirectoryController {

    static final int MAX_PAGE_SIZE = 48;
    private static final int MAX_PAGE = 1000;
    private static final int MAX_FILTER_LENGTH = 80;
    // Endpoint công khai chạy vài truy vấn mỗi lượt: chặn vét dữ liệu và quá tải VM nhỏ (plan mục 4.12).
    private static final String SETTING_SEARCHES_PER_MINUTE = "directory.searches_per_minute";
    /** Văn bản thuần: không nhận dấu ngoặc nhọn để không ai nhét HTML vào trang công khai. */
    private static final String PLAIN_TEXT = "[^<>]*";

    private final CenterAccess access;
    private final DirectoryService directory;
    private final RateLimiter limiter;
    private final ClientIp clientIp;
    private final PlatformSettings settings;
    private final CurrentStaff currentStaff;

    DirectoryController(CenterAccess access, DirectoryService directory, RateLimiter limiter, ClientIp clientIp, PlatformSettings settings,
                        CurrentStaff currentStaff) {
        this.settings = settings;
        this.currentStaff = currentStaff;
        this.access = access;
        this.directory = directory;
        this.limiter = limiter;
        this.clientIp = clientIp;
    }

    /** Gửi đủ các trường mỗi lần. Tắt ({@code listed = false}) vẫn giữ nội dung đã điền. */
    record UpdateDirectoryRequest(
            @NotNull Boolean listed,
            @Size(max = 500) @Pattern(regexp = PLAIN_TEXT, message = "Không dùng HTML.") String description,
            @Size(max = 80) @Pattern(regexp = PLAIN_TEXT, message = "Không dùng HTML.") String region,
            // Số môn tối đa là setting directory.max_subjects, kiểm tra ở DirectoryService; 20 là trần của setting đó.
            @Size(max = 20) List<@NotNull @Size(max = 40) @Pattern(regexp = PLAIN_TEXT, message = "Không dùng HTML.") String> subjects) {
    }

    /**
     * Số ngoài khoảng thì kéo về khoảng hợp lệ thay vì báo lỗi: đây là trang công khai, link cũ vẫn phải mở được. Giá trị
     * không phải số nguyên thì Spring trả 400; trang web đã đọc và giới hạn `page` trước khi gọi (parents/page.tsx).
     */
    @GetMapping("/api/public/directory")
    DirectoryService.DirectoryPage search(@RequestParam(required = false) String q,
                                 @RequestParam(required = false) String region,
                                 @RequestParam(required = false) String subject,
                                 @RequestParam(defaultValue = "0") int page,
                                 @RequestParam(defaultValue = "24") int size,
                                 HttpServletRequest request) {
        limiter.check(RateLimiter.key("directory:ip", clientIp.of(request)), settings.getInt(SETTING_SEARCHES_PER_MINUTE), Duration.ofMinutes(1));
        return directory.search(cut(q), cut(region), cut(subject), Math.clamp(page, 0, MAX_PAGE), Math.clamp(size, 1, MAX_PAGE_SIZE));
    }

    private static String cut(String value) {
        return value == null || value.length() <= MAX_FILTER_LENGTH ? value : value.substring(0, MAX_FILTER_LENGTH);
    }

    @GetMapping("/api/admin/directory")
    DirectoryService.DirectorySettings get() {
        CenterAccess.Context center = access.require(CenterRole.OWNER);
        return directory.get(center.centerId());
    }

    @PutMapping("/api/admin/directory")
    DirectoryService.DirectorySettings update(@Valid @RequestBody UpdateDirectoryRequest request) {
        CenterAccess.Context center = access.require(CenterRole.OWNER);
        return directory.update(center, request.listed(), request.description(), request.region(), request.subjects());
    }

    /** Moov admin gỡ hoặc bỏ gỡ; quyền MOOV_ADMIN do SecurityConfig kiểm tra theo đường dẫn {@code /api/moov-admin/**}. */
    record BlockDirectoryRequest(@NotNull Boolean blocked, @NotBlank @Size(min = 3, max = 500) String reason) {
    }

    @GetMapping("/api/moov-admin/centers/{centerId}/directory")
    DirectoryService.DirectoryModeration moderation(@PathVariable UUID centerId) {
        return directory.moderation(centerId);
    }

    @PutMapping("/api/moov-admin/centers/{centerId}/directory")
    DirectoryService.DirectoryModeration block(@PathVariable UUID centerId, @Valid @RequestBody BlockDirectoryRequest request) {
        return directory.block(centerId, request.blocked(), request.reason().trim(), currentStaff.requireId());
    }
}
