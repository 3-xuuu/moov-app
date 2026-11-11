package com.moovpark.moovapp.payment.internal;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Map;
import java.util.TreeMap;

/**
 * Ký và kiểm tra chữ ký VNPAY 2.1.0 (HMAC-SHA512). Copy từ moovpark-backend ({@code utils/VnPayLibrary}) rồi sửa hai chỗ:
 * lỗi ký ném ngoại lệ (bản gốc nuốt lỗi và trả chuỗi rỗng, nên một lỗi cấu hình thành chữ ký "rỗng" hợp lệ với ai gửi
 * chữ ký rỗng), và so chữ ký bằng so sánh thời gian không đổi.
 */
final class VnPayLibrary {

    private static final String SECURE_HASH = "vnp_SecureHash";
    private static final String SECURE_HASH_TYPE = "vnp_SecureHashType";

    private VnPayLibrary() {
    }

    static String hmacSha512(String key, String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA512");
            mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA512"));
            byte[] digest = mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                hex.append(String.format("%02x", b & 0xff));
            }
            return hex.toString();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Không ký được HMAC-SHA512", e);
        }
    }

    /** Chuỗi truy vấn đã ký ({@code ...&vnp_SecureHash=...}) cho link thanh toán. Trường rỗng bị bỏ. */
    static String signedQuery(Map<String, String> fields, String secret) {
        String hashData = canonical(fields);
        StringBuilder query = new StringBuilder();
        for (Map.Entry<String, String> entry : new TreeMap<>(fields).entrySet()) {
            if (entry.getValue() != null && !entry.getValue().isEmpty()) {
                query.append(encode(entry.getKey())).append('=').append(encode(entry.getValue())).append('&');
            }
        }
        return query + SECURE_HASH + "=" + hmacSha512(secret, hashData);
    }

    /** Chữ ký của dữ liệu VNPAY gửi về (IPN) có đúng không. Chỉ xét các trường {@code vnp_*}, bỏ chính chữ ký. */
    static boolean validate(Map<String, String> params, String secret) {
        String received = params.get(SECURE_HASH);
        if (received == null || received.isBlank()) {
            return false;
        }
        return matches(hmacSha512(secret, canonical(params)), received);
    }

    /** So chữ ký hex (không phân biệt hoa thường) bằng so sánh thời gian không đổi. Chỗ duy nhất so chữ ký của VNPAY. */
    static boolean matches(String expectedHex, String received) {
        return received != null && MessageDigest.isEqual(expectedHex.getBytes(StandardCharsets.US_ASCII),
                received.trim().toLowerCase(java.util.Locale.ROOT).getBytes(StandardCharsets.UTF_8));
    }

    /** Các trường vnp_* khác rỗng, sắp theo tên, dạng {@code tên=giá trị mã hoá} nối bằng &. */
    private static String canonical(Map<String, String> fields) {
        StringBuilder data = new StringBuilder();
        for (Map.Entry<String, String> entry : new TreeMap<>(fields).entrySet()) {
            String name = entry.getKey();
            String value = entry.getValue();
            if (!name.startsWith("vnp_") || SECURE_HASH.equals(name) || SECURE_HASH_TYPE.equals(name)
                    || value == null || value.isEmpty()) {
                continue;
            }
            if (!data.isEmpty()) {
                data.append('&');
            }
            data.append(encode(name)).append('=').append(encode(value));
        }
        return data.toString();
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.US_ASCII);
    }
}
