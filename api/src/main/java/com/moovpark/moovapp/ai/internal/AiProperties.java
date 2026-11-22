package com.moovpark.moovapp.ai.internal;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Cấu hình cổng AI ({@code moovapp.ai.*}). {@code mode}: {@code off} (mặc định) | {@code fake} | {@code http}. Bản {@code http} cần {@code baseUrl} https và
 * {@code apiKey}; {@code ProductionConfigGuard} chặn bản {@code fake} và cấu hình http thiếu ngoài profile dev.
 */
@ConfigurationProperties(prefix = "moovapp.ai")
record AiProperties(String mode, String baseUrl, String apiKey) {

    AiProperties {
        mode = mode == null || mode.isBlank() ? "off" : mode.trim();
        baseUrl = baseUrl == null ? "" : baseUrl.trim();
        apiKey = apiKey == null ? "" : apiKey.trim();
    }
}
