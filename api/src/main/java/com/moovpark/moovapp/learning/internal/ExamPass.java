package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.content.PublishedCourses;

/**
 * Đạt hay chưa của một đề (Nhóm 12, E1), hàm thuần dùng chung cho danh sách đề, trạng thái lần thi và chứng chỉ: một chỗ quyết định, để các màn không lệch nhau.
 * Luật lấy từ bản xuất bản của đề (đã chụp, đổi luật ở Studio không làm đổi kết quả của bản em đang thi).
 */
final class ExamPass {

    private ExamPass() {
    }

    /**
     * @param percent điểm phần trăm của lần thi (null nếu đề không có điểm tối đa); @param correct số câu đúng (null nếu lần thi lưu trước E1)
     * @return true nếu đạt theo luật {@code PERCENT} (điểm >= {@code passScore}) hay {@code CORRECT_COUNT} (đúng >= {@code passCount}); thiếu số liệu thì chưa đạt
     */
    static boolean passed(PublishedCourses.ExamRules rules, Double percent, Integer correct) {
        if (rules.byCorrectCount()) {
            return rules.passCount() != null && correct != null && correct >= rules.passCount();
        }
        return percent != null && percent >= rules.passScore();
    }

    /**
     * Em đã đạt đề này chưa, theo lần được tính ({@code scoreCounts}: {@code BEST} lần cao nhất, {@code LAST} lần nộp gần nhất). null nếu em chưa nộp lần nào.
     */
    static Boolean passedByStats(PublishedCourses.ExamRules rules, ExamStore.Stats stats) {
        if (stats.submitted() == 0) {
            return null;
        }
        boolean last = "LAST".equals(rules.scoreCounts());
        return passed(rules, last ? stats.lastPercent() : stats.bestPercent(), last ? stats.lastCorrect() : stats.bestCorrect());
    }
}
