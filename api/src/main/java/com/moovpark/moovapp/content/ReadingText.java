package com.moovpark.moovapp.content;

import java.util.regex.Pattern;

/**
 * Chữ của một câu đọc to (bài {@code SPEAKING}). Máy chấm phát âm chia hai cỡ (hợp đồng AI 4.2, moov-ai-be#13): câu ngắn, và đoạn dài khi chữ trên 200 ký tự HOẶC trên
 * 60 từ. Đoạn dài được ghi âm lâu hơn và chấm lâu hơn. Luật đếm phải khớp {@code isLongReading} của ai-service và {@code web/src/features/activities/speaking/reading.ts}.
 */
public final class ReadingText {

    public static final int MAX_CHARS = 1_000;
    public static final int MAX_WORDS = 150;
    private static final int SHORT_CHARS = 200;
    private static final int SHORT_WORDS = 60;
    private static final Pattern WORD = Pattern.compile("\\p{L}+(?:['\u2019]\\p{L}+)*");

    private ReadingText() {
    }

    public static int words(String text) {
        return (int) WORD.matcher(text).results().count();
    }

    public static boolean isLong(String text) {
        return text.codePointCount(0, text.length()) > SHORT_CHARS || words(text) > SHORT_WORDS;
    }
}
