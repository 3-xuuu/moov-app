package com.moovpark.moovapp.center.internal;

import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.tenant.CurrentTenant;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Thông tin công khai của trung tâm đang mở, cho server của web dựng layout và {@code manifest.webmanifest} (plan mục 4.4).
 * Không cần đăng nhập, nên chỉ trả những gì ai mở trang cũng thấy: không số dư, trạng thái, thành viên.
 */
@RestController
@RequestMapping("/api/public/centers")
class PublicCenterController {

    private final CurrentTenant tenant;
    private final JdbcClient jdbc;
    private final AppLayoutStore layouts;

    PublicCenterController(CurrentTenant tenant, JdbcClient jdbc, AppLayoutStore layouts) {
        this.layouts = layouts;
        this.tenant = tenant;
        this.jdbc = jdbc;
    }

    /** @param appName tên đã chốt: tên app của trung tâm, hoặc tên trung tâm nếu chưa đặt. @param icons null nếu chưa có logo. @param appLayout luôn đủ trường (chưa chỉnh thì là mặc định). @param privacyPolicyUrl link chính sách riêng của trung tâm (V183), null nếu không dùng link. @param hasPrivacyPolicyText có văn bản riêng (đọc ở {@code /current/privacy-policy}) */
    record PublicCenterResponse(String slug, String name, String appName, String primaryColor, String locale, String logoUrl, IconUrls icons, String accentColor, String backgroundColor,
                                String cornerStyle, String font, String coverUrl, String greeting, String mascot, boolean hideMoovBadge, String timezone, String mapNodeShape, String mapNodeColor,
                                AppLayouts.AppLayout appLayout, String privacyPolicyUrl, boolean hasPrivacyPolicyText) {
    }

    /** Trung tâm MOOV không có app học sinh nên không có trang công khai ở đây. */
    @GetMapping("/current")
    PublicCenterResponse current() {
        String slug = tenant.requireCenterSlug();
        return jdbc.sql("""
                        SELECT slug, name, COALESCE(app_name, name) AS app_name, primary_color, locale, logo_url, accent_color, background_color, corner_style, font,
                               cover_url, greeting, mascot, hide_moov_badge, timezone, map_node_shape, map_node_color, app_layout::text AS app_layout,
                               privacy_policy_url, privacy_policy_text IS NOT NULL AS has_privacy_policy_text
                          FROM centers WHERE slug = :slug AND kind = 'CENTER'""")
                .param("slug", slug)
                .query((rs, i) -> new PublicCenterResponse(rs.getString("slug"), rs.getString("name"), rs.getString("app_name"),
                        rs.getString("primary_color"), rs.getString("locale"), rs.getString("logo_url"), IconUrls.of(rs.getString("logo_url")),
                        rs.getString("accent_color"), rs.getString("background_color"), rs.getString("corner_style"), rs.getString("font"), rs.getString("cover_url"),
                        rs.getString("greeting"), rs.getString("mascot"), rs.getBoolean("hide_moov_badge"), rs.getString("timezone"),
                        rs.getString("map_node_shape"), rs.getString("map_node_color"), layouts.parse(rs.getString("app_layout")),
                        rs.getString("privacy_policy_url"), rs.getBoolean("has_privacy_policy_text")))
                .optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm."));
    }
}
