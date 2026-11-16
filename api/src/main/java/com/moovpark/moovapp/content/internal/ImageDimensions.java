package com.moovpark.moovapp.content.internal;

import java.util.Optional;

/**
 * Đọc chiều rộng và cao của ảnh PNG, JPEG, WebP từ PHẦN ĐẦU file, KHÔNG giải mã ảnh (không tốn CPU hay RAM trên VM 1 vCPU).
 * Dùng để từ chối ảnh khai kích thước khổng lồ nhưng nén nhỏ (60.000×60.000 điểm ảnh trong vài MB): trình duyệt của học sinh
 * phải giải mã cả ảnh khi hiện bài và hết RAM trên điện thoại (rà soát bảo mật 16/11). Tự đọc header (PNG, JPEG, WebP; JDK không
 * có bộ đọc WebP) thay vì ImageIO như {@code LogoProcessor}: nhanh, không phụ thuộc thư viện AWT, và đọc được cùng một cách cho cả
 * ba loại. Trần số điểm ảnh là setting {@code media.max_image_pixels}, riêng với trần của logo.
 */
final class ImageDimensions {

    /** Phần đầu file đủ để thấy kích thước: PNG ở byte 16, WebP trong 30 byte đầu, JPEG sau các đoạn APPn (EXIF, ICC...). */
    static final int HEAD_BYTES = 256 * 1024;

    record Size(int width, int height) {

        long pixels() {
            return (long) width * height;
        }
    }

    private ImageDimensions() {
    }

    /** @return kích thước, hoặc rỗng nếu không đọc được (file cụt, header lạ, hay kích thước 0) */
    static Optional<Size> read(byte[] head, int length, String contentType) {
        Optional<Size> size = switch (contentType) {
            case "image/png" -> png(head, length);
            case "image/jpeg" -> jpeg(head, length);
            case "image/webp" -> webp(head, length);
            default -> Optional.empty();
        };
        return size.filter(s -> s.width() > 0 && s.height() > 0);
    }

    private static Optional<Size> png(byte[] b, int length) {
        // Chữ ký 8 byte, rồi đoạn IHDR: độ dài (4), "IHDR" (4), rộng (4), cao (4), đều big-endian.
        if (length < 24 || b[12] != 'I' || b[13] != 'H' || b[14] != 'D' || b[15] != 'R') {
            return Optional.empty();
        }
        return size(be32(b, 16), be32(b, 20));
    }

    private static Optional<Size> jpeg(byte[] b, int length) {
        int pos = 2;
        while (pos + 4 <= length) {
            // Như libjpeg: byte lạ (đệm, rác) giữa các đoạn thì bỏ qua tới 0xFF kế tiếp.
            while (pos < length && (b[pos] & 0xFF) != 0xFF) {
                pos++;
            }
            if (pos + 4 > length) {
                return Optional.empty();
            }
            int marker = b[pos + 1] & 0xFF;
            if (marker == 0xFF) {
                pos++; // byte đệm 0xFF
                continue;
            }
            if (marker == 0xD8 || marker == 0x01 || (marker >= 0xD0 && marker <= 0xD7)) {
                pos += 2; // đoạn không có độ dài
                continue;
            }
            if (marker == 0xD9 || marker == 0xDA) {
                return Optional.empty(); // hết ảnh hoặc bắt đầu dữ liệu mà chưa thấy SOF
            }
            int segment = ((b[pos + 2] & 0xFF) << 8) | (b[pos + 3] & 0xFF);
            if (segment < 2) {
                return Optional.empty();
            }
            // SOF0..SOF15 trừ DHT (C4), JPG (C8), DAC (CC): precision (1), cao (2), rộng (2).
            boolean frame = marker >= 0xC0 && marker <= 0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC;
            if (frame) {
                if (pos + 9 > length) {
                    return Optional.empty();
                }
                return size(((b[pos + 7] & 0xFF) << 8) | (b[pos + 8] & 0xFF), ((b[pos + 5] & 0xFF) << 8) | (b[pos + 6] & 0xFF));
            }
            pos += 2 + segment;
        }
        return Optional.empty();
    }

    private static Optional<Size> webp(byte[] b, int length) {
        if (length < 30 || b[0] != 'R' || b[1] != 'I' || b[2] != 'F' || b[3] != 'F' || b[8] != 'W' || b[9] != 'E' || b[10] != 'B' || b[11] != 'P') {
            return Optional.empty();
        }
        if (b[12] == 'V' && b[13] == 'P' && b[14] == '8' && b[15] == ' ') {
            // Lossy: khung bắt đầu ở byte 20, mã bắt đầu 9D 01 2A ở byte 23, rồi rộng và cao 14 bit little-endian.
            if ((b[23] & 0xFF) != 0x9D || (b[24] & 0xFF) != 0x01 || (b[25] & 0xFF) != 0x2A) {
                return Optional.empty();
            }
            return size(le16(b, 26) & 0x3FFF, le16(b, 28) & 0x3FFF);
        }
        if (b[12] == 'V' && b[13] == 'P' && b[14] == '8' && b[15] == 'L') {
            // Lossless: chữ ký 0x2F ở byte 20, rồi (rộng - 1) 14 bit và (cao - 1) 14 bit.
            if ((b[20] & 0xFF) != 0x2F) {
                return Optional.empty();
            }
            long bits = le16(b, 21) | ((long) le16(b, 23) << 16);
            return size((int) (bits & 0x3FFF) + 1, (int) ((bits >> 14) & 0x3FFF) + 1);
        }
        if (b[12] == 'V' && b[13] == 'P' && b[14] == '8' && b[15] == 'X') {
            // Mở rộng: (rộng - 1) và (cao - 1) mỗi số 24 bit little-endian ở byte 24 và 27.
            return size(le24(b, 24) + 1, le24(b, 27) + 1);
        }
        return Optional.empty();
    }

    private static Optional<Size> size(long width, long height) {
        if (width <= 0 || height <= 0 || width > Integer.MAX_VALUE || height > Integer.MAX_VALUE) {
            return Optional.empty();
        }
        return Optional.of(new Size((int) width, (int) height));
    }

    private static long be32(byte[] b, int at) {
        return ((long) (b[at] & 0xFF) << 24) | ((b[at + 1] & 0xFF) << 16) | ((b[at + 2] & 0xFF) << 8) | (b[at + 3] & 0xFF);
    }

    private static int le16(byte[] b, int at) {
        return (b[at] & 0xFF) | ((b[at + 1] & 0xFF) << 8);
    }

    private static int le24(byte[] b, int at) {
        return le16(b, at) | ((b[at + 2] & 0xFF) << 16);
    }
}
