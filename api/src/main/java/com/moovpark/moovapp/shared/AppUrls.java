package com.moovpark.moovapp.shared;

import com.moovpark.moovapp.shared.tenant.CustomHosts;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/** Dựng link tuyệt đối tới web (trang Moov hoặc app của một trung tâm), dùng trong email. */
@Component
public class AppUrls {

    private final String scheme;
    private final String portSuffix;
    private final String appDomain;

    private final ObjectProvider<CustomHosts> customHosts;

    @Autowired
    AppUrls(AppUrlProperties urls, MoovAppProperties app, ObjectProvider<CustomHosts> customHosts) {
        this.scheme = urls.scheme();
        this.portSuffix = urls.port() == null ? "" : ":" + urls.port();
        this.appDomain = app.appDomain();
        this.customHosts = customHosts;
    }

    AppUrls(AppUrlProperties urls, MoovAppProperties app) {
        this(urls, app, null);
    }

    /** {@code path} bắt đầu bằng {@code /}. */
    public String platform(String path) {
        return scheme + "://" + appDomain + portSuffix + path;
    }

    /** Link cho NHÂN SỰ tới trang quản trị: luôn subdomain (đăng nhập nhân sự nằm ở trang Moov, cookie đặt trên tên miền gốc). */
    public String center(String slug, String path) {
        return scheme + "://" + slug + "." + appDomain + portSuffix + path;
    }

    /**
     * Link cho HỌC SINH và phụ huynh (C5): tên miền riêng đã xác minh của trung tâm nếu có, không thì subdomain. Dùng cho email mã kích hoạt, nhắc hết hạn, báo cáo tuần,
     * QR và Excel của lô mã. Học sinh đăng nhập lại một lần trên địa chỉ mới (cookie không đi qua tên miền khác).
     */
    public String student(String slug, String path) {
        CustomHosts custom = customHosts == null ? null : customHosts.getIfAvailable();
        String host = custom == null ? null : custom.hostOf(slug).orElse(null);
        return host == null ? center(slug, path) : scheme + "://" + host + portSuffix + path;
    }

    /** Origin (không có dấu / cuối) của app học sinh của trung tâm: như {@link #student(String, String)} với đường dẫn rỗng. */
    public String studentOrigin(String slug) {
        return student(slug, "");
    }

    /** Như {@link #studentOrigin(String)} khi người gọi ĐÃ biết tên miền riêng đã xác minh (null nếu không có), để danh sách nhiều trung tâm không tra từng cái. */
    public String studentOrigin(String slug, String customHost) {
        return customHost == null ? center(slug, "") : scheme + "://" + customHost + portSuffix;
    }
}
