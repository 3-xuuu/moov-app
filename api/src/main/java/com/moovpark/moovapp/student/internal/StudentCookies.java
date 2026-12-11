package com.moovpark.moovapp.student.internal;

import com.moovpark.moovapp.shared.MoovAppProperties;
import com.moovpark.moovapp.shared.tenant.CurrentTenant;
import com.moovpark.moovapp.shared.tenant.Tenant;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

/**
 * Cookie của học sinh (plan mục 4.5, 4.6), đặt trên tên miền gốc để dùng chung giữa các trung tâm (Câu 19). Tên khác cookie
 * nhân sự nên một người vừa là giáo viên vừa là phụ huynh dùng cả hai trên cùng trình duyệt.
 *
 * <p>{@code device_uid} do api sinh và đặt (HttpOnly), web không lưu nó bằng JS: Safari xoá dữ liệu do JS ghi sau 7 ngày
 * không mở trang, máy cũ sẽ bị tính là máy mới.</p>
 */
@Component
class StudentCookies {

    static final String ACCESS = "moov_st";
    static final String REFRESH = "moov_sr";
    static final String DEVICE = "moov_dv";
    /** Phiên chế độ phụ huynh (B16): chỉ đi kèm request tới /api/student/parent, sống theo setting {@code parent.session_minutes}. */
    static final String PARENT = "moov_pm";
    static final String PARENT_PATH = "/api/student/parent";
    /** Phiên gia đình (Nhóm 12, lát F): chỉ đi kèm request tới /api/student/auth, cho phép chọn và đổi hồ sơ con. */
    static final String FAMILY = "moov_fs";

    /** Refresh cookie chỉ đi kèm request tới /api/student/auth. */
    static final String REFRESH_PATH = "/api/student/auth";
    private static final Duration DEVICE_TTL = Duration.ofDays(365);

    private final StudentProperties properties;
    private final String domain;
    private final CurrentTenant tenant;

    StudentCookies(StudentProperties properties, MoovAppProperties app, CurrentTenant tenant) {
        this.properties = properties;
        this.domain = app.appDomain();
        this.tenant = tenant;
    }

    /**
     * {@code Domain} của cookie: tên miền gốc trên trang Moov và subdomain trung tâm (dùng chung giữa các trung tâm), KHÔNG đặt trên tên miền riêng của trung tâm (C5): trình duyệt từ chối
     * cookie có Domain khác host, và dù được cũng không nên (cookie chỉ thuộc đúng host đó). Xoá cookie cũng theo cùng quy tắc, nếu không cookie không bị xoá.
     */
    private String cookieDomain() {
        String host = tenant.host();
        boolean underMoov = host == null || host.equals(domain) || host.endsWith("." + domain);
        // Chỉ host riêng ĐÃ XÁC MINH của một trung tâm mới bỏ Domain; host khác (gọi thẳng container, test) giữ hành vi cũ.
        return !underMoov && tenant.get() instanceof Tenant.Center ? null : domain;
    }

    void writeSession(HttpServletResponse response, String accessToken, String refreshToken) {
        add(response, build(ACCESS, accessToken, "/", properties.accessTtl()));
        add(response, build(REFRESH, refreshToken, REFRESH_PATH, properties.refreshTtl()));
    }

    void clearSession(HttpServletResponse response) {
        add(response, build(ACCESS, "", "/", Duration.ZERO));
        add(response, build(REFRESH, "", REFRESH_PATH, Duration.ZERO));
    }

    void writeDevice(HttpServletResponse response, UUID deviceUid) {
        add(response, build(DEVICE, deviceUid.toString(), "/", DEVICE_TTL));
    }

    void writeParent(HttpServletResponse response, String token, Duration ttl) {
        add(response, build(PARENT, token, PARENT_PATH, ttl));
    }

    void writeFamily(HttpServletResponse response, String token, Duration ttl) {
        add(response, build(FAMILY, token, REFRESH_PATH, ttl));
    }

    void clearFamily(HttpServletResponse response) {
        add(response, build(FAMILY, "", REFRESH_PATH, Duration.ZERO));
    }

    void clearParent(HttpServletResponse response) {
        add(response, build(PARENT, "", PARENT_PATH, Duration.ZERO));
    }

    Optional<String> read(HttpServletRequest request, String name) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return Optional.empty();
        }
        for (Cookie cookie : cookies) {
            if (cookie.getName().equals(name) && !cookie.getValue().isBlank()) {
                return Optional.of(cookie.getValue());
            }
        }
        return Optional.empty();
    }

    /** Cookie hỏng hoặc bị sửa tay (không phải UUID) coi như chưa có. */
    Optional<UUID> readDevice(HttpServletRequest request) {
        return read(request, DEVICE).flatMap(value -> {
            try {
                return Optional.of(UUID.fromString(value));
            } catch (IllegalArgumentException e) {
                return Optional.empty();
            }
        });
    }

    private ResponseCookie build(String name, String value, String path, Duration maxAge) {
        return ResponseCookie.from(name, value)
                .httpOnly(true)
                .secure(properties.cookieSecure())
                .sameSite("Lax")
                .domain(cookieDomain())
                .path(path)
                .maxAge(maxAge)
                .build();
    }

    private static void add(HttpServletResponse response, ResponseCookie cookie) {
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }
}
