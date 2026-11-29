package com.moovpark.moovapp.notification.internal;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Mã hoá Web Push kiểm bằng test vector của RFC 8291 phụ lục A, rồi giải mã vòng lại, và JWT VAPID kiểm chữ ký bằng khoá công khai. */
class WebPushCryptoTest {

    // RFC 8291, phụ lục A.
    private static final String PLAINTEXT = "When I grow up, I want to be a watermelon";
    private static final String AS_PRIVATE = "yfWPiYE-n46HLnH0KqZOF1fJJU3MYrct3AELtAQ-oRw";
    private static final String AS_PUBLIC = "BP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A8";
    private static final String UA_PRIVATE = "q1dXpw3UpT5VOmu_cf_v6ih07Aems3njxI-JWgLcM94";
    private static final String UA_PUBLIC = "BCVxsr7N_eNgVRqvHtD0zTZsEc6-VV-JvLexhqUzORcxaOzi6-AYWXvTBHm4bjyPjs7Vd8pZGH6SRpkNtoIAiw4";
    private static final String AUTH = "BTBZMqHH6r4Tts7J_aSIgg";
    private static final String SALT = "DGv6ra1nlYgDCS1FRnbzlw";
    private static final String BODY = "DGv6ra1nlYgDCS1FRnbzlwAAEABBBP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A_yl95bQpu6cVPTpK4Mqgkf1CXztLVBSt2Ks3oZwbuwXPXLWyouBWLVWGNWQexSgSxsj_Qulcy4a-fN";

    private static byte[] b(String base64Url) {
        return WebPushCrypto.fromBase64Url(base64Url);
    }

    private static KeyPair pair(String privateKey, String publicKey) throws Exception {
        return new KeyPair(WebPushCrypto.decodePublic(b(publicKey)), WebPushCrypto.decodePrivate(b(privateKey)));
    }

    @Test
    void theEncryptedBodyMatchesTheRfc8291TestVectorByteForByte() throws Exception {
        byte[] body = WebPushCrypto.encrypt(PLAINTEXT.getBytes(StandardCharsets.UTF_8), b(UA_PUBLIC), b(AUTH), pair(AS_PRIVATE, AS_PUBLIC), b(SALT));
        assertThat(WebPushCrypto.base64Url(body)).isEqualTo(BODY);
    }

    @Test
    void theDerivedKeysMatchTheIntermediateValuesOfTheRfc() throws Exception {
        WebPushCrypto.Keys keys = WebPushCrypto.keys(WebPushCrypto.decodePrivate(b(AS_PRIVATE)), WebPushCrypto.decodePublic(b(UA_PUBLIC)), b(UA_PUBLIC), b(AS_PUBLIC), b(AUTH), b(SALT));
        assertThat(WebPushCrypto.base64Url(keys.ikm())).isEqualTo("S4lYMb_L0FxCeq0WhDx813KgSYqU26kOyzWUdsXYyrg");
        assertThat(WebPushCrypto.base64Url(keys.contentKey())).isEqualTo("oIhVW04MRdy2XN9CiKLxTg");
        assertThat(WebPushCrypto.base64Url(keys.nonce())).isEqualTo("4h_95klXJ5E_qnoN");
    }

    @Test
    void theBrowserSideDecryptsWhatTheServerEncryptedWithFreshKeysAndSalt() throws Exception {
        KeyPair browser = WebPushCrypto.generateKeyPair();
        byte[] auth = new byte[16];
        new java.security.SecureRandom().nextBytes(auth);
        byte[] browserPublic = WebPushCrypto.encodePublic(browser.getPublic());
        String message = "Em có bài mới — vào học thôi!";
        byte[] body = WebPushCrypto.encrypt(message.getBytes(StandardCharsets.UTF_8), browserPublic, auth);
        assertThat(new String(WebPushCrypto.decrypt(body, browser.getPrivate(), browserPublic, auth), StandardCharsets.UTF_8)).isEqualTo(message);
        // Mỗi lần mã hoá dùng khoá tạm và salt mới: hai thân khác nhau.
        assertThat(WebPushCrypto.encrypt(message.getBytes(StandardCharsets.UTF_8), browserPublic, auth)).isNotEqualTo(body);
    }

