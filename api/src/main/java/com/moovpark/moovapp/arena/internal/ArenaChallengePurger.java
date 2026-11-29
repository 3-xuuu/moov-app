package com.moovpark.moovapp.arena.internal;

import com.moovpark.moovapp.platform.PlatformSettings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Dọn thách đấu bằng mã (B23), mỗi giờ: thách đấu mở đã hết hạn thì huỷ (nhả mã và chỗ của hai em), thách đấu đã xong quá {@code arena.challenge_keep_days} ngày thì xoá. Một transaction
 * giữ {@code pg_try_advisory_xact_lock}: hai instance chạy cùng lúc thì một bên bỏ qua, instance chết không giữ khoá. Hết hạn vẫn tính lúc đọc ({@code expires_at}), nên job chỉ dọn chứ
 * không quyết định gì.
 */
@Component
class ArenaChallengePurger {

    private static final Logger log = LoggerFactory.getLogger(ArenaChallengePurger.class);

    /** Khoá advisory của job (chữ "ACHP"). Mỗi job dùng một khoá riêng. */
    static final long LOCK_KEY = 0x41434850L;

    private final ArenaChallengeStore store;
    private final PlatformSettings settings;
    private final JdbcClient jdbc;
    private final TransactionTemplate tx;

    ArenaChallengePurger(ArenaChallengeStore store, PlatformSettings settings, JdbcClient jdbc, TransactionTemplate tx) {
        this.store = store;
        this.settings = settings;
        this.jdbc = jdbc;
        this.tx = tx;
    }

    @Scheduled(cron = "0 25 * * * *", zone = "Asia/Ho_Chi_Minh")
    void scheduled() {
        try {
            int removed = runOnce();
            if (removed > 0) {
                log.info("Đã dọn {} thách đấu Đấu trường", removed);
            }
        } catch (RuntimeException e) {
            // Lỗi một giờ không được làm hỏng lịch: giờ sau chạy lại.
            log.warn("Dọn thách đấu Đấu trường lỗi", e);
        }
    }

    /** @return số thách đấu đã huỷ cộng số đã xoá */
    int runOnce() {
        Integer total = tx.execute(status -> {
            boolean locked = Boolean.TRUE.equals(jdbc.sql("SELECT pg_try_advisory_xact_lock(:key)").param("key", LOCK_KEY).query(Boolean.class).single());
            if (!locked) {
                log.info("Instance khác đang dọn thách đấu Đấu trường, bỏ qua.");
                return 0;
            }
            return store.expire() + store.deleteOlderThan(settings.getInt("arena.challenge_keep_days"));
        });
        return total == null ? 0 : total;
    }
}
