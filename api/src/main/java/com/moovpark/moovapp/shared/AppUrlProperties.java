package com.moovpark.moovapp.shared;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Cách dựng link đặt trong email (khoá {@code moovapp.url}). Prod: https, không cổng. Dev: http, cổng 3000.
 *
 * @param port null = bỏ cổng
 */
@ConfigurationProperties(prefix = "moovapp.url")
public record AppUrlProperties(@DefaultValue("https") String scheme, Integer port) {
}
