package com.moovpark.moovapp.shared;

import org.springframework.stereotype.Component;

/** Dựng link tuyệt đối tới web (trang Moov hoặc app của một trung tâm), dùng trong email. */
@Component
public class AppUrls {

    private final String scheme;
    private final String portSuffix;
    private final String appDomain;

    AppUrls(AppUrlProperties urls, MoovAppProperties app) {
        this.scheme = urls.scheme();
        this.portSuffix = urls.port() == null ? "" : ":" + urls.port();
        this.appDomain = app.appDomain();
    }

    /** {@code path} bắt đầu bằng {@code /}. */
    public String platform(String path) {
        return scheme + "://" + appDomain + portSuffix + path;
    }

    public String center(String slug, String path) {
        return scheme + "://" + slug + "." + appDomain + portSuffix + path;
    }
}
