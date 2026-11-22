package com.moovpark.moovapp.learning.internal;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.notification.InAppNotifications;
import com.moovpark.moovapp.platform.PlatformSettings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Báo "lên hạng" (B15, nguồn 2). Mỗi ngày chụp hạng tuần hiện tại của từng trung tâm vào {@code weekly_rank_snapshots}; em nào tăng từ
 * {@code leaderboard.rank_up_min} bậc trở lên so với lần chụp trước (cùng tuần) thì nhận thông báo {@code RANK_UP}. Lần chụp đầu của một
 * tuần không so sánh với gì nên không báo; em mới lọt vào bảng cũng vậy. Luật xếp hạng là {@link WeekRanking}, trung tâm tắt bảng xếp hạng
 * thì bỏ qua.
 *
 * <p>Chủ ý: chỉ báo biến động TRONG tuần đang diễn ra. Biến động ngày Chủ nhật chỉ thấy được ở lần chụp sáng thứ Hai, lúc đó đã sang tuần mới nên
 * không có lần chụp trước để so; kết quả chốt tuần do huy hiệu {@code WEEK_TOP3} ({@link WeekTopAwarder}) lo, nên không báo "lên hạng" cho một tuần đã hết.
 *
 * <p>Tuần của mỗi trung tâm theo múi giờ của trung tâm đó: chỉ chụp tuần ĐANG DIỄN RA ở trung tâm. Một transaction giữ
 * {@code pg_try_advisory_xact_lock}. Khoá chống trùng {@code rank-up:<tuần>:<ngày>}: chạy lại trong ngày không báo hai lần (lần chạy lại thấy
 * hạng đã bằng lần chụp, nên cũng không có gì để báo).</p>
 */
@Component
class RankUpNotifier {

    private static final Logger log = LoggerFactory.getLogger(RankUpNotifier.class);
    /** Khoá advisory của job (chữ "RNKU"). Mỗi job dùng một khoá riêng. */
    static final long LOCK_KEY = 0x524E4B55L;
    /** Snapshot của tuần cũ hơn chừng này thì xoá (chỉ tuần hiện tại được so sánh; chừa thừa cho trung tâm ở múi giờ lệch). */
    static final int KEEP_WEEKS = 2;

    private final JdbcClient jdbc;
    private final CenterLookup centers;
    private final InAppNotifications notifications;
    private final PlatformSettings settings;
    private final TransactionTemplate tx;
    private final ObjectMapper mapper;

    RankUpNotifier(JdbcClient jdbc, CenterLookup centers, InAppNotifications notifications, PlatformSettings settings, TransactionTemplate tx, ObjectMapper json) {
        this.mapper = json;
        this.jdbc = jdbc;
        this.centers = centers;
        this.notifications = notifications;
        this.settings = settings;
        this.tx = tx;
    }

    @Scheduled(cron = "0 20 3 * * *", zone = "Asia/Ho_Chi_Minh")
    void scheduled() {
        try {
            int pushed = runOnce();
            if (pushed > 0) {
                log.info("Đã báo lên hạng: {} thông báo", pushed);
            }
        } catch (RuntimeException e) {
            // Lỗi một đêm không được làm hỏng lịch: transaction đã rollback (kể cả lần chụp), đêm sau chạy lại.
            log.warn("Báo lên hạng lỗi", e);
        }
    }

    /** @return số thông báo đã đẩy */
    int runOnce() {
        Integer pushed = tx.execute(status -> {
            boolean locked = Boolean.TRUE.equals(jdbc.sql("SELECT pg_try_advisory_xact_lock(:key)").param("key", LOCK_KEY).query(Boolean.class).single());
            if (!locked) {
                log.info("Instance khác đang báo lên hạng, bỏ qua.");
                return 0;
            }
            return snapshotAndNotify();
        });
        return pushed == null ? 0 : pushed;
    }

