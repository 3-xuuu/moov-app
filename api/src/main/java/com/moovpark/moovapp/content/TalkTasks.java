package com.moovpark.moovapp.content;

import java.util.Map;

/**
 * Cặp dạng đề hợp lệ của bài nói tự do ({@code TALK}, Nhóm 15): {@code rubric} và {@code taskType} theo hợp đồng chấm nói mục 4.3 của ai-service. Đọc to
 * ({@code TOEIC_S_READ_ALOUD}) không ở đây: đã có loại bài {@code SPEAKING}.
 */
public final class TalkTasks {

    public static final String IELTS_PART_2 = "IELTS_PART_2";
    public static final String TOEIC_RESPOND_WITH_INFO = "TOEIC_S_RESPOND_WITH_INFO";

    /**
     * Giá trị: đề tả tranh hay kể chuyện theo tranh, lúc xuất bản phải có ảnh trong đề và mô tả tranh. IELTS lưu {@code IELTS_ACADEMIC}: hợp đồng tách Academic và General nhưng phần Nói của hai
     * bài thi giống hệt nhau, nên chỉ giữ một giá trị để giáo viên không phải chọn một thứ không đổi gì.
     */
    private static final Map<String, Boolean> TASKS = tasks();

    private static Map<String, Boolean> tasks() {
        Map<String, Boolean> tasks = new java.util.HashMap<>();
        for (String rubric : new String[] {"CAMBRIDGE_PRE_A1_STARTERS", "CAMBRIDGE_A1_MOVERS", "CAMBRIDGE_A2_FLYERS", "CAMBRIDGE_A2_KEY", "CAMBRIDGE_B1_PRELIMINARY"}) {
            tasks.put(rubric + "/ANSWER_QUESTION", false);
            tasks.put(rubric + "/DESCRIBE_PICTURE", true);
            tasks.put(rubric + "/TELL_STORY", true);
            tasks.put(rubric + "/DISCUSSION", false);
        }
        tasks.put("IELTS_ACADEMIC/IELTS_PART_1", false);
        tasks.put("IELTS_ACADEMIC/" + IELTS_PART_2, false);
        tasks.put("IELTS_ACADEMIC/IELTS_PART_3", false);
        tasks.put("TOEIC_SW/TOEIC_S_DESCRIBE_PICTURE", true);
        tasks.put("TOEIC_SW/TOEIC_S_RESPOND", false);
        tasks.put("TOEIC_SW/" + TOEIC_RESPOND_WITH_INFO, false);
        tasks.put("TOEIC_SW/TOEIC_S_OPINION", false);
        return Map.copyOf(tasks);
    }

    private TalkTasks() {
    }

    /** Null nếu cặp không hợp lệ; true nếu đề dựa trên tranh. */
    public static Boolean picture(String rubric, String taskType) {
        return TASKS.get(rubric + "/" + taskType);
    }
}
