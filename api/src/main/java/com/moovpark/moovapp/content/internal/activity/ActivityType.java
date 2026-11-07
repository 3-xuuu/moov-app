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
    /** Bài viết, chỉ dùng trong đề thi: lưu bài cho giáo viên xem, không chấm điểm. */
    WRITING(ActivityContent.Writing.class, false);

    private final Class<? extends ActivityContent> contentClass;
    private final boolean scored;

    ActivityType(Class<? extends ActivityContent> contentClass, boolean scored) {
        this.contentClass = contentClass;
        this.scored = scored;
    }

    public Class<? extends ActivityContent> contentClass() {
        return contentClass;
    }

    /** Loại không chấm điểm luôn có {@code points = 0}. */
    public boolean scored() {
        return scored;
    }
}
