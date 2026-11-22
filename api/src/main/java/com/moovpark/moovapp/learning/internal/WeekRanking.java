package com.moovpark.moovapp.learning.internal;

/**
 * Luật xếp hạng tuần dùng chung cho các job (trao huy hiệu top tuần, chụp hạng để báo lên hạng): chỉ em có biệt danh, có XP và không bị phụ huynh ẩn
 * khỏi bảng xếp hạng ({@code student_stats.leaderboard_hidden}, B16), XP giảm dần
 * rồi biệt danh. Biệt danh duy nhất trong trung tâm không phân biệt hoa thường ({@code ux_student_stats_nickname}) nên thứ tự luôn xác định.
 * {@link Gamification#leaderboard} có câu riêng vì còn lọc theo khoá và ghép món đang mặc: đổi luật thì đổi cả hai.
 */
final class WeekRanking {

    private WeekRanking() {
    }

    /** Câu SELECT {@code (student_id, rnk)} của MỘT (trung tâm, tuần); tham số {@code :center}, {@code :week}. Dùng như bảng con. */
    static final String RANKED = """
            SELECT w.student_id, row_number() OVER (ORDER BY sum(w.xp) DESC, lower(s.nickname)) AS rnk
              FROM weekly_xp w
              JOIN student_stats s ON s.student_id = w.student_id AND s.center_id = w.center_id
             WHERE w.center_id = :center AND w.week_start = :week AND s.nickname IS NOT NULL AND NOT s.leaderboard_hidden
             GROUP BY w.student_id, s.nickname
            HAVING sum(w.xp) > 0""";
}