    private int snapshotAndNotify() {
        // Chỉ xét tuần bắt đầu trong khoảng mà một trung tâm ở bất kỳ múi giờ nào còn coi là "tuần này"; múi giờ thật kiểm ở dưới.
        LocalDate utc = LocalDate.now(ZoneOffset.UTC);
        LocalDate oldest = utc.minusDays(8);
        LocalDate newest = utc.plusDays(1);
        record Candidate(UUID centerId, LocalDate week) {
        }
        List<Candidate> candidates = jdbc.sql("SELECT DISTINCT center_id, week_start FROM weekly_xp WHERE week_start BETWEEN :oldest AND :newest ORDER BY week_start, center_id")
                .param("oldest", oldest).param("newest", newest)
                .query((rs, i) -> new Candidate(rs.getObject("center_id", UUID.class), rs.getObject("week_start", LocalDate.class))).list();
        int min = settings.getInt("leaderboard.rank_up_min");
        int total = 0;
        for (Candidate c : candidates) {
            CenterLookup.LearningSettings learning = centers.learningSettings(c.centerId()).orElse(null);
            if (learning == null || !learning.leaderboardEnabled()) {
                continue;
            }
            LocalDate today = LocalDate.now(learning.zone());
            if (!c.week().equals(today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)))) {
                continue; // không phải tuần đang diễn ra ở trung tâm này (tuần trước đã chốt, tuần sau chưa tới)
            }
            total += snapshot(c.centerId(), c.week(), today, min);
        }
        jdbc.sql("DELETE FROM weekly_rank_snapshots WHERE week_start < :cutoff").param("cutoff", utc.minusWeeks(KEEP_WEEKS)).update();
        return total;
    }

    private int snapshot(UUID centerId, LocalDate week, LocalDate today, int min) {
        record Row(UUID studentId, int rank, Integer previous) {
        }
        List<Row> rows = jdbc.sql("""
                        SELECT r.student_id, r.rnk, p.rank AS previous FROM (""" + WeekRanking.RANKED + """
                        ) r
                          LEFT JOIN weekly_rank_snapshots p ON p.center_id = :center AND p.week_start = :week AND p.student_id = r.student_id""")
                .param("center", centerId).param("week", week)
                .query((rs, i) -> new Row(rs.getObject("student_id", UUID.class), rs.getInt("rnk"), (Integer) rs.getObject("previous"))).list();
        if (rows.isEmpty()) {
            // Không còn ai trong bảng (hết biệt danh hay bị ẩn): xoá cả lần chụp cũ, nếu không em quay lại sẽ được so với hạng của nhiều ngày trước.
            jdbc.sql("DELETE FROM weekly_rank_snapshots WHERE center_id = :center AND week_start = :week").param("center", centerId).param("week", week).update();
            return 0;
        }
        List<Map<String, Object>> snapshot = new ArrayList<>();
        int pushed = 0;
        String key = "rank-up:" + week + ":" + today;
        for (Row row : rows) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("student_id", row.studentId().toString());
            entry.put("rank", row.rank());
            snapshot.add(entry);
            if (row.previous() != null && row.previous() - row.rank() >= min) {
                // Số hạng khác nhau mỗi em nên thông báo gửi riêng từng em; chỉ những em lên hạng đủ bậc, ít người mỗi ngày.
                Map<String, Object> params = new LinkedHashMap<>();
                params.put("from", row.previous());
                params.put("to", row.rank());
                if (notifications.push(row.studentId(), centerId, InAppNotifications.Kind.RANK_UP, params, key)) {
                    pushed++;
                }
            }
        }
        upsert(centerId, week, today, snapshot);
        return pushed;
    }

    private void upsert(UUID centerId, LocalDate week, LocalDate today, List<Map<String, Object>> snapshot) {
        String json;
        try {
            json = mapper.writeValueAsString(snapshot);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("Không dựng được JSON hạng", e);
        }
        jdbc.sql("""
                        INSERT INTO weekly_rank_snapshots (center_id, week_start, student_id, rank, snapshot_on)
                        SELECT :center, :week, t.student_id, t.rank, :today FROM jsonb_to_recordset(CAST(:rows AS jsonb)) AS t(student_id uuid, rank integer)
                        ON CONFLICT (center_id, week_start, student_id) DO UPDATE SET rank = EXCLUDED.rank, snapshot_on = EXCLUDED.snapshot_on""")
                .param("center", centerId).param("week", week).param("today", today).param("rows", json).update();
        // Em rơi khỏi bảng (ẩn, xoá biệt danh) thì bỏ lần chụp của em: quay lại trong tuần là em mới lọt vào, không so với hạng cũ.
        jdbc.sql("""
                        DELETE FROM weekly_rank_snapshots WHERE center_id = :center AND week_start = :week
                           AND student_id NOT IN (SELECT t.student_id FROM jsonb_to_recordset(CAST(:rows AS jsonb)) AS t(student_id uuid))""")
                .param("center", centerId).param("week", week).param("rows", json).update();
    }
}
