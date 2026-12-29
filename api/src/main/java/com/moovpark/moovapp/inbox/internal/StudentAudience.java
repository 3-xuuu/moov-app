package com.moovpark.moovapp.inbox.internal;

import com.moovpark.moovapp.code.StudentEnrollments;
import com.moovpark.moovapp.student.StudentProfiles;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Người nhận thông báo của trung tâm: em còn hạn học ở chính trung tâm đó và hồ sơ chưa bị phụ huynh khoá. Một chỗ cho cả số em báo trước
 * lúc gửi lẫn lượt gửi thật, để hai con số không nói khác nhau.
 */
@Component
class StudentAudience {

    /** @param last con trỏ của trang sau (em cuối đã xét, kể cả em bị lọc); {@code done}: không còn em nào sau trang này */
    record Page(List<UUID> recipients, UUID last, boolean done) {
    }

    private static final int COUNT_PAGE = 5_000;

    private final StudentEnrollments enrollments;
    private final StudentProfiles profiles;

    StudentAudience(StudentEnrollments enrollments, StudentProfiles profiles) {
        this.enrollments = enrollments;
        this.profiles = profiles;
    }

    /** @param courseId null là cả trung tâm; {@code after} null là trang đầu */
    Page page(UUID centerId, UUID courseId, UUID after, int limit) {
        List<UUID> students = enrollments.activeStudents(centerId, courseId, after, limit);
        Set<UUID> unlocked = profiles.unlocked(students);
        return new Page(students.stream().filter(unlocked::contains).toList(), students.isEmpty() ? after : students.get(students.size() - 1),
                students.size() < limit);
    }

    long count(UUID centerId, UUID courseId) {
        long total = 0;
        Page page = new Page(List.of(), null, false);
        while (!page.done()) {
            page = page(centerId, courseId, page.last(), COUNT_PAGE);
            total += page.recipients().size();
        }
        return total;
    }
}
