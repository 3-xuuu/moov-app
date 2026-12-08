package com.moovpark.moovapp.content.internal;

import java.util.Optional;

/**
 * Nhận diện ảnh và audio từ vài byte đầu của file. KHÔNG tin MIME hay đuôi tên file do client gửi: file là thứ giáo viên
 * (hoặc ai đăng ký được trung tâm) đưa lên, rồi học sinh nhận lại, nên loại phát lại (Content-Type) và đuôi trong key do
 * server đặt theo kết quả ở đây. SVG, HTML, PDF... không nằm trong danh sách nên không bao giờ nhận (SVG chạy được script).
 *
 * <p>Chỉ nhận định dạng iOS Safari phát được (plan mục 4.10, mục Audio): PNG, JPEG, WebP; MP3, M4A, WAV. OGG bị bỏ vì iOS
 * không phát.</p>
 */
final class MediaSniffer {

    /** Số byte đầu cần đọc để nhận diện mọi định dạng ở dưới. */
    static final int HEAD_BYTES = 16;

    static final String IMAGE = "IMAGE";
    static final String AUDIO = "AUDIO";
    /** Dự án Sân khấu Khối (.sb3): KHÔNG nhận diện từ byte đầu ({@link #detect}), chỉ vào qua {@code MediaService.uploadProject} sau {@code Sb3Inspector}. */
    static final String PROJECT = "PROJECT";
    /** Dự án Sân khấu Bé (file "moov-jr v1", {@code .json}): như {@link #PROJECT}, chỉ vào qua {@code MediaService.uploadJrProject} sau {@code JrInspector}. */
    static final String JR_PROJECT = "JR_PROJECT";

    /** @param extension đuôi dùng trong storage key, luôn chữ thường */
    record Detected(String kind, String contentType, String extension) {
    }

    private static final Detected PNG = new Detected(IMAGE, "image/png", "png");
    private static final Detected JPEG = new Detected(IMAGE, "image/jpeg", "jpg");
    private static final Detected WEBP = new Detected(IMAGE, "image/webp", "webp");
    private static final Detected MP3 = new Detected(AUDIO, "audio/mpeg", "mp3");
    private static final Detected M4A = new Detected(AUDIO, "audio/mp4", "m4a");
    private static final Detected WAV = new Detected(AUDIO, "audio/wav", "wav");

    private MediaSniffer() {
    }

    static Optional<Detected> detect(byte[] head, int length) {
        if (startsWith(head, length, 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A)) {
            return Optional.of(PNG);
        }
        if (startsWith(head, length, 0xFF, 0xD8, 0xFF)) {
            return Optional.of(JPEG);
        }
        if (startsWith(head, length, 'R', 'I', 'F', 'F') && length >= 12) {
            if (at(head, 8, 'W', 'E', 'B', 'P')) {
                return Optional.of(WEBP);
            }
            if (at(head, 8, 'W', 'A', 'V', 'E')) {
                return Optional.of(WAV);
            }
            return Optional.empty();
        }
        if (startsWith(head, length, 'I', 'D', '3') || isMp3Frame(head, length)) {
            return Optional.of(MP3);
        }
        // Hộp "ftyp" ở byte 4. Chỉ nhận nhãn của audio/MP4 thông dụng; "heic", "avif"... (ảnh) bị loại.
        if (length >= 12 && at(head, 4, 'f', 't', 'y', 'p') && isAudioBrand(head)) {
            return Optional.of(M4A);
        }
        return Optional.empty();
    }

    /** Khung MP3 bắt đầu bằng 11 bit 1, rồi phiên bản khác "cấm" (01) và lớp khác "cấm" (00). */
    private static boolean isMp3Frame(byte[] head, int length) {
        if (length < 2) {
            return false;
        }
        int b0 = head[0] & 0xFF;
        int b1 = head[1] & 0xFF;
        return b0 == 0xFF && (b1 & 0xE0) == 0xE0 && ((b1 >> 3) & 0x03) != 0x01 && ((b1 >> 1) & 0x03) != 0x00;
    }

    private static boolean isAudioBrand(byte[] head) {
        String brand = new String(head, 8, 4, java.nio.charset.StandardCharsets.US_ASCII);
        return brand.equals("M4A ") || brand.equals("M4B ") || brand.equals("mp42") || brand.equals("isom") || brand.equals("iso2");
    }

    private static boolean startsWith(byte[] head, int length, int... expected) {
        return length >= expected.length && at(head, 0, expected);
    }

    private static boolean at(byte[] head, int offset, int... expected) {
        for (int i = 0; i < expected.length; i++) {
            if ((head[offset + i] & 0xFF) != expected[i]) {
                return false;
            }
        }
        return true;
    }
}
