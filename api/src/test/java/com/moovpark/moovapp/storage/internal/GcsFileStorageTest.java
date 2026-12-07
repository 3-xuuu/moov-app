package com.moovpark.moovapp.storage.internal;

import com.google.auth.oauth2.ServiceAccountCredentials;
import com.google.cloud.storage.Blob;
import com.google.cloud.storage.BlobId;
import com.google.cloud.storage.Storage;
import com.google.cloud.storage.StorageException;
import com.google.cloud.storage.contrib.nio.testing.LocalStorageHelper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.Signature;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** {@link GcsFileStorage} trên GCS giả trong RAM ({@code LocalStorageHelper}); URL ký kiểm tra bằng khoá công khai. */
class GcsFileStorageTest {

    private static final String CLIENT_EMAIL = "moov-app@test-project.iam.gserviceaccount.com";
    private static final KeyPair KEYS = rsaKeys();

    private Storage storage;
    private GcsFileStorage files;

    @BeforeEach
    void setUp() {
        storage = LocalStorageHelper.getOptions().getService();
        files = new GcsFileStorage(storage, signer(), new StorageProperties.Gcs("moov-public", "moov-media", null));
    }

    @Test
    void putPublicReturnsPermanentUrlWithLongCache() {
        String url = files.putPublic("centers/abc/hash1/logo.png", new byte[]{1, 2, 3}, "image/png");

        assertThat(url).isEqualTo("https://storage.googleapis.com/moov-public/centers/abc/hash1/logo.png");
        Blob blob = storage.get(BlobId.of("moov-public", "centers/abc/hash1/logo.png"));
        assertThat(blob.getContent()).containsExactly(1, 2, 3);
        assertThat(blob.getContentType()).isEqualTo("image/png");
        assertThat(blob.getCacheControl()).isEqualTo("public, max-age=31536000, immutable");
    }

    @Test
    void putPrivateStreamsContentAndSetsHeadersByType() {
        byte[] audio = "audio-bytes".getBytes(StandardCharsets.UTF_8);
        files.putPrivate("centers/c1/media/m1.mp3", new ByteArrayInputStream(audio), audio.length, "audio/mpeg");
        files.putPrivate("reports/c1/j1.xlsx", new ByteArrayInputStream(new byte[]{9}), 1, GcsFileStorage.XLSX);

        Blob media = storage.get(BlobId.of("moov-media", "centers/c1/media/m1.mp3"));
        assertThat(media.getContent()).isEqualTo(audio);
        assertThat(media.getContentType()).isEqualTo("audio/mpeg");
        assertThat(media.getContentDisposition()).isEqualTo("inline");
        assertThat(media.getCacheControl()).isEqualTo("private, max-age=3600");
        Blob report = storage.get(BlobId.of("moov-media", "reports/c1/j1.xlsx"));
        assertThat(report.getContentType()).isEqualTo(GcsFileStorage.XLSX);
        assertThat(report.getContentDisposition()).isEqualTo("attachment; filename=\"bao-cao-hoc-sinh.xlsx\"");
        assertThat(report.getCacheControl()).as("dữ liệu học sinh không nằm lại trong cache").isEqualTo("no-store");
        // Không bao giờ nằm ở bucket công khai.
        assertThat(storage.get(BlobId.of("moov-public", "centers/c1/media/m1.mp3"))).isNull();
    }

    @Test
    void openPrivateStreamsTheObjectAndIsEmptyForMissingOrBadKeys() throws Exception {
        byte[] big = new byte[3 * 1024 * 1024 + 77];
        for (int i = 0; i < big.length; i++) {
            big[i] = (byte) (i * 17);
        }
        files.putPrivate("centers/c1/media/open.wav", new ByteArrayInputStream(big), big.length, "audio/wav");

        try (InputStream in = files.openPrivate("centers/c1/media/open.wav").orElseThrow()) {
            assertThat(in.readAllBytes()).isEqualTo(big);
        }
        assertThat(files.openPrivate("centers/c1/media/none.wav")).isEmpty();
        assertThat(files.openPrivate("../x")).isEmpty();
        // Chỉ đọc bucket riêng tư: key chỉ có ở bucket công khai thì không có.
        files.putPublic("centers/c1/logo.png", new byte[]{1}, "image/png");
        assertThat(files.openPrivate("centers/c1/logo.png")).isEmpty();
    }

