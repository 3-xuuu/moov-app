package com.moovpark.moovapp.certificate.internal;

import com.moovpark.moovapp.learning.CourseResultChanged;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Sau khi một bài thi hay kết quả dự án đã commit: báo nếu em vừa đủ điều kiện. Chạy trên MỘT luồng riêng: lúc "sau commit" luồng của request vẫn giữ kết nối DB, mở thêm kết nối ngay tại đó thì
 * một lớp nộp bài cùng lúc làm cạn pool và treo cả api. Lỗi ở đây không được làm hỏng việc nộp bài hay chấm bài. Test chạy thẳng trên luồng gọi ({@code eligibility-async=false}).
 */
@Component
class CertificateEligibilityListener {

    private static final Logger log = LoggerFactory.getLogger(CertificateEligibilityListener.class);

    private final CertificateService service;
    private final ExecutorService worker;

    CertificateEligibilityListener(CertificateService service, @Value("${moovapp.certificate.eligibility-async:true}") boolean async) {
        this.service = service;
        this.worker = async ? Executors.newSingleThreadExecutor(Thread.ofPlatform().name("cert-eligible").daemon().factory()) : null;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void on(CourseResultChanged event) {
        if (worker == null) {
            announce(event);
        } else {
            worker.execute(() -> announce(event));
        }
    }

    private void announce(CourseResultChanged event) {
        try {
            service.announceIfEligible(event.studentId(), event.centerId(), event.courseId());
        } catch (RuntimeException e) {
            log.warn("Không báo được đủ điều kiện chứng chỉ cho khoá {}", event.courseId(), e);
        }
    }

    @PreDestroy
    void stop() {
        if (worker != null) {
            worker.shutdown();
        }
    }
}
