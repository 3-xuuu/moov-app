package com.moovpark.moovapp.content.internal;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

class MediaSnifferTest {

    private static byte[] head(int... bytes) {
        byte[] out = new byte[MediaSniffer.HEAD_BYTES];
        for (int i = 0; i < bytes.length; i++) {
            out[i] = (byte) bytes[i];
        }
        return out;
    }

    private static byte[] ascii(String text) {
        return Arrays.copyOf(text.getBytes(StandardCharsets.ISO_8859_1), MediaSniffer.HEAD_BYTES);
    }

    private static String ext(byte[] head) {
        return MediaSniffer.detect(head, head.length).map(MediaSniffer.Detected::extension).orElse(null);
    }

    @Test
    void recognisesEachSupportedFormatByItsMagicBytes() {
        assertThat(ext(head(0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A))).isEqualTo("png");
        assertThat(ext(head(0xFF, 0xD8, 0xFF, 0xE0))).isEqualTo("jpg");
        assertThat(ext(ascii("RIFF\0\0\0\0WEBPVP8 "))).isEqualTo("webp");
        assertThat(ext(ascii("RIFF\0\0\0\0WAVEfmt "))).isEqualTo("wav");
        assertThat(ext(ascii("ID3\u0004\0\0\0\0\0\0"))).isEqualTo("mp3");
        assertThat(ext(head(0xFF, 0xFB, 0x90, 0x64))).isEqualTo("mp3");
        assertThat(ext(ascii("\0\0\0 ftypM4A \0\0\0\0"))).isEqualTo("m4a");
        assertThat(ext(ascii("\0\0\0 ftypmp42\0\0\0\0"))).isEqualTo("m4a");
    }

    @Test
    void anMp4IsAVideoOnlyWhenTheFileNameSaysSoAndAudioBrandsStayAudio() {
        byte[] mp4 = ascii("\0\0\0 ftypisom\0\0\0\0");
        assertThat(MediaSniffer.detect(mp4, mp4.length, "bai.mp4").orElseThrow().contentType()).isEqualTo("video/mp4");
        assertThat(MediaSniffer.detect(mp4, mp4.length, "ghi-am.m4a").orElseThrow().kind()).isEqualTo(MediaSniffer.AUDIO);
        byte[] audioBrand = ascii("\0\0\0 ftypM4A \0\0\0\0");
        assertThat(MediaSniffer.detect(audioBrand, audioBrand.length, "doi-duoi.mp4").orElseThrow().kind()).isEqualTo(MediaSniffer.AUDIO);
        byte[] webm = head(0x1A, 0x45, 0xDF, 0xA3);
        assertThat(MediaSniffer.detect(webm, webm.length, "bai.webm").orElseThrow().kind()).isEqualTo(MediaSniffer.VIDEO);
        byte[] text = ascii("<!DOCTYPE html><ht");
        assertThat(MediaSniffer.detect(text, text.length, "gia.mp4")).isEmpty();
    }

    @Test
    void reportsTheKindAndTheContentTypeUsedToServeTheFile() {
        MediaSniffer.Detected png = MediaSniffer.detect(head(0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A), 16).orElseThrow();
        MediaSniffer.Detected mp3 = MediaSniffer.detect(head(0xFF, 0xFB, 0x90, 0x64), 16).orElseThrow();

        assertThat(png.kind()).isEqualTo(MediaSniffer.IMAGE);
        assertThat(png.contentType()).isEqualTo("image/png");
        assertThat(mp3.kind()).isEqualTo(MediaSniffer.AUDIO);
        assertThat(mp3.contentType()).isEqualTo("audio/mpeg");
    }

    @Test
    void refusesEverythingElseEvenWhenTheNameWouldClaimOtherwise() {
        assertThat(ext(ascii("<svg xmlns=\"http://"))).isNull();
        assertThat(ext(ascii("<!DOCTYPE html><ht"))).isNull();
        assertThat(ext(ascii("%PDF-1.7\n"))).isNull();
        assertThat(ext(ascii("GIF89a"))).isNull();
        assertThat(ext(ascii("OggS"))).isNull();
        assertThat(ext(ascii("\0\0\0 ftypheic\0\0\0\0"))).isNull();
        assertThat(ext(ascii("\0\0\0 ftypavif\0\0\0\0"))).isNull();
        assertThat(ext(ascii("RIFF\0\0\0\0AVI LIST"))).isNull();
        assertThat(ext(new byte[MediaSniffer.HEAD_BYTES])).isNull();
        assertThat(MediaSniffer.detect(new byte[0], 0)).isEmpty();
    }

    @Test
    void aTruncatedHeaderIsNotMistakenForAFormat() {
        assertThat(MediaSniffer.detect(head(0x89, 'P', 'N'), 3)).isEmpty();
        assertThat(MediaSniffer.detect(head(0xFF, 0xD8), 2)).isEmpty();
        assertThat(MediaSniffer.detect(ascii("RIFF\0\0\0\0WEBP"), 8)).isEmpty();
    }

    @Test
    void forbiddenMp3FrameHeadersAreRefused() {
        // Version "01" và layer "00" là giá trị cấm trong khung MP3: không phải MP3.
        assertThat(ext(head(0xFF, 0xE8, 0x90, 0x64))).isNull();
        assertThat(ext(head(0xFF, 0xE0, 0x90, 0x64))).isNull();
    }
}
