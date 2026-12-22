package com.moovpark.moovapp.certificate.internal;

import com.moovpark.moovapp.learning.CourseResultChanged;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/** Sau khi một bài thi hay kết quả dự án đã commit: báo nếu em vừa đủ điều kiện. Lỗi ở đây không được làm hỏng việc nộp bài hay chấm bài. */
@Component
class CertificateEligibilityListener {

    private static final Logger log = LoggerFactory.getLogger(CertificateEligibilityListener.class);

    private final CertificateService service;

    CertificateEligibilityListener(CertificateService service) {
        this.service = service;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void on(CourseResultChanged event) {
        try {
            service.announceIfEligible(event.studentId(), event.centerId(), event.courseId());
        } catch (RuntimeException e) {
            log.warn("Không báo được đủ điều kiện chứng chỉ cho khoá {}", event.courseId(), e);
        }
    }
}
