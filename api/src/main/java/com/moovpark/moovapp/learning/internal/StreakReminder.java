package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.learning.StreakRules;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.notification.InAppNotifications;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.shared.AppUrls;
import com.moovpark.moovapp.student.StudentMailAddresses;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Nhắc giữ chuỗi ngày học, mỗi ngày một lần: thông báo trong app và email {@code streak-reminder} tới email tài khoản học sinh (thường là email phụ huynh) cho em còn chuỗi
 * ({@code streak_current > 0}) mà HÔM NAY chưa học và chuỗi chưa đứt ({@link StreakRules}: nghỉ tới {@code gamification.streak_grace_days} ngày vẫn giữ). Em đã đứt chuỗi hay chưa
 * có chuỗi thì không nhắc (không có gì để giữ); quyền học đã hết hạn, trung tâm không còn hoạt động cũng không nhắc.
 *
 * <p>Chạy mỗi giờ; một trung tâm chỉ được xét ở đúng giờ {@code gamification.streak_reminder_hour} theo MÚI GIỜ CỦA TRUNG TÂM (trung tâm nhiều múi giờ khác nhau nên không dùng một giờ
 * máy chủ). {@code student_stats.streak_reminded_on} là câu CHIẾM: UPDATE có điều kiện {@code < hôm nay}, ghi trong cùng transaction với thông báo và thư, nên chạy lại, hai instance
 * chạy cùng lúc hay lỗi giữa chừng (rollback cả ba) đều không nhắc hai lần trong một ngày. Một transaction giữ {@code pg_try_advisory_xact_lock}. Thư có ngôn ngữ của tài khoản, kèm tên
 * trung tâm (do trung tâm tự đặt, nên chỉ escape ở mẫu); thông báo và thư không ghi tên giáo viên.</p>
 */
@Component
class StreakReminder {

    private static final Logger log = LoggerFactory.getLogger(StreakReminder.class);
    /** Số em chiếm mỗi lượt (lặp tới khi hết): giữ transaction gọn và câu UPDATE không quá lớn. */
    static final int BATCH = 500;
    /** Khoá advisory của job (chữ "STRK"). */
    static final long LOCK_KEY = 0x5354524BL;

    private final JdbcClient jdbc;
    private final PlatformSettings settings;
    private final InAppNotifications notifications;
    private final EmailOutbox outbox;
    private final StudentMailAddresses mail;
    private final CenterLookup centers;
    private final AppUrls urls;
    private final TransactionTemplate tx;

    StreakReminder(JdbcClient jdbc, PlatformSettings settings, InAppNotifications notifications, EmailOutbox outbox, StudentMailAddresses mail, CenterLookup centers, AppUrls urls,
                   TransactionTemplate tx) {
        this.jdbc = jdbc;
        this.settings = settings;
        this.notifications = notifications;
        this.outbox = outbox;
        this.mail = mail;
        this.centers = centers;
        this.urls = urls;
        this.tx = tx;
    }

    @Scheduled(cron = "0 10 * * * *")
    void scheduled() {
        try {
            int reminded = runOnce();
            if (reminded > 0) {
                log.info("Đã nhắc giữ chuỗi cho {} em", reminded);
            }
        } catch (RuntimeException e) {
            // Transaction đã rollback; giờ sau chạy lại (dòng chiếm chưa ghi nên vẫn đủ điều kiện, nếu còn trong giờ nhắc của trung tâm).
            log.warn("Nhắc giữ chuỗi lỗi", e);
        }
    }

    /** @return số em đã chiếm và nhắc trong lượt này */
    int runOnce() {
        int total = 0;
        int claimed;
        do {
            Integer done = tx.execute(status -> {
                boolean locked = Boolean.TRUE.equals(jdbc.sql("SELECT pg_try_advisory_xact_lock(:key)").param("key", LOCK_KEY).query(Boolean.class).single());
                return locked ? remind() : -1;
            });
            claimed = done == null ? 0 : done;
            if (claimed > 0) {
                total += claimed;
            }
        } while (claimed == BATCH);
        return total;
    }

    private record Due(UUID studentId, UUID centerId, int streak, LocalDate last, LocalDate today) {
    }

    private int remind() {
        int grace = settings.getInt("gamification.streak_grace_days");
        int hour = settings.getInt("gamification.streak_reminder_hour");
        // "Hôm nay" và giờ theo múi giờ của TỪNG trung tâm (LATERAL tính một lần mỗi dòng). Chỉ trung tâm CENTER còn ACTIVE, em còn quyền học ở trung tâm đó.
        List<Due> due = jdbc.sql("""
                        WITH due AS (
                            SELECT s.student_id, s.center_id, t.today
                              FROM student_stats s
                              JOIN centers c ON c.id = s.center_id AND c.kind = 'CENTER' AND c.status = 'ACTIVE'
                             CROSS JOIN LATERAL (SELECT (now() AT TIME ZONE c.timezone)::date AS today, extract(hour FROM now() AT TIME ZONE c.timezone)::int AS hr) t
                             WHERE t.hr = :hour
                               AND s.streak_current > 0
                               AND s.last_active_date < t.today AND s.last_active_date >= t.today - :grace
                               AND (s.streak_reminded_on IS NULL OR s.streak_reminded_on < t.today)
                               AND EXISTS (SELECT 1 FROM enrollments e WHERE e.student_id = s.student_id AND e.center_id = s.center_id AND e.access_end > now())
                             ORDER BY s.student_id, s.center_id LIMIT :batch FOR UPDATE OF s SKIP LOCKED)
                        UPDATE student_stats u SET streak_reminded_on = due.today
                          FROM due WHERE u.student_id = due.student_id AND u.center_id = due.center_id
                        RETURNING u.student_id, u.center_id, u.streak_current, u.last_active_date, due.today""")
                .param("hour", hour).param("grace", grace).param("batch", BATCH)
                .query((rs, i) -> new Due(rs.getObject("student_id", UUID.class), rs.getObject("center_id", UUID.class), rs.getInt("streak_current"),
                        rs.getObject("last_active_date", LocalDate.class), rs.getObject("today", LocalDate.class)))
                .list();
        if (due.isEmpty()) {
            return 0;
        }
        Map<UUID, CenterLookup.Brand> brands = centers.brands(due.stream().map(Due::centerId).collect(Collectors.toSet()));
        Map<UUID, StudentMailAddresses.Recipient> recipients = mail.forEmail(new LinkedHashSet<>(due.stream().map(Due::studentId).toList()));
        for (Due d : due) {
            int daysLeft = StreakRules.daysLeft(d.last(), d.today(), grace);
            Map<String, Object> params = new LinkedHashMap<>();
            params.put("streak", d.streak());
            params.put("daysLeft", daysLeft);
            notifications.push(d.studentId(), d.centerId(), InAppNotifications.Kind.STREAK_REMINDER, params, "streak:" + d.today());
            StudentMailAddresses.Recipient to = recipients.get(d.studentId());
            CenterLookup.Brand center = brands.get(d.centerId());
            if (to == null || center == null) {
                continue;
            }
            Map<String, Object> mailParams = new LinkedHashMap<>();
            mailParams.put("centerName", center.name());
            mailParams.put("streak", d.streak());
            mailParams.put("daysLeft", daysLeft);
            mailParams.put("learnUrl", urls.student(center.slug(), "/"));
            outbox.enqueue(to.email(), EmailOutbox.STREAK_TEMPLATE, "en".equals(to.locale()) ? "en" : "vi", EmailOutbox.branded(mailParams, center.hideMoovBadge()));
        }
        return due.size();
    }
}
