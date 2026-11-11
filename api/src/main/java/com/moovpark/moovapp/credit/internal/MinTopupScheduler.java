package com.moovpark.moovapp.credit.internal;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Chạy job mức nạp tối thiểu hằng ngày (B9, plan mục 4.10). Test tắt bằng
 * {@code moovapp.min-topup.job-enabled=false} và gọi {@link MinTopupService#runOnce()} tay.
 *
 * <p>Giờ mặc định 02:15 theo múi giờ Việt Nam, ngoài giờ trung tâm học. Đổi bằng {@code moovapp.min-topup.cron} và
 * {@code moovapp.min-topup.zone}.</p>
 */
@Component
@ConditionalOnProperty(name = "moovapp.min-topup.job-enabled", havingValue = "true", matchIfMissing = true)
class MinTopupScheduler {

    private final MinTopupService service;

    MinTopupScheduler(MinTopupService service) {
        this.service = service;
    }

    @Scheduled(cron = "${moovapp.min-topup.cron:0 15 2 * * *}",
            zone = "${moovapp.min-topup.zone:Asia/Ho_Chi_Minh}")
    void run() {
        service.runOnce();
    }
}
