package com.moovpark.moovapp.ai.internal;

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
import java.util.Iterator;
import java.util.Locale;

/**
 * Ảnh chụp màn hình em gửi cho Buddy (K12, bước 3). Không tin gì ở file, cùng cách với logo trung tâm ({@code LogoProcessor}): loại ảnh đoán từ NỘI DUNG (chỉ PNG, JPEG), kích thước đọc từ phần
 * đầu file TRƯỚC khi giải mã (ảnh nén cực lớn không ăn hết RAM) và ảnh được VẼ LẠI từ đầu thành PNG mới, nên EXIF, GPS, tên máy, ảnh thu nhỏ nhúng... của file gốc không đi tới AI. Ảnh chỉ nằm trong
 * bộ nhớ, không ghi đĩa. Hàm thuần.
 */
final class BuddyImages {

    static final int MIN_SIDE = 32;
    static final int MAX_SIDE = 4096;
    static final long MAX_PIXELS = 16_000_000L;
    /** Ảnh gửi AI thu nhỏ về cỡ này (cạnh dài): đủ đọc khối lệnh trên màn hình mà không đẩy chi phí đọc ảnh lên. */
    static final int SEND_MAX_SIDE = 1280;

    private BuddyImages() {
    }

    /**
     * @return PNG đã vẽ lại, cạnh dài tối đa {@link #SEND_MAX_SIDE}, nền trắng (ảnh có trong suốt)
     * @throws ApiException 400 {@code BUDDY_IMAGE_INVALID} (không phải PNG hay JPEG, hỏng, quá nhỏ), 413 {@code BUDDY_IMAGE_TOO_LARGE} (quá nhiều điểm ảnh)
     */
    static byte[] reencode(byte[] upload) {
        BufferedImage source;
        try {
            source = read(upload);
        } catch (ApiException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw invalid();
        }
        double scale = Math.min(1.0, (double) SEND_MAX_SIDE / Math.max(source.getWidth(), source.getHeight()));
        int width = Math.max(1, (int) Math.round(source.getWidth() * scale));
        int height = Math.max(1, (int) Math.round(source.getHeight() * scale));
        BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, width, height);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(source, 0, 0, width, height, null);
        } finally {
            g.dispose();
        }
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            if (!ImageIO.write(out, "png", bytes)) {
                throw new IllegalStateException("JDK không có bộ ghi PNG");
            }
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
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
                    throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "BUDDY_IMAGE_TOO_LARGE", "Ảnh quá lớn: tối đa " + MAX_SIDE + " px mỗi cạnh.");
                }
                return reader.read(0);
            } finally {
                reader.dispose();
            }
        }
    }

    private static ApiException invalid() {
        return new ApiException(HttpStatus.BAD_REQUEST, "BUDDY_IMAGE_INVALID", "Chỉ nhận ảnh PNG hoặc JPG, mỗi cạnh từ " + MIN_SIDE + " px.");
    }
}
