package com.moovpark.moovapp.testsupport;

/**
 * Ảnh giả cho test upload. Server chỉ đọc PHẦN ĐẦU file (nhận diện loại và đọc kích thước, không giải mã), nên chữ ký cộng khối
 * kích thước là đủ: ảnh tối thiểu không có dữ liệu điểm ảnh.
 */
public final class TestImages {

    private TestImages() {
    }

    /** Chữ ký PNG + đoạn IHDR với rộng và cao đã cho (33 byte). CRC để 0: server không kiểm. */
    public static byte[] png(long width, long height) {
        byte[] out = new byte[33];
        byte[] signature = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};
        System.arraycopy(signature, 0, out, 0, 8);
        out[11] = 13; // độ dài đoạn IHDR
        out[12] = 'I';
        out[13] = 'H';
        out[14] = 'D';
        out[15] = 'R';
        putBe32(out, 16, width);
        putBe32(out, 20, height);
        out[24] = 8; // độ sâu bit
        out[25] = 2; // kiểu màu RGB
        return out;
    }

    /** JPEG với một đoạn APP0 rồi đoạn SOF0 mang kích thước (đủ để đọc kích thước). */
    public static byte[] jpeg(int width, int height) {
        byte[] app0 = {(byte) 0xFF, (byte) 0xE0, 0, 16, 'J', 'F', 'I', 'F', 0, 1, 1, 0, 0, 1, 0, 1, 0, 0};
        byte[] sof = {(byte) 0xFF, (byte) 0xC0, 0, 11, 8, (byte) (height >> 8), (byte) height, (byte) (width >> 8), (byte) width, 1, 1, 0x11, 0};
        byte[] out = new byte[2 + app0.length + sof.length];
        out[0] = (byte) 0xFF;
        out[1] = (byte) 0xD8;
        System.arraycopy(app0, 0, out, 2, app0.length);
        System.arraycopy(sof, 0, out, 2 + app0.length, sof.length);
        return out;
    }

    /** WebP lossy ("VP8 ") với kích thước đã cho. */
    public static byte[] webpLossy(int width, int height) {
        byte[] out = new byte[30];
        System.arraycopy(new byte[] {'R', 'I', 'F', 'F', 22, 0, 0, 0, 'W', 'E', 'B', 'P', 'V', 'P', '8', ' ', 10, 0, 0, 0, 0, 0, 0, (byte) 0x9D, 0x01, 0x2A}, 0, out, 0, 26);
        out[26] = (byte) width;
        out[27] = (byte) (width >> 8);
        out[28] = (byte) height;
        out[29] = (byte) (height >> 8);
        return out;
    }

    /** WebP lossless ("VP8L"): (rộng - 1) và (cao - 1) mỗi số 14 bit. */
    public static byte[] webpLossless(int width, int height) {
        byte[] out = new byte[30];
        System.arraycopy(new byte[] {'R', 'I', 'F', 'F', 22, 0, 0, 0, 'W', 'E', 'B', 'P', 'V', 'P', '8', 'L', 5, 0, 0, 0, 0x2F}, 0, out, 0, 21);
        long bits = ((long) (width - 1) & 0x3FFF) | (((long) (height - 1) & 0x3FFF) << 14);
        for (int i = 0; i < 4; i++) {
            out[21 + i] = (byte) (bits >> (8 * i));
        }
        return out;
    }

    /** WebP mở rộng ("VP8X"): (rộng - 1) và (cao - 1) mỗi số 24 bit little-endian. */
    public static byte[] webpExtended(int width, int height) {
        byte[] out = new byte[30];
        System.arraycopy(new byte[] {'R', 'I', 'F', 'F', 22, 0, 0, 0, 'W', 'E', 'B', 'P', 'V', 'P', '8', 'X', 10, 0, 0, 0}, 0, out, 0, 20);
        for (int i = 0; i < 3; i++) {
            out[24 + i] = (byte) ((width - 1) >> (8 * i));
            out[27 + i] = (byte) ((height - 1) >> (8 * i));
        }
        return out;
    }

    private static void putBe32(byte[] out, int at, long value) {
        out[at] = (byte) (value >> 24);
        out[at + 1] = (byte) (value >> 16);
        out[at + 2] = (byte) (value >> 8);
        out[at + 3] = (byte) value;
    }
}
