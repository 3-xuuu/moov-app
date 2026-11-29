package com.moovpark.moovapp.arena.internal;

import java.util.Arrays;
import java.util.Comparator;

/** Xếp hạng và điểm hạng của một trận đã xong. Hàm thuần: không đụng DB hay đồng hồ. */
final class Scoring {

    private Scoring() {
    }

    /**
     * Hạng của từng em (1 là nhất) theo điểm trận, tính theo THỨ TỰ Ở ĐẦU VÀO. Hai em bằng điểm cùng hạng (hạng tốt nhất của nhóm bằng điểm): 10, 10, 5 là 1, 1, 3.
     */
    static int[] placements(int[] scores) {
        Integer[] order = order(scores);
        int[] placement = new int[scores.length];
        for (int position = 0; position < order.length; position++) {
            int index = order[position];
            placement[index] = position > 0 && scores[order[position - 1]] == scores[index] ? placement[order[position - 1]] : position + 1;
        }
        return placement;
    }

    /**
     * Điểm hạng cộng hoặc trừ cho từng em (theo thứ tự ở đầu vào). {@code table[i]} là phần của hạng thứ i + 1. Các em bằng điểm chia đều phần của các hạng chúng
     * chiếm, làm tròn về 0: hai em hoà trong trận 2 em nhận (table[0] + table[1]) / 2 mỗi người.
     */
    static int[] ratingDeltas(int[] scores, int[] table) {
        if (table.length != scores.length) {
            throw new IllegalArgumentException("Bảng điểm hạng có " + table.length + " mục cho " + scores.length + " em.");
        }
        Integer[] order = order(scores);
        int[] delta = new int[scores.length];
        int start = 0;
        while (start < order.length) {
            int end = start + 1;
            while (end < order.length && scores[order[end]] == scores[order[start]]) {
                end++;
            }
            int sum = 0;
            for (int position = start; position < end; position++) {
                sum += table[position];
            }
            int share = sum / (end - start);
            for (int position = start; position < end; position++) {
                delta[order[position]] = share;
            }
            start = end;
        }
        return delta;
    }

    /** Kết quả của một em: hạng nhất duy nhất là WIN, hạng nhất chung với em khác là DRAW, còn lại là LOSS. */
    static String result(int placement, int[] placements) {
        if (placement != 1) {
            return "LOSS";
        }
        int firsts = (int) Arrays.stream(placements).filter(p -> p == 1).count();
        return firsts == 1 ? "WIN" : "DRAW";
    }

    /** Chỉ số theo điểm giảm dần; bằng điểm giữ thứ tự ở đầu vào (sắp xếp ổn định). */
    private static Integer[] order(int[] scores) {
        Integer[] order = new Integer[scores.length];
        for (int i = 0; i < order.length; i++) {
            order[i] = i;
        }
        Arrays.sort(order, Comparator.comparingInt((Integer i) -> scores[i]).reversed());
        return order;
    }
}
