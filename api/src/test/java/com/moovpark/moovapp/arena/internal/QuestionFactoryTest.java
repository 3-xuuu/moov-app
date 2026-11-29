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
