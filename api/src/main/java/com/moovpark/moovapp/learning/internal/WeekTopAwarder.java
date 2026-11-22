package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.platform.PlatformSettings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

/**
 * Trao huy hiệu {@code WEEK_TOP3} cho những em đứng đầu bảng xếp hạng tuần vừa xong (V42, plan GĐ2 B13). Huy hiệu mở "Khung Rồng Lửa".
 *
 * <p>Tuần của mỗi trung tâm kết thúc theo MÚI GIỜ của trung tâm đó, nên job chạy mỗi giờ và xét từng (trung tâm, tuần): tuần chỉ được
 * trao khi ngày hôm nay theo giờ trung tâm đã tới thứ Hai kế tiếp. Dòng {@code week_top_awards} là câu chiếm: chạy lại, hai instance
 * chạy cùng lúc, hay job nghỉ vài ngày rồi bù đều không trao hai lần. Chỉ bù tuần trong {@link #LOOKBACK_WEEKS} tuần gần nhất.</p>
 *
 * <p>Xếp hạng cùng luật với bảng xếp hạng ({@link Gamification#leaderboard}): chỉ em có biệt danh, có XP, XP giảm dần rồi biệt danh.
 * Kết quả của một tuần chốt MỘT lần, lúc tuần kết thúc: trung tâm tắt bảng xếp hạng (hay em chưa đặt biệt danh) ở thời điểm đó thì tuần ấy
 * không có huy hiệu, bật lại hay đặt biệt danh sau không đổi được, vẫn đánh dấu đã xét (nếu không, bật bảng xếp hạng muộn sẽ trao thưởng
 * cho cả tuần cũ). Một transaction giữ {@code pg_try_advisory_xact_lock}, như
 * các job khác: mỗi tuần mỗi trung tâm chỉ vài dòng nên một transaction là đủ.</p>
 */
@Component
class WeekTopAwarder {

    private static final Logger log = LoggerFactory.getLogger(WeekTopAwarder.class);
    /**
     * Trần số tuần quá khứ job còn bù: đủ qua kỳ nghỉ dài của hệ thống mà không trao thưởng cho tuần xa. Đây là giới hạn kỹ thuật, không
     * phải luật nghiệp vụ; còn bị chặn bởi {@code leaderboard.keep_weeks} (tuần đã bị {@link WeeklyXpPurger} xoá thì không còn gì để xét).
     */
    static final int LOOKBACK_WEEKS = 4;
    /** Khoá advisory của job (chữ "WKTP"). Mỗi job dùng một khoá riêng. */
    static final long LOCK_KEY = 0x574B5450L;

    private final JdbcClient jdbc;
    private final CenterLookup centers;
    private final PlatformSettings settings;
    private final TransactionTemplate tx;

    WeekTopAwarder(JdbcClient jdbc, CenterLookup centers, PlatformSettings settings, TransactionTemplate tx) {
        this.jdbc = jdbc;
        this.centers = centers;
        this.settings = settings;
        this.tx = tx;
    }

    @Scheduled(cron = "0 5 * * * *", zone = "Asia/Ho_Chi_Minh")
    void scheduled() {
        try {
            int awarded = runOnce();
            if (awarded > 0) {
                log.info("Đã trao {} huy hiệu WEEK_TOP3", awarded);
            }
        } catch (RuntimeException e) {
            // Lỗi một giờ không được làm hỏng lịch: giờ sau chạy lại (câu chiếm chưa ghi vì cả transaction rollback).
            log.warn("Trao huy hiệu top tuần lỗi", e);
        }
    }

    /** @return số huy hiệu đã trao */
    int runOnce() {
        Integer awarded = tx.execute(status -> {
            boolean locked = Boolean.TRUE.equals(jdbc.sql("SELECT pg_try_advisory_xact_lock(:key)").param("key", LOCK_KEY).query(Boolean.class).single());
            if (!locked) {
                log.info("Instance khác đang trao huy hiệu top tuần, bỏ qua.");
                return 0;
            }
            return award();
        });
        return awarded == null ? 0 : awarded;
    }

    private int award() {
        // Tuần xa nhất còn xét, và tuần mới nhất có thể đã kết thúc ở BẤT KỲ múi giờ nào (UTC+14 là nơi sang ngày sớm nhất). Giới hạn
        // này chỉ để thu hẹp câu hỏi; giờ kết thúc thật của từng trung tâm kiểm ở dưới.
        LocalDate latest = LocalDate.now(ZoneOffset.ofHours(14)).minusDays(7);
        // keep_weeks tối thiểu 2: tuần vừa xong còn dữ liệu; tuần cũ hơn keep_weeks - 1 thì purger có thể đã xoá.
        int lookback = Math.min(LOOKBACK_WEEKS, settings.getInt("leaderboard.keep_weeks") - 1);
        LocalDate oldest = latest.minusWeeks(lookback);
        record Candidate(UUID centerId, LocalDate week) {
        }
        List<Candidate> candidates = jdbc.sql("""
                        SELECT DISTINCT w.center_id, w.week_start FROM weekly_xp w
                         WHERE w.week_start BETWEEN :oldest AND :latest
                           AND NOT EXISTS (SELECT 1 FROM week_top_awards a WHERE a.center_id = w.center_id AND a.week_start = w.week_start)
                         ORDER BY w.week_start, w.center_id""")
                .param("oldest", oldest).param("latest", latest)
                .query((rs, i) -> new Candidate(rs.getObject("center_id", UUID.class), rs.getObject("week_start", LocalDate.class))).list();
        int top = settings.getInt("leaderboard.week_top_count");
        int total = 0;
        for (Candidate c : candidates) {
            CenterLookup.LearningSettings learning = centers.learningSettings(c.centerId()).orElse(null);
            if (learning == null || LocalDate.now(learning.zone()).isBefore(c.week().plusDays(7))) {
                continue; // tuần này ở trung tâm đó chưa kết thúc
            }
            int claimed = jdbc.sql("INSERT INTO week_top_awards (center_id, week_start) VALUES (:center, :week) ON CONFLICT DO NOTHING")
                    .param("center", c.centerId()).param("week", c.week()).update();
            if (claimed == 0 || !learning.leaderboardEnabled()) {
                continue;
            }
            total += jdbc.sql("""
                            INSERT INTO student_badges (student_id, center_id, badge, scope)
                            SELECT student_id, :center, 'WEEK_TOP3', :scope FROM (
                                SELECT w.student_id, row_number() OVER (ORDER BY sum(w.xp) DESC, lower(s.nickname)) AS rnk
                                  FROM weekly_xp w
                                  JOIN student_stats s ON s.student_id = w.student_id AND s.center_id = w.center_id
                                 WHERE w.center_id = :center AND w.week_start = :week AND s.nickname IS NOT NULL
                                 GROUP BY w.student_id, s.nickname
                                HAVING sum(w.xp) > 0) ranked
                             WHERE rnk <= :top
                            ON CONFLICT (student_id, center_id, badge, scope) DO NOTHING""")
                    .param("center", c.centerId()).param("week", c.week()).param("scope", c.week().toString()).param("top", top).update();
        }
        return total;
    }
}