    @Test
    void aTamperedBodyOrAWrongAuthSecretDoesNotDecrypt() throws Exception {
        byte[] body = b(BODY);
        byte[] tampered = Arrays.copyOf(body, body.length);
        tampered[tampered.length - 1] ^= 1;
        PrivateKey uaPrivate = WebPushCrypto.decodePrivate(b(UA_PRIVATE));
        assertThatThrownBy(() -> WebPushCrypto.decrypt(tampered, uaPrivate, b(UA_PUBLIC), b(AUTH))).isInstanceOf(java.security.GeneralSecurityException.class);
        assertThatThrownBy(() -> WebPushCrypto.decrypt(body, uaPrivate, b(UA_PUBLIC), new byte[16])).isInstanceOf(java.security.GeneralSecurityException.class);
        assertThat(new String(WebPushCrypto.decrypt(body, uaPrivate, b(UA_PUBLIC), b(AUTH)), StandardCharsets.UTF_8)).isEqualTo(PLAINTEXT);
    }

    @Test
    void aPublicKeyThatIsNotAPointOnTheCurveIsRejected() {
        byte[] bad = b(UA_PUBLIC);
        bad[64] ^= 1;
        assertThatThrownBy(() -> WebPushCrypto.encrypt("x".getBytes(StandardCharsets.UTF_8), bad, b(AUTH))).isInstanceOf(java.security.GeneralSecurityException.class);
        assertThatThrownBy(() -> WebPushCrypto.decodePublic(new byte[65])).isInstanceOf(java.security.GeneralSecurityException.class);
        assertThatThrownBy(() -> WebPushCrypto.decodePublic(new byte[10])).isInstanceOf(java.security.GeneralSecurityException.class);
    }

    @Test
    void anOversizedMessageIsRefusedBeforeEncrypting() {
        assertThatThrownBy(() -> WebPushCrypto.encrypt(new byte[WebPushCrypto.MAX_PLAINTEXT + 1], b(UA_PUBLIC), b(AUTH))).isInstanceOf(java.security.GeneralSecurityException.class);
    }

    @Test
    void theVapidTokenIsAnEs256JwtThatVerifiesWithThePublicKey() throws Exception {
        KeyPair vapid = WebPushCrypto.generateKeyPair();
        byte[] publicKey = WebPushCrypto.encodePublic(vapid.getPublic());
        String header = WebPushCrypto.vapidAuthorization("https://fcm.googleapis.com", "mailto:ops@example.com", 1_900_000_000L, vapid.getPrivate(), publicKey);
        assertThat(header).startsWith("vapid t=").endsWith(", k=" + WebPushCrypto.base64Url(publicKey));
        String jwt = header.substring("vapid t=".length(), header.indexOf(", k="));
        String[] parts = jwt.split("\\.");
        assertThat(parts).hasSize(3);
        assertThat(new String(WebPushCrypto.fromBase64Url(parts[0]), StandardCharsets.UTF_8)).isEqualTo("{\"typ\":\"JWT\",\"alg\":\"ES256\"}");
        assertThat(new String(WebPushCrypto.fromBase64Url(parts[1]), StandardCharsets.UTF_8)).isEqualTo("{\"aud\":\"https://fcm.googleapis.com\",\"exp\":1900000000,\"sub\":\"mailto:ops@example.com\"}");
        byte[] signature = WebPushCrypto.fromBase64Url(parts[2]);
        assertThat(signature).hasSize(64);
        PublicKey key = WebPushCrypto.decodePublic(publicKey);
        Signature verifier = Signature.getInstance("SHA256withECDSAinP1363Format");
        verifier.initVerify(key);
        verifier.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII));
        assertThat(verifier.verify(signature)).isTrue();
    }

    @Test
    void aVapidPrivateKeyIsOnlyAcceptedWithItsOwnPublicKey() throws Exception {
        KeyPair one = WebPushCrypto.generateKeyPair();
        KeyPair two = WebPushCrypto.generateKeyPair();
        assertThat(WebPushCrypto.keysMatch(one.getPrivate(), WebPushCrypto.encodePublic(one.getPublic()))).isTrue();
        assertThat(WebPushCrypto.keysMatch(one.getPrivate(), WebPushCrypto.encodePublic(two.getPublic()))).isFalse();
        assertThat(WebPushCrypto.keysMatch(one.getPrivate(), new byte[65])).isFalse();
    }
}
