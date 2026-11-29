package com.moovpark.moovapp.notification.internal;

import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.AlgorithmParameters;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.ECPrivateKeySpec;
import java.security.spec.ECPublicKeySpec;
import java.util.Base64;

/**
 * Mật mã của Web Push, chỉ dùng JDK (không thư viện bên thứ ba, plan GĐ3 B26):
 * <ul>
 *   <li>RFC 8291: mã hoá nội dung {@code aes128gcm} cho một đăng ký (khoá công khai P-256 của trình duyệt và {@code auth} 16 byte);</li>
 *   <li>RFC 8292: VAPID, JWT ES256 chứng minh với dịch vụ đẩy (FCM, Mozilla, Apple) rằng máy chủ này là bên được trình duyệt cho phép.</li>
 * </ul>
 * Kiểm bằng test vector của RFC 8291 (phụ lục A) ở {@code WebPushCryptoTest}.
 */
public final class WebPushCrypto {

    /** Số byte của một bản ghi aes128gcm (RFC 8188). Thông báo của app ngắn hơn nhiều, nên luôn một bản ghi. */
    public static final int RECORD_SIZE = 4096;
    /** Tối đa của nội dung trong một bản ghi: trừ thẻ GCM 16 byte và byte đệm 1. */
    public static final int MAX_PLAINTEXT = RECORD_SIZE - 16 - 1;

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder B64_DECODE = Base64.getUrlDecoder();

    private WebPushCrypto() {
    }

    public static String base64Url(byte[] data) {
        return B64.encodeToString(data);
    }

    public static byte[] fromBase64Url(String text) {
        return B64_DECODE.decode(text);
    }

    private static ECParameterSpec curve() throws GeneralSecurityException {
        AlgorithmParameters parameters = AlgorithmParameters.getInstance("EC");
        parameters.init(new ECGenParameterSpec("secp256r1"));
        return parameters.getParameterSpec(ECParameterSpec.class);
    }

    /** Điểm không nén: 0x04 || X(32) || Y(32). */
    public static byte[] encodePublic(PublicKey key) {
        ECPoint point = ((ECPublicKey) key).getW();
        byte[] out = new byte[65];
        out[0] = 4;
        System.arraycopy(fixed(point.getAffineX(), 32), 0, out, 1, 32);
        System.arraycopy(fixed(point.getAffineY(), 32), 0, out, 33, 32);
        return out;
    }

    /** @throws GeneralSecurityException điểm không phải điểm hợp lệ của đường cong P-256 */
    public static PublicKey decodePublic(byte[] encoded) throws GeneralSecurityException {
        if (encoded.length != 65 || encoded[0] != 4) {
            throw new GeneralSecurityException("Khoá công khai phải là điểm P-256 không nén 65 byte");
        }
        BigInteger x = new BigInteger(1, java.util.Arrays.copyOfRange(encoded, 1, 33));
        BigInteger y = new BigInteger(1, java.util.Arrays.copyOfRange(encoded, 33, 65));
        // KeyFactory kiểm điểm nằm trên đường cong (chống điểm không hợp lệ).
        return KeyFactory.getInstance("EC").generatePublic(new ECPublicKeySpec(new ECPoint(x, y), curve()));
    }

    public static PrivateKey decodePrivate(byte[] raw) throws GeneralSecurityException {
        return KeyFactory.getInstance("EC").generatePrivate(new ECPrivateKeySpec(new BigInteger(1, raw), curve()));
    }

