package com.moovpark.moovapp.code.internal;

import java.security.SecureRandom;

/**
 * Định dạng mã kích hoạt (plan mục 4.7): 16 ký tự từ bảng 32 ký tự bỏ 0, 1, I, O (dễ nhầm khi đọc trên thẻ in),
 * tức 80 bit ngẫu nhiên từ SecureRandom. Lưu dạng liền, hiển thị {@code XXXX-XXXX-XXXX-XXXX}.
 */
final class CodeFormat {

    static final String ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ";
    static final int LENGTH = 16;

    private static final SecureRandom RANDOM = new SecureRandom();

    private CodeFormat() {
    }

    static String generate() {
        char[] chars = new char[LENGTH];
        for (int i = 0; i < LENGTH; i++) {
            // 32 ký tự = đúng 5 bit: nextInt(32) không lệch phân bố.
            chars[i] = ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length()));
        }
        return new String(chars);
    }

    /** {@code ABCD2345EFGH6789} thành {@code ABCD-2345-EFGH-6789}. */
    static String display(String code) {
        return code.substring(0, 4) + "-" + code.substring(4, 8) + "-" + code.substring(8, 12) + "-" + code.substring(12);
    }
}
