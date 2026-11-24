package com.moovpark.moovapp.ai.internal;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

/**
 * Cấu hình cổng AI ({@code moovapp.ai.*}). {@code mode}: {@code off} (mặc định) | {@code fake} | {@code http}. Bản {@code http} cần {@code baseUrl} https và
 * {@code apiKey} (cũng là khoá dịch vụ của ai-service, header {@code x-ai-service-key}). {@code rootId} và {@code partnerId}: tài khoản của Moov ở ai-service, nơi trừ
 * credit mọi lượt sinh bài ở Studio (số nguyên >= 1; ai-service không nhận dữ liệu trung tâm hay học sinh của Moov App); {@code ProductionConfigGuard} chặn bản {@code fake} và cấu hình http thiếu ngoài profile dev.
 */
@ConfigurationProperties(prefix = "moovapp.ai")
record AiProperties(String mode, String baseUrl, String apiKey, int rootId, int partnerId) {

    /** Không có tài khoản ai-service (rootId, partnerId = 0): chỉ đủ cho chấm phát âm và gợi ý, chưa sinh bài được. */
    AiProperties(String mode, String baseUrl, String apiKey) {
        this(mode, baseUrl, apiKey, 0, 0);
    }

    @ConstructorBinding
    AiProperties {
        mode = mode == null || mode.isBlank() ? "off" : mode.trim();
        baseUrl = baseUrl == null ? "" : baseUrl.trim();
        apiKey = apiKey == null ? "" : apiKey.trim();
    }
}