    @Test
    void putPrivateLargerThanOneChunkKeepsEveryByte() {
        byte[] big = new byte[5 * 1024 * 1024 + 123];
        for (int i = 0; i < big.length; i++) {
            big[i] = (byte) (i * 31);
        }

        files.putPrivate("centers/c1/media/big.wav", new ByteArrayInputStream(big), big.length, "audio/wav");

        assertThat(storage.get(BlobId.of("moov-media", "centers/c1/media/big.wav")).getContent()).isEqualTo(big);
    }

    @Test
    void putPrivateWithWrongLengthLeavesNoObject() {
        assertThatThrownBy(() -> files.putPrivate("centers/c1/media/short.png", new ByteArrayInputStream(new byte[10]), 20, "image/png"))
                .isInstanceOf(UncheckedIOException.class);
        assertThatThrownBy(() -> files.putPrivate("centers/c1/media/long.png", new ByteArrayInputStream(new byte[30]), 20, "image/png"))
                .isInstanceOf(UncheckedIOException.class);

        assertNeverFinalized("centers/c1/media/short.png");
        assertNeverFinalized("centers/c1/media/long.png");
    }

    @Test
    void putPrivateBrokenStreamLeavesNoObject() {
        InputStream broken = new InputStream() {
            private int left = 1000;

            @Override
            public int read() throws IOException {
                if (left-- > 0) {
                    return 7;
                }
                throw new IOException("đứt kết nối");
            }
        };

        assertThatThrownBy(() -> files.putPrivate("centers/c1/media/broken.png", broken, 5000, "image/png"))
                .isInstanceOf(UncheckedIOException.class);
        assertNeverFinalized("centers/c1/media/broken.png");
    }

    /** C3: nhập ảnh từ kho ảnh chung = chép phía server sang key của trung tâm nhập; bản chép độc lập với bản gốc. */
    @Test
    void copyPrivateCopiesContentAndHeadersAndTheCopyOutlivesTheOriginal() {
        byte[] image = {1, 2, 3, 4};
        files.putPrivate("centers/moov/media/m1.png", new ByteArrayInputStream(image), image.length, "image/png");

        files.copyPrivate("centers/moov/media/m1.png", "centers/c1/media/m2.png");

        Blob copy = storage.get(BlobId.of("moov-media", "centers/c1/media/m2.png"));
        assertThat(copy.getContent()).containsExactly(1, 2, 3, 4);
        assertThat(copy.getContentType()).isEqualTo("image/png");
        assertThat(copy.getContentDisposition()).isEqualTo("inline");
        assertThat(copy.getCacheControl()).isEqualTo("private, max-age=3600");
        files.deletePrivate("centers/moov/media/m1.png");
        assertThat(storage.get(BlobId.of("moov-media", "centers/c1/media/m2.png")).getContent()).containsExactly(1, 2, 3, 4);
        // Chép đè vào key đã có; nguồn không có hay key lạ thì từ chối.
        files.putPrivate("centers/moov/media/m3.png", new ByteArrayInputStream(new byte[]{9}), 1, "image/png");
        files.copyPrivate("centers/moov/media/m3.png", "centers/c1/media/m2.png");
        assertThat(storage.get(BlobId.of("moov-media", "centers/c1/media/m2.png")).getContent()).containsExactly(9);
        assertThatThrownBy(() -> files.copyPrivate("../x.png", "centers/c1/media/m4.png")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> files.copyPrivate("centers/moov/media/none.png", "centers/c1/media/m4.png")).isInstanceOf(RuntimeException.class);
    }

    @Test
    void deletePrivateIsIdempotentAndIgnoresInvalidKeys() {
        files.putPrivate("centers/c1/media/m1.png", new ByteArrayInputStream(new byte[]{1}), 1, "image/png");

        files.deletePrivate("centers/c1/media/m1.png");
        files.deletePrivate("centers/c1/media/m1.png");
        files.deletePrivate("../etc/passwd");

        assertThat(storage.get(BlobId.of("moov-media", "centers/c1/media/m1.png"))).isNull();
    }

