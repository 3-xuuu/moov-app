package com.moovpark.moovapp.content.internal;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Chạy {@link MediaFileJanitor} mỗi giờ (thường không có việc). Test tắt bằng {@code moovapp.content.media-janitor-enabled=false} và gọi tay. */
@Component
@ConditionalOnProperty(name = "moovapp.content.media-janitor-enabled", havingValue = "true", matchIfMissing = true)
class MediaFileJanitorScheduler {

    private final MediaFileJanitor janitor;

    MediaFileJanitorScheduler(MediaFileJanitor janitor) {
        this.janitor = janitor;
    }

    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT11M")
    void run() {
        janitor.runOnce();
    }
}
