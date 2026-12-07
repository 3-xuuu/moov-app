package com.moovpark.moovapp.workshop.internal;

import com.moovpark.moovapp.shared.crypto.PiiCipher;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Token của link app (E1). Token = 32 ký tự hex đầu của HMAC(khoá server, id + generation): 128 bit, không đoán được, và DỰNG LẠI được từ id + generation nên hiện lại QR không cần giữ bản rõ ở DB.
 * DB chỉ giữ SHA-256 của token để tra. Đổi link (rotate) tăng generation: token cũ không còn khớp hash.
 */
@Component
class AppTokens {

    static final Pattern TOKEN = Pattern.compile("[0-9a-f]{32}");
    private static final String CONTEXT = "app-publication";

    private final PiiCipher cipher;

    AppTokens(PiiCipher cipher) {
        this.cipher = cipher;
    }

    String token(UUID id, int generation) {
        return cipher.blindIndex(CONTEXT, id + ":" + generation).substring(0, 32);
    }

    /** Hash để tra DB. Token sai dạng không bao giờ tới DB: người gọi kiểm {@link #TOKEN} trước. */
    static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
