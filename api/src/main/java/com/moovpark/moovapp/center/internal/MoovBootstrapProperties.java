package com.moovpark.moovapp.center.internal;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * @param adminEmail email của Moov admin đầu tiên, biến {@code MOOV_BOOTSTRAP_ADMIN_EMAIL}. Trống = không tạo.
 *                   Chỉ có tác dụng khi chưa có Moov admin nào; có rồi thì có thể gỡ biến này.
 */
@ConfigurationProperties(prefix = "moovapp.bootstrap")
record MoovBootstrapProperties(String adminEmail, @DefaultValue("Moov Admin") String adminName) {
}
