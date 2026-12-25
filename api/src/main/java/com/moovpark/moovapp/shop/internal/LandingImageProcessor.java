package com.moovpark.moovapp.shop.internal;

import com.moovpark.moovapp.platform.ImageLimits;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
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
import java.util.Locale;

/**
 * Ảnh của trang giới thiệu khoá. Phỏng theo {@code center.internal.CoverProcessor} và {@code LogoProcessor} (copy, vì hai lớp đó là nội bộ của module center): ảnh do người dùng gửi nên
 * loại ảnh đoán từ NỘI DUNG (chỉ PNG, JPEG), kích thước đọc từ phần đầu file TRƯỚC khi giải mã (chặn ảnh nén cực lớn), rồi ảnh ra được VẼ LẠI thành JPEG (không mang metadata của ảnh gốc).
 * Không dùng ImageIO tạo file tạm (MemoryCache). Tối đa {@value #MAX_WIDTH} px rộng.
 */
final class LandingImageProcessor {

    /** Trần cứng; giới hạn thật là setting, controller kiểm trước ({@link ImageLimits}). */
    static final int MAX_BYTES = ImageLimits.CEILING_BYTES;
    static final int MIN_SIDE = 200;
    static final int MAX_SIDE = 4096;
    static final long MAX_PIXELS = 16_000_000L;
    static final int MAX_WIDTH = 1600;
    private static final float QUALITY = 0.85f;

    /** @param hash 16 ký tự hex đầu của SHA-256 ảnh gốc: đổi ảnh ra URL mới nên trình duyệt không giữ ảnh cũ. */
    record Result(String hash, byte[] jpeg) {
    }

    private LandingImageProcessor() {
    }

    /** @throws ApiException 400 {@code INVALID_IMAGE}, 413 {@code IMAGE_TOO_LARGE} */
    static Result process(byte[] upload) {
        if (upload.length > MAX_BYTES) {
            throw tooLarge();
        }
        BufferedImage source;
        try {
            source = read(upload);
        } catch (ApiException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            // Ảnh hỏng, hoặc loại JPEG mà JDK không đọc được (ví dụ CMYK): với người dùng đều là "ảnh không dùng được".
            throw invalid();
        }
        return new Result(hash(upload), jpeg(flatten(fit(source))));
    }

    private static BufferedImage read(byte[] bytes) throws IOException {
        try (ImageInputStream in = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) {
                throw invalid();
            }
            ImageReader reader = readers.next();
            try {
                String format = reader.getFormatName().toLowerCase(Locale.ROOT);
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

    private static BufferedImage fit(BufferedImage source) {
        if (source.getWidth() <= MAX_WIDTH) {
            return source;
        }
        int w = MAX_WIDTH;
        int h = Math.max(1, (int) Math.round(source.getHeight() * ((double) MAX_WIDTH / source.getWidth())));
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.drawImage(source, 0, 0, w, h, null);
        } finally {
            g.dispose();
        }
        return out;
    }

    /** JPEG không có kênh trong suốt: đặt ảnh lên nền trắng. */
    private static BufferedImage flatten(BufferedImage image) {
        BufferedImage out = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, out.getWidth(), out.getHeight());
            g.drawImage(image, 0, 0, null);
        } finally {
            g.dispose();
        }
        return out;
    }

    private static byte[] jpeg(BufferedImage image) {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        try (ByteArrayOutputStream out = new ByteArrayOutputStream(); MemoryCacheImageOutputStream stream = new MemoryCacheImageOutputStream(out)) {
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(QUALITY);
            writer.setOutput(stream);
            writer.write(null, new IIOImage(image, null, null), param);
            stream.flush();
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } finally {
            writer.dispose();
        }
    }

    static String hash(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)).substring(0, 16);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static ApiException invalid() {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_IMAGE", "Chỉ nhận ảnh PNG hoặc JPG, mỗi cạnh tối thiểu " + MIN_SIDE + " px.");
    }

    private static ApiException tooLarge() {
        return new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "IMAGE_TOO_LARGE", "Ảnh quá lớn: mỗi cạnh tối đa " + MAX_SIDE + " px.");
    }
}
