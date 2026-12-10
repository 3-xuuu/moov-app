package com.moovpark.moovapp.payment.internal;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Chạy {@link TopupReconciler} định kỳ. Test tắt bằng {@code moovapp.payment.reconciler-enabled=false} và gọi tay. */
@Component
@ConditionalOnProperty(name = "moovapp.payment.reconciler-enabled", havingValue = "true", matchIfMissing = true)
class TopupReconcileScheduler {

    private final TopupReconciler reconciler;
    private final IpnLogPurger purger;

    private final BankFeedService bankFeeds;

    TopupReconcileScheduler(TopupReconciler reconciler, IpnLogPurger purger, BankFeedService bankFeeds) {
        this.bankFeeds = bankFeeds;
        this.reconciler = reconciler;
        this.purger = purger;
    }

    @Scheduled(fixedDelayString = "PT5M", initialDelayString = "PT2M")
    void run() {
        reconciler.runOnce();
    }

    @Scheduled(fixedDelayString = "PT6H", initialDelayString = "PT10M")
    void purgeIpnLog() {
        purger.runOnce();
    }

    @Scheduled(fixedDelayString = "PT6H", initialDelayString = "PT12M")
    void purgeBankFeedEvents() {
        bankFeeds.purge();
    }
}
