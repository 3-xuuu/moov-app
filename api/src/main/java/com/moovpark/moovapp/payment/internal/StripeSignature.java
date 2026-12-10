package com.moovpark.moovapp.payment.internal;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;

/**
 * Kiểm chữ ký webhook Stripe (header {@code Stripe-Signature}: {@code t=<giây>,v1=<hex>[,v1=...]}). Chuỗi ký là {@code t + "." + thân request NGUYÊN BẢN},
 * HMAC-SHA256 bằng signing secret của endpoint. Chỉ nhận {@code v1} (bỏ {@code v0} của sandbox và mọi lược đồ khác, chống hạ cấp). Dấu thời gian lệch quá
 * {@code tolerance} (cũ hay tương lai) thì từ chối: chống phát lại một webhook bị chặn bắt. So chữ ký bằng so sánh thời gian không đổi.
 */
final class StripeSignature {

    private StripeSignature() {
    }

    static boolean verify(byte[] rawBody, String header, String signingSecret, Duration tolerance, Instant now) {
        if (rawBody == null || header == null || header.isBlank() || signingSecret == null || signingSecret.isEmpty()) {
            return false;
        }
        Long timestamp = null;
        java.util.List<String> signatures = new java.util.ArrayList<>();
        for (String part : header.split(",")) {
            int eq = part.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String name = part.substring(0, eq).trim();
            String value = part.substring(eq + 1).trim();
            if ("t".equals(name)) {
                try {
                    timestamp = Long.parseLong(value);
                } catch (NumberFormatException e) {
                    return false;
                }
            } else if ("v1".equals(name)) {
                signatures.add(value);
            }
        }
        if (timestamp == null || signatures.isEmpty()) {
            return false;
        }
        long skew = Math.abs(now.getEpochSecond() - timestamp);
        if (skew > tolerance.toSeconds()) {
            return false;
        }
        byte[] expected = hmac(signingSecret, timestamp + ".", rawBody);
        boolean ok = false;
        for (String candidate : signatures) {
            // Không dừng sớm: thời gian so không phụ thuộc chữ ký nào khớp.
            ok |= MessageDigest.isEqual(HexFormat.of().formatHex(expected).getBytes(StandardCharsets.US_ASCII), candidate.toLowerCase(java.util.Locale.ROOT).getBytes(StandardCharsets.UTF_8));
        }
        return ok;
    }

    /** Dùng cho test và công cụ: ký đúng như Stripe. */
    static String sign(byte[] rawBody, String signingSecret, long timestamp) {
        return HexFormat.of().formatHex(hmac(signingSecret, timestamp + ".", rawBody));
    }

    private static byte[] hmac(String secret, String prefix, byte[] body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            mac.update(prefix.getBytes(StandardCharsets.UTF_8));
            return mac.doFinal(body);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Không ký được HMAC-SHA256", e);
        }
    }
}
