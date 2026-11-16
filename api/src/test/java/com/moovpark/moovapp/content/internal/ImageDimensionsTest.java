package com.moovpark.moovapp.content.internal;

import com.moovpark.moovapp.testsupport.TestImages;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/** Đọc kích thước từ phần đầu file, không giải mã (rà soát bảo mật 16/11: ảnh khai kích thước khổng lồ nhưng nén nhỏ). */
class ImageDimensionsTest {

    private static Optional<ImageDimensions.Size> read(byte[] head, String type) {
        return ImageDimensions.read(head, head.length, type);
    }

    @Test
    void readsAPngHeader() {
        assertThat(read(TestImages.png(640, 480), "image/png")).contains(new ImageDimensions.Size(640, 480));
        assertThat(read(TestImages.png(60_000, 60_000), "image/png").orElseThrow().pixels()).isEqualTo(3_600_000_000L);
        assertThat(read(TestImages.png(4_294_967_295L, 1), "image/png")).as("rộng vượt int: không đọc được, không tràn số").isEmpty();
    }

    @Test
    void readsAJpegAfterItsAppSegments() {
        assertThat(read(TestImages.jpeg(1920, 1080), "image/jpeg")).contains(new ImageDimensions.Size(1920, 1080));
        assertThat(read(TestImages.jpeg(65_535, 65_535), "image/jpeg").orElseThrow().pixels()).isEqualTo(65_535L * 65_535L);
    }

    @Test
    void readsAJpegWhoseSofIsAfterALargeExifSegment() {
        byte[] sof = TestImages.jpeg(800, 600);
        byte[] exif = new byte[4 + 60_000];
        exif[0] = (byte) 0xFF;
        exif[1] = (byte) 0xE1;
        exif[2] = (byte) (60_002 >> 8);
        exif[3] = (byte) 60_002;
        byte[] joined = new byte[sof.length + exif.length];
        System.arraycopy(sof, 0, joined, 0, 2);
        System.arraycopy(exif, 0, joined, 2, exif.length);
        System.arraycopy(sof, 2, joined, 2 + exif.length, sof.length - 2);

        assertThat(read(joined, "image/jpeg")).contains(new ImageDimensions.Size(800, 600));
    }

    /** Như libjpeg: byte đệm hay rác giữa các đoạn thì bỏ qua tới 0xFF kế tiếp, không coi là ảnh hỏng. */
    @Test
    void readsAJpegWithPaddingBetweenSegments() {
        byte[] sof = TestImages.jpeg(800, 600);
        byte[] joined = new byte[sof.length + 5];
        System.arraycopy(sof, 0, joined, 0, 2);
        joined[2] = 0; // rác trước đoạn APP0
        joined[3] = 0;
        joined[4] = 0;
        joined[5] = (byte) 0xFF; // byte đệm 0xFF
        System.arraycopy(sof, 2, joined, 5, sof.length - 2);

        assertThat(read(joined, "image/jpeg")).contains(new ImageDimensions.Size(800, 600));
    }

    @Test
    void readsEveryWebpVariant() {
        assertThat(read(TestImages.webpLossy(1024, 768), "image/webp")).contains(new ImageDimensions.Size(1024, 768));
        assertThat(read(TestImages.webpLossless(1024, 768), "image/webp")).contains(new ImageDimensions.Size(1024, 768));
        assertThat(read(TestImages.webpExtended(1024, 768), "image/webp")).contains(new ImageDimensions.Size(1024, 768));
        assertThat(read(TestImages.webpExtended(16_777_216, 16_777_216), "image/webp").orElseThrow().pixels()).isEqualTo(16_777_216L * 16_777_216L);
    }

    @Test
    void anythingItCannotReadIsEmpty() {
        byte[] truncated = Arrays.copyOf(TestImages.png(10, 10), 20);
        byte[] noIhdr = TestImages.png(10, 10);
        noIhdr[12] = 'X';
        byte[] jpegWithoutSof = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xDA, 0, 2};

        assertThat(read(truncated, "image/png")).isEmpty();
        assertThat(read(noIhdr, "image/png")).isEmpty();
        assertThat(read(TestImages.png(0, 10), "image/png")).as("rộng 0").isEmpty();
        assertThat(read(new byte[] {(byte) 0xFF, (byte) 0xD8}, "image/jpeg")).isEmpty();
        assertThat(read(jpegWithoutSof, "image/jpeg")).isEmpty();
        assertThat(read(new byte[40], "image/webp")).isEmpty();
        assertThat(read(TestImages.png(10, 10), "image/gif")).isEmpty();
        assertThat(read(new byte[0], "image/png")).isEmpty();
    }
}
