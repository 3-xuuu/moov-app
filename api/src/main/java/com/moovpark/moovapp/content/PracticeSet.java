package com.moovpark.moovapp.content;

import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * Bài học thuộc hệ thi nào ở trang Luyện nói, Luyện viết (Nhóm 15, {@code lessons.practice_set}, snapshot schema 18). {@code variant} chỉ có ở đề Viết IELTS.
 */
public record PracticeSet(String skill, String system, String variant) {

    public static final String WRITING = "WRITING";
    public static final String SPEAKING = "SPEAKING";
    public static final String IELTS = "IELTS";

    public static final List<String> SKILLS = List.of(WRITING, SPEAKING, "LISTENING", "READING");
    /** Thứ tự hiển thị của các hệ ở trang chọn đề. Starters không có bộ chấm Viết nên không nằm trong {@link WritingRubrics#SYSTEMS}. */
    public static final List<String> SYSTEMS = Stream.concat(Stream.of("STARTERS"), WritingRubrics.SYSTEMS.stream()).toList();
    public static final List<String> VARIANTS = List.of("ACADEMIC", "GENERAL");

    /** Câu mô tả chỗ sai của giá trị người dùng gửi; null là hợp lệ. Không kiểm trong constructor vì bộ suy từ bài cũ được phép để {@code variant} trống. */
    public String problem() {
        if (skill == null || !SKILLS.contains(skill)) {
            return "skill phải là một trong " + String.join(", ", SKILLS) + ".";
        }
        if (system == null || !SYSTEMS.contains(system)) {
            return "system phải là một trong " + String.join(", ", SYSTEMS) + ".";
        }
        if (IELTS.equals(system) && WRITING.equals(skill)) {
            return variant != null && VARIANTS.contains(variant) ? null : "Đề Viết IELTS phải chọn variant ACADEMIC hoặc GENERAL.";
        }
        return variant == null ? null : "variant chỉ dùng cho đề Viết IELTS.";
    }

    /**
     * Bài chưa đặt hệ: suy từ rubric của các bài viết ({@code WritingGuide}) và bài nói tự do ({@code TalkTasks}) trong bài học. Không có rubric nào, hay thuộc nhiều hệ, thì null.
     * {@code variant} chỉ suy từ bài viết (phần Nói của IELTS không chia Academic và General); trộn cả hai thì null.
     */
    public static PracticeSet fromRubrics(List<String> writing, List<String> talk) {
        List<String> systems = Stream.concat(writing.stream(), talk.stream()).map(WritingRubrics::system).filter(Objects::nonNull).distinct().toList();
        if (systems.size() != 1) {
            return null;
        }
        List<String> variants = IELTS.equals(systems.get(0)) ? writing.stream().filter(r -> r.startsWith("IELTS_")).map(r -> r.substring("IELTS_".length())).distinct().toList() : List.of();
        return new PracticeSet(writing.isEmpty() ? SPEAKING : WRITING, systems.get(0), variants.size() == 1 && VARIANTS.contains(variants.get(0)) ? variants.get(0) : null);
    }
}
