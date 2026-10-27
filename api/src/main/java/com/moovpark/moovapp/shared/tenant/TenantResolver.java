package com.moovpark.moovapp.shared.tenant;

import com.moovpark.moovapp.shared.MoovAppProperties;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.regex.Pattern;

/** Đổi tên host thành {@link Tenant}. Không đụng DB. */
@Component
public class TenantResolver {

    // Trùng ck_centers_slug trong V1__core_schema.sql, SlugPolicy và SLUG trong web/src/shared/slug.ts. Đổi thì đổi cả bốn.
    private static final Pattern SLUG = Pattern.compile("^[a-z0-9][a-z0-9-]{1,38}[a-z0-9]$");

    private final String appDomain;

    public TenantResolver(MoovAppProperties properties) {
        this.appDomain = properties.appDomain().toLowerCase(Locale.ROOT);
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
            if (SLUG.matcher(slug).matches()) {
                return new Tenant.Center(slug);
            }
        }
        return new Tenant.Unknown();
    }
}
