package com.moovpark.moovapp.ai.internal;

import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Kiểm tra file giọng nói của lượt chấm phát âm. Loại file nhận từ NỘI DUNG (chữ ký đầu file), không tin tên file hay Content-Type client gửi: webm/opus
 * (Matroska), m4a (ISO base media, "ftyp") và wav ("RIFF...WAVE"). Giọng nói của trẻ không bao giờ được lưu: file chỉ nằm trong bộ nhớ đến khi gửi cho AI.
 *
 * <p>Độ dài: wav đọc được chính xác từ header; webm và m4a không đọc được nếu không giải mã, nên với hai loại này server dựa vào trần dung lượng (1MB cho
 * câu ngắn, 2MB cho đoạn dài) và {@code durationMs} app đo (chỉ để từ chối sớm, không tin tuyệt đối). Engine AI có thêm giới hạn của nó.</p>
 */
final class AudioFiles {

    /** @param contentType loại đã nhận diện, gửi nguyên cho AI */
    record Audio(byte[] bytes, String contentType) {
    }

    private AudioFiles() {
    }

    /**
     * @param clientDurationMs độ dài app đo, null nếu không gửi
     * @throws ApiException 400 {@code AUDIO_INVALID} rỗng hoặc không phải wav, webm, m4a; 413 {@code AUDIO_TOO_LARGE}; 400 {@code AUDIO_TOO_LONG}
     */
    static Audio read(MultipartFile file, int maxBytes, int maxSeconds, Integer clientDurationMs) {
        if (file.isEmpty()) {
            throw invalid("Không có âm thanh.");
        }
        if (file.getSize() > maxBytes) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "AUDIO_TOO_LARGE", "File giọng nói quá lớn (tối đa " + maxBytes / 1024 + " KB).");
        }
        if (clientDurationMs != null && (clientDurationMs < 0 || clientDurationMs > maxSeconds * 1000L)) {
            throw tooLong(maxSeconds);
        }
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        String type = sniff(bytes);
        if (type == null) {
            throw invalid("File không phải âm thanh webm, m4a hoặc wav.");
        }
        if ("audio/wav".equals(type)) {
            double seconds = wavSeconds(bytes);
            if (seconds < 0) {
                throw invalid("File wav hỏng.");
            }
            if (seconds > maxSeconds) {
                throw tooLong(maxSeconds);
            }
        }
        return new Audio(bytes, type);
    }

    /** @return loại âm thanh theo chữ ký đầu file, null nếu không nhận ra */
    static String sniff(byte[] b) {
        if (b.length >= 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F' && b[8] == 'W' && b[9] == 'A' && b[10] == 'V' && b[11] == 'E') {
            return "audio/wav";
        }
        if (b.length >= 4 && (b[0] & 0xFF) == 0x1A && (b[1] & 0xFF) == 0x45 && (b[2] & 0xFF) == 0xDF && (b[3] & 0xFF) == 0xA3) {
            return "audio/webm";
        }
        if (b.length >= 12 && b[4] == 'f' && b[5] == 't' && b[6] == 'y' && b[7] == 'p') {
            return "audio/mp4";
        }
        return null;
    }

    /** Độ dài wav (giây) từ chunk {@code fmt } và {@code data}; âm nếu header hỏng. Chunk {@code data} dài hơn phần còn lại (ghi luồng) thì lấy phần còn lại. */
    static double wavSeconds(byte[] b) {
        ByteBuffer buf = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN);
        int pos = 12;
        long byteRate = 0;
        while (pos + 8 <= b.length) {
            String id = new String(b, pos, 4, java.nio.charset.StandardCharsets.US_ASCII);
            long size = buf.getInt(pos + 4) & 0xFFFFFFFFL;
            int body = pos + 8;
            if ("fmt ".equals(id) && size >= 16 && body + 16 <= b.length) {
                byteRate = buf.getInt(body + 8) & 0xFFFFFFFFL;
            } else if ("data".equals(id)) {
                long data = Math.min(size, b.length - body);
                return byteRate > 0 ? (double) data / byteRate : -1;
            }
            long next = body + size + (size & 1);
            if (next > b.length) {
                break;
            }
            pos = (int) next;
        }
        return -1;
    }

    private static ApiException invalid(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, "AUDIO_INVALID", message);
    }

    private static ApiException tooLong(int maxSeconds) {
        return new ApiException(HttpStatus.BAD_REQUEST, "AUDIO_TOO_LONG", "Giọng nói quá dài (tối đa " + maxSeconds + " giây).");
    }
}