    public static KeyPair generateKeyPair() throws GeneralSecurityException {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec("secp256r1"));
        return generator.generateKeyPair();
    }

    /**
     * Mã hoá {@code plaintext} cho một đăng ký. Kết quả là phần thân của yêu cầu POST: {@code salt(16) || rs(4) || idlen(1) || keyid(65) || ciphertext}.
     *
     * @param uaPublic   khoá công khai P-256 (65 byte) của đăng ký ({@code p256dh})
     * @param authSecret bí mật {@code auth} (16 byte) của đăng ký
     */
    public static byte[] encrypt(byte[] plaintext, byte[] uaPublic, byte[] authSecret) throws GeneralSecurityException {
        byte[] salt = new byte[16];
        RANDOM.nextBytes(salt);
        return encrypt(plaintext, uaPublic, authSecret, generateKeyPair(), salt);
    }

    /** Bản có khoá tạm và salt truyền vào, để kiểm bằng test vector. */
    public static byte[] encrypt(byte[] plaintext, byte[] uaPublic, byte[] authSecret, KeyPair applicationServer, byte[] salt) throws GeneralSecurityException {
        if (plaintext.length > MAX_PLAINTEXT) {
            throw new GeneralSecurityException("Nội dung thông báo quá dài");
        }
        if (authSecret.length != 16) {
            throw new GeneralSecurityException("auth phải 16 byte");
        }
        byte[] asPublic = encodePublic(applicationServer.getPublic());
        Keys keys = keys(applicationServer.getPrivate(), decodePublic(uaPublic), uaPublic, asPublic, authSecret, salt);

        // Một bản ghi duy nhất: nội dung rồi byte phân cách 0x02 (bản ghi cuối), không đệm thêm.
        byte[] padded = new byte[plaintext.length + 1];
        System.arraycopy(plaintext, 0, padded, 0, plaintext.length);
        padded[plaintext.length] = 2;
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(keys.contentKey(), "AES"), new GCMParameterSpec(128, keys.nonce()));
        byte[] encrypted = cipher.doFinal(padded);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(salt);
        out.writeBytes(new byte[]{0, 0, 0x10, 0});
        out.write(asPublic.length);
        out.writeBytes(asPublic);
        out.writeBytes(encrypted);
        return out.toByteArray();
    }

    /** Khoá dẫn xuất (RFC 8291 mục 3.3, 3.4 và RFC 8188 mục 2.2, 2.3). */
    record Keys(byte[] ikm, byte[] contentKey, byte[] nonce) {
    }

    static Keys keys(PrivateKey ownPrivate, PublicKey peerPublic, byte[] uaPublic, byte[] asPublic, byte[] authSecret, byte[] salt) throws GeneralSecurityException {
        KeyAgreement agreement = KeyAgreement.getInstance("ECDH");
        agreement.init(ownPrivate);
        agreement.doPhase(peerPublic, true);
        byte[] ecdh = agreement.generateSecret();
        byte[] prkKey = hmac(authSecret, ecdh);
        byte[] keyInfo = concat("WebPush: info\0".getBytes(StandardCharsets.US_ASCII), uaPublic, asPublic);
        byte[] ikm = expand(prkKey, keyInfo, 32);
        byte[] prk = hmac(salt, ikm);
        byte[] contentKey = expand(prk, "Content-Encoding: aes128gcm\0".getBytes(StandardCharsets.US_ASCII), 16);
        byte[] nonce = expand(prk, "Content-Encoding: nonce\0".getBytes(StandardCharsets.US_ASCII), 12);
        return new Keys(ikm, contentKey, nonce);
    }

    /**
     * Giải mã một thân yêu cầu (chỉ để test: phía trình duyệt làm việc này). Khoá riêng và công khai là của đăng ký.
     */
    static byte[] decrypt(byte[] body, PrivateKey uaPrivate, byte[] uaPublic, byte[] authSecret) throws GeneralSecurityException {
        byte[] salt = java.util.Arrays.copyOfRange(body, 0, 16);
        int idLength = body[20] & 0xFF;
        byte[] asPublic = java.util.Arrays.copyOfRange(body, 21, 21 + idLength);
        Keys keys = keys(uaPrivate, decodePublic(asPublic), uaPublic, asPublic, authSecret, salt);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(keys.contentKey(), "AES"), new GCMParameterSpec(128, keys.nonce()));
        byte[] padded = cipher.doFinal(body, 21 + idLength, body.length - 21 - idLength);
        int end = padded.length;
        while (end > 0 && padded[end - 1] == 0) {
            end--;
        }
        if (end == 0 || padded[end - 1] != 2) {
            throw new GeneralSecurityException("Thiếu byte phân cách của bản ghi cuối");
        }
        return java.util.Arrays.copyOf(padded, end - 1);
    }

    /**
     * Giá trị header {@code Authorization} theo VAPID (RFC 8292): {@code vapid t=<JWT ES256>, k=<khoá công khai>}. {@code audience} là origin của endpoint đẩy.
     *
     * @param expiresAtEpochSeconds hết hạn của JWT; dịch vụ đẩy từ chối quá 24 giờ
     */
    public static String vapidAuthorization(String audience, String subject, long expiresAtEpochSeconds, PrivateKey vapidPrivate, byte[] vapidPublic) throws GeneralSecurityException {
        String header = base64Url("{\"typ\":\"JWT\",\"alg\":\"ES256\"}".getBytes(StandardCharsets.UTF_8));
        String claims = base64Url(("{\"aud\":\"" + escape(audience) + "\",\"exp\":" + expiresAtEpochSeconds + ",\"sub\":\"" + escape(subject) + "\"}").getBytes(StandardCharsets.UTF_8));
        String signingInput = header + "." + claims;
        // Định dạng P1363 là R||S 64 byte, đúng thứ JWT ES256 cần (không phải DER).
        Signature signature = Signature.getInstance("SHA256withECDSAinP1363Format");
        signature.initSign(vapidPrivate);
        signature.update(signingInput.getBytes(StandardCharsets.US_ASCII));
        return "vapid t=" + signingInput + "." + base64Url(signature.sign()) + ", k=" + base64Url(vapidPublic);
    }

    /** Khoá riêng và khoá công khai có là một cặp không (ký thử rồi kiểm). Khoá hỏng định dạng cũng là không khớp. */
    public static boolean keysMatch(PrivateKey privateKey, byte[] publicEncoded) {
        try {
            byte[] message = "vapid-pair-check".getBytes(StandardCharsets.US_ASCII);
            Signature signer = Signature.getInstance("SHA256withECDSAinP1363Format");
            signer.initSign(privateKey);
            signer.update(message);
            Signature verifier = Signature.getInstance("SHA256withECDSAinP1363Format");
            verifier.initVerify(decodePublic(publicEncoded));
            verifier.update(message);
            return verifier.verify(signer.sign());
        } catch (GeneralSecurityException e) {
            return false;
        }
    }

    private static String escape(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static byte[] hmac(byte[] key, byte[] data) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key.length == 0 ? new byte[32] : key, "HmacSHA256"));
        return mac.doFinal(data);
    }

    /** HKDF-Expand rút gọn: độ dài cần không quá 32 byte nên chỉ một khối T(1). */
    private static byte[] expand(byte[] prk, byte[] info, int length) throws GeneralSecurityException {
        byte[] block = hmac(prk, concat(info, new byte[]{1}));
        return java.util.Arrays.copyOf(block, length);
    }

    private static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] part : parts) {
            out.writeBytes(part);
        }
        return out.toByteArray();
    }

    private static byte[] fixed(BigInteger value, int length) {
        byte[] raw = value.toByteArray();
        byte[] out = new byte[length];
        int copy = Math.min(raw.length, length);
        System.arraycopy(raw, raw.length - copy, out, length - copy, copy);
        return out;
    }
}
