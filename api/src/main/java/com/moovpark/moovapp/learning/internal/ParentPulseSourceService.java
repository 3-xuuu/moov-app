package com.moovpark.moovapp.learning.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.content.PublishedCourses;
import com.moovpark.moovapp.learning.ParentPulseSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
class ParentPulseSourceService implements ParentPulseSource {

    private record Row(UUID courseId, UUID lessonId, Double percent, Instant submittedAt, JsonNode sections) {
    }

    private final JdbcClient jdbc;
    private final PublishedCourses published;
    private final ObjectMapper json;

    ParentPulseSourceService(JdbcClient jdbc, PublishedCourses published, ObjectMapper json) {
        this.jdbc = jdbc;
        this.published = published;
        this.json = json;
    }

    @Override
    @Transactional(readOnly = true)
    public List<ExamResult> examResults(UUID studentId, UUID centerId, Instant since, Instant until) {
        List<Row> rows = jdbc.sql("""
                        SELECT course_id, lesson_id, submitted_at, result->'sections' AS sections,
                               CASE WHEN points_possible > 0 THEN points_earned * 100.0 / points_possible END AS percent
                          FROM exam_attempts
                         WHERE student_id = :student AND center_id = :center AND status = 'SUBMITTED' AND submitted_at > :since AND submitted_at <= :until
                         ORDER BY submitted_at, id""")
                .param("student", studentId).param("center", centerId).param("since", OffsetDateTime.ofInstant(since, java.time.ZoneOffset.UTC)).param("until", OffsetDateTime.ofInstant(until, java.time.ZoneOffset.UTC))
                .query((rs, i) -> new Row(rs.getObject("course_id", UUID.class), rs.getObject("lesson_id", UUID.class), rs.getBigDecimal("percent") == null ? null : rs.getBigDecimal("percent").doubleValue(),
                        rs.getObject("submitted_at", OffsetDateTime.class).toInstant(), read(rs.getString("sections")))).list();
        // Một lần đọc sườn khoá cho mỗi khoá (đã cache ở PublishedCourses), không phải mỗi lần nộp.
        Map<UUID, Map<UUID, PublishedCourses.LessonOutline>> lessonsByCourse = new HashMap<>();
        List<ExamResult> out = new ArrayList<>();
        for (Row row : rows) {
            Map<UUID, PublishedCourses.LessonOutline> lessons = lessonsByCourse.computeIfAbsent(row.courseId(), course -> {
                Map<UUID, PublishedCourses.LessonOutline> map = new HashMap<>();
                Optional<PublishedCourses.Outline> outline = published.outline(centerId, course);
                outline.ifPresent(o -> o.modules().forEach(m -> m.lessons().forEach(l -> map.put(l.id(), l))));
                return map;
            });
            PublishedCourses.LessonOutline lesson = lessons.get(row.lessonId());
            if (lesson != null && lesson.examConfig() != null && lesson.examConfig().role() != null) {
                // Đề có thang điểm (IELTS, TOEIC) hay bài viết giáo viên chấm: điểm phần trăm của lần nộp chỉ gồm bài chấm tự động nên dễ gây hiểu lầm, không đưa vào thư.
                boolean autoOnly = lesson.examConfig().scoreScale() == null || "NONE".equals(lesson.examConfig().scoreScale());
                out.add(new ExamResult(row.courseId(), row.lessonId(), lesson.examConfig().role(), lesson.title(), autoOnly ? row.percent() : null, row.submittedAt(),
                        autoOnly ? row.sections() : null));
            }
        }
        return out;
    }

    private JsonNode read(String value) {
        if (value == null) {
            return null;
        }
        try {
            return json.readTree(value);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            return null;
        }
    }
}
