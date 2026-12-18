package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.platform.PlatformSettings;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Bảng {@code study_days} (V40, plan GĐ2 B11): mỗi (học sinh, trung tâm, ngày, bài học) một dòng cộng dồn, cho lịch sử học và
 * dashboard phụ huynh. Ghi trong cùng transaction với lần nộp bài; đọc không bao giờ quét {@code activity_attempts}.
 *
 * <p>Ngày do người gọi tính theo múi giờ của trung tâm và truyền vào, rồi lưu thẳng.</p>
 */
@Service
class StudyDays {

    /** Một lần nộp mới (không phải gửi lại) của một bài tập. Các số đếm chỉ có nghĩa ở lần làm đầu ({@code first}). */
    record Entry(UUID studentId, UUID centerId, UUID courseId, UUID lessonId, LocalDate day, boolean first, int points, int pointsPossible, boolean correct, int xp, int activeMs) {
    }

    record Row(LocalDate day, UUID courseId, UUID lessonId, int activitiesDone, int scoredDone, int firstPoints, int maxPoints, int firstCorrect, int xp, int activeMs) {
    }

    private final JdbcClient jdbc;
    private final PlatformSettings settings;

    StudyDays(JdbcClient jdbc, PlatformSettings settings) {
        this.jdbc = jdbc;
        this.settings = settings;
    }

    /** Cộng một lần nộp vào ngày học. Chạy trong transaction nộp bài: một câu upsert, không đọc trước. */
    @Transactional(propagation = Propagation.MANDATORY)
    void record(Entry entry) {
        // Làm lại (không phải lần đầu): cộng thời gian và XP (phần chênh so với điểm cao nhất, nếu có); số bài, điểm và độ chính xác chỉ ở lần làm đầu (V40, ràng buộc
        // `ck_study_days_counts`: điểm không vượt mẫu số, đúng không vượt số bài chấm).
        // Bài không chấm điểm (điểm tối đa 0) đếm vào activities_done nhưng không vào scored_done và first_correct.
        boolean scored = entry.pointsPossible() > 0;
        int done = entry.first() ? 1 : 0;
        int scoredDone = entry.first() && scored ? 1 : 0;
        int points = entry.first() ? entry.points() : 0;
        int possible = entry.first() ? entry.pointsPossible() : 0;
        int correct = entry.first() && scored && entry.correct() ? 1 : 0;
        int dayCap = settings.getInt("learning.max_active_ms_per_day");
        // Trần theo dòng ngày: thời gian do client đo, trần theo lần nộp không đủ chặn một client gửi 600.000 ms mỗi lần (hạn mức 600 lần/giờ).
        jdbc.sql("""
                        INSERT INTO study_days (student_id, center_id, day, lesson_id, course_id, activities_done, scored_done, first_points, max_points, first_correct, xp, active_ms)
                        VALUES (:student, :center, :day, :lesson, :course, :done, :scoredDone, :points, :possible, :correct, :xp, LEAST(:ms, :cap))
                        ON CONFLICT (student_id, center_id, day, lesson_id) DO UPDATE SET
                            activities_done = study_days.activities_done + EXCLUDED.activities_done,
                            scored_done = study_days.scored_done + EXCLUDED.scored_done,
                            first_points = study_days.first_points + EXCLUDED.first_points,
                            max_points = study_days.max_points + EXCLUDED.max_points,
                            first_correct = study_days.first_correct + EXCLUDED.first_correct,
                            xp = study_days.xp + EXCLUDED.xp,
                            active_ms = LEAST(study_days.active_ms::bigint + EXCLUDED.active_ms, :cap),
                            updated_at = now()""")
                .param("student", entry.studentId()).param("center", entry.centerId()).param("day", entry.day()).param("lesson", entry.lessonId())
                .param("course", entry.courseId()).param("done", done).param("scoredDone", scoredDone).param("points", points).param("possible", possible)
                .param("correct", correct).param("xp", entry.xp()).param("ms", entry.activeMs()).param("cap", dayCap).update();
    }

    /** Thời gian làm đề thi, cộng MỘT lần lúc chấm. Dòng đã có (các câu của đề vừa ghi) thì chỉ cộng thời gian. */
    @Transactional(propagation = Propagation.MANDATORY)
    void addExamTime(UUID studentId, UUID centerId, UUID courseId, UUID lessonId, LocalDate day, int activeMs) {
        record(new Entry(studentId, centerId, courseId, lessonId, day, false, 0, 0, false, 0, activeMs));
    }

    /** Các dòng ngày học trong [from, to], ngày mới nhất trước. Một câu SELECT; {@code limit} chặn câu hỏi rộng kéo cả bảng. */
    @Transactional(readOnly = true)
    List<Row> between(UUID studentId, UUID centerId, LocalDate from, LocalDate to, int limit) {
        return jdbc.sql("""
                        SELECT day, course_id, lesson_id, activities_done, scored_done, first_points, max_points, first_correct, xp, active_ms
                          FROM study_days
                         WHERE student_id = :student AND center_id = :center AND day BETWEEN :from AND :to
                         ORDER BY day DESC, updated_at DESC, lesson_id
                         LIMIT :limit""")
                .param("student", studentId).param("center", centerId).param("from", from).param("to", to).param("limit", limit)
                .query((rs, i) -> new Row(rs.getObject("day", LocalDate.class), rs.getObject("course_id", UUID.class), rs.getObject("lesson_id", UUID.class),
                        rs.getInt("activities_done"), rs.getInt("scored_done"), rs.getInt("first_points"), rs.getInt("max_points"), rs.getInt("first_correct"),
                        rs.getInt("xp"), rs.getInt("active_ms")))
                .list();
    }

    /** Những ngày có học trong [from, to], tăng dần. Dòng chỉ có thời gian (làm lại) cũng tính là ngày có học. */
    @Transactional(readOnly = true)
    List<LocalDate> daysBetween(UUID studentId, UUID centerId, LocalDate from, LocalDate to) {
        return jdbc.sql("SELECT DISTINCT day FROM study_days WHERE student_id = :student AND center_id = :center AND day BETWEEN :from AND :to ORDER BY day")
                .param("student", studentId).param("center", centerId).param("from", from).param("to", to)
                .query(LocalDate.class).list();
    }
}
