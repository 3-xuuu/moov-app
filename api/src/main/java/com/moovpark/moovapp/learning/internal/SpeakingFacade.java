package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.code.StudentEnrollments;
import com.moovpark.moovapp.content.PublishedCourses;
import com.moovpark.moovapp.learning.StudentLanguages;
import com.moovpark.moovapp.learning.SpeakingScores;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Cửa vào công khai của điểm luyện nói cho module {@code ai}: kiểm tra em chấm được câu này không, rồi ghi điểm ({@link SpeakingScoreStore}). */
@Service
class SpeakingFacade implements SpeakingScores {

    private final StudentEnrollments enrollments;
    private final PublishedCourses published;
    private final ExamStore exams;
    private final SpeakingScoreStore store;
    private final StudentLanguages languages;

    SpeakingFacade(StudentEnrollments enrollments, PublishedCourses published, ExamStore exams, SpeakingScoreStore store, StudentLanguages languages) {
        this.languages = languages;
        this.enrollments = enrollments;
        this.published = published;
        this.exams = exams;
        this.store = store;
    }

    @Override
    @Transactional(readOnly = true)
    public Target resolve(UUID studentId, UUID centerId, UUID courseId, UUID activityId, String itemId, UUID examAttemptId) {
        Opened opened = open(studentId, centerId, courseId, activityId, examAttemptId);
        PublishedCourses.SpeakingItem item = opened.context().items().stream().filter(i -> i.id().equals(itemId)).findFirst().orElseThrow(SpeakingFacade::activityNotFound);
        return new Target(opened.where(), item.text(), opened.context().title());
    }

    @Override
    @Transactional(readOnly = true)
    public List<String> reads(UUID studentId, UUID centerId, UUID courseId, UUID activityId, UUID examAttemptId) {
        Opened opened = open(studentId, centerId, courseId, activityId, examAttemptId);
        Set<String> scored = store.scoredItems(studentId, centerId, activityId, opened.where());
        return opened.context().items().stream().map(PublishedCourses.SpeakingItem::id).filter(scored::contains).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Set<String> scoredItems(UUID studentId, UUID centerId, UUID activityId, UUID context) {
        return store.scoredItems(studentId, centerId, activityId, context);
    }

    /** Bài nói em được mở, và ngữ cảnh ghi điểm của nó. */
    private record Opened(PublishedCourses.SpeakingContext context, UUID where) {
    }

    private Opened open(UUID studentId, UUID centerId, UUID courseId, UUID activityId, UUID examAttemptId) {
        PublishedCourses.SpeakingContext context;
        UUID where;
        if (examAttemptId == null) {
            StudentEnrollments.Entitlement entitlement = enrollments.find(studentId, centerId, courseId)
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Không tìm thấy khoá học."));
            if (!entitlement.activeAt(Instant.now())) {
                throw new ApiException(HttpStatus.FORBIDDEN, "ENROLLMENT_EXPIRED", "Khoá học đã hết hạn. Nhập mã mới để học tiếp.");
            }
            context = published.speakingContext(centerId, courseId, activityId, languages.of(centerId, studentId, courseId, entitlement.language())).orElseThrow(SpeakingFacade::activityNotFound);
            if ("EXAM".equals(context.lessonKind())) {
                throw new ApiException(HttpStatus.CONFLICT, "EXAM_ONLY", "Đây là đề thi: bắt đầu bài thi để làm, không mở từng bài.");
            }
            where = PRACTICE;
        } else {
            ExamStore.Attempt attempt = exams.find(examAttemptId, studentId, centerId).orElseThrow(ExamStore::notFound);
            if (attempt.submitted()) {
                throw new ApiException(HttpStatus.CONFLICT, "EXAM_SUBMITTED", "Bài thi đã nộp.");
            }
            if (attempt.overdue()) {
                throw new ApiException(HttpStatus.CONFLICT, "EXAM_TIME_UP", "Hết giờ làm bài. Phần đã lưu được nộp tự động.");
            }
            // Đề của lần thi là bản đã chốt lúc bắt đầu (version_id): câu hỏi không đổi giữa lúc thi dù giáo viên xuất bản bản mới.
            context = published.speakingContextAt(attempt.versionId(), attempt.courseId(), activityId, attempt.language())
                    .filter(c -> c.lessonId().equals(attempt.lessonId()) && attempt.courseId().equals(courseId)).orElseThrow(SpeakingFacade::activityNotFound);
            where = examAttemptId;
        }
        return new Opened(context, where);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Saved record(UUID studentId, UUID centerId, UUID activityId, String itemId, UUID context, int score) {
        return store.record(studentId, centerId, activityId, itemId, context, score);
    }

    private static ApiException activityNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "ACTIVITY_NOT_FOUND", "Không tìm thấy bài tập.");
    }
}
