package com.moovpark.moovapp.content;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class CourseOverviewsTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private static PublishedCourses.ActivityOutline activity(String type) {
        return new PublishedCourses.ActivityOutline(UUID.randomUUID(), type, "t", 1);
    }

    private static PublishedCourses.LessonOutline lesson(String title, String kind, String role, PublishedCourses.ExamRules rules, String... types) {
        PublishedCourses.ExamConfig exam = role == null ? null : new PublishedCourses.ExamConfig(List.of(), "NONE", Map.of(), role, rules);
        return new PublishedCourses.LessonOutline(UUID.randomUUID(), title, kind, null, java.util.Arrays.stream(types).map(CourseOverviewsTest::activity).toList(), exam, false);
    }

    @Test
    void statsCountProjectsAndReadCertificateRulesFromTheTree() {
        PublishedCourses.ExamRules rules = new PublishedCourses.ExamRules(70, 3, 24, 19, true, "PERCENT", null, true, true, "AFTER_PASS", "BEST");
        var outline = new PublishedCourses.Outline(UUID.randomUUID(), 1, "T", "D", null, null, List.of(
                new PublishedCourses.ModuleOutline(UUID.randomUUID(), "M1", List.of(
                        lesson("A", "STANDARD", null, null, "CONTENT", "BLOCK_JR"),
                        lesson("B", "STANDARD", null, null, "CONTENT", "MCQ"),
                        lesson("Thử thách", "EXAM", "CHECKPOINT", null, "MCQ"))),
                new PublishedCourses.ModuleOutline(UUID.randomUUID(), "M2", List.of(
                        lesson("Thi chứng chỉ", "EXAM", "CERT", rules, "BLOCK_JR"),
                        lesson("C", "STANDARD", null, null, "BLOCK_JR")))), List.of("vi"), "vi", null, null, null, List.of());
        CourseOverviews.IntroStats stats = CourseOverviews.stats(outline);
        assertEquals(5, stats.lessonsTotal());
        assertEquals(List.of("A", "C"), stats.projects());
        // Đề chứng chỉ đòi xong mọi bài học thường (A, B, C), không theo minLessonsDone của luật.
        assertEquals(3, stats.minLessons());
        assertEquals(70, stats.passScore());
        assertEquals(3, stats.maxAttempts());
        assertEquals(24, stats.waitHours());
    }

    @Test
    void placeholdersAreFilledFromValuesAndUnresolvedOnesDropTheItem() throws Exception {
        var base = JSON.readTree("{\"certificate\":[{\"title\":\"Từ {passScore} điểm\",\"body\":\"Tối đa {maxAttempts} lần\"},{\"title\":\"Cần {minLessons} bài\",\"body\":\"x\"}]}");
        Map<String, Object> values = new HashMap<>();
        values.put("passScore", 70);
        values.put("maxAttempts", 3);
        values.put("minLessons", null);
        List<CourseOverviews.IntroItem> items = CourseOverviews.items(base, null, "certificate", values);
        assertEquals(1, items.size());
        assertEquals("Từ 70 điểm", items.get(0).title());
        assertEquals("Tối đa 3 lần", items.get(0).body());
        assertNull(CourseOverviews.fill("{missing}", values));
    }

    @Test
    void translationIsUsedOnlyWithTheSameItemCount() throws Exception {
        var base = JSON.readTree("{\"skills\":[{\"title\":\"a\",\"body\":\"\"},{\"title\":\"b\",\"body\":\"\"}]}");
        assertEquals("x", CourseOverviews.items(base, JSON.readTree("{\"skills\":[{\"title\":\"x\",\"body\":\"\"},{\"title\":\"y\",\"body\":\"\"}]}"), "skills", Map.of()).get(0).title());
        assertEquals("a", CourseOverviews.items(base, JSON.readTree("{\"skills\":[{\"title\":\"x\",\"body\":\"\"}]}"), "skills", Map.of()).get(0).title());
    }
}
