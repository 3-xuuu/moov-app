package com.moovpark.moovapp.storage.internal;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LocalFileStorageTest {

    @TempDir
    Path root;

    private LocalFileStorage storage() {
        return new LocalFileStorage(new StorageProperties("local", root.resolve("files").toString(), null));
    }

    @Test
    void aStoredFileIsReadBackAndGetsAUrlUnderThePublicPrefix() {
        LocalFileStorage storage = storage();

        String url = storage.putPublic("centers/abc/0123/logo.png", "png-bytes".getBytes(StandardCharsets.UTF_8), "image/png");

        assertThat(url).isEqualTo("/api/public/files/centers/abc/0123/logo.png");
        assertThat(storage.read("centers/abc/0123/logo.png")).hasValueSatisfying(b -> assertThat(new String(b, StandardCharsets.UTF_8)).isEqualTo("png-bytes"));
    }

    @Test
    void storingTwiceReplacesTheFileAndLeavesNoTempFile() throws Exception {
        LocalFileStorage storage = storage();
        storage.putPublic("a/b.png", new byte[]{1}, "image/png");
        storage.putPublic("a/b.png", new byte[]{2}, "image/png");

        assertThat(storage.read("a/b.png")).hasValue(new byte[]{2});
        try (var files = Files.list(root.resolve("files/a"))) {
            assertThat(files.map(p -> p.getFileName().toString())).containsExactly("b.png");
        }
    }

    @Test
    void keysThatCouldEscapeTheRootOrAreNotPlainAreRefused() throws Exception {
        LocalFileStorage storage = storage();
        Files.writeString(root.resolve("secret.txt"), "top secret");

        for (String key : List.of("../secret.txt", "a/../../secret.txt", "/etc/passwd", "a//b.png", "a/./b.png", "A/Upper.png",
                "a/b c.png", "a/b\\c.png", "a/..b.png", "", ".hidden.png", "a/.hidden.png")) {
            assertThat(storage.read(key)).as("đọc %s", key).isEmpty();
            assertThatThrownBy(() -> storage.putPublic(key, new byte[]{1}, "image/png")).as("ghi %s", key).isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(storage.read(null)).isEmpty();
        assertThat(Files.readString(root.resolve("secret.txt"))).isEqualTo("top secret");
    }

    @Test
    void openPrivateStreamsWhatWasStoredAndIsEmptyForMissingOrBadKeys() throws Exception {
        LocalFileStorage storage = storage();
        storage.putPrivate("centers/c1/media/a.png", new java.io.ByteArrayInputStream(new byte[]{4, 5, 6}), 3, "image/png");

        try (var in = storage.openPrivate("centers/c1/media/a.png").orElseThrow()) {
            assertThat(in.readAllBytes()).containsExactly(4, 5, 6);
        }
        assertThat(storage.openPrivate("centers/c1/media/none.png")).isEmpty();
        assertThat(storage.openPrivate("../etc/passwd")).isEmpty();
        // Bucket công khai và bucket riêng tư không chung key: file công khai không mở được bằng openPrivate.
        storage.putPublic("centers/c1/logo.png", new byte[]{1}, "image/png");
        assertThat(storage.openPrivate("centers/c1/logo.png")).isEmpty();
    }

    @Test
    void copyPrivateMakesAnIndependentFileAndLeavesNoTempFile() throws Exception {
        LocalFileStorage storage = storage();
        storage.putPrivate("centers/moov/media/a.png", new java.io.ByteArrayInputStream(new byte[]{1, 2, 3}), 3, "image/png");

        storage.copyPrivate("centers/moov/media/a.png", "centers/c1/media/b.png");

        Path copy = root.resolve("files-private/centers/c1/media/b.png");
        assertThat(Files.readAllBytes(copy)).containsExactly(1, 2, 3);
        storage.deletePrivate("centers/moov/media/a.png");
        assertThat(Files.readAllBytes(copy)).as("bản chép sống sau khi xoá bản gốc").containsExactly(1, 2, 3);
        try (var files = Files.list(copy.getParent())) {
            assertThat(files.map(p -> p.getFileName().toString()).toList()).containsExactly("b.png");
        }
        assertThatThrownBy(() -> storage.copyPrivate("../x.png", "centers/c1/media/c.png")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> storage.copyPrivate("centers/moov/media/none.png", "centers/c1/media/c.png")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aMissingFileIsEmpty() {
        assertThat(storage().read("nothing/here.png")).isEmpty();
    }

    // ── Bucket riêng tư và URL ký ─────────────────────────────────────────────

    private static final java.time.Instant NOW = java.time.Instant.parse("2026-11-05T10:00:00Z");

    private LocalFileStorage storageAt(java.time.Instant now) {
        return new LocalFileStorage(new StorageProperties("local", root.resolve("files").toString(), null), java.time.Clock.fixed(now, java.time.ZoneOffset.UTC));
    }

    private static long param(String url, String name) {
        return Long.parseLong(url.replaceAll(".*[?&]" + name + "=([^&]*).*", "$1"));
    }

    private static String sig(String url) {
        return url.replaceAll(".*[?&]sig=([^&]*).*", "$1");
    }

    @Test
    void aPrivateFileIsReachableOnlyWithAValidUnexpiredSignature() throws Exception {
        LocalFileStorage storage = storageAt(NOW);
        storage.putPrivate("centers/c1/media/a.mp3", new java.io.ByteArrayInputStream(new byte[]{1, 2, 3}), 3, "audio/mpeg");

        String url = storage.signedUrl("centers/c1/media/a.mp3", java.time.Duration.ofHours(1));

        assertThat(url).startsWith("/api/public/media/centers/c1/media/a.mp3?exp=");
        assertThat(storage.openPrivate("centers/c1/media/a.mp3", param(url, "exp"), sig(url))).isPresent();
        // Sai chữ ký, đổi key, đổi hạn: đều bị từ chối.
        assertThat(storage.openPrivate("centers/c1/media/a.mp3", param(url, "exp"), sig(url) + "x")).isEmpty();
        assertThat(storage.openPrivate("centers/c1/media/b.mp3", param(url, "exp"), sig(url))).isEmpty();
        assertThat(storage.openPrivate("centers/c1/media/a.mp3", param(url, "exp") + 1, sig(url))).isEmpty();
        // Hết hạn: cùng chữ ký, nhưng đồng hồ đã qua hạn.
        LocalFileStorage later = new LocalFileStorage(new StorageProperties("local", root.resolve("files").toString(), null),
                java.time.Clock.fixed(NOW.plus(java.time.Duration.ofHours(1)).plusSeconds(1), java.time.ZoneOffset.UTC));
        assertThat(later.openPrivate("centers/c1/media/a.mp3", param(url, "exp"), sig(url))).isEmpty();
    }

    @Test
    void aSignatureFromOneInstanceIsUselessToAnother() {
        LocalFileStorage first = storageAt(NOW);
        LocalFileStorage second = storageAt(NOW);
        first.putPrivate("a/b.png", new java.io.ByteArrayInputStream(new byte[]{1}), 1, "image/png");
        String url = first.signedUrl("a/b.png", java.time.Duration.ofHours(1));

        assertThat(first.openPrivate("a/b.png", param(url, "exp"), sig(url))).isPresent();
        assertThat(second.openPrivate("a/b.png", param(url, "exp"), sig(url))).isEmpty();
    }

    @Test
    void privateFilesLiveOutsideThePublicRootSoAPublicKeyCannotReachThem() {
        LocalFileStorage storage = storageAt(NOW);
        storage.putPrivate("centers/c1/media/a.png", new java.io.ByteArrayInputStream(new byte[]{9}), 1, "image/png");

        assertThat(storage.read("centers/c1/media/a.png")).isEmpty();
        assertThat(root.resolve("files-private/centers/c1/media/a.png")).exists();
        assertThat(root.resolve("files/centers/c1/media/a.png")).doesNotExist();
    }

    @Test
    void aStreamThatIsShorterThanDeclaredLeavesNoFile() throws Exception {
        LocalFileStorage storage = storageAt(NOW);

        assertThatThrownBy(() -> storage.putPrivate("a/b.mp3", new java.io.ByteArrayInputStream(new byte[]{1, 2}), 5, "audio/mpeg"))
                .isInstanceOf(java.io.UncheckedIOException.class);

        String url = storage.signedUrl("a/b.mp3", java.time.Duration.ofHours(1));
        assertThat(storage.openPrivate("a/b.mp3", param(url, "exp"), sig(url))).isEmpty();
        try (var files = Files.walk(root.resolve("files-private"))) {
            assertThat(files.filter(Files::isRegularFile)).isEmpty();
        }
    }

    @Test
    void deletingAPrivateFileTwiceIsFine() {
        LocalFileStorage storage = storageAt(NOW);
        storage.putPrivate("a/b.png", new java.io.ByteArrayInputStream(new byte[]{1}), 1, "image/png");
        String url = storage.signedUrl("a/b.png", java.time.Duration.ofHours(1));

        storage.deletePrivate("a/b.png");
        storage.deletePrivate("a/b.png");

        assertThat(storage.openPrivate("a/b.png", param(url, "exp"), sig(url))).isEmpty();
    }

    @Test
    void privateKeysThatCouldEscapeTheRootAreRefused() {
        LocalFileStorage storage = storageAt(NOW);
        for (String key : List.of("../x.png", "a/../../x.png", "/etc/passwd", "a//b.png", "A/b.png")) {
            assertThatThrownBy(() -> storage.putPrivate(key, new java.io.ByteArrayInputStream(new byte[]{1}), 1, "image/png"))
                    .as("ghi %s", key).isInstanceOf(IllegalArgumentException.class);
        }
    }
}
