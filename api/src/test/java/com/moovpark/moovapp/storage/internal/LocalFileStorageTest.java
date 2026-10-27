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
        return new LocalFileStorage(new StorageProperties("local", root.resolve("files").toString()));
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
    void aMissingFileIsEmpty() {
        assertThat(storage().read("nothing/here.png")).isEmpty();
    }
}
