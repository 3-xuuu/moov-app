package com.moovpark.moovapp.content;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

class CourseSubjectsTest {

    @Test
    void unknownOrMissingSubjectsAreGeneralAndGeneralOffersEveryType() {
        assertThat(CourseSubjects.of(null)).isEqualTo("GENERAL");
        assertThat(CourseSubjects.of("COOKING")).isEqualTo("GENERAL");
        assertThat(CourseSubjects.typesFor("GENERAL")).hasSize(17);
        assertThat(CourseSubjects.typesFor("LANGUAGE")).contains("TALK");
        assertThat(CourseSubjects.typesFor("SKILLS")).contains("TALK");
        assertThat(CourseSubjects.typesFor("LANGUAGE")).doesNotContain("CODE_GRID", "APP_BUILDER").contains("DIALOGUE");
        assertThat(CourseSubjects.typesFor("CODING")).contains("CODE_TEXT", "BLOCK_STAGE", "BLOCK_JR").doesNotContain("DIALOGUE");
        assertThat(CourseSubjects.typesFor("GENERAL")).contains("BLOCK_STAGE", "BLOCK_JR");
        for (String subject : new String[] {"LANGUAGE", "MATH", "SCIENCE"}) {
            assertThat(CourseSubjects.typesFor(subject)).doesNotContain("BLOCK_STAGE", "BLOCK_JR");
        }
        assertThat(CourseSubjects.defaultWorld("GENERAL")).isNull();
        assertThat(CourseSubjects.defaultWorld("CODING")).isEqualTo("robot");
    }

    /** Bảng ở web (web/src/shared/courseSubjects.ts) là bản sao tay của bảng này: lệch nhau thì Studio gợi ý dạng mà api từ chối. */
    @Test
    void theWebCopyOfTheTableMatchesTheApi() throws Exception {
        Path file = Path.of("..", "web", "src", "shared", "courseSubjects.ts");
        String source = Files.readString(file);
        assertThat(source).contains("COURSE_SUBJECTS = [" + String.join(", ", CourseSubjects.ALL.stream().map(s -> "'" + s + "'").toList()) + "]");
        for (String subject : CourseSubjects.ALL) {
            if ("GENERAL".equals(subject)) {
                continue;
            }
            Matcher m = Pattern.compile("\\s" + subject + ": \\[([^\\]]*)\\]").matcher(source);
            assertThat(m.find()).as("web có môn " + subject).isTrue();
            assertThat(new HashSet<>(Arrays.stream(m.group(1).split(",")).map(t -> t.trim().replace("'", "")).toList())).as("dạng của " + subject).isEqualTo(CourseSubjects.typesFor(subject));
        }
        for (var world : java.util.Map.of("LANGUAGE", "sky", "MATH", "pyramid", "SCIENCE", "space", "CODING", "robot").entrySet()) {
            assertThat(source).contains(world.getKey() + ": '" + world.getValue() + "'");
            assertThat(CourseSubjects.defaultWorld(world.getKey())).isEqualTo(world.getValue());
        }
    }
}
