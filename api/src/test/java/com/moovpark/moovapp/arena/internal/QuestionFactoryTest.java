package com.moovpark.moovapp.arena.internal;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

/** Bộ câu của trận: Toán nhanh sinh đúng đáp số, lựa chọn khác nhau, và câu soạn sẵn được xáo mà vẫn giữ đáp án đúng. */
class QuestionFactoryTest {

    @Test
    void everyGeneratedMathQuestionHasFourDistinctNonNegativeOptionsAndTheCorrectAnswerAtTheRecordedIndex() {
        Random random = new Random(42);
        for (int level = 0; level <= 3; level++) {
            for (LiveMatch.Question question : QuestionFactory.math(300, level, random)) {
                assertThat(question.options()).hasSize(4);
                assertThat(new HashSet<>(question.options())).hasSize(4);
                assertThat(question.options()).allSatisfy(option -> assertThat(Integer.parseInt(option)).isGreaterThanOrEqualTo(0));
                assertThat(question.correct()).isBetween(0, 3);
                assertThat(Integer.parseInt(question.options().get(question.correct()))).as(question.prompt()).isEqualTo(evaluate(question.prompt()));
            }
        }
    }

    /** Từ đáp án đúng đã mã hoá, đọc lại từng ô: mục mà ô i chọn phải là mục gốc thứ i. */
    private static List<String> chosenBy(LiveMatch.Question question) {
        int[] digits = AnswerCode.decode(question.correct(), question.options().size(), question.slots());
        List<String> chosen = new java.util.ArrayList<>();
        for (int digit : digits) {
            chosen.add(question.options().get(digit));
        }
        return chosen;
    }

    @Test
    void orderMatchAndFillQuestionsAreShuffledButTheEncodedAnswerStillPointsAtTheRightItems() {
        QuestionFactory.Bank order = new QuestionFactory.Bank("ORDER", "Xếp lại", List.of("một", "hai", "ba", "bốn"), 0, null, 1);
        QuestionFactory.Bank match = new QuestionFactory.Bank("MATCH", "Nối", List.of("R1", "R2", "R3"), 0, List.of("L1", "L2", "L3"), 1);
        QuestionFactory.Bank fill = new QuestionFactory.Bank("FILL", "A ___ B ___ C", List.of("đúng-1", "đúng-2", "nhiễu-1", "nhiễu-2"), 0, null, 2);
        Random random = new Random(5);
        HashSet<List<String>> orders = new HashSet<>();
        for (int i = 0; i < 100; i++) {
            LiveMatch.Question q = QuestionFactory.shuffled(order, random);
            assertThat(q.kind()).isEqualTo("ORDER");
            assertThat(q.slots()).isEqualTo(4);
            assertThat(chosenBy(q)).containsExactly("một", "hai", "ba", "bốn");
            assertThat(q.answerSpace()).isEqualTo(256);
            assertThat(q.correct()).isBetween(0, 255);
            orders.add(q.options());

            LiveMatch.Question m = QuestionFactory.shuffled(match, random);
            assertThat(m.lefts()).containsExactly("L1", "L2", "L3");
            assertThat(chosenBy(m)).containsExactly("R1", "R2", "R3");
            assertThat(m.options()).containsExactlyInAnyOrder("R1", "R2", "R3");

            LiveMatch.Question f = QuestionFactory.shuffled(fill, random);
            assertThat(f.slots()).isEqualTo(2);
            assertThat(f.options()).containsExactlyInAnyOrder("đúng-1", "đúng-2", "nhiễu-1", "nhiễu-2");
            assertThat(chosenBy(f)).containsExactly("đúng-1", "đúng-2");
            assertThat(f.answerSpace()).isEqualTo(16);
        }
        assertThat(orders.size()).isGreaterThan(5);
        assertThat(AnswerCode.decode(AnswerCode.encode(new int[]{2, 0, 3}, 4), 4, 3)).containsExactly(2, 0, 3);
    }

    @Test
    void harderLevelsUseBiggerNumbers() {
        Random random = new Random(7);
        int easyMax = QuestionFactory.math(200, 0, random).stream().mapToInt(q -> Integer.parseInt(q.options().get(q.correct()))).max().orElseThrow();
        int hardMax = QuestionFactory.math(200, 3, random).stream().mapToInt(q -> Integer.parseInt(q.options().get(q.correct()))).max().orElseThrow();
        assertThat(easyMax).isLessThanOrEqualTo(20);
        assertThat(hardMax).isGreaterThan(200);
    }

    @Test
    void shufflingKeepsTheCorrectOptionAndMovesItAroundAcrossMatches() {
        QuestionFactory.Bank bank = new QuestionFactory.Bank("Chọn", List.of("sai-1", "ĐÚNG", "sai-2", "sai-3"), 1);
        Random random = new Random(1);
        HashSet<Integer> positions = new HashSet<>();
        for (int i = 0; i < 100; i++) {
            LiveMatch.Question question = QuestionFactory.shuffled(bank, random);
            assertThat(question.options()).containsExactlyInAnyOrder("sai-1", "ĐÚNG", "sai-2", "sai-3");
            assertThat(question.options().get(question.correct())).isEqualTo("ĐÚNG");
            positions.add(question.correct());
        }
        assertThat(positions).containsExactlyInAnyOrder(0, 1, 2, 3);
    }

    /** Tính lại đáp số từ chính câu hỏi (dạng "a + b = ?", "a − b", "a × b", "a ÷ b"), để test không tin vào bộ sinh. */
    private static int evaluate(String prompt) {
        String[] parts = prompt.replace(" = ?", "").split(" ");
        int a = Integer.parseInt(parts[0]);
        int b = Integer.parseInt(parts[2]);
        return switch (parts[1]) {
            case "+" -> a + b;
            case "−" -> a - b;
            case "×" -> a * b;
            case "÷" -> a / b;
            default -> throw new IllegalArgumentException(prompt);
        };
    }
}
