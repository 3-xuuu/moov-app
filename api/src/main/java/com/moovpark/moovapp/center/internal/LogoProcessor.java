package com.moovpark.moovapp.center.internal;

import com.moovpark.moovapp.platform.ImageLimits;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Iterator;

/**
 * Logo trung tâm tải lên thành bộ icon của app (plan mục 4.8, 4.10): logo chuẩn hoá, icon 192 và 512, icon maskable
 * 512 và apple-touch 180. Chỉ dùng {@code javax.imageio} của JDK.
 *
 * <p>Ảnh do người dùng gửi nên không tin gì ở nó: loại ảnh đoán từ nội dung (không theo đuôi file hay Content-Type), kích
 * thước đọc từ phần đầu file trước khi giải mã để ảnh nén cực lớn (decompression bomb) không ăn hết RAM, và mọi file ra
 * đều được vẽ lại từ đầu nên không mang theo metadata của ảnh gốc.</p>
 */
final class LogoProcessor {

    /** Trần cứng; giới hạn thật là setting, controller kiểm trước ({@link ImageLimits}). */
    static final int MAX_BYTES = ImageLimits.CEILING_BYTES;
    static final int MIN_SIDE = 128;
    static final int MAX_SIDE = 4096;
    static final long MAX_PIXELS = 16_000_000L;

    /** Logo lưu lại để dùng sau (cắt icon khác, hiển thị): đủ nét cho màn hình lớn mà vẫn nhẹ. */
    private static final int LOGO_MAX_SIDE = 1024;
    // Vùng an toàn của icon maskable là hình tròn đường kính 80% cạnh: logo vuông nằm trọn trong nó khi cạnh ≤ 80%·cos45° ≈ 56%.
    private static final double MASKABLE_FILL = 0.56;
    private static final double ANY_FILL = 0.9;
    private static final double APPLE_FILL = 0.8;
    // Nền trắng cố định, không theo màu chính: màu đổi được sau khi đã cắt icon, mà icon đã cắt thì không đổi theo.
    private static final Color BACKGROUND = Color.WHITE;

    /** Các file PNG của một lần tải logo, cùng {@code hash} (16 ký tự hex đầu của SHA-256 ảnh gốc). */
    record Result(String hash, byte[] logo, byte[] icon192, byte[] icon512, byte[] maskable512, byte[] appleTouch180) {
    }

    private LogoProcessor() {
    }

    /** @throws ApiException 400 {@code INVALID_IMAGE}, 413 {@code IMAGE_TOO_LARGE} */
    static Result process(byte[] upload) {
        if (upload.length > MAX_BYTES) {
            throw tooLarge();
        }
        BufferedImage source = decode(upload);
        BufferedImage logo = fit(source, LOGO_MAX_SIDE, LOGO_MAX_SIDE);
        return new Result(hash(upload),
                png(logo),
                png(canvas(logo, 192, null, ANY_FILL)),
                png(canvas(logo, 512, null, ANY_FILL)),
                png(canvas(logo, 512, BACKGROUND, MASKABLE_FILL)),
                png(canvas(logo, 180, BACKGROUND, APPLE_FILL)));
    }

    static BufferedImage decode(byte[] bytes) {
        try {
            return read(bytes);
        } catch (ApiException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            // Ảnh hỏng, hoặc loại JPEG mà JDK không đọc được (ví dụ CMYK): với người dùng đều là "ảnh không dùng được".
            throw invalid();
        }
    }

    private static BufferedImage read(byte[] bytes) throws IOException {
        // MemoryCache thay vì ImageIO.createImageInputStream: bản mặc định ghi file tạm vào ổ đĩa.
        try (ImageInputStream in = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) {
                throw invalid();
            }
            ImageReader reader = readers.next();
            try {
                String format = reader.getFormatName().toLowerCase(java.util.Locale.ROOT);
                if (!format.equals("png") && !format.equals("jpeg")) {
                    throw invalid();
                }
                reader.setInput(in, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width < MIN_SIDE || height < MIN_SIDE) {
                    throw invalid();
                }
                if (width > MAX_SIDE || height > MAX_SIDE || (long) width * height > MAX_PIXELS) {
                    throw tooLarge();
                }
                return reader.read(0);
            } finally {
                reader.dispose();
            }
        }
    }

    /** Thu nhỏ cho vừa hộp {@code maxW x maxH}, giữ tỉ lệ. Không phóng to. */
    static BufferedImage fit(BufferedImage source, int maxW, int maxH) {
        double scale = Math.min(1.0, Math.min((double) maxW / source.getWidth(), (double) maxH / source.getHeight()));
        return scale >= 1.0 ? toArgb(source) : scaleTo(source, Math.max(1, (int) Math.round(source.getWidth() * scale)),
                Math.max(1, (int) Math.round(source.getHeight() * scale)));
    }

    /** Ô vuông {@code size} (nền {@code background}, null = trong suốt), logo vừa trong {@code fill} cạnh và nằm giữa. */
    private static BufferedImage canvas(BufferedImage logo, int size, Color background, double fill) {
        BufferedImage out = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        try {
            if (background != null) {
                g.setColor(background);
                g.fillRect(0, 0, size, size);
            }
            double box = size * fill;
            double scale = Math.min(box / logo.getWidth(), box / logo.getHeight());
            int w = Math.max(1, (int) Math.round(logo.getWidth() * scale));
            int h = Math.max(1, (int) Math.round(logo.getHeight() * scale));
            BufferedImage scaled = scaleTo(logo, w, h);
            g.drawImage(scaled, (size - w) / 2, (size - h) / 2, null);
        } finally {
            g.dispose();
        }
        return out;
    }

    /** Thu hẹp từng nửa một cho tới gần đích rồi mới nội suy lần cuối: một bước từ 4096 xuống 192 bị răng cưa. */
    private static BufferedImage scaleTo(BufferedImage source, int width, int height) {
        BufferedImage current = toArgb(source);
        while (current.getWidth() / 2 >= width && current.getHeight() / 2 >= height) {
            current = resize(current, current.getWidth() / 2, current.getHeight() / 2);
        }
        return current.getWidth() == width && current.getHeight() == height ? current : resize(current, width, height);
    }

    private static BufferedImage resize(BufferedImage source, int width, int height) {
        BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(source, 0, 0, width, height, null);
        } finally {
            g.dispose();
        }
        return out;
    }

    private static BufferedImage toArgb(BufferedImage source) {
        if (source.getType() == BufferedImage.TYPE_INT_ARGB) {
            return source;
        }
        BufferedImage out = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        try {
            g.drawImage(source, 0, 0, null);
        } finally {
            g.dispose();
        }
        return out;
    }

    private static byte[] png(BufferedImage image) {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            if (!ImageIO.write(image, "png", out)) {
                throw new IllegalStateException("JDK không có bộ ghi PNG");
            }
            return out.toByteArray();
        } catch (IOException e) {
            // Ghi vào bộ nhớ nên không thể lỗi I/O thật.
            throw new IllegalStateException(e);
        }
    }

    static String hash(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)).substring(0, 16);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static ApiException invalid() {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_IMAGE",
                "Chỉ nhận ảnh PNG hoặc JPG, mỗi cạnh từ " + MIN_SIDE + " px.");
    }

    static ApiException tooLarge() {
        return new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "IMAGE_TOO_LARGE",
                "Ảnh quá lớn: mỗi cạnh tối đa " + MAX_SIDE + " px.");
    }
}
