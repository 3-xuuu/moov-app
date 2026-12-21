package com.moovpark.moovapp.learning;

import com.moovpark.moovapp.content.PublishedCourses;
import com.moovpark.moovapp.learning.internal.GamificationBadges;
import com.moovpark.moovapp.platform.PlatformSettings;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Số liệu học tập của MỘT em ở MỘT trung tâm cho chế độ phụ huynh và báo cáo tuần (B16, module {@code family}). Chỉ đọc các bảng cộng dồn
 * ({@code study_days}, {@code student_stats}, {@code activity_progress}), không quét lần nộp bài. Chỉ dòng của chính (học sinh, trung tâm) được truyền vào.
 */
@Service
public class ParentReports {

    /** @param current 0 nếu chuỗi đã đứt (nghỉ quá `gamification.streak_grace_days` ngày) */
    public record Streak(int current, int best, boolean activeToday) {
    }

    /** {@code scored}: số bài CÓ điểm đã làm lần đầu; {@code correct}: số bài đúng hoàn toàn ngay lần đầu. */
    public record Accuracy(int scored, int correct) {
    }

    public record BadgeEarned(String badge, String scope, Instant earnedAt) {
    }

    public record LessonDone(UUID lessonId, Instant completedAt) {
    }

    /**
     * Tiến độ một khoá của em, tính trên bản xuất bản mới nhất. Bài học xong khi mọi bài tập của nó đã làm; {@code completedAt} của bài học là lúc
     * làm xong bài tập cuối.
     */
    public record CourseCompletion(UUID courseId, int lessonsDone, int lessonsTotal, int activitiesDone, int activitiesTotal, List<LessonDone> doneLessons) {

        public int percent() {
            return activitiesTotal == 0 ? 0 : (int) Math.round(100.0 * activitiesDone / activitiesTotal);
        }
    }

    private final JdbcClient jdbc;
    private final PublishedCourses published;
    private final PlatformSettings platform;

    ParentReports(JdbcClient jdbc, PublishedCourses published, PlatformSettings platform) {
        this.platform = platform;
        this.jdbc = jdbc;
        this.published = published;
    }

    /** Chuỗi ngày học hiện tại và dài nhất; chuỗi còn sống theo {@link StreakRules} (như {@code /progress}). */
    @Transactional(readOnly = true)
    public Streak streak(UUID studentId, UUID centerId, LocalDate today) {
        int grace = platform.getInt("gamification.streak_grace_days");
        return jdbc.sql("SELECT streak_current, streak_best, last_active_date FROM student_stats WHERE student_id = :student AND center_id = :center")
                .param("student", studentId).param("center", centerId)
                .query((rs, i) -> {
                    LocalDate last = rs.getObject("last_active_date", LocalDate.class);
                    boolean alive = StreakRules.alive(last, today, grace);
                    return new Streak(alive ? rs.getInt("streak_current") : 0, rs.getInt("streak_best"), last != null && !last.isBefore(today));
                })
                .optional().orElse(new Streak(0, 0, false));
    }

    /** Độ đúng lần đầu trong [from, to] (ngày theo múi giờ trung tâm). Một câu SELECT. */
    @Transactional(readOnly = true)
    public Accuracy accuracy(UUID studentId, UUID centerId, LocalDate from, LocalDate to) {
        return jdbc.sql("""
                        SELECT COALESCE(sum(scored_done), 0) AS scored, COALESCE(sum(first_correct), 0) AS correct FROM study_days
                         WHERE student_id = :student AND center_id = :center AND day BETWEEN :from AND :to""")
                .param("student", studentId).param("center", centerId).param("from", from).param("to", to)
                .query((rs, i) -> new Accuracy(rs.getInt("scored"), rs.getInt("correct"))).single();
    }

    /** Huy hiệu em đã mở ở trung tâm này, cũ nhất trước. */
    @Transactional(readOnly = true)
    public List<BadgeEarned> badges(UUID studentId, UUID centerId) {
        return jdbc.sql("SELECT badge, scope, earned_at FROM student_badges WHERE student_id = :student AND center_id = :center ORDER BY earned_at, badge")
                .param("student", studentId).param("center", centerId)
                .query((rs, i) -> new BadgeEarned(rs.getString("badge"), rs.getString("scope"), rs.getObject("earned_at", OffsetDateTime.class).toInstant())).list();
    }

    /** Số loại huy hiệu hiện có (mẫu số của "đã mở X huy hiệu"). */
    public int badgeKinds() {
        return GamificationBadges.kinds();
    }

    /**
     * Tiến độ các khoá của em: hai câu SELECT cố định (sườn các khoá và các bài tập đã làm), không theo số khoá. Khoá chưa xuất bản hay đã gỡ vắng
     * trong kết quả.
     */
    @Transactional(readOnly = true)
    public Map<UUID, CourseCompletion> completion(UUID studentId, UUID centerId, Collection<UUID> courseIds) {
        Map<UUID, CourseCompletion> out = new HashMap<>();
        if (courseIds.isEmpty()) {
            return out;
        }
        Map<UUID, PublishedCourses.Outline> outlines = published.outlines(centerId, courseIds);
        Map<UUID, Instant> done = new HashMap<>();
        jdbc.sql("SELECT activity_id, completed_at FROM activity_progress WHERE student_id = :student AND center_id = :center AND course_id IN (:courses)")
                .param("student", studentId).param("center", centerId).param("courses", outlines.keySet().isEmpty() ? courseIds : outlines.keySet())
                .query((rs, i) -> done.put(rs.getObject("activity_id", UUID.class), rs.getObject("completed_at", OffsetDateTime.class).toInstant())).list();
        for (PublishedCourses.Outline outline : outlines.values()) {
            int lessonsTotal = 0;
            int activitiesTotal = 0;
            int activitiesDone = 0;
            List<LessonDone> doneLessons = new ArrayList<>();
            Set<UUID> seen = new HashSet<>();
            for (PublishedCourses.ModuleOutline module : outline.modules()) {
                for (PublishedCourses.LessonOutline lesson : module.lessons()) {
                    if (!seen.add(lesson.id())) {
                        continue;
                    }
                    lessonsTotal++;
                    Instant last = null;
                    int lessonDone = 0;
                    for (PublishedCourses.ActivityOutline activity : lesson.activities()) {
                        activitiesTotal++;
                        Instant at = done.get(activity.id());
                        if (at != null) {
                            activitiesDone++;
                            lessonDone++;
                            last = last == null || at.isAfter(last) ? at : last;
                        }
                    }
                    if (!lesson.activities().isEmpty() && lessonDone == lesson.activities().size()) {
                        doneLessons.add(new LessonDone(lesson.id(), last));
                    }
                }
            }
            out.put(outline.courseId(), new CourseCompletion(outline.courseId(), doneLessons.size(), lessonsTotal, activitiesDone, activitiesTotal, doneLessons));
        }
        return out;
    }
}
