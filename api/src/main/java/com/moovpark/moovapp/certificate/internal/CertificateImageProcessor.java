package com.moovpark.moovapp.certificate.internal;

import com.moovpark.moovapp.platform.ImageLimits;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.Locale;

/**
 * Ảnh chữ ký và con dấu. Cùng cách kiểm với {@code shop.internal.LandingImageProcessor} (copy, vì lớp đó là nội bộ): loại ảnh đoán từ NỘI DUNG (PNG, JPEG), kích thước đọc trước khi giải mã,
 * ảnh ra VẼ LẠI (không mang metadata). Khác ở chỗ ra PNG giữ nền trong: con dấu đè lên chữ ký không được che nhau.
 */
final class CertificateImageProcessor {

    /** Trần cứng; giới hạn thật là setting, controller kiểm trước ({@link ImageLimits}). */
    static final int MAX_BYTES = ImageLimits.CEILING_BYTES;
    private static final int MIN_SIDE = 40;
    private static final int MAX_SIDE = 4096;
    private static final long MAX_PIXELS = 16_000_000L;
    private static final int MAX_WIDTH = 800;

    /** @param hash 16 ký tự hex đầu của SHA-256 ảnh gốc */
    record Result(String hash, byte[] png) {
    }

    private CertificateImageProcessor() {
    }

    /** @throws ApiException 400 {@code CERTIFICATE_IMAGE_INVALID}, 413 {@code CERTIFICATE_IMAGE_TOO_LARGE} */
    static Result process(byte[] upload) {
        if (upload.length > MAX_BYTES) {
            throw tooLarge();
        }
        try (ImageInputStream in = new MemoryCacheImageInputStream(new ByteArrayInputStream(upload))) {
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
                return new Result(hash(upload), png(upright(reader.read(0), exifOrientation(upload))));
            } finally {
                reader.dispose();
            }
        } catch (ApiException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw invalid();
        }
    }

    /** Ảnh chụp bằng điện thoại lưu điểm ảnh nằm ngang kèm hướng ở EXIF; ImageIO bỏ qua nên phải tự đọc. Không phải JPEG hay không có thẻ thì 1. */
    private static int exifOrientation(byte[] jpeg) {
        if (jpeg.length < 4 || (jpeg[0] & 0xff) != 0xff || (jpeg[1] & 0xff) != 0xd8) {
            return 1;
        }
        ByteBuffer data = ByteBuffer.wrap(jpeg);
        try {
            for (int at = 2; (data.get(at) & 0xff) == 0xff; at += 2 + (data.getShort(at + 2) & 0xffff)) {
                int marker = data.get(at + 1) & 0xff;
                if (marker == 0xda) {
                    break;
                }
                // APP1 "Exif\0\0", rồi đầu TIFF: thứ tự byte, 42, vị trí IFD0.
                if (marker == 0xe1 && data.getInt(at + 4) == 0x45786966) {
                    ByteBuffer tiff = data.slice(at + 10, data.limit() - at - 10);
                    tiff.order(tiff.get(0) == 'I' ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN);
                    int ifd = tiff.getInt(4);
                    int entries = tiff.getShort(ifd) & 0xffff;
                    for (int i = 0; i < entries; i++) {
                        int entry = ifd + 2 + i * 12;
                        if ((tiff.getShort(entry) & 0xffff) == 0x0112) {
                            int value = tiff.getShort(entry + 8) & 0xffff;
                            return value >= 1 && value <= 8 ? value : 1;
                        }
                    }
                    break;
                }
            }
        } catch (IndexOutOfBoundsException | IllegalArgumentException e) {
            // EXIF hỏng: dùng ảnh như nó đang nằm.
        }
        return 1;
    }

    /** Xoay hay lật ảnh về đúng chiều theo giá trị hướng EXIF 1 đến 8. */
    private static BufferedImage upright(BufferedImage source, int orientation) {
        if (orientation == 1) {
            return source;
        }
        int w = source.getWidth();
        int h = source.getHeight();
        AffineTransform t = switch (orientation) {
            case 2 -> new AffineTransform(-1, 0, 0, 1, w, 0);
            case 3 -> new AffineTransform(-1, 0, 0, -1, w, h);
            case 4 -> new AffineTransform(1, 0, 0, -1, 0, h);
            case 5 -> new AffineTransform(0, 1, 1, 0, 0, 0);
            case 6 -> new AffineTransform(0, 1, -1, 0, h, 0);
            case 7 -> new AffineTransform(0, -1, -1, 0, h, w);
            default -> new AffineTransform(0, -1, 1, 0, 0, w);
        };
        BufferedImage out = new BufferedImage(orientation >= 5 ? h : w, orientation >= 5 ? w : h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        try {
            g.drawImage(source, t, null);
        } finally {
            g.dispose();
        }
        return out;
    }

    private static byte[] png(BufferedImage source) throws IOException {
        int w = Math.min(MAX_WIDTH, source.getWidth());
        int h = Math.max(1, (int) Math.round(source.getHeight() * ((double) w / source.getWidth())));
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.drawImage(source, 0, 0, w, h, null);
        } finally {
            g.dispose();
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (MemoryCacheImageOutputStream stream = new MemoryCacheImageOutputStream(bytes)) {
            var writer = ImageIO.getImageWritersByFormatName("png").next();
            try {
                writer.setOutput(stream);
                writer.write(out);
            } finally {
                writer.dispose();
            }
        }
        return bytes.toByteArray();
    }

    private static String hash(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes), 0, 8);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static ApiException invalid() {
        return new ApiException(HttpStatus.BAD_REQUEST, "CERTIFICATE_IMAGE_INVALID", "Ảnh phải là PNG hoặc JPEG, tối thiểu 40 × 40 điểm ảnh.");
    }

    private static ApiException tooLarge() {
        return new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "CERTIFICATE_IMAGE_TOO_LARGE", "Ảnh quá lớn: mỗi cạnh tối đa " + MAX_SIDE + " px, tổng tối đa 16 triệu điểm ảnh.");
    }
}
