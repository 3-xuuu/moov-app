package com.moovpark.moovapp.arena.internal;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * Bộ câu của một trận. Toán nhanh do server sinh theo cấp độ (không cần soạn); các chủ đề khác lấy từ {@code arena_questions} rồi XÁO lựa chọn mỗi trận, nên vị trí
 * đáp án đúng khác nhau giữa các trận và không đoán được từ trận trước. Mọi câu là trắc nghiệm 4 lựa chọn.
 */
final class QuestionFactory {

    private QuestionFactory() {
    }

    /**
     * Câu của một bộ câu do Moov soạn, theo thứ tự soạn (xem V130): CHOICE có {@code correct} là chỉ số đáp án đúng; ORDER {@code options} là các mục theo thứ tự đúng; MATCH {@code options} là vế phải
     * ĐÚNG hàng với {@code lefts}; FILL {@code options} là kho từ mà {@code slots} từ đầu là đáp án theo thứ tự chỗ trống.
     */
    record Bank(String kind, String prompt, List<String> options, int correct, List<String> lefts, int slots) {
        Bank(String prompt, List<String> options, int correct) {
            this("CHOICE", prompt, options, correct, null, 1);
        }
    }

    /** Xáo một câu soạn sẵn và dò lại đáp án đúng ở dạng số nguyên của loại câu đó. */
    static LiveMatch.Question shuffled(Bank bank, Random random) {
        if (!"CHOICE".equals(bank.kind())) {
            return shuffledPool(bank, random);
        }
        List<Integer> order = new ArrayList<>(List.of(0, 1, 2, 3));
        Collections.shuffle(order, random);
        List<String> options = new ArrayList<>();
        int correct = -1;
        for (int position = 0; position < order.size(); position++) {
            options.add(bank.options().get(order.get(position)));
            if (order.get(position) == bank.correct()) {
                correct = position;
            }
        }
        return new LiveMatch.Question(bank.prompt(), List.copyOf(options), correct);
    }

    /**
     * ORDER, MATCH, FILL: xáo kho mục. Ô i (vị trí i của thứ tự, vế trái i, hay chỗ trống i) có đáp án đúng là mục gốc i; mã của nó trong kho đã xáo là vị trí nó rơi vào. Cả ba loại cùng một công thức.
     */
    private static LiveMatch.Question shuffledPool(Bank bank, Random random) {
        int n = bank.options().size();
        int slots = switch (bank.kind()) {
            case "FILL" -> bank.slots();
            default -> n;
        };
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            order.add(i);
        }
        Collections.shuffle(order, random);
        List<String> pool = new ArrayList<>(n);
        int[] digits = new int[slots];
        for (int position = 0; position < n; position++) {
            int original = order.get(position);
            pool.add(bank.options().get(original));
            if (original < slots) {
                digits[original] = position;
            }
        }
        return new LiveMatch.Question(bank.prompt(), List.copyOf(pool), AnswerCode.encode(digits, n), bank.kind(), bank.lefts() == null ? null : List.copyOf(bank.lefts()), slots);
    }

    /**
     * Toán nhanh. {@code level} từ 0 (dễ nhất) tới 3: 0 cộng trừ trong 20; 1 cộng trừ trong 100 và bảng nhân tới 5; 2 bảng nhân tới 10 và cộng trừ trong 1.000;
     * 3 nhân hai số lớn hơn, chia hết, cộng trừ trong 1.000. Lựa chọn gây nhiễu khác đáp án, khác nhau, không âm.
     */
    static List<LiveMatch.Question> math(int count, int level, Random random) {
        List<LiveMatch.Question> questions = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            questions.add(oneMath(Math.max(0, Math.min(3, level)), random));
        }
        return questions;
    }

    private static LiveMatch.Question oneMath(int level, Random random) {
        int kind = random.nextInt(level == 0 ? 2 : level == 3 ? 4 : 3);
        int a;
        int b;
        String prompt;
        int answer;
        switch (level) {
            case 0 -> {
                a = 1 + random.nextInt(19);
                b = 1 + random.nextInt(20 - a);
                if (kind == 0) {
                    prompt = a + " + " + b + " = ?";
                    answer = a + b;
                } else {
                    prompt = (a + b) + " − " + a + " = ?";
                    answer = b;
                }
            }
            case 1 -> {
                if (kind == 0) {
                    a = 10 + random.nextInt(60);
                    b = 1 + random.nextInt(100 - a);
                    prompt = a + " + " + b + " = ?";
                    answer = a + b;
                } else if (kind == 1) {
                    a = 20 + random.nextInt(80);
                    b = 1 + random.nextInt(a);
                    prompt = a + " − " + b + " = ?";
                    answer = a - b;
                } else {
                    a = 2 + random.nextInt(4);
                    b = 2 + random.nextInt(4);
                    prompt = a + " × " + b + " = ?";
                    answer = a * b;
                }
            }
            case 2 -> {
                if (kind == 0) {
                    a = 2 + random.nextInt(9);
                    b = 2 + random.nextInt(9);
                    prompt = a + " × " + b + " = ?";
                    answer = a * b;
                } else if (kind == 1) {
                    a = 100 + random.nextInt(800);
                    b = 1 + random.nextInt(1000 - a);
                    prompt = a + " + " + b + " = ?";
                    answer = a + b;
                } else {
                    a = 100 + random.nextInt(900);
                    b = 1 + random.nextInt(a);
                    prompt = a + " − " + b + " = ?";
                    answer = a - b;
                }
            }
            default -> {
                if (kind == 0) {
                    a = 6 + random.nextInt(7);
                    b = 6 + random.nextInt(7);
                    prompt = a + " × " + b + " = ?";
                    answer = a * b;
                } else if (kind == 1) {
                    a = 12 + random.nextInt(14);
                    b = 3 + random.nextInt(7);
                    prompt = a + " × " + b + " = ?";
                    answer = a * b;
                } else if (kind == 2) {
                    b = 2 + random.nextInt(9);
                    answer = 2 + random.nextInt(11);
                    prompt = (b * answer) + " ÷ " + b + " = ?";
                } else {
                    a = 300 + random.nextInt(600);
                    b = 1 + random.nextInt(1000 - a);
                    prompt = a + " + " + b + " = ?";
                    answer = a + b;
                }
            }
        }
        // Gây nhiễu: gần đáp án (lệch 1, 2, 10) hoặc lệch một chữ số, nên không loại được bằng cách nhìn độ dài.
        Set<Integer> options = new LinkedHashSet<>();
        options.add(answer);
        int[] offsets = {1, -1, 2, -2, 10, -10, 3, -3, 5, -5, 20, -20};
        List<Integer> shuffledOffsets = new ArrayList<>();
        for (int offset : offsets) {
            shuffledOffsets.add(offset);
        }
        Collections.shuffle(shuffledOffsets, random);
        for (int offset : shuffledOffsets) {
            if (options.size() == 4) {
                break;
            }
            if (answer + offset >= 0) {
                options.add(answer + offset);
            }
        }
        for (int extra = 1; options.size() < 4; extra++) {
            options.add(answer + 20 + extra);
        }
        List<Integer> ordered = new ArrayList<>(options);
        Collections.shuffle(ordered, random);
        List<String> texts = new ArrayList<>();
        for (int value : ordered) {
            texts.add(String.valueOf(value));
        }
        return new LiveMatch.Question(prompt, List.copyOf(texts), ordered.indexOf(answer));
    }
}
