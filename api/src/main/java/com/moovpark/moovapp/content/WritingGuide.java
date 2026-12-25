package com.moovpark.moovapp.content;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.Map;

/**
 * Giáo viên cài sẵn cho một bài viết để AI chấm nháp: dạng đề, ý bắt buộc, mô tả tranh. Chỉ giáo viên và server thấy (học sinh KHÔNG nhận: mô tả tranh và ý bắt buộc là gợi ý đáp án).
 */
public record WritingGuide(@NotBlank @Size(max = 40) String rubric, @NotBlank @Size(max = 40) String taskType,
                           @JsonInclude(JsonInclude.Include.NON_NULL) @Size(max = 6) List<@NotNull @Size(max = 300) String> contentPoints,
                           @JsonInclude(JsonInclude.Include.NON_NULL) @Size(max = 2000) String visualFacts) {

    /** Các dạng đề ai-service chấm được (Cambridge W1, IELTS W2, TOEIC Writing W3). Giá trị: đề có hình, bắt buộc có mô tả tranh. Web có bản sao ở {@code features/activities/writing/aiTasks.ts}. */
    private static final Map<String, Boolean> TASKS = Map.ofEntries(
            Map.entry("CAMBRIDGE_A1_MOVERS/MOVERS_COMPLETE_SENTENCE", true), Map.entry("CAMBRIDGE_A1_MOVERS/MOVERS_ANSWER_QUESTION", true),
            Map.entry("CAMBRIDGE_A1_MOVERS/MOVERS_WRITE_SENTENCE", true), Map.entry("CAMBRIDGE_A2_FLYERS/PICTURE_STORY", true),
            Map.entry("CAMBRIDGE_A2_KEY/EMAIL", false), Map.entry("CAMBRIDGE_A2_KEY/PICTURE_STORY", true),
            Map.entry("CAMBRIDGE_B1_PRELIMINARY/EMAIL", false), Map.entry("CAMBRIDGE_B1_PRELIMINARY/ARTICLE", false), Map.entry("CAMBRIDGE_B1_PRELIMINARY/STORY", false),
            Map.entry("IELTS_ACADEMIC/IELTS_TASK_1", true), Map.entry("IELTS_GENERAL/IELTS_TASK_1", false),
            Map.entry("IELTS_ACADEMIC/IELTS_TASK_2", false), Map.entry("IELTS_GENERAL/IELTS_TASK_2", false),
            Map.entry("TOEIC_SW/TOEIC_W_PICTURE_SENTENCE", true), Map.entry("TOEIC_SW/TOEIC_W_WRITTEN_REQUEST", false), Map.entry("TOEIC_SW/TOEIC_W_OPINION_ESSAY", false));

    /** Null nếu AI chưa chấm được dạng này; true nếu đề có hình. */
    public static Boolean picture(String rubric, String taskType) {
        return TASKS.get(rubric + "/" + taskType);
    }

    /** Điểm của dạng này có quy ra thang 100 của giáo viên được không: band IELTS và điểm câu TOEIC thì không (chưa có bảng quy đổi nào được chốt). */
    public static boolean convertsToPercent(String rubric) {
        return rubric.startsWith("CAMBRIDGE_");
    }
}
