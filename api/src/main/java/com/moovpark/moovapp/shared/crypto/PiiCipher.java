package com.moovpark.moovapp.shared.crypto;

import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.HexFormat;

/**
 * Mã hoá SĐT và email của học sinh (AGENTS.md, quy tắc 7): AES-GCM để đọc lại được, blind index (HMAC) để tra cứu mà không
 * cần giải mã. Một khoá gốc, ba khoá con tách theo mục đích, nên lộ một loại giá trị băm không giúp dò loại khác.
 *
 * <p>Blind index tất định (cùng SĐT ra cùng chuỗi) nên so khớp được, nhưng cần khoá để tính: DB bị lộ riêng nó thì không
 * thử SĐT từng số một được.</p>
 */
@Component
public class PiiCipher {

    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final SecretKeySpec aesKey;
    private final byte[] indexKey;
    private final byte[] otpKey;

    PiiCipher(PiiProperties properties) {
        byte[] master = properties.keyBytes();
        this.aesKey = new SecretKeySpec(derive(master, "moov-pii-aes"), "AES");
        this.indexKey = derive(master, "moov-pii-index");
        this.otpKey = derive(master, "moov-otp-hash");
    }

    /**
     * @param context tên cột ({@code students.phone}): đi kèm làm AAD, nên chép bản mã của cột này sang cột khác không
     *                giải mã được
     * @return IV (12 byte) nối với bản mã và thẻ xác thực
     */
    public byte[] encrypt(String context, String plaintext) {
        try {
            byte[] iv = new byte[IV_BYTES];
            RANDOM.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, aesKey, new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(context.getBytes(StandardCharsets.UTF_8));
            byte[] encrypted = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            byte[] out = Arrays.copyOf(iv, IV_BYTES + encrypted.length);
            System.arraycopy(encrypted, 0, out, IV_BYTES, encrypted.length);
            return out;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Không mã hoá được dữ liệu cá nhân", e);
        }
    }

    /** @throws IllegalStateException nếu dữ liệu bị sửa, sai {@code context} hoặc sai khoá */
    public String decrypt(String context, byte[] data) {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, aesKey, new GCMParameterSpec(TAG_BITS, data, 0, IV_BYTES));
            cipher.updateAAD(context.getBytes(StandardCharsets.UTF_8));
            return new String(cipher.doFinal(data, IV_BYTES, data.length - IV_BYTES), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException("Không giải mã được dữ liệu cá nhân", e);
        }
    }

    /** Chuỗi hex 64 ký tự để tra cứu. {@code normalized} đã chuẩn hoá (E.164, email chữ thường). */
    public String blindIndex(String context, String normalized) {
        return hmacHex(indexKey, context + ":" + normalized);
    }

    /** Hash của OTP. Gắn id lượt để cùng mã 6 số ở hai lượt ra hai hash khác nhau. */
    public String otpHash(String challengeId, String code) {
        return hmacHex(otpKey, challengeId + ":" + code);
    }

    private static String hmacHex(byte[] key, String data) {
        return HexFormat.of().formatHex(hmac(key, data.getBytes(StandardCharsets.UTF_8)));
    }

    private static byte[] derive(byte[] master, String label) {
        return hmac(master, label.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] hmac(byte[] key, byte[] data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(data);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
