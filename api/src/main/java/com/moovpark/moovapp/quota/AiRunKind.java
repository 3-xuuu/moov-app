package com.moovpark.moovapp.quota;

/** Hai nhóm lượt soạn bài bằng AI, đếm riêng. */
public enum AiRunKind {
    /** Sinh bài cho một bài học, lập dàn bài ({@code ai.studio_jobs_per_day}). */
    LESSON("ai-studio:center", "ai.studio_jobs_per_day", "lesson_runs"),
    /** Tạo bài tập cả khoá, tạo đề thi, dịch khoá ({@code ai.studio_course_jobs_per_day}). */
    COURSE("ai-studio-course:center", "ai.studio_course_jobs_per_day", "course_runs");

    final String limiterPrefix;
    final String setting;
    /** Cột của {@code quota_ai_balances}: hằng trong code, ghép vào SQL an toàn. */
    final String column;

    AiRunKind(String limiterPrefix, String setting, String column) {
        this.limiterPrefix = limiterPrefix;
        this.setting = setting;
        this.column = column;
    }
}
