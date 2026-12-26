package com.moovpark.moovapp.content.internal.activity;

/**
 * Các loại bài (plan mục 4.8): 7 loại của tuần 4, DIALOGUE và WRITING (tuần 5). Thêm một loại là thêm: một giá
 * trị ở đây, một record ở {@link ActivityContent}, một nhánh ở {@link ActivityCodec} và ở bộ chấm điểm, và một giá trị vào
 * {@code ck_activities_type} bằng migration mới.
 */
public enum ActivityType {

    CONTENT(ActivityContent.Page.class, false),
    FLASHCARD(ActivityContent.Flashcards.class, false),
    MCQ(ActivityContent.Mcq.class, true),
    FILL_BLANK(ActivityContent.FillBlank.class, true),
    MATCH(ActivityContent.Match.class, true),
    ORDER(ActivityContent.Order.class, true),
    NUMERIC(ActivityContent.Numeric.class, true),
    DIALOGUE(ActivityContent.Dialogue.class, true),
    /** Bài viết: không chấm điểm. Trong đề thi giáo viên chấm; trong bài học là luyện tập, em tự bấm cho AI chấm tham khảo. */
    WRITING(ActivityContent.Writing.class, false),
    /** Nói tự do (Nhóm 15): không chấm điểm. Bản ghi chỉ ở máy em, server chỉ nhận "đã nói bao lâu"; chỉ có ở bài học thường. */
    TALK(ActivityContent.Talk.class, false),
    /** Luyện nói (B18): danh sách câu em đọc, mỗi câu chấm qua AI; nộp bài đọc điểm đã lưu ở {@code speaking_scores}. */
    SPEAKING(ActivityContent.Speaking.class, true),
    /** Lập trình Robot trên lưới bằng khối lệnh (B24): server chạy chương trình của em bằng {@link GridRunner}, không tin kết quả của client. */
    CODE_GRID(ActivityContent.CodeGrid.class, true),
    /** Bài đọc hay bài nghe kèm nhiều câu con (B25, IELTS/TOEIC): một bài tập, tối đa 15 câu con, chấm theo tỉ lệ câu con đúng. */
    PASSAGE(ActivityContent.Passage.class, true),
    /** Bài nghe: lời băng (học sinh không thấy khi đang làm), một file âm thanh và câu con cùng khuôn {@link #PASSAGE}, chấm y như vậy. */
    LISTENING(ActivityContent.Listening.class, true),
    /** Lập trình Python hay JavaScript bằng chữ (B27): mã chạy TRÊN TRÌNH DUYỆT của em (runner sandbox), server không chạy mã mà so đầu ra em gửi với đầu ra mong đợi. */
    CODE_TEXT(ActivityContent.CodeText.class, true),
    /** Xưởng App kiểu App Inventor (B28): em thiết kế màn hình và ghép khối; server chỉ kiểm dự án và chấm rubric tất định (không chạy dự án). */
    APP_BUILDER(ActivityContent.AppBuilder.class, true),
    /** Sân khấu Khối (S1, TurboWarp): em ghép khối trong iframe cách ly, file .sb3 lưu ở workshop; server không chạy dự án, chấm rubric từ {@code Sb3Inspector.Facts} đã lưu. */
    BLOCK_STAGE(ActivityContent.Stage.class, true),
    /** Sân khấu Bé (J1, ScratchJr cho em nhỏ): em ghép khối trong trình soạn ScratchJr, file "moov-jr v1" lưu ở workshop; server không chạy dự án, chấm rubric từ {@code JrInspector.Facts} đã lưu. */
    BLOCK_JR(ActivityContent.Jr.class, true);

    private final Class<? extends ActivityContent> contentClass;
    private final boolean scored;

    ActivityType(Class<? extends ActivityContent> contentClass, boolean scored) {
        this.contentClass = contentClass;
        this.scored = scored;
    }

    public Class<? extends ActivityContent> contentClass() {
        return contentClass;
    }

    /**
     * Loại có gợi ý AI (Auto-Hint, B18): đáp án đúng máy chấm được và gợi ý nói được về một câu. Không có cho trang nội dung, thẻ, bài viết hay luyện
     * nói (luyện nói đã có AI chấm riêng). Từ 16/12, ai-service gợi ý được cả MATCH, ORDER, PASSAGE, DIALOGUE.
     * Bài dự án (Nhóm 10, H1: {@link #project}) gợi ý theo tiêu chí còn thiếu, có công tắc riêng {@code ai.project_hint_enabled}.
     */
    public boolean hintable() {
        return this == MCQ || this == FILL_BLANK || this == NUMERIC || this == MATCH || this == ORDER || this == PASSAGE || this == DIALOGUE || project();
    }

    /** Bài dự án chấm theo rubric công khai (Xưởng App, Sân khấu Khối, Sân khấu Bé): gợi ý chỉ nói tiêu chí còn thiếu, không có đáp án để lộ. */
    public boolean project() {
        return this == APP_BUILDER || this == BLOCK_STAGE || this == BLOCK_JR;
    }

    /** Loại không chấm điểm luôn có {@code points = 0}. */
    public boolean scored() {
        return scored;
    }
}
