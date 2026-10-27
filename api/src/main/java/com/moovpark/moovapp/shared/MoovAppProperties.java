package com.moovpark.moovapp.shared;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Cấu hình riêng của Moov App (application.yml, khoá {@code moovapp}).
 *
 * @param appDomain tên miền gốc, ví dụ {@code app.moovpark.com}. Trang Moov nằm ở chính nó,
 *                  app của trung tâm nằm ở {@code <slug>.<appDomain>} (plan mục 4.4).
 */
@ConfigurationProperties(prefix = "moovapp")
public record MoovAppProperties(String appDomain) {
}
