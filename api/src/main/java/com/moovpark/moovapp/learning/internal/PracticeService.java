package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.code.StudentEnrollments;
import com.moovpark.moovapp.content.PublishedCourses;
import com.moovpark.moovapp.learning.StudentLanguages;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Màn Luyện nói và Luyện viết (C6): các bài có loại bài tập đó trong BẢN XUẤT BẢN mới nhất của các khoá CÒN HẠN của học sinh ở một trung tâm. Lấy từ {@link PublishedCourses#outlines}
 * (cache), nên số câu SQL cố định: một câu quyền học, một câu (hoặc cache) các dàn bài, một câu bài đã làm (không phụ thuộc số khoá).
 *
 * <p>SPEAKING là bài tập trong bài học thường (hoặc đề); WRITING chỉ có trong đề thi (V70), nên Luyện viết là danh sách ĐỀ có phần Viết. Chỉ liệt kê và dẫn vào bài/đề: làm bài, chấm và
 * lưu điểm vẫn do các endpoint hiện có (bài học, đề thi), không thêm đường chấm mới.</p>
 */
@Service
class PracticeService {

    static final String SPEAKING = "SPEAKING";
    static final String WRITING = "WRITING";

    /**
     * @param activities số bài tập loại đó trong bài; @param activitiesDone số bài em đã làm trong số đó
     * @param lessonKind {@code STANDARD} hay {@code EXAM}; @param timeLimitMinutes giờ làm bài nếu là đề
     */
    record PracticeItem(UUID courseId, String courseTitle, String world, UUID lessonId, String lessonTitle, String lessonKind, Integer timeLimitMinutes, int activities, int activitiesDone) {
    }

    record Practice(String type, List<PracticeItem> items) {
    }

    private final JdbcClient jdbc;
    private final StudentEnrollments enrollments;
    private final PublishedCourses published;
    private final StudentLanguages languages;

    PracticeService(JdbcClient jdbc, StudentEnrollments enrollments, PublishedCourses published, StudentLanguages languages) {
        this.languages = languages;
        this.jdbc = jdbc;
        this.enrollments = enrollments;
        this.published = published;
    }

    /** @param type {@link #SPEAKING} hoặc {@link #WRITING} (controller đã kiểm) */
    // Cố ý KHÔNG @Transactional (như HomeService): `PublishedCourses.outlines` có thể phải phân tích một bản xuất bản lớn lúc cache nguội, không giữ kết nối DB suốt thời gian đó. Ba lần đọc độc lập.
    Practice list(UUID studentId, UUID centerId, String type) {
        Instant now = Instant.now();
        List<StudentEnrollments.Entitlement> active = enrollments.list(studentId, centerId).stream().filter(entitlement -> entitlement.activeAt(now)).toList();
        Map<UUID, PublishedCourses.Outline> outlines = languages.outlines(centerId, studentId, active.stream().map(StudentEnrollments.Entitlement::courseId).toList(), LearningService.chosenLanguages(active));
        Set<UUID> done = new HashSet<>(jdbc.sql("SELECT activity_id FROM activity_progress WHERE student_id = :student AND center_id = :center")
                .param("student", studentId).param("center", centerId).query(UUID.class).list());

        List<PracticeItem> items = new ArrayList<>();
        // Theo thứ tự quyền học (hạn xa nhất trước), rồi thứ tự chương và bài trong khoá.
        for (StudentEnrollments.Entitlement entitlement : active) {
            PublishedCourses.Outline outline = outlines.get(entitlement.courseId());
            if (outline == null) {
                continue;
            }
            for (PublishedCourses.ModuleOutline module : outline.modules()) {
                for (PublishedCourses.LessonOutline lesson : module.lessons()) {
                    // Viết chỉ có trong đề thi; nói thì ở bài nào cũng được.
                    if (WRITING.equals(type) && !"EXAM".equals(lesson.kind())) {
                        continue;
                    }
                    List<PublishedCourses.ActivityOutline> matching = lesson.activities().stream().filter(activity -> type.equals(activity.type())).toList();
                    if (matching.isEmpty()) {
                        continue;
                    }
                    int doneCount = (int) matching.stream().filter(activity -> done.contains(activity.id())).count();
                    items.add(new PracticeItem(outline.courseId(), outline.title(), outline.world(), lesson.id(), lesson.title(), lesson.kind(), lesson.timeLimitMinutes(), matching.size(), doneCount));
                }
            }
        }
        return new Practice(type, items);
    }
}
