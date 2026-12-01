package com.moovpark.moovapp.content.internal;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

/**
 * Cấu hình kho ảnh Pixabay ({@code moovapp.stock.*}, C3). {@code mode}: {@code off} (mặc định: không có khoá thì 503 {@code STOCK_OFF}, ẩn tab Pixabay) | {@code fake} (dev, test: ảnh sinh
 * tại chỗ, không gọi mạng) | {@code http} (Pixabay thật, cần {@code pixabayKey}). Khoá CHỈ ở server (biến {@code MOOVAPP_PIXABAY_KEY}), không bao giờ tới trình duyệt hay vào log.
 * {@code ProductionConfigGuard} chặn {@code fake} ngoài dev và {@code http} thiếu khoá.
 */
@ConfigurationProperties(prefix = "moovapp.stock")
record StockProperties(String mode, String pixabayKey) {

    @ConstructorBinding
    StockProperties {
        mode = mode == null || mode.isBlank() ? "off" : mode.trim();
        pixabayKey = pixabayKey == null ? "" : pixabayKey.trim();
    }
}
