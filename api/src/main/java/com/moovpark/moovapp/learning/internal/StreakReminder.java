package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.learning.StreakRules;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.notification.InAppNotifications;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.shared.AppUrls;
import com.moovpark.moovapp.shared.text.UiLanguages;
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
 * chạy cùng lúc hay lỗi giữa chừng (rollback cả ba) đều không nhắc hai lần trong một ngày; không cần khoá advisory. MỖI EM một transaction: một dòng lỗi (mã hoá email, dữ liệu lạ) chỉ bỏ
 * nhắc em đó hôm nay, không kéo cả lô theo (JPA không có savepoint nên không dùng transaction lồng). Thư có ngôn ngữ của tài khoản, kèm tên
 * trung tâm (do trung tâm tự đặt, nên chỉ escape ở mẫu); thông báo và thư không ghi tên giáo viên.</p>
 */
@Component
class StreakReminder {

    private static final Logger log = LoggerFactory.getLogger(StreakReminder.class);
    /** Số em đọc mỗi trang (lặp tới khi hết); mỗi em chiếm và nhắc trong transaction riêng. */
    static final int BATCH = 500;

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
        int grace = settings.getInt("gamification.streak_grace_days");
        int hour = settings.getInt("gamification.streak_reminder_hour");
        int total = 0;
        Due after = null;
        while (true) {
            List<Due> page = candidates(grace, hour, after);
            if (page.isEmpty()) {
                return total;
            }
            after = page.get(page.size() - 1);
            Map<UUID, CenterLookup.Brand> brands = centers.brands(page.stream().map(Due::centerId).collect(Collectors.toSet()));
            Map<UUID, StudentMailAddresses.Recipient> recipients = tx.execute(status -> mail.forEmail(new LinkedHashSet<>(page.stream().map(Due::studentId).toList())));
            for (Due d : page) {
                try {
                    Boolean sent = tx.execute(status -> remind(d, grace, brands.get(d.centerId()), recipients == null ? null : recipients.get(d.studentId())));
                    if (Boolean.TRUE.equals(sent)) {
                        total++;
                    }
                } catch (RuntimeException e) {
                    log.warn("Không nhắc được chuỗi cho một em (bỏ qua hôm nay)", e);
                }
            }
            if (page.size() < BATCH) {
                return total;
            }
        }
    }

    private record Due(UUID studentId, UUID centerId, int streak, LocalDate last, LocalDate today) {
    }

    /** Một trang em đủ điều kiện, theo (học sinh, trung tâm) tăng dần sau {@code after}; chưa chiếm gì (câu chiếm nằm ở {@link #remind}). */
    private List<Due> candidates(int grace, int hour, Due after) {
        // "Hôm nay" và giờ theo múi giờ của TỪNG trung tâm (LATERAL tính một lần mỗi dòng). Chỉ trung tâm CENTER còn ACTIVE, em còn quyền học ở trung tâm đó.
        return jdbc.sql("""
                        SELECT s.student_id, s.center_id, s.streak_current, s.last_active_date, t.today
                          FROM student_stats s
                          JOIN centers c ON c.id = s.center_id AND c.kind = 'CENTER' AND c.status = 'ACTIVE'
                         CROSS JOIN LATERAL (SELECT (now() AT TIME ZONE c.timezone)::date AS today, extract(hour FROM now() AT TIME ZONE c.timezone)::int AS hr) t
                         WHERE t.hr = :hour
                           AND s.streak_current > 0
                           AND s.last_active_date < t.today AND s.last_active_date >= t.today - :grace
                           AND (s.streak_reminded_on IS NULL OR s.streak_reminded_on < t.today)
                           AND EXISTS (SELECT 1 FROM enrollments e WHERE e.student_id = s.student_id AND e.center_id = s.center_id AND e.access_end > now())
                           AND (CAST(:afterStudent AS uuid) IS NULL OR (s.student_id, s.center_id) > (CAST(:afterStudent AS uuid), CAST(:afterCenter AS uuid)))
                         ORDER BY s.student_id, s.center_id LIMIT :batch""")
                .param("hour", hour).param("grace", grace).param("batch", BATCH)
                .param("afterStudent", after == null ? null : after.studentId()).param("afterCenter", after == null ? null : after.centerId())
                .query((rs, i) -> new Due(rs.getObject("student_id", UUID.class), rs.getObject("center_id", UUID.class), rs.getInt("streak_current"),
                        rs.getObject("last_active_date", LocalDate.class), rs.getObject("today", LocalDate.class)))
                .list();
    }

    /** Chiếm ngày hôm nay cho một em rồi nhắc, cùng một transaction. @return false nếu em đã được chiếm (instance khác, hay em vừa học) */
    private boolean remind(Due d, int grace, CenterLookup.Brand center, StudentMailAddresses.Recipient to) {
        int claimed = jdbc.sql("""
                        UPDATE student_stats SET streak_reminded_on = :today
                         WHERE student_id = :student AND center_id = :center AND streak_current > 0 AND last_active_date = :last
                           AND (streak_reminded_on IS NULL OR streak_reminded_on < :today)""")
                .param("today", d.today()).param("student", d.studentId()).param("center", d.centerId()).param("last", d.last()).update();
        if (claimed == 0) {
            return false;
        }
        int daysLeft = StreakRules.daysLeft(d.last(), d.today(), grace);
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("streak", d.streak());
        params.put("daysLeft", daysLeft);
        notifications.push(d.studentId(), d.centerId(), InAppNotifications.Kind.STREAK_REMINDER, params, "streak:" + d.today());
        if (to != null && center != null) {
            Map<String, Object> mailParams = new LinkedHashMap<>();
            mailParams.put("centerName", center.name());
            mailParams.put("streak", d.streak());
            mailParams.put("daysLeft", daysLeft);
            mailParams.put("learnUrl", urls.student(center.slug(), "/"));
            outbox.enqueue(to.email(), EmailOutbox.STREAK_TEMPLATE, UiLanguages.normalize(to.locale()), EmailOutbox.branded(mailParams, center.hideMoovBadge()));
        }
        return true;
    }
}
