package com.moovpark.moovapp.notification.internal;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Chạy {@link EmailOutboxProcessor} định kỳ. Test tắt bằng {@code moovapp.email.worker-enabled=false} và gọi tay. */
@Component
@EnableScheduling
@ConditionalOnProperty(name = "moovapp.email.worker-enabled", havingValue = "true", matchIfMissing = true)
class EmailOutboxScheduler {

    private final EmailOutboxProcessor processor;

    EmailOutboxScheduler(EmailOutboxProcessor processor) {
        this.processor = processor;
    }

    @Scheduled(fixedDelayString = "${moovapp.email.poll-interval:10s}")
    void poll() {
        processor.runOnce();
    }
}
