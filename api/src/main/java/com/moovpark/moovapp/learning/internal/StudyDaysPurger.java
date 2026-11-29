package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.platform.PlatformSettings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.ZoneId;

/**
 * Xoá {@code study_days} của các ngày quá cũ (setting {@code learning.study_days_keep_days}, G0f). Bảng có một dòng cho mỗi (học sinh, trung tâm, ngày, bài học)
 * nên phình theo số ngày học của mọi em. Cùng kiểu {@link QuestProgressPurger}: một transaction giữ {@code pg_try_advisory_xact_lock}, xoá từng lô nhỏ, mốc cắt
 * tính bằng giờ Việt Nam ở Java (ngày của dòng là ngày theo múi giờ từng trung tâm, lệch tối đa vài giờ so với mốc này, không đáng kể với hạn giữ hàng trăm ngày).
 *
 * <p>Hệ quả: {@code StudentReports.lessonAccuracy} cộng mọi dòng của khoá (không giới hạn ngày), nên độ đúng theo bài học chỉ tính trong cửa sổ giữ. Setting không
 * được thấp hơn 730 ({@code SettingValidator}): quyền học tối đa 12 tháng cộng một lần gia hạn, và lịch sử học (tối đa 366 ngày) đọc cùng bảng. Chỉ mục
 * {@code ix_study_days_day} (V61) để câu chọn dòng cũ không quét cả bảng.
 */
@Component
class StudyDaysPurger {

    private static final Logger log = LoggerFactory.getLogger(StudyDaysPurger.class);
    static final int BATCH = 5_000;
    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    /** Khoá advisory của job (chữ "SDPG"). Mỗi job dùng một khoá riêng. */
    static final long LOCK_KEY = 0x53445047L;

    private final JdbcClient jdbc;
    private final PlatformSettings settings;
    private final TransactionTemplate tx;

    StudyDaysPurger(JdbcClient jdbc, PlatformSettings settings, TransactionTemplate tx) {
        this.jdbc = jdbc;
        this.settings = settings;
        this.tx = tx;
    }

    @Scheduled(cron = "0 0 3 * * *", zone = "Asia/Ho_Chi_Minh")
    void scheduled() {
        try {
            int deleted = runOnce();
            if (deleted > 0) {
                log.info("Đã dọn {} dòng study_days", deleted);
            }
        } catch (RuntimeException e) {
            // Lỗi một đêm không được làm hỏng lịch: đêm sau chạy lại.
            log.warn("Dọn study_days lỗi", e);
        }
    }

    /**
     * Một transaction giữ {@code pg_try_advisory_xact_lock}: hai instance chạy cùng lúc thì một bên bỏ qua, instance chết không giữ khoá (AGENTS.md, mục API).
     * Không ai cộng vào ngày cũ (ngày của lần nộp luôn là hôm nay theo múi giờ trung tâm), nên xoá cả lô lớn trong một transaction chỉ thêm khoá dòng của chính các dòng cũ.
     *
     * @return số dòng đã xoá
     */
    int runOnce() {
        Integer deleted = tx.execute(status -> {
            boolean locked = Boolean.TRUE.equals(jdbc.sql("SELECT pg_try_advisory_xact_lock(:key)").param("key", LOCK_KEY).query(Boolean.class).single());
            if (!locked) {
                log.info("Instance khác đang dọn study_days, bỏ qua.");
                return 0;
            }
            return purge();
        });
        return deleted == null ? 0 : deleted;
    }

    private int purge() {
        LocalDate cutoff = LocalDate.now(ZONE).minusDays(settings.getInt("learning.study_days_keep_days"));
        int total = 0;
        int batch;
        do {
            batch = jdbc.sql("""
                            DELETE FROM study_days WHERE ctid IN (
                                SELECT ctid FROM study_days WHERE day < :cutoff LIMIT :batch)""")
                    .param("cutoff", cutoff).param("batch", BATCH).update();
            total += batch;
        } while (batch == BATCH);
        return total;
    }
}
