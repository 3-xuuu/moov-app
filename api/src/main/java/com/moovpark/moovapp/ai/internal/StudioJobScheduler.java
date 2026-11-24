package com.moovpark.moovapp.ai.internal;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Chạy {@link StudioJobProcessor} định kỳ. Test tắt bằng {@code moovapp.ai.studio-worker-enabled=false} và gọi tay. */
@Component
@ConditionalOnProperty(name = "moovapp.ai.studio-worker-enabled", havingValue = "true", matchIfMissing = true)
class StudioJobScheduler {

    private final StudioJobProcessor processor;

    StudioJobScheduler(StudioJobProcessor processor) {
        this.processor = processor;
    }

    @Scheduled(fixedDelayString = "${moovapp.ai.studio-poll-interval:10s}")
    void poll() {
        processor.runOnce();
    }
}
