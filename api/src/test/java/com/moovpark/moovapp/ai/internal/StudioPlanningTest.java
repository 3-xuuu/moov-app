package com.moovpark.moovapp.ai.internal;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Chia nguồn theo từng bài, ghi chú tránh lặp và nhận dạng ngôn ngữ của AI sinh bài (B19). */
class StudioPlanningTest {

    private static String lines(int count) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < count; i++) {
            text.append("Dòng số ").append(i).append(" của tài liệu có nội dung riêng để phân biệt các đoạn với nhau.\n");
        }
        return text.toString();
    }

    @Test
    void eachActivityGetsItsOwnConsecutiveNonOverlappingPartOfALongSource() {
        String source = lines(300);
        String first = StudioJobProcessor.segment(source, 0, 3);
        String second = StudioJobProcessor.segment(source, 1, 3);
        String third = StudioJobProcessor.segment(source, 2, 3);
        assertThat(first).startsWith("Dòng số 0 ").isNotEqualTo(second);
        assertThat(second).isNotEqualTo(third);
        // Ranh giới ở đầu dòng: không đoạn nào bắt đầu giữa câu, và ghép lại đủ mọi dòng đúng một lần.
        assertThat(second).startsWith("Dòng số ");
        assertThat(third).startsWith("Dòng số ").endsWith("phân biệt các đoạn với nhau.");
        String joined = first + "\n" + second + "\n" + third;
        assertThat(joined).isEqualTo(source.strip());
    }

    @Test
    void aShortSourceOrASingleActivityKeepsTheWholeText() {
        String shortText = "Cats like milk. Dogs like bones.";
        assertThat(StudioJobProcessor.segment(shortText, 1, 3)).isSameAs(shortText);
        String longText = lines(300);
        assertThat(StudioJobProcessor.segment(longText, 0, 1)).isSameAs(longText);
        assertThat(StudioJobProcessor.segment(null, 0, 3)).isNull();
        // Đủ dài cho 2 đoạn nhưng không đủ cho 5: không chia nhỏ tới mức vô nghĩa.
        String medium = lines(60);
        assertThat(StudioJobProcessor.segment(medium, 0, 2)).isNotEqualTo(medium);
        assertThat(StudioJobProcessor.segment(medium, 0, 5)).isSameAs(medium);
    }

    @Test
    void sourceRangeSlicesTheSourceAndAnInvalidRangeFallsBackToTheEqualParts() {
        String source = "0123456789abcdefghij";
        var range = new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode().put("start", 2).put("end", 7);
        assertThat(StudioJobProcessor.sourcePart(source, range, 0, 2)).isEqualTo("23456");
        var beyond = new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode().put("start", 15).put("end", 99);
        assertThat(StudioJobProcessor.sourcePart(source, beyond, 0, 1)).isEqualTo("fghij");
        var empty = new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode().put("start", 5).put("end", 5);
        assertThat(StudioJobProcessor.sourcePart(source, empty, 1, 2)).isEqualTo(source);
        assertThat(StudioJobProcessor.sourcePart(null, range, 0, 2)).isNull();
    }

    @Test
    void courseOutlinesKeepAValidSourceRangeAndDropAnInvalidOne() throws Exception {
        var json = new com.fasterxml.jackson.databind.ObjectMapper();
        var raw = json.readTree("{\"title\":\"T\",\"modules\":[{\"title\":\"M\",\"lessons\":["
                + "{\"title\":\"L1\",\"objective\":\"O\",\"source_range\":{\"start\":0,\"end\":100},\"plan\":[{\"type\":\"MCQ\",\"topic\":\"x\"}]},"
                + "{\"title\":\"L2\",\"objective\":\"O\",\"source_range\":{\"start\":100,\"end\":0},\"plan\":[{\"type\":\"MCQ\",\"topic\":\"y\"}]},"
                + "{\"title\":\"L3\",\"objective\":\"O\",\"plan\":[{\"type\":\"MCQ\",\"topic\":\"z\"}]}]}]}");
        var normalized = com.moovpark.moovapp.content.CourseOutlines.normalize(json, raw, java.util.Set.of("MCQ"), 10);
        assertThat(normalized.at("/modules/0/lessons/0/source_range/start").asInt()).isZero();
        assertThat(normalized.at("/modules/0/lessons/0/source_range/end").asInt()).isEqualTo(100);
        assertThat(normalized.at("/modules/0/lessons/1").has("source_range")).isFalse();
        assertThat(normalized.at("/modules/0/lessons/2").has("source_range")).isFalse();
    }

    @Test
    void passagePointsFollowTheNumberOfQuestionsReturned() throws Exception {
        var json = new com.fasterxml.jackson.databind.ObjectMapper();
        var content = json.readTree("{\"blocks\":[],\"questions\":[{\"id\":\"q1\"},{\"id\":\"q2\"}]}");
        var activity = new AiGateway.GeneratedActivity("PASSAGE", "Đọc hiểu", 7, null, content);
        var draft = StudioJobProcessor.savedDraft(json, activity, content);
        assertThat(draft.path("points").asInt()).isEqualTo(2);
        // Loại khác giữ điểm AI trả về.
        var mcq = new AiGateway.GeneratedActivity("MCQ", "Trắc nghiệm", 7, null, json.readTree("{\"questions\":[]}"));
        assertThat(StudioJobProcessor.savedDraft(json, mcq, mcq.content()).path("points").asInt()).isEqualTo(7);
        // Dịch khoá PASSAGE giữ nguyên điểm của bài gốc, không lấy số câu con đè lên.
        var translated = new AiGateway.GeneratedActivity("PASSAGE", "Đọc hiểu", 20, null, content);
        assertThat(StudioJobProcessor.savedDraft(json, translated, content, false).path("points").asInt()).isEqualTo(20);
    }

    @Test
    void instructionsCarryTheExcerptNoteAndTheTitlesAlreadyUsedWithinTheLimit() {
        assertThat(StudioJobProcessor.instructions(null, 0, 1, List.of())).isNull();
        assertThat(StudioJobProcessor.instructions("  Dùng từ dễ  ", 0, 1, List.of())).isEqualTo("Dùng từ dễ");
        String text = StudioJobProcessor.instructions("Dùng từ dễ", 2, 3, List.of("Khối lệnh", "Nhân vật"));
        assertThat(text).startsWith("Dùng từ dễ ").contains("part 2 of 3").contains("Khối lệnh; Nhân vật").contains("DIFFERENT");
        // Hướng dẫn dài của giáo viên bị cắt để cả chuỗi không vượt trần 2.000 của ai-service (nếu không lượt bị 400).
        String huge = StudioJobProcessor.instructions("x".repeat(2000), 1, 5, List.of("Tiêu đề " + "y".repeat(900)));
        assertThat(huge.length()).isLessThanOrEqualTo(StudioJobProcessor.MAX_INSTRUCTIONS);
        assertThat(huge).contains("DIFFERENT");
    }

    @Test
    void theLanguageFollowsTheSourceTextNotTheCourse() {
        assertThat(StudioJobService.detectLanguage("Theo bài học trong sách, khu vực nào là nơi biểu diễn từng phần hoặc cả dự án khi chạy chương trình?", "en")).isEqualTo("vi");
        assertThat(StudioJobService.detectLanguage("Cats like milk and dogs like bones. Birds can fly high in the sky every single day.", "vi")).isEqualTo("en");
        // Vài chữ Việt rải rác trong văn bản tiếng Anh dài không đổi ngôn ngữ.
        assertThat(StudioJobService.detectLanguage("This lesson is about the café in Hà Nội and how people drink coffee in the morning with friends and family.", "vi")).isEqualTo("en");
        // Chữ Việt tách dấu (NFD) vẫn nhận ra là tiếng Việt.
        String decomposed = java.text.Normalizer.normalize("Theo bài học trong sách, khu vực nào là nơi biểu diễn từng phần hoặc cả dự án khi chạy chương trình?", java.text.Normalizer.Form.NFD);
        assertThat(StudioJobService.detectLanguage(decomposed, "en")).isEqualTo("vi");
        // Quá ít chữ để quyết định thì theo khoá.
        assertThat(StudioJobService.detectLanguage("Food", "vi")).isEqualTo("vi");
        assertThat(StudioJobService.detectLanguage("", "en")).isEqualTo("en");
    }

    @Test
    void aiWritesEveryActivityTypeStudioHas() {
        // Thêm loại bài mới ở content mà quên hỏi "AI soạn được chưa" thì test này đỏ: thêm vào TYPES, hay loại ra ở đây kèm lý do.
        assertThat(StudioJobService.TYPES).isEqualTo(com.moovpark.moovapp.content.CourseOutlines.ALL_TYPES);
    }

    @Test
    void aFailedActivityIsOnlyOfferedTypesThatFitItsLessonAndLanguage() {
        var json = new com.fasterxml.jackson.databind.ObjectMapper();
        var params = json.createObjectNode().put("courseSubject", "SKILLS").put("contentLanguage", "en");
        params.putArray("lessons").addObject().put("exam", false);
        params.withArray("lessons").addObject().put("exam", true);
        var regular = json.createObjectNode().put("lesson", 0);
        var chapterExam = json.createObjectNode().put("lesson", 1);
        assertThat(StudioJobService.retryTypes(params, regular)).contains("SPEAKING", "TALK", "WRITING", "MCQ");
        // Câu kiểm tra cuối chương phải chấm tự động được.
        assertThat(StudioJobService.retryTypes(params, chapterExam)).contains("MCQ").doesNotContain("SPEAKING", "TALK", "WRITING");
        // Khoá kỹ năng dạy bằng tiếng Việt: không mời đổi sang bài nói tiếng Anh; khoá ngoại ngữ thì vẫn mời.
        params.put("contentLanguage", "vi");
        assertThat(StudioJobService.retryTypes(params, regular)).contains("WRITING").doesNotContain("SPEAKING", "TALK");
        params.put("courseSubject", "LANGUAGE");
        assertThat(StudioJobService.retryTypes(params, regular)).contains("SPEAKING", "TALK");
    }
}
