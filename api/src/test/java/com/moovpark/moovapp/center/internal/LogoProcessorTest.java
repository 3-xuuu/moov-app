package com.moovpark.moovapp.center.internal;

import com.moovpark.moovapp.shared.error.ApiException;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LogoProcessorTest {

    private static final Color BRAND = new Color(0xE0, 0x30, 0x30);

    // ── ảnh hợp lệ ────────────────────────────────────────────────────────────

    @Test
    void aPngLogoBecomesTheFullIconSet() throws Exception {
        LogoProcessor.Result result = LogoProcessor.process(image("png", 400, 300, BRAND, true));

        assertThat(size(result.logo())).containsExactly(400, 300);
        assertThat(size(result.icon192())).containsExactly(192, 192);
        assertThat(size(result.icon512())).containsExactly(512, 512);
        assertThat(size(result.maskable512())).containsExactly(512, 512);
        assertThat(size(result.appleTouch180())).containsExactly(180, 180);
        assertThat(result.hash()).matches("[0-9a-f]{16}");
    }

    @Test
    void aJpegLogoIsAccepted() throws Exception {
        LogoProcessor.Result result = LogoProcessor.process(image("jpg", 300, 300, BRAND, false));

        assertThat(size(result.icon512())).containsExactly(512, 512);
    }

    @Test
    void anyIconIsTransparentAroundTheLogoWhileMaskableAndAppleTouchAreFilledEdgeToEdge() throws Exception {
        LogoProcessor.Result result = LogoProcessor.process(image("png", 400, 400, BRAND, true));

        // Ô góc của icon thường trong suốt; icon maskable (Android cắt hình tròn) và apple-touch (iOS không có độ trong) phủ kín.
        assertThat(alpha(result.icon512(), 0, 0)).isZero();
        assertThat(rgb(result.maskable512(), 0, 0)).isEqualTo(Color.WHITE.getRGB() & 0xFFFFFF);
        assertThat(alpha(result.maskable512(), 0, 0)).isEqualTo(255);
        assertThat(alpha(result.appleTouch180(), 0, 0)).isEqualTo(255);
        // Giữa icon là màu logo.
        assertThat(rgb(result.icon512(), 256, 256)).isEqualTo(BRAND.getRGB() & 0xFFFFFF);
        assertThat(rgb(result.maskable512(), 256, 256)).isEqualTo(BRAND.getRGB() & 0xFFFFFF);
    }

    @Test
    void theMaskableLogoStaysInsideTheSafeCircle() throws Exception {
        LogoProcessor.Result result = LogoProcessor.process(image("png", 500, 500, BRAND, true));

        // Logo vuông phủ kín cạnh của nó: góc logo phải nằm trong hình tròn đường kính 80% (bán kính 0.4 x 512).
        BufferedImage icon = ImageIO.read(new ByteArrayInputStream(result.maskable512()));
        double radius = 0.4 * 512;
        for (int x = 0; x < 512; x++) {
            for (int y = 0; y < 512; y++) {
                if ((icon.getRGB(x, y) & 0xFFFFFF) == (BRAND.getRGB() & 0xFFFFFF)) {
                    assertThat(Math.hypot(x - 256, y - 256)).as("điểm (%d,%d)", x, y).isLessThanOrEqualTo(radius + 1);
                }
            }
        }
    }

    @Test
    void aNonSquareLogoKeepsItsAspectRatio() throws Exception {
        LogoProcessor.Result result = LogoProcessor.process(image("png", 800, 200, BRAND, true));

        BufferedImage icon = ImageIO.read(new ByteArrayInputStream(result.icon512()));
        // Logo ngang vừa chiều rộng (90% của 512), cao gấp 4 lần ít hơn: hàng trên cùng và dưới cùng của ô còn trống.
        assertThat(icon.getRGB(256, 256) >>> 24).isEqualTo(255);
        assertThat(icon.getRGB(256, 60) >>> 24).isZero();
        assertThat(icon.getRGB(256, 450) >>> 24).isZero();
    }

    @Test
    void aHugeLogoIsDownscaledAndASmallLogoIsNotEnlargedBeyondTheIcon() throws Exception {
        assertThat(size(LogoProcessor.process(image("png", 3000, 2000, BRAND, true)).logo())).containsExactly(1024, 683);
        assertThat(size(LogoProcessor.process(image("png", 128, 128, BRAND, true)).logo())).containsExactly(128, 128);
    }

    @Test
    void theSameImageGivesTheSameHashAndADifferentImageADifferentOne() throws Exception {
        byte[] one = image("png", 300, 300, BRAND, true);

        assertThat(LogoProcessor.process(one).hash()).isEqualTo(LogoProcessor.process(one.clone()).hash());
        assertThat(LogoProcessor.process(image("png", 300, 300, Color.BLUE, true)).hash()).isNotEqualTo(LogoProcessor.process(one).hash());
    }

    // ── ảnh không dùng được ───────────────────────────────────────────────────

    @Test
    void anythingThatIsNotAPngOrJpegIsRefusedWhateverItsNameSays() throws Exception {
        assertInvalid("<svg xmlns=\"http://www.w3.org/2000/svg\"><script>alert(1)</script></svg>".getBytes(StandardCharsets.UTF_8));
        assertInvalid("không phải ảnh".getBytes(StandardCharsets.UTF_8));
        assertInvalid(new byte[0]);
        assertInvalid(image("gif", 300, 300, BRAND, false));
        assertInvalid(image("bmp", 300, 300, BRAND, false));
    }

    @Test
    void aTruncatedImageIsRefused() throws Exception {
        byte[] png = image("png", 300, 300, BRAND, true);

        assertInvalid(Arrays.copyOf(png, png.length / 2));
    }

    @Test
    void aLogoSmallerThanTheMinimumIsRefused() throws Exception {
        assertInvalid(image("png", 127, 400, BRAND, true));
        assertInvalid(image("png", 400, 100, BRAND, true));
    }

    @Test
    void oversizedImagesAreRefusedBeforeBeingDecoded() throws Exception {
        assertTooLarge(image("png", 4097, 128, BRAND, true));
        // 4096 x 4096 = 16,7 triệu điểm ảnh, vượt trần 16 triệu dù mỗi cạnh vẫn trong giới hạn; ảnh xám để test không tốn RAM.
        assertTooLarge(gray(4096, 4096));
        assertTooLarge(new byte[LogoProcessor.MAX_BYTES + 1]);
    }

    // ── helpers ───────────────────────────────────────────────────────────────

    private static void assertInvalid(byte[] upload) {
        assertThatThrownBy(() -> LogoProcessor.process(upload)).isInstanceOfSatisfying(ApiException.class, e -> {
            assertThat(e.code()).isEqualTo("INVALID_IMAGE");
            assertThat(e.status().value()).isEqualTo(400);
        });
    }

    private static void assertTooLarge(byte[] upload) {
        assertThatThrownBy(() -> LogoProcessor.process(upload)).isInstanceOfSatisfying(ApiException.class, e -> {
            assertThat(e.code()).isEqualTo("IMAGE_TOO_LARGE");
            assertThat(e.status().value()).isEqualTo(413);
        });
    }

    private static byte[] image(String format, int width, int height, Color color, boolean alpha) throws Exception {
        BufferedImage image = new BufferedImage(width, height, alpha ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setColor(color);
        g.fillRect(0, 0, width, height);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertThat(ImageIO.write(image, format, out)).as("JDK ghi được " + format).isTrue();
        return out.toByteArray();
    }

    private static byte[] gray(int width, int height) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_BYTE_GRAY), "png", out);
        return out.toByteArray();
    }

    private static int[] size(byte[] png) throws Exception {
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(png));
        return new int[]{image.getWidth(), image.getHeight()};
    }

    private static int alpha(byte[] png, int x, int y) throws Exception {
        return ImageIO.read(new ByteArrayInputStream(png)).getRGB(x, y) >>> 24;
    }

    private static int rgb(byte[] png, int x, int y) throws Exception {
        return ImageIO.read(new ByteArrayInputStream(png)).getRGB(x, y) & 0xFFFFFF;
    }
}
