package com.moovpark.moovapp.content;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Chữ khoá chỉ có vi và en: người dùng app tiếng khác đọc bản en nếu khoá có, không thì bản gốc (null). */
class PreferredCourseLanguageTest {

    @Test
    void aNewAppLanguageReadsTheEnglishVersionElseTheOriginal() {
        for (String ui : new String[]{"zh", "fr", "es", "id"}) {
            assertThat(choose(List.of("vi", "en"), ui)).as(ui).isEqualTo("en");
            assertThat(choose(List.of("en", "vi"), ui)).as(ui).isNull();
            assertThat(choose(List.of("vi"), ui)).as(ui).isNull();
        }
    }

    @Test
    void vietnameseEnglishAndUnknownAreAsBefore() {
        assertThat(choose(List.of("en", "vi"), "vi")).isEqualTo("vi");
        assertThat(choose(List.of("vi", "en"), "en")).isEqualTo("en");
        assertThat(choose(List.of("en", "vi"), null)).isNull();
        assertThat(choose(List.of("vi", "en"), "th")).isNull();
    }

    private static String choose(List<String> course, String ui) {
        return PublishedCourses.choose(course, PublishedCourses.preferredFor(ui));
    }
}
