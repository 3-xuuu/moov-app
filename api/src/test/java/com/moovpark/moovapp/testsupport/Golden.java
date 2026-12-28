package com.moovpark.moovapp.testsupport;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * So chữ với bản chuẩn ở {@code src/test/resources/golden}. Bản chuẩn của {@code i18n/} được chụp từ code TRƯỚC khi chữ chuyển ra file theo tiếng (B29):
 * không chụp lại từ code mới. Đổi câu chữ có chủ ý thì sửa tay đúng dòng đó trong file chuẩn.
 */
public final class Golden {

    private Golden() {
    }

    public static void check(String name, String actual) {
        Path file = Path.of("src/test/resources/golden", name);
        try {
            assertThat(actual).isEqualTo(Files.readString(file, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
