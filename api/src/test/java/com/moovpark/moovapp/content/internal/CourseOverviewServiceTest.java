package com.moovpark.moovapp.content.internal;

import com.moovpark.moovapp.shared.error.ApiException;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CourseOverviewServiceTest {

    private static CourseOverviewService.Item item(String title, String body) {
        return new CourseOverviewService.Item(title, body);
    }

    private static CourseOverviewService.Lists skills(CourseOverviewService.Item... items) {
        return new CourseOverviewService.Lists(List.of(), List.of(items), List.of(), List.of());
    }

    @Test
    void trimsTextAndAcceptsKnownPlaceholders() {
        var lists = CourseOverviewService.validate(new CourseOverviewService.Lists(List.of(), List.of(), List.of(item("  Từ {passScore} điểm ", " Tối đa {maxAttempts} lần ")), List.of()));
        assertEquals("Từ {passScore} điểm", lists.certificate().get(0).title());
        assertEquals("Tối đa {maxAttempts} lần", lists.certificate().get(0).body());
    }

    @Test
    void rejectsUnknownPlaceholderBlankTitleAndTooManyItems() {
        assertThrows(ApiException.class, () -> CourseOverviewService.validate(skills(item("Cần {nope} bài", ""))));
        assertThrows(ApiException.class, () -> CourseOverviewService.validate(skills(item("  ", "x"))));
        var six = new CourseOverviewService.Item[6];
        java.util.Arrays.fill(six, item("a", ""));
        assertThrows(ApiException.class, () -> CourseOverviewService.validate(skills(six)));
        assertThrows(ApiException.class, () -> CourseOverviewService.validate(skills(item("a".repeat(121), ""))));
    }

    @Test
    void stagesAreTrimmedAndBlankBecomesNull() {
        var stages = CourseOverviewService.validateStages(List.of(new CourseOverviewService.Stage(UUID.randomUUID(), null, "  Chủ đề ", "   ")));
        assertEquals("Chủ đề", stages.get(0).theme());
        assertEquals(null, stages.get(0).outcome());
        assertThrows(ApiException.class, () -> CourseOverviewService.validateStages(List.of(new CourseOverviewService.Stage(UUID.randomUUID(), null, "x".repeat(121), null))));
    }

    @Test
    void translationMustHaveTheSameItemCountAsBaseOrBeEmpty() {
        var base = skills(item("a", ""), item("b", ""));
        CourseOverviewService.sameShape(base, skills());
        CourseOverviewService.sameShape(base, skills(item("x", ""), item("y", "")));
        assertThrows(ApiException.class, () -> CourseOverviewService.sameShape(base, skills(item("x", ""))));
    }

    @Test
    void anAiTextIsUsedOnlyWhenItFitsKeepsThePlaceholdersAndItsSourceHasNotChanged() {
        String base = "Học {lessonsTotal} bài, đạt {passScore}, thi lại sau {waitHours} giờ ({waitHours}h)";
        Map<String, String> sources = Map.of("k", base);
        String good = "{waitHours}h {waitHours} {passScore} {lessonsTotal}";

        assertEquals(good, CourseOverviewService.usable(Map.of("k", "  " + good + " "), sources, "k", base, 300));
        // Mất một lần lặp, thêm chỗ giữ chỗ, mất hẳn, trống, quá trần, không trả về, chữ gốc đã đổi, không gửi đi.
        for (String bad : List.of("{waitHours} {passScore} {lessonsTotal}", good + " {minLessons}", "no placeholders", "   ", good + "x".repeat(300))) {
            assertNull(CourseOverviewService.usable(Map.of("k", bad), sources, "k", base, 300), bad);
        }
        assertNull(CourseOverviewService.usable(Map.of(), sources, "k", base, 300));
        assertNull(CourseOverviewService.usable(Map.of("k", good), sources, "k", base + "!", 300));
        assertNull(CourseOverviewService.usable(Map.of("k", good), Map.of(), "k", base, 300));
    }
}
