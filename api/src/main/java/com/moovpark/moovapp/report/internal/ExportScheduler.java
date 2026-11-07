package com.moovpark.moovapp.report.internal;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Chạy {@link ExportProcessor} và {@link ExportPurger} định kỳ. Test tắt bằng {@code moovapp.report.worker-enabled=false} và gọi tay. */
@Component
@ConditionalOnProperty(name = "moovapp.report.worker-enabled", havingValue = "true", matchIfMissing = true)
class ExportScheduler {

    private final ExportProcessor processor;
    private final ExportPurger purger;

    ExportScheduler(ExportProcessor processor, ExportPurger purger) {
        this.processor = processor;
        this.purger = purger;
    }

    @Scheduled(fixedDelayString = "${moovapp.report.poll-interval:15s}")
    void poll() {
        processor.runOnce();
    }

    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT9M")
    void purge() {
        purger.runOnce();
    }
}
