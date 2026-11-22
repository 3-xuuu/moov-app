package com.moovpark.moovapp.ai.internal;

import com.moovpark.moovapp.shared.error.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** File giọng nói của lượt chấm phát âm: loại nhận từ nội dung, trần dung lượng và độ dài (B18). */
class AudioFilesTest {

    private static byte[] wav(int dataBytes, int byteRate) {
        ByteBuffer b = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN);
        b.put("RIFF".getBytes()).putInt(36 + dataBytes).put("WAVE".getBytes()).put("fmt ".getBytes()).putInt(16).putShort((short) 1).putShort((short) 1).putInt(8_000)
                .putInt(byteRate).putShort((short) 2).putShort((short) 16).put("data".getBytes()).putInt(dataBytes);
        return b.array();
    }

    private static MockMultipartFile file(byte[] bytes) {
        return new MockMultipartFile("audio", "x.bin", "application/octet-stream", bytes);
    }

    private static void assertCode(Runnable action, String code) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo(code));
    }

    @Test
    void theTypeComesFromTheContentNotFromTheNameOrDeclaredType() {
        assertThat(AudioFiles.sniff(wav(100, 16_000))).isEqualTo("audio/wav");
        assertThat(AudioFiles.sniff(new byte[]{0x1A, 0x45, (byte) 0xDF, (byte) 0xA3, 1, 2, 3, 4})).isEqualTo("audio/webm");
        assertThat(AudioFiles.sniff(new byte[]{0, 0, 0, 0x20, 'f', 't', 'y', 'p', 'M', '4', 'A', ' '})).isEqualTo("audio/mp4");
        assertThat(AudioFiles.sniff("<html><script>alert(1)</script></html>".getBytes())).isNull();
        assertThat(AudioFiles.sniff(new byte[]{1, 2})).isNull();
        // Đuôi .wav, Content-Type audio/wav nhưng nội dung là chữ: bị từ chối.
        assertCode(() -> AudioFiles.read(new MockMultipartFile("audio", "a.wav", "audio/wav", "hello".getBytes()), 1_000, 15, null), "AUDIO_INVALID");
    }

    @Test
    void wavLengthIsReadFromTheHeader() {
        assertThat(AudioFiles.wavSeconds(withData(wav(0, 16_000), 32_000))).isEqualTo(2.0);
        assertThat(AudioFiles.wavSeconds(withData(wav(0, 16_000), 8_000))).isEqualTo(0.5);
        // Header ghi luồng: kích thước data là 0xFFFFFFFF thì lấy phần còn lại của file.
        byte[] streaming = withData(wav(0, 16_000), 16_000);
        ByteBuffer.wrap(streaming).order(ByteOrder.LITTLE_ENDIAN).putInt(40, -1);
        assertThat(AudioFiles.wavSeconds(streaming)).isEqualTo(1.0);
        // Hỏng: byteRate 0, hoặc cụt giữa chunk.
        assertThat(AudioFiles.wavSeconds(withData(wav(0, 0), 100))).isNegative();
        assertThat(AudioFiles.wavSeconds(java.util.Arrays.copyOf(wav(0, 16_000), 30))).isNegative();
    }

    @Test
    void sizeLengthAndEmptinessAreChecked() {
        byte[] twoSeconds = withData(wav(0, 16_000), 32_000);
        assertThat(AudioFiles.read(file(twoSeconds), 100_000, 15, 1_500).contentType()).isEqualTo("audio/wav");
        assertCode(() -> AudioFiles.read(file(twoSeconds), 1_000, 15, null), "AUDIO_TOO_LARGE");
        assertCode(() -> AudioFiles.read(file(twoSeconds), 100_000, 1, null), "AUDIO_TOO_LONG");
        assertCode(() -> AudioFiles.read(file(twoSeconds), 100_000, 15, 15_001), "AUDIO_TOO_LONG");
        assertCode(() -> AudioFiles.read(file(twoSeconds), 100_000, 15, -1), "AUDIO_TOO_LONG");
        assertCode(() -> AudioFiles.read(file(new byte[0]), 100_000, 15, null), "AUDIO_INVALID");
    }

    private static byte[] withData(byte[] header, int dataBytes) {
        byte[] out = java.util.Arrays.copyOf(header, header.length + dataBytes);
        ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN).putInt(40, dataBytes);
        return out;
    }
}
