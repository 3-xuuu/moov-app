package com.moovpark.moovapp.center.internal;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * @param termsVersion phiên bản Điều khoản và Chính sách bảo mật mà chủ trung tâm đã tick đồng ý. Văn bản chính thức do
 *                     luật sư duyệt (plan mục 3); đổi giá trị này khi có bản mới.
 */
@ConfigurationProperties(prefix = "moovapp.center")
record CenterProperties(@DefaultValue("partner-2026-12-28") String termsVersion) {
}
