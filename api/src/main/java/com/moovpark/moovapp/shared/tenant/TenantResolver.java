package com.moovpark.moovapp.shared.tenant;

import com.moovpark.moovapp.shared.MoovAppProperties;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Đổi tên host thành {@link Tenant}: trang Moov, subdomain {@code <slug>.<appDomain>}, hoặc tên miền riêng đã xác minh của một trung tâm ({@link CustomHosts}, C5; có cache nên không truy vấn DB
 * mỗi lần). Host còn lại là {@link Tenant.Unknown}.
 */
@Component
public class TenantResolver {

    // Trùng ck_centers_slug trong V1__core_schema.sql, SlugPolicy và SLUG trong web/src/shared/slug.ts. Đổi thì đổi cả bốn.
    private static final Pattern SLUG = Pattern.compile("^[a-z0-9][a-z0-9-]{1,38}[a-z0-9]$");

    private final String appDomain;
    private final ObjectProvider<CustomHosts> customHosts;

    @Autowired
    public TenantResolver(MoovAppProperties properties, ObjectProvider<CustomHosts> customHosts) {
        this.appDomain = properties.appDomain().toLowerCase(Locale.ROOT);
        this.customHosts = customHosts;
    }

    /** Không có tên miền riêng (test thuần). */
    public TenantResolver(MoovAppProperties properties) {
        this(properties, null);
    }

    /** @param host tên host, không có cổng (xem {@link CurrentTenant}) */
    public Tenant resolve(String host) {
        if (host == null) {
            return new Tenant.Unknown();
        }
        String h = host.toLowerCase(Locale.ROOT);
        if (h.equals(appDomain)) {
            return new Tenant.Platform();
        }
        String suffix = "." + appDomain;
        if (h.endsWith(suffix)) {
            String slug = h.substring(0, h.length() - suffix.length());
            // Dưới tên miền gốc thì chỉ subdomain đúng dạng slug: không bao giờ hỏi bảng tên miền riêng (không ai đặt được tên miền riêng nằm dưới tên miền của Moov).
            return SLUG.matcher(slug).matches() ? new Tenant.Center(slug) : new Tenant.Unknown();
        }
        CustomHosts custom = customHosts == null ? null : customHosts.getIfAvailable();
        if (custom != null) {
            return custom.slugOf(h).<Tenant>map(Tenant.Center::new).orElseGet(Tenant.Unknown::new);
        }
        return new Tenant.Unknown();
    }
}
