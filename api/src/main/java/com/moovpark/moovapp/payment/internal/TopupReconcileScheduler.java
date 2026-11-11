package com.moovpark.moovapp.payment.internal;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Chạy {@link TopupReconciler} định kỳ. Test tắt bằng {@code moovapp.payment.reconciler-enabled=false} và gọi tay. */
@Component
@ConditionalOnProperty(name = "moovapp.payment.reconciler-enabled", havingValue = "true", matchIfMissing = true)
class TopupReconcileScheduler {

    private final TopupReconciler reconciler;

    TopupReconcileScheduler(TopupReconciler reconciler) {
        this.reconciler = reconciler;
    }

    @Scheduled(fixedDelayString = "PT5M", initialDelayString = "PT2M")
    void run() {
        reconciler.runOnce();
    }
}