    @Test
    void invalidKeysAreRejected() {
        assertThatThrownBy(() -> files.putPublic("../x.png", new byte[]{1}, "image/png")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> files.putPrivate("/abs/x.png", new ByteArrayInputStream(new byte[]{1}), 1, "image/png"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> files.signedUrl("A/Upper.png", Duration.ofHours(1))).isInstanceOf(IllegalArgumentException.class);
    }

    /** Dựng lại chuỗi được ký theo đặc tả V4 của GCS rồi kiểm tra chữ ký bằng khoá công khai: URL ký thật bằng khoá đã cấu hình. */
    @Test
    void signedUrlIsV4SignedLocallyWithTheServiceAccountKey() throws Exception {
        URI url = URI.create(files.signedUrl("centers/c1/media/m1.mp3", Duration.ofHours(1)));

        assertThat(url.getScheme()).isEqualTo("https");
        assertThat(url.getHost()).isEqualTo("storage.googleapis.com");
        assertThat(url.getRawPath()).isEqualTo("/moov-media/centers/c1/media/m1.mp3");
        Map<String, String> query = rawQuery(url);
        assertThat(query.get("X-Goog-Algorithm")).isEqualTo("GOOG4-RSA-SHA256");
        assertThat(query.get("X-Goog-Expires")).isEqualTo("3600");
        assertThat(decode(query.get("X-Goog-Credential"))).startsWith(CLIENT_EMAIL + "/");

        String signature = query.remove("X-Goog-Signature");
        String canonicalQuery = new TreeMap<>(query).entrySet().stream().map(e -> e.getKey() + "=" + e.getValue()).collect(Collectors.joining("&"));
        String canonicalRequest = String.join("\n", "GET", url.getRawPath(), canonicalQuery, "host:storage.googleapis.com", "", "host", "UNSIGNED-PAYLOAD");
        String scope = decode(query.get("X-Goog-Credential")).substring(CLIENT_EMAIL.length() + 1);
        String stringToSign = String.join("\n", "GOOG4-RSA-SHA256", query.get("X-Goog-Date"), scope, sha256Hex(canonicalRequest));
        Signature verifier = Signature.getInstance("SHA256withRSA");
        verifier.initVerify(KEYS.getPublic());
        verifier.update(stringToSign.getBytes(StandardCharsets.UTF_8));
        assertThat(verifier.verify(HexFormat.of().parseHex(signature))).isTrue();
    }

    @Test
    void missingBucketsFailAtStartup() {
        assertThatThrownBy(() -> new GcsFileStorage(storage, signer(), new StorageProperties.Gcs(" ", "moov-media", null)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("public-bucket");
        assertThatThrownBy(() -> new GcsFileStorage(storage, signer(), new StorageProperties.Gcs("moov-public", null, null)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("media-bucket");
    }

    @Test
    void credentialsMustBeAServiceAccountKey() {
        String serviceAccount = """
                {"type": "service_account", "project_id": "test-project", "private_key_id": "k1",
                 "private_key": "%s", "client_email": "%s", "client_id": "1",
                 "token_uri": "https://oauth2.googleapis.com/token"}
                """.formatted(pem().replace("\n", "\\n"), CLIENT_EMAIL);
        String userCredentials = """
                {"type": "authorized_user", "client_id": "c", "client_secret": "s", "refresh_token": "r"}
                """;

        assertThat(GcsFileStorage.credentials(gcsWith(serviceAccount)).getClientEmail()).isEqualTo(CLIENT_EMAIL);
        assertThatThrownBy(() -> GcsFileStorage.credentials(gcsWith(userCredentials)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("service account");
        assertThatThrownBy(() -> GcsFileStorage.credentials(gcsWith("")))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("GCS_CREDENTIALS_JSON");
        assertThatThrownBy(() -> GcsFileStorage.credentials(gcsWith("{not json")))
                .isInstanceOf(IllegalStateException.class).hasMessageNotContaining("not json");
    }

    /** Cấu hình thật (application.yml, biến GCS_*) gắn vào bean khi type=gcs; không có khoá thì không khởi động. */
    @Test
    void springWiresTheGcsBeanFromConfigurationOnlyWhenTypeIsGcs() {
        String serviceAccount = "{\"type\":\"service_account\",\"project_id\":\"test-project\",\"private_key_id\":\"k1\","
                + "\"private_key\":\"" + pem().replace("\n", "\\n") + "\",\"client_email\":\"" + CLIENT_EMAIL + "\",\"client_id\":\"1\","
                + "\"token_uri\":\"https://oauth2.googleapis.com/token\"}";
        ApplicationContextRunner runner = new ApplicationContextRunner()
                .withUserConfiguration(StorageBeans.class);

        runner.withPropertyValues("moovapp.storage.type=gcs", "moovapp.storage.gcs.public-bucket=pub", "moovapp.storage.gcs.media-bucket=med",
                        "moovapp.storage.gcs.credentials-json=" + serviceAccount)
                .run(context -> {
                    assertThat(context).hasSingleBean(com.moovpark.moovapp.storage.FileStorage.class).hasSingleBean(GcsFileStorage.class);
                    assertThat(context.getBean(GcsFileStorage.class).signedUrl("a/b.png", Duration.ofMinutes(10)))
                            .startsWith("https://storage.googleapis.com/med/a/b.png?");
                });
        runner.withPropertyValues("moovapp.storage.type=gcs", "moovapp.storage.gcs.public-bucket=pub", "moovapp.storage.gcs.media-bucket=med")
                .run(context -> assertThat(context).hasFailed());
        runner.withPropertyValues("moovapp.storage.type=local")
                .run(context -> assertThat(context).doesNotHaveBean(GcsFileStorage.class).hasSingleBean(LocalFileStorage.class));
    }

    @org.springframework.context.annotation.Configuration
    @org.springframework.boot.context.properties.EnableConfigurationProperties(StorageProperties.class)
    @org.springframework.context.annotation.Import({GcsFileStorage.class, LocalFileStorage.class})
    static class StorageBeans {
    }

    @Test
    void dispositionInlineOnlyForImagesAndAudio() {
        assertThat(GcsFileStorage.disposition("image/webp")).isEqualTo("inline");
        assertThat(GcsFileStorage.disposition("audio/mp4")).isEqualTo("inline");
        assertThat(GcsFileStorage.disposition("text/html")).isEqualTo("attachment");
        assertThat(GcsFileStorage.disposition(null)).isEqualTo("attachment");
        assertThat(GcsFileStorage.cacheControl("text/html")).isEqualTo("no-store");
    }

    /**
     * GCS thật không tạo object nào cho tới khi khúc cuối của lượt tải resumable tới (close). Bản giả ghi metadata ngay lúc
     * mở phiên, nên ở đây kiểm tra không có NỘI DUNG nào được chốt (đọc ra 404).
     */
    private void assertNeverFinalized(String key) {
        assertThatThrownBy(() -> storage.readAllBytes(BlobId.of("moov-media", key)))
                .isInstanceOfSatisfying(StorageException.class, e -> assertThat(e.getCode()).isEqualTo(404));
    }

    private static StorageProperties.Gcs gcsWith(String json) {
        return new StorageProperties.Gcs("moov-public", "moov-media", json);
    }

    private static ServiceAccountCredentials signer() {
        return ServiceAccountCredentials.newBuilder()
                .setClientEmail(CLIENT_EMAIL)
                .setPrivateKey(KEYS.getPrivate())
                .setPrivateKeyId("k1")
                .setProjectId("test-project")
                .build();
    }

    private static String pem() {
        String body = Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII)).encodeToString(KEYS.getPrivate().getEncoded());
        return "-----BEGIN PRIVATE KEY-----\n" + body + "\n-----END PRIVATE KEY-----\n";
    }

    private static KeyPair rsaKeys() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Map<String, String> rawQuery(URI url) {
        Map<String, String> params = new LinkedHashMap<>();
        for (String pair : url.getRawQuery().split("&")) {
            int eq = pair.indexOf('=');
            params.put(pair.substring(0, eq), pair.substring(eq + 1));
        }
        return params;
    }

    private static String decode(String value) {
        return java.net.URLDecoder.decode(value, StandardCharsets.UTF_8);
    }

    private static String sha256Hex(String value) throws NoSuchAlgorithmException {
        return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
    }
}
