package com.moovpark.moovapp.shared.crypto;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Base64;

/**
 * Khoá gốc cho dữ liệu cá nhân của học sinh (khoá {@code moovapp.pii}).
 *
 * @param key biến {@code MOOV_PII_KEY}: base64 của ít nhất 32 byte. Thiếu hoặc ngắn thì api không khởi động: chạy với khoá
 *            yếu rồi mới biết là ghi SĐT của trẻ em bằng khoá đoán được. Sinh bằng: {@code openssl rand -base64 32}.
 *            Mất khoá là mất khả năng đọc SĐT và email đã lưu, nên khoá phải nằm trong backup riêng (infra/README.md).
 */
@ConfigurationProperties(prefix = "moovapp.pii")
public record PiiProperties(String key) {

    public PiiProperties {
        byte[] decoded;
        try {
            decoded = key == null ? new byte[0] : Base64.getDecoder().decode(key.trim());
        } catch (IllegalArgumentException e) {
            decoded = new byte[0];
        }
        if (decoded.length < 32) {
            throw new IllegalStateException(
                    "moovapp.pii.key (biến MOOV_PII_KEY) phải là base64 của ít nhất 32 byte. Sinh bằng: openssl rand -base64 32");
        }
    }

    byte[] keyBytes() {
        return Base64.getDecoder().decode(key.trim());
    }
}
