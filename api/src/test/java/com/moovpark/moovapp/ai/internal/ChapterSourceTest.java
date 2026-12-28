package com.moovpark.moovapp.ai.internal;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import org.junit.jupiter.api.Test;

import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/** Chữ nguồn của bài kiểm tra cuối chương: mọi bài học trong chương đều phải tới được AI, không chỉ đoạn đầu của chương. */
class ChapterSourceTest {

    private static String lesson(int n) {
        return IntStream.range(0, 20_000).mapToObj(i -> "L%d-%04d".formatted(n, i)).collect(Collectors.joining(" "));
    }

    private static ArrayNode lessons(String... parts) {
        ArrayNode lessons = JsonNodeFactory.instance.arrayNode();
        int start = 0;
        for (String part : parts) {
            lessons.addObject().put("module", 0).putObject("source_range").put("start", start).put("end", start + part.length());
            start += part.length();
        }
        lessons.addObject().put("module", 0).put("exam", true);
        return lessons;
    }

    @Test
    void keepsTheWholeChapterAboveTheOldLimit() {
        String source = "a".repeat(27_180);
        assertThat(CourseJobRunner.chapterSource(source, lessons(source), 0, 1, 0, 1)).isEqualTo(source);
    }

    @Test
    void everyLessonGetsAShareAndTheQuestionsTogetherReadTheWholeChapter() {
        String first = lesson(1);
        String second = lesson(2);
        String source = first + second;
        StringBuilder read = new StringBuilder();
        for (int turn = 0; turn < 4; turn++) {
            String part = CourseJobRunner.chapterSource(source, lessons(first, second), 0, 2, turn, 4);
            assertThat(part).hasSizeLessThanOrEqualTo(CourseJobRunner.CHAPTER_SOURCE_MAX + 400).contains("L1-", "L2-").startsWith("L1-");
            read.append(part).append(' ');
        }
        assertThat(read.toString()).contains("L1-0000", "L1-0999", "L1-1999", "L2-0000", "L2-0999", "L2-1999");
        assertThat(IntStream.range(0, 2_000).allMatch(i -> read.indexOf("L1-%04d".formatted(i)) >= 0 && read.indexOf("L2-%04d".formatted(i)) >= 0)).isTrue();
    }

    @Test
    void lessonsWithoutARangeShareOneCopyOfAShortSourceInsteadOfEightSlicesOfItsStart() {
        String source = lesson(1).substring(0, 10_000).strip();
        ArrayNode lessons = JsonNodeFactory.instance.arrayNode();
        for (int i = 0; i < 8; i++) {
            lessons.addObject().put("module", 0);
        }
        // Nguồn quá ngắn để chia 8 phần: mỗi bài nhận cả nguồn (segment). Gửi một bản, trọn vẹn, chứ không phải 8 mẩu đầu giống nhau.
        assertThat(CourseJobRunner.chapterSource(source, lessons, 0, 8, 0, 1)).isEqualTo(source);
    }

    @Test
    void aShortChapterIsSentWholeToEveryQuestion() {
        ArrayNode lessons = lessons("Cats like milk. ", "Dogs like bones.");
        assertThat(CourseJobRunner.chapterSource("Cats like milk. Dogs like bones.", lessons, 0, 2, 2, 3)).isEqualTo("Cats like milk.\n\nDogs like bones.");
        assertThat(CourseJobRunner.chapterSource("Cats like milk. Dogs like bones.", lessons, 7, 2, 0, 1)).isNull();
        assertThat(CourseJobRunner.chapterSource(null, lessons, 0, 2, 0, 1)).isNull();
    }
}
