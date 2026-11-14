package com.moovpark.moovapp.learning.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.moovpark.moovapp.content.PublishedCourses;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Làm bài thi (plan mục 4.9, tuần 5, lát B4b). Luồng: {@link #start} (mở hoặc mở lại lần thi đang làm, giờ đếm ngược chạy từ
 * lúc bắt đầu), {@link #saveAnswer} (lưu nháp từng câu, không chấm, không trả đáp án), {@link #submit} (chấm cả đề một lần).
 *
 * <p>Giờ tính ở server ({@code deadline_at}). Hết giờ mà học sinh chưa nộp thì server tự nộp phần đã lưu, nhưng KHÔNG bằng job
 * nền (VM nhỏ): lúc học sinh quay lại, hoặc lúc app lưu/nộp trễ, request đó thấy lần thi quá hạn và chấm nó. Chưa ai quay lại thì
 * lần thi nằm đó ở trạng thái đang làm; không ai bị thiệt vì hết giờ rồi thì không ghi thêm được gì.</p>
 *
 * <p>Giữa lúc thi không có đáp án nào đi ra: đề phát đã bỏ đáp án, lưu nháp không trả gì, kết quả chỉ có sau khi nộp. Vì thế đề
 * thi không đi qua API làm từng bài ({@code PublishedCourses} trả 409 {@code EXAM_ONLY}).</p>
 *
 * <p>Thi lại được (sau khi nộp, bắt đầu một lần mới); chỉ bài tập của lần thi đầu tính điểm vào tiến độ, như mọi bài tập
 * ({@link AttemptStore}). Không giữ kết nối DB trong lúc ký URL media: {@link ExamStore} chỉ mở transaction ngắn từng bước.</p>
 */
@Service
class ExamService {

    private static final Duration WINDOW = Duration.ofHours(1);
    // Đo trên JSON đã escape: bài viết 6.000 ký tự có thể thành 36.000 khi toàn dấu ngoặc kép hay ký tự cần \\u. Cỡ thật của bài viết do
    // ActivityScorer giới hạn (6.000 ký tự gốc); trần này chỉ chặn body bậy bạ.
    private static final int MAX_ANSWER_CHARS = 40_000;

    record Section(String name, List<PublishedCourses.ExamActivity> activities) {
    }

    /**
     * Trạng thái một lần thi. {@code IN_PROGRESS}: có {@code sections} (đề đã bỏ đáp án), {@code answers} đã lưu, {@code deadlineAt}
     * và {@code serverNow} để căn đồng hồ đếm ngược. {@code SUBMITTED}: có {@code result} (điểm theo phần, kết quả từng bài kèm
     * đáp án đúng); {@code autoSubmitted} là hết giờ mà server tự nộp.
     */
    record ExamState(UUID attemptId, String status, boolean autoSubmitted, String lessonTitle, Integer timeLimitMinutes, Instant startedAt,
                     Instant deadlineAt, Instant serverNow, List<Section> sections, Map<UUID, JsonNode> answers, JsonNode result) {
    }

    private final ExamStore store;
    private final PublishedCourses published;
    private final LearningService learning;
    private final RateLimiter limiter;
    private final PlatformSettings settings;

    ExamService(ExamStore store, PublishedCourses published, LearningService learning, RateLimiter limiter, PlatformSettings settings) {
        this.store = store;
        this.published = published;
        this.learning = learning;
        this.limiter = limiter;
        this.settings = settings;
    }

    /**
     * Bắt đầu thi, hoặc mở lại lần đang làm (tải lại trang, đổi máy): cùng {@code deadlineAt}, các câu đã lưu còn nguyên. Một lần
     * thi quá hạn chưa nộp được chấm nốt rồi mới mở lần mới.
     *
     * @throws ApiException 404 {@code COURSE_NOT_FOUND}, 403 {@code ENROLLMENT_EXPIRED}, 404 {@code EXAM_NOT_FOUND} (bài học không
     *                      phải đề thi), 429 {@code RATE_LIMITED}
     */
    ExamState start(UUID studentId, UUID centerId, UUID courseId, UUID lessonId) {
        learning.requireAccess(studentId, centerId, courseId);
        limiter.check(RateLimiter.key("exam-start:student", studentId.toString()), settings.getInt("exam.starts_per_hour"), WINDOW);
        Optional<ExamStore.Attempt> open = store.findOpen(studentId, centerId, lessonId);
        if (open.isPresent() && open.get().overdue()) {
            store.finalizeAttempt(open.get().id(), studentId, centerId, false);
            open = Optional.empty();
        }
        ExamStore.Attempt attempt;
        if (open.isPresent()) {
            attempt = open.get();
        } else {
            PublishedCourses.ExamHead head = published.latestExam(centerId, courseId, lessonId)
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "EXAM_NOT_FOUND", "Không tìm thấy đề thi."));
            attempt = store.start(studentId, centerId, courseId, lessonId, head.versionId(), head.timeLimitMinutes());
        }
        return state(attempt);
    }

    /** Trạng thái một lần thi. Lần thi quá hạn chưa nộp được chấm nốt trước khi trả. */
    ExamState get(UUID studentId, UUID centerId, UUID attemptId) {
        ExamStore.Attempt attempt = store.find(attemptId, studentId, centerId).orElseThrow(ExamStore::notFound);
        if (!attempt.submitted() && attempt.overdue()) {
            attempt = store.finalizeAttempt(attemptId, studentId, centerId, false);
        }
        return state(attempt);
    }

    /**
     * Lưu nháp một câu (gọi lại để sửa). Không chấm và không trả gì về. Chỉ kiểm tra đúng định dạng của loại bài.
     *
     * @throws ApiException 404 {@code EXAM_NOT_FOUND}, 409 {@code EXAM_SUBMITTED}, 409 {@code EXAM_TIME_UP} (quá deadline cộng dung
     *                      sai: phần đã lưu được tự nộp), 404 {@code ACTIVITY_NOT_FOUND}, 400 {@code ANSWER_INVALID}
     */
    void saveAnswer(UUID studentId, UUID centerId, UUID attemptId, UUID activityId, JsonNode answer) {
        limiter.check(RateLimiter.key("exam-save:student", studentId.toString()), settings.getInt("exam.saves_per_hour"), WINDOW);
        if (answer == null || answer.toString().length() > MAX_ANSWER_CHARS) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "ANSWER_INVALID", "Câu trả lời không hợp lệ: thiếu hoặc quá dài.");
        }
        ExamStore.Attempt attempt = store.find(attemptId, studentId, centerId).orElseThrow(ExamStore::notFound);
        requireOpen(attempt);
        published.checkExamAnswer(attempt.versionId(), attempt.courseId(), attempt.lessonId(), activityId, answer);
        if (!store.saveAnswer(attemptId, studentId, centerId, activityId, answer)) {
            lostRace(attemptId, studentId, centerId);
        }
    }

    /**
     * Xoá câu trả lời nháp: học sinh bỏ hết lựa chọn hay xoá trắng bài viết thì câu đó phải thành bỏ trống, không phải nộp câu cũ.
     * Lưu nháp chỉ nhận câu trả lời đủ định dạng nên "chưa trả lời" phải có lệnh riêng. Chung hạn mức với lưu nháp.
     */
    void clearAnswer(UUID studentId, UUID centerId, UUID attemptId, UUID activityId) {
        limiter.check(RateLimiter.key("exam-save:student", studentId.toString()), settings.getInt("exam.saves_per_hour"), WINDOW);
        ExamStore.Attempt attempt = store.find(attemptId, studentId, centerId).orElseThrow(ExamStore::notFound);
        requireOpen(attempt);
        if (!store.clearAnswer(attemptId, studentId, centerId, activityId)) {
            lostRace(attemptId, studentId, centerId);
        }
    }

    /** Nộp cả đề. Nộp lần hai (hay song song) trả đúng kết quả đã có; nộp sau deadline vẫn nhận phần đã lưu, đánh dấu tự nộp. */
    ExamState submit(UUID studentId, UUID centerId, UUID attemptId) {
        return state(store.finalizeAttempt(attemptId, studentId, centerId, true));
    }

    // ── Hỗ trợ ────────────────────────────────────────────────────────────────

    private void requireOpen(ExamStore.Attempt attempt) {
        if (attempt.submitted()) {
            throw new ApiException(HttpStatus.CONFLICT, "EXAM_SUBMITTED", "Bài thi đã nộp.");
        }
        if (attempt.overdue()) {
            store.finalizeAttempt(attempt.id(), attempt.studentId(), attempt.centerId(), false);
            throw timeUp();
        }
    }

    /** Câu UPDATE có điều kiện không ghi được: vừa nộp, hoặc vừa quá giờ giữa hai câu lệnh. */
    private void lostRace(UUID attemptId, UUID studentId, UUID centerId) {
        requireOpen(store.find(attemptId, studentId, centerId).orElseThrow(ExamStore::notFound));
        store.finalizeAttempt(attemptId, studentId, centerId, false);
        throw timeUp();
    }

    private static ApiException timeUp() {
        return new ApiException(HttpStatus.CONFLICT, "EXAM_TIME_UP", "Hết giờ làm bài. Phần đã lưu được nộp tự động.");
    }

    private ExamState state(ExamStore.Attempt attempt) {
        if (attempt.submitted()) {
            return new ExamState(attempt.id(), "SUBMITTED", attempt.autoSubmitted(), null, null, attempt.startedAt(), attempt.deadlineAt(),
                    attempt.serverNow(), null, null, attempt.result());
        }
        PublishedCourses.DeliveredExam exam = published.deliverExam(attempt.versionId(), attempt.courseId(), attempt.lessonId())
                .orElseThrow(() -> new IllegalStateException("Bản " + attempt.versionId() + " không còn đề thi " + attempt.lessonId()));
        // Phần theo thứ tự xuất hiện đầu tiên; bài không đặt phần thuộc phần chung (tên null).
        Map<String, List<PublishedCourses.ExamActivity>> bySection = new LinkedHashMap<>();
        for (PublishedCourses.ExamActivity activity : exam.activities()) {
            bySection.computeIfAbsent(activity.section() == null ? "" : activity.section(), k -> new ArrayList<>()).add(activity);
        }
        List<Section> sections = bySection.entrySet().stream().map(e -> new Section(e.getKey().isEmpty() ? null : e.getKey(), e.getValue())).toList();
        return new ExamState(attempt.id(), "IN_PROGRESS", false, exam.title(), exam.timeLimitMinutes(), attempt.startedAt(), attempt.deadlineAt(),
                attempt.serverNow(), sections, attempt.answers(), null);
    }
}
