package com.moovpark.moovapp.content;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Môn của khoá học (V82): bảng DUY NHẤT nói môn nào gợi ý dạng bài nào. Studio hiện các dạng của môn trước (giáo viên vẫn mở được "Dạng khác"), AI chỉ sinh dạng
 * của môn. Web có bản sao ở {@code web/src/shared/courseSubjects.ts}: đổi một bên thì đổi cả hai.
 */
public final class CourseSubjects {

    public static final String LANGUAGE = "LANGUAGE";
    public static final String MATH = "MATH";
    public static final String SCIENCE = "SCIENCE";
    public static final String CODING = "CODING";
    public static final String GENERAL = "GENERAL";

    /** Theo thứ tự hiển thị; trùng {@code ck_courses_subject}. */
    public static final List<String> ALL = List.of(LANGUAGE, MATH, SCIENCE, CODING, GENERAL);

    /** Regex cho Bean Validation của các request nhận môn. */
    public static final String PATTERN = "LANGUAGE|MATH|SCIENCE|CODING|GENERAL";

    // BLOCK_STAGE (Sân khấu Khối, Nhóm 9) CHƯA nằm trong bảng này: giáo viên chỉ được gợi ý dạng bài khi Studio có trình soạn cho nó (S3); thêm vào CODING và GENERAL cùng lúc với bản sao ở web.
    private static final Set<String> EVERY_TYPE = Set.of("CONTENT", "FLASHCARD", "MCQ", "FILL_BLANK", "MATCH", "ORDER", "NUMERIC", "DIALOGUE", "WRITING", "SPEAKING",
            "CODE_GRID", "PASSAGE", "CODE_TEXT", "APP_BUILDER");

    private static final Map<String, Set<String>> TYPES = Map.of(
            LANGUAGE, Set.of("FLASHCARD", "MCQ", "FILL_BLANK", "MATCH", "ORDER", "DIALOGUE", "PASSAGE", "SPEAKING", "WRITING", "CONTENT"),
            MATH, Set.of("MCQ", "NUMERIC", "FILL_BLANK", "MATCH", "ORDER", "CONTENT", "FLASHCARD"),
            SCIENCE, Set.of("MCQ", "NUMERIC", "FILL_BLANK", "MATCH", "ORDER", "PASSAGE", "FLASHCARD", "CONTENT"),
            CODING, Set.of("CODE_GRID", "CODE_TEXT", "APP_BUILDER", "MCQ", "ORDER", "FILL_BLANK", "CONTENT"),
            GENERAL, EVERY_TYPE);

    /** Thế giới mặc định khi tạo khoá theo môn (giáo viên đổi được). GENERAL không có. */
    private static final Map<String, String> WORLDS = Map.of(LANGUAGE, "sky", MATH, "pyramid", SCIENCE, "space", CODING, "robot");

    /** Tên môn gửi cho ai-service khi giáo viên không tự ghi. */
    private static final Map<String, String> AI_LABELS = Map.of(LANGUAGE, "English (foreign language)", MATH, "Math", SCIENCE, "Science", CODING, "Programming");

    private CourseSubjects() {
    }

    /** Môn lạ hay null là GENERAL (khoá cũ, dữ liệu ngoài). */
    public static String of(String subject) {
        return subject != null && TYPES.containsKey(subject) ? subject : GENERAL;
    }

    /** Các dạng bài của môn (mã {@code ActivityType}). */
    public static Set<String> typesFor(String subject) {
        return TYPES.get(of(subject));
    }

    /** Slug thế giới mặc định, hoặc null. */
    public static String defaultWorld(String subject) {
        return WORLDS.get(of(subject));
    }

    /** Tên môn cho AI, hoặc null với GENERAL. */
    public static String aiLabel(String subject) {
        return AI_LABELS.get(of(subject));
    }
}
