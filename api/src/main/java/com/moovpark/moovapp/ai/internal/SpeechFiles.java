package com.moovpark.moovapp.ai.internal;

/**
 * Nhận loại audio TTS từ NỘI DUNG file (chữ ký đầu file), không tin Content-Type của ai-service: wav ("RIFF...WAVE"), mp3 (thẻ ID3 hay khung MPEG) và m4a ("ftyp"). Ogg không nhận vì iOS không phát
 * (cùng luật với audio đọc to của K8). Hàm thuần.
 */
final class SpeechFiles {

    private SpeechFiles() {
    }

    /** @return {@code audio/wav}, {@code audio/mpeg}, {@code audio/mp4}, hoặc null nếu không nhận ra */
    static String sniff(byte[] b) {
        if (b == null) {
            return null;
        }
        if (b.length >= 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F' && b[8] == 'W' && b[9] == 'A' && b[10] == 'V' && b[11] == 'E') {
            return "audio/wav";
        }
        if (b.length >= 12 && b[4] == 'f' && b[5] == 't' && b[6] == 'y' && b[7] == 'p') {
            return "audio/mp4";
        }
        if (b.length >= 3 && b[0] == 'I' && b[1] == 'D' && b[2] == '3') {
            return "audio/mpeg";
        }
        // Khung MPEG audio: 11 bit đồng bộ (0xFFE), phiên bản không phải "dự trữ" (bit 19-20 = 01) và lớp không phải "dự trữ" (bit 17-18 = 00).
        if (b.length >= 4 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xE0) == 0xE0 && (b[1] & 0x18) != 0x08 && (b[1] & 0x06) != 0x00) {
            return "audio/mpeg";
        }
        return null;
    }
}
