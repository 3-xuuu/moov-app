package com.moovpark.moovapp.center.internal;

import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

/**
 * Ảnh bìa của trang chủ học sinh (C4). Cùng nguyên tắc với {@link LogoProcessor} (dùng chung bước giải mã an toàn): ảnh do người dùng gửi nên loại ảnh đoán từ nội dung, kích thước kiểm TRƯỚC khi
 * giải mã, và ảnh ra được VẼ LẠI từ đầu (không mang metadata của ảnh gốc). Khác logo: ảnh bìa là ảnh ngang, thu nhỏ còn tối đa {@value #MAX_WIDTH} px rộng và ghi JPEG (nền phẳng, nhẹ cho
 * điện thoại); PNG trong suốt được đặt trên nền trắng.
 */
final class CoverProcessor {

    static final int MAX_BYTES = 4 * 1024 * 1024;
    /** Nhỏ hơn thì kéo giãn lên banner sẽ vỡ hạt. */
    static final int MIN_WIDTH = 600;
    static final int MIN_HEIGHT = 200;
    static final int MAX_WIDTH = 1600;
    private static final float QUALITY = 0.85f;

    /** @param hash 16 ký tự hex đầu của SHA-256 ảnh gốc: đổi ảnh ra URL mới nên điện thoại không giữ ảnh cũ. */
    record Result(String hash, byte[] jpeg) {
    }

    private CoverProcessor() {
    }

    /** @throws ApiException 400 {@code INVALID_IMAGE}, 413 {@code IMAGE_TOO_LARGE} */
    static Result process(byte[] upload) {
        if (upload.length > MAX_BYTES) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "IMAGE_TOO_LARGE", "Ảnh bìa tối đa " + MAX_BYTES / (1024 * 1024) + " MB.");
        }
        BufferedImage source;
        try {
            source = LogoProcessor.decode(upload);
        } catch (ApiException e) {
            // Dùng chung bộ giải mã với logo, nhưng câu báo lỗi của logo (2 MB, 128 px) sai với ảnh bìa: cùng mã lỗi, câu của ảnh bìa.
            throw "IMAGE_TOO_LARGE".equals(e.code())
                    ? new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "IMAGE_TOO_LARGE", "Ảnh bìa tối đa " + MAX_BYTES / (1024 * 1024) + " MB và " + LogoProcessor.MAX_SIDE + " px mỗi cạnh.")
                    : new ApiException(HttpStatus.BAD_REQUEST, "INVALID_IMAGE", "Chỉ nhận ảnh bìa PNG hoặc JPG, tối thiểu " + MIN_WIDTH + "×" + MIN_HEIGHT + " px.");
        }
        if (source.getWidth() < MIN_WIDTH || source.getHeight() < MIN_HEIGHT) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_IMAGE", "Ảnh bìa tối thiểu " + MIN_WIDTH + "×" + MIN_HEIGHT + " px.");
        }
        BufferedImage fitted = LogoProcessor.fit(source, MAX_WIDTH, MAX_WIDTH);
        return new Result(LogoProcessor.hash(upload), jpeg(flatten(fitted)));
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
            // Ghi vào bộ nhớ nên không thể lỗi I/O thật.
            throw new IllegalStateException(e);
        } finally {
            writer.dispose();
        }
    }
}
