package com.moovpark.moovapp.notification.internal;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Chạy {@link PushOutboxProcessor} định kỳ. Test tắt bằng {@code moovapp.push.worker-enabled=false} và gọi tay. */
@Component
@ConditionalOnProperty(name = "moovapp.push.worker-enabled", havingValue = "true", matchIfMissing = true)
class PushOutboxScheduler {

    private final PushOutboxProcessor processor;

    PushOutboxScheduler(PushOutboxProcessor processor) {
        this.processor = processor;
    }

    @Scheduled(fixedDelayString = "${moovapp.push.poll-interval:10s}")
    void poll() {
        processor.runOnce();
    }
}
