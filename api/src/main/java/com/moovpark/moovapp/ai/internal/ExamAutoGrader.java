package com.moovpark.moovapp.ai.internal;

import com.moovpark.moovapp.learning.ExamSubmitted;
import com.moovpark.moovapp.learning.ExamWritings;
import com.moovpark.moovapp.shared.error.ApiException;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Em nộp đề thì AI chấm nháp ngay các bài viết có dạng đề, giáo viên chỉ còn duyệt. Điểm chính thức vẫn là điểm giáo viên lưu. Mọi cổng (công tắc, phụ huynh, lượt chấm viết của trung tâm,
 * trần ngày) là của {@link WritingDraftService#create}: bị chặn thì thôi. Hàng đợi nằm trong bộ nhớ: api khởi động lại hay hàng đầy thì giáo viên bấm chấm ở màn chấm bài như trước.
 */
@Component
class ExamAutoGrader {

    private static final Logger log = LoggerFactory.getLogger(ExamAutoGrader.class);

    private final ExamWritings writings;
    private final WritingDraftService drafts;
    // Một luồng: VM nhỏ, và mỗi lượt chờ AI vài chục giây không được giữ luồng của request nộp bài.
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, new ArrayBlockingQueue<>(500),
            task -> new Thread(task, "exam-auto-grader"), (task, pool) -> log.warn("Hàng chờ AI chấm đề đầy, bỏ qua một bài nộp"));

    ExamAutoGrader(ExamWritings writings, WritingDraftService drafts) {
        this.writings = writings;
        this.drafts = drafts;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void onSubmitted(ExamSubmitted event) {
        worker.execute(() -> grade(event.centerId(), event.attemptId()));
    }

    private void grade(UUID centerId, UUID attemptId) {
        try {
            List<UUID> pending = writings.ungradedWritings(centerId, attemptId);
            // Đề không có bài viết chờ chấm thì không đụng tới cổng AI.
            if (pending.isEmpty() || !drafts.enabled()) {
                return;
            }
            for (UUID activityId : pending) {
                // Hàng chờ có thể trễ vài phút: đọc lại để không tốn lượt cho bài giáo viên vừa chấm tay hay vừa bấm AI chấm.
                if (drafts.find(centerId, attemptId, activityId).isPresent() || !writings.ungradedWritings(centerId, attemptId).contains(activityId)) {
                    continue;
                }
                drafts.guide(centerId, attemptId, activityId).ifPresent(guide -> {
                    try {
                        drafts.create(centerId, null, attemptId, activityId,
                                new WritingDraftService.Command(guide.rubric(), guide.taskType(), guide.contentPoints(), guide.visualFacts(), "vi"));
                    } catch (ApiException e) {
                        log.info("AI không tự chấm một bài viết: {}", e.code());
                    }
                });
            }
        } catch (RuntimeException e) {
            // Chỉ tên lỗi: thông điệp có thể chứa bài của em.
            log.warn("AI tự chấm đề lỗi: {}", e.getClass().getSimpleName());
        }
    }

    @PreDestroy
    void stop() {
        worker.shutdownNow();
    }
}
