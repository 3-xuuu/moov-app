package com.moovpark.moovapp.arena.internal;

/**
 * Câu trả lời của mọi loại câu Đấu trường là MỘT số nguyên. Loại nhiều ô (ORDER, MATCH, FILL) gộp mã mục của từng ô thành một số theo cơ số n (n là số mục trong kho):
 * {@code answer = d0 + d1*n + d2*n^2 + ...}, ô 0 là chữ số thấp nhất. Nhờ vậy engine trận, bảng điểm, lưu trữ và luồng SSE giữ nguyên đường đi của trắc nghiệm.
 * Không gian tối đa là 5^5 = 3.125 (ORDER 5 mục); {@link #MAX_ANSWER} là trần chung cho kiểm tra đầu vào ở controller (server vẫn kiểm theo từng câu).
 */
final class AnswerCode {

    static final int MAX_ANSWER = 10_000;

    private AnswerCode() {
    }

    /** Số câu trả lời có thể có: n mũ slots. */
    static int space(int n, int slots) {
        if (slots <= 1) {
            return n;
        }
        long out = 1;
        for (int i = 0; i < slots; i++) {
            out *= n;
        }
        return (int) Math.min(out, Integer.MAX_VALUE);
    }

    static int encode(int[] digits, int n) {
        int out = 0;
        int weight = 1;
        for (int digit : digits) {
            out += digit * weight;
            weight *= n;
        }
        return out;
    }

    /** Ngược của {@link #encode}: mã mục của từng ô. */
    static int[] decode(int answer, int n, int slots) {
        int[] digits = new int[slots];
        int rest = answer;
        for (int i = 0; i < slots; i++) {
            digits[i] = rest % n;
            rest /= n;
        }
        return digits;
    }
}
