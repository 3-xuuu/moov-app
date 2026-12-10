package com.moovpark.moovapp.ai.internal;

import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.testsupport.TestImages;
import org.junit.jupiter.api.Test;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Bộ lọc câu hỏi và xử lý ảnh chụp của Buddy (K12): hàm thuần. */
class BuddyUnitTest {

    // ── Câu hỏi ───────────────────────────────────────────────────────────────

    @Test
    void aGoodQuestionIsKeptAndWhitespaceAndInvisibleCharactersAreCleaned() {
        assertThat(BuddyQuestions.clean("  Sao   nhân vật\nkhông  chạy?\t", 300)).isEqualTo("Sao nhân vật không chạy?");
        // Ký tự vô hình (U+200B, U+202E) bị bỏ, không dùng được để giấu chữ.
        assertThat(BuddyQuestions.clean("Sao​ nhân vật‮ không chạy", 300)).isEqualTo("Sao nhân vật không chạy");
        assertThat(BuddyQuestions.clean("What does 1/2 mean in a block?", 300)).isEqualTo("What does 1/2 mean in a block?");
    }

    @Test
    void questionsWithContactDataAreRefusedNotScrubbed() {
        for (String question : new String[]{"Gọi em số 0901234567 nhé", "so dien thoai 0901 234 567", "so 0901.234.567 la gi", "０９０１２３４５６７８ là số em", "email em là na@gmail.com",
                "vào https://example.com xem", "vào bit.ly/abc", "xem www.abc.vn đi", "Zalo: 0 9 0 1 2 3 4 5 6 7", "so 0901​234​567 ne"}) {
            assertThatThrownBy(() -> BuddyQuestions.clean(question, 300)).as(question).isInstanceOfSatisfying(ApiException.class,
                    e -> assertThat(e.code()).isEqualTo("BUDDY_CONTACT_REFUSED"));
        }
    }

    @Test
    void emptyTooShortTooLongOrSymbolOnlyQuestionsAreInvalid() {
        for (String question : new String[]{null, "", "   ", "ab", "?!?!?!", "​​​", "a".repeat(301)}) {
            assertThatThrownBy(() -> BuddyQuestions.clean(question, 300)).as(String.valueOf(question)).isInstanceOfSatisfying(ApiException.class,
                    e -> assertThat(e.code()).isEqualTo("BUDDY_QUESTION_INVALID"));
        }
        // Cắt theo ký tự (code point), không theo đơn vị UTF-16: 300 emoji vẫn là 300.
        assertThat(BuddyQuestions.clean("a" + "😀".repeat(299), 300)).hasSize(1 + 299 * 2);
    }

    // ── Ảnh chụp ──────────────────────────────────────────────────────────────

    @Test
    void anImageIsRedrawnAsAFreshPngWithoutTheOriginalMetadataAndScaledDown() throws IOException {
        byte[] withExif = jpegWithComment(2000, 1000, "GPS-10.77-106.69-iPhone-cua-Na");
        assertThat(new String(withExif, StandardCharsets.ISO_8859_1)).contains("GPS-10.77-106.69-iPhone-cua-Na");

        byte[] out = BuddyImages.reencode(withExif);
        assertThat(new String(out, StandardCharsets.ISO_8859_1)).doesNotContain("GPS-10.77").doesNotContain("iPhone");
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(out));
        assertThat(image.getWidth()).isEqualTo(BuddyImages.SEND_MAX_SIDE);
        assertThat(image.getHeight()).isEqualTo(640);
        // Là PNG thật.
        assertThat(out[0] & 0xFF).isEqualTo(0x89);
        assertThat(new String(out, 1, 3, StandardCharsets.ISO_8859_1)).isEqualTo("PNG");
        // Ảnh PNG nhỏ giữ nguyên cỡ.
        BufferedImage small = ImageIO.read(new ByteArrayInputStream(BuddyImages.reencode(realPng(300, 200))));
        assertThat(small.getWidth()).isEqualTo(300);
    }

    @Test
    void nonImagesTinyImagesAndHugeDimensionsAreRefused() {
        for (byte[] bad : new byte[][]{"GIF89a-không-phải-ảnh".getBytes(StandardCharsets.UTF_8), new byte[]{1, 2, 3}, TestImages.webpLossy(200, 200), new byte[0]}) {
            assertThatThrownBy(() -> BuddyImages.reencode(bad)).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("BUDDY_IMAGE_INVALID"));
        }
        assertThatThrownBy(() -> BuddyImages.reencode(TestImages.png(10, 10))).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("BUDDY_IMAGE_INVALID"));
        // Đọc kích thước từ phần đầu file, trước khi giải mã: ảnh 5000 x 40 đã bị từ chối ở bước đó.
        assertThatThrownBy(() -> BuddyImages.reencode(TestImages.png(BuddyImages.MAX_SIDE + 1, 40))).isInstanceOfSatisfying(ApiException.class,
                e -> assertThat(e.code()).isEqualTo("BUDDY_IMAGE_TOO_LARGE"));
    }

    private static byte[] realPng(int width, int height) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB), "png", bytes);
        return bytes.toByteArray();
    }

    /** JPEG có chú thích (COM) chứa {@code comment}: đại diện cho siêu dữ liệu (EXIF, GPS) mà ảnh gốc mang theo. */
    private static byte[] jpegWithComment(int width, int height, String comment) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ImageWriteParam param = writer.getDefaultWriteParam();
        IIOMetadata metadata = writer.getDefaultImageMetadata(javax.imageio.ImageTypeSpecifier.createFromRenderedImage(image), param);
        IIOMetadataNode root = (IIOMetadataNode) metadata.getAsTree("javax_imageio_jpeg_image_1.0");
        IIOMetadataNode markers = (IIOMetadataNode) root.getElementsByTagName("markerSequence").item(0);
        IIOMetadataNode com = new IIOMetadataNode("com");
        com.setUserObject(comment.getBytes(StandardCharsets.ISO_8859_1));
        markers.appendChild(com);
        metadata.setFromTree("javax_imageio_jpeg_image_1.0", root);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (MemoryCacheImageOutputStream out = new MemoryCacheImageOutputStream(bytes)) {
            writer.setOutput(out);
            writer.write(null, new IIOImage(image, null, metadata), param);
        } finally {
            writer.dispose();
        }
        return bytes.toByteArray();
    }
}
