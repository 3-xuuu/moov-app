package com.moovpark.moovapp.ai.internal;

import com.moovpark.moovapp.content.StudioDrafts;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/** Danh sách "khoá đã có gì" gửi AI khi soạn thêm: nó quyết định AI có viết trùng bài cũ hay không. */
class ExistingChaptersTest {

    private static StudioDrafts.FrameModule chapter(int n, int lessons) {
        return new StudioDrafts.FrameModule(UUID.randomUUID(), "Chapter " + n, IntStream.rangeClosed(1, lessons).mapToObj(i -> "Lesson " + n + "." + i + " about animals").toList());
    }

    private static StudioDrafts.CourseFrame course(List<StudioDrafts.FrameModule> modules) {
        return new StudioDrafts.CourseFrame("English", "ENGLISH", "en", List.of(), modules, 0);
    }

    @Test
    void theChosenChapterKeepsEveryLessonEvenWhenItIsFarFromTheEndOfALongCourse() {
        List<StudioDrafts.FrameModule> modules = IntStream.rangeClosed(1, 10).mapToObj(n -> chapter(n, 4)).toList();
        String text = StudioCourseService.existing(course(modules), modules.get(0), true, StudioCourseService.EXISTING_CHARS);
        assertThat(text).hasSizeLessThanOrEqualTo(StudioCourseService.EXISTING_CHARS).contains("Lesson 1.1 about animals", "Lesson 1.4 about animals", "Lesson 10.4 about animals");
    }

    @Test
    void aChapterTooBigToFitStillNamesEveryLessonShortened() {
        StudioDrafts.FrameModule big = chapter(1, 30);
        String text = StudioCourseService.existing(course(List.of(big, chapter(2, 3))), big, true, StudioCourseService.EXISTING_CHARS);
        assertThat(text).hasSizeLessThanOrEqualTo(StudioCourseService.EXISTING_CHARS).contains("Lesson 1.1", "Lesson 1.30");
    }

    @Test
    void whenEvenShortNamesDoNotFitTheNewestLessonsAreKept() {
        StudioDrafts.FrameModule big = chapter(1, 60);
        String text = StudioCourseService.existing(course(List.of(big)), big, true, 400);
        assertThat(text).hasSizeLessThanOrEqualTo(400).contains("…", "Lesson 1.60");
    }

    @Test
    void newChaptersSeeTheLastOnesAndAnEmptyCourseSendsNothing() {
        List<StudioDrafts.FrameModule> modules = IntStream.rangeClosed(1, 10).mapToObj(n -> chapter(n, 4)).toList();
        assertThat(StudioCourseService.existing(course(modules), null, false, 400)).hasSizeLessThanOrEqualTo(400).contains("Lesson 10.4 about animals").doesNotContain("Lesson 1.1 ");
        assertThat(StudioCourseService.existing(course(List.of()), null, false, 400)).isNull();
    }
}
