package com.moovpark.moovapp.content;

import java.util.List;
import java.util.Map;

/**
 * Bộ tiêu chí giáo viên chấm bài viết, theo dạng đề của {@link WritingGuide}. MỘT chỗ duy nhất: web nhận qua api, không chép tay. Mã tiêu chí trùng mã ai-service trả ở bản chấm nháp, để màn chấm
 * điền được điểm AI vào đúng ô.
 */
public final class WritingRubrics {

    /** Một tiêu chí, chấm số nguyên từ 0 đến {@code max}. */
    public record RubricCriterion(String code, int max) {
    }

    /** Các hệ thi, theo thứ tự màn chấm liệt kê. */
    public static final List<String> SYSTEMS = List.of("MOVERS", "FLYERS", "KET", "PET", "IELTS", "TOEIC");

    /** @param minWords số chữ tối thiểu đề yêu cầu, null nếu không đòi */
    private record Task(List<RubricCriterion> criteria, Integer minWords) {
    }

    private static final List<RubricCriterion> IELTS_1 = bands("TASK_ACHIEVEMENT");
    private static final List<RubricCriterion> IELTS_2 = bands("TASK_RESPONSE");
    private static final List<RubricCriterion> KET = List.of(of("CONTENT", 5), of("ORGANISATION", 5), of("LANGUAGE", 5));
    private static final List<RubricCriterion> PET = List.of(of("CONTENT", 5), of("COMMUNICATIVE_ACHIEVEMENT", 5), of("ORGANISATION", 5), of("LANGUAGE", 5));
    private static final List<RubricCriterion> MOVERS_SENTENCE = List.of(of("COMPREHENSIBLE", 1), of("ACCURACY", 1));

    static final Map<String, Task> TASKS = Map.ofEntries(
            task("CAMBRIDGE_A1_MOVERS/MOVERS_COMPLETE_SENTENCE", List.of(of("ACCURACY", 1)), null),
            task("CAMBRIDGE_A1_MOVERS/MOVERS_ANSWER_QUESTION", MOVERS_SENTENCE, null),
            task("CAMBRIDGE_A1_MOVERS/MOVERS_WRITE_SENTENCE", MOVERS_SENTENCE, null),
            task("CAMBRIDGE_A2_FLYERS/PICTURE_STORY", List.of(of("HOLISTIC", 5)), 20),
            task("CAMBRIDGE_A2_KEY/EMAIL", KET, 25),
            task("CAMBRIDGE_A2_KEY/PICTURE_STORY", KET, 35),
            task("CAMBRIDGE_B1_PRELIMINARY/EMAIL", PET, 100),
            task("CAMBRIDGE_B1_PRELIMINARY/ARTICLE", PET, 100),
            task("CAMBRIDGE_B1_PRELIMINARY/STORY", PET, 100),
            task("IELTS_ACADEMIC/IELTS_TASK_1", IELTS_1, 150),
            task("IELTS_GENERAL/IELTS_TASK_1", IELTS_1, 150),
            task("IELTS_ACADEMIC/IELTS_TASK_2", IELTS_2, 250),
            task("IELTS_GENERAL/IELTS_TASK_2", IELTS_2, 250),
            task("TOEIC_SW/TOEIC_W_PICTURE_SENTENCE", List.of(of("HOLISTIC", 3)), null),
            task("TOEIC_SW/TOEIC_W_WRITTEN_REQUEST", List.of(of("HOLISTIC", 4)), null),
            task("TOEIC_SW/TOEIC_W_OPINION_ESSAY", List.of(of("HOLISTIC", 5)), 300));

    private WritingRubrics() {
    }

    /** Tiêu chí của dạng đề theo thứ tự hiện; null nếu dạng đề không có bộ tiêu chí. */
    public static List<RubricCriterion> criteria(String rubric, String taskType) {
        Task task = TASKS.get(rubric + "/" + taskType);
        return task == null ? null : task.criteria();
    }

    public static Integer minWords(String rubric, String taskType) {
        Task task = TASKS.get(rubric + "/" + taskType);
        return task == null ? null : task.minWords();
    }

    /** Điểm thô cao nhất của dạng đề (tổng các tiêu chí); null nếu dạng đề không có bộ tiêu chí. */
    public static Integer maxScore(String rubric, String taskType) {
        List<RubricCriterion> criteria = criteria(rubric, taskType);
        return criteria == null ? null : criteria.stream().mapToInt(RubricCriterion::max).sum();
    }

    /** Hệ thi của bộ chấm ({@link #SYSTEMS}, và STARTERS chỉ có ở bài nói); null nếu không biết. */
    public static String system(String rubric) {
        return switch (rubric) {
            case "CAMBRIDGE_PRE_A1_STARTERS" -> "STARTERS";
            case "CAMBRIDGE_A1_MOVERS" -> "MOVERS";
            case "CAMBRIDGE_A2_FLYERS" -> "FLYERS";
            case "CAMBRIDGE_A2_KEY" -> "KET";
            case "CAMBRIDGE_B1_PRELIMINARY" -> "PET";
            case "IELTS_ACADEMIC", "IELTS_GENERAL" -> "IELTS";
            case "TOEIC_SW" -> "TOEIC";
            default -> null;
        };
    }

    /**
     * Thang điểm mà đề thi có bài viết chấm theo bộ này phải dùng: IELTS ra band, TOEIC Viết ra điểm thô, Cambridge quy về 100 (đề không đặt thang). Đề đặt thang khác thì điểm tiêu chí không có chỗ
     * quy vào, nên lúc xuất bản bị từ chối; đề cũ đã xuất bản lệch thang vẫn chấm bằng một điểm số.
     */
    public static String examScale(String rubric) {
        String system = system(rubric);
        if (system == null) {
            return null;
        }
        return switch (system) {
            case "IELTS" -> "IELTS_BAND";
            case "TOEIC" -> "TOEIC_RAW";
            default -> "NONE";
        };
    }

    private static List<RubricCriterion> bands(String first) {
        return List.of(of(first, 9), of("COHERENCE_COHESION", 9), of("LEXICAL_RESOURCE", 9), of("GRAMMAR", 9));
    }

    private static RubricCriterion of(String code, int max) {
        return new RubricCriterion(code, max);
    }

    private static Map.Entry<String, Task> task(String key, List<RubricCriterion> criteria, Integer minWords) {
        return Map.entry(key, new Task(criteria, minWords));
    }
}
