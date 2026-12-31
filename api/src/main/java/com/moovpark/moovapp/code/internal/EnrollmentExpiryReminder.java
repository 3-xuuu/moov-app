package com.moovpark.moovapp.code.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.content.CourseCatalog;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.notification.InAppNotifications;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.shared.AppUrls;
import com.moovpark.moovapp.shared.text.UiTexts;
import com.moovpark.moovapp.student.StudentMailAddresses;
import com.moovpark.moovapp.student.StudentProfiles;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Nhắc khoá sắp hết hạn (B15, nguồn 3): thông báo trong app và email {@code course-expiring} tới email tài khoản học sinh (thường là email phụ
 * huynh: Lát 0). Các mốc là setting {@code enrollment.expiry_reminder_days} (giảm dần, ví dụ [7, 1]): mốc {@code d} có cửa sổ
 * {@code (mốc nhỏ hơn kế tiếp, d]} ngày trước hạn (mốc nhỏ nhất: {@code (0, d]}). Quyền học thấy lần đầu khi còn 3 ngày thì được nhắc ở mốc 7
 * một lần (còn 3 ngày), rồi ở mốc 1; không nhắc cả hai mốc cùng lúc.
 *
 * <p>Dòng {@code enrollment_expiry_reminders} (học sinh, trung tâm, khoá, hạn, mốc) là câu CHIẾM, ghi trong cùng transaction với thông báo và
 * thư: chạy lại, hai instance chạy cùng lúc không nhắc hai lần, và lỗi thì rollback cả ba. Hạn nằm trong khoá nên gia hạn xong (hạn đổi) thì nhắc
 * lại theo hạn mới. Một transaction giữ {@code pg_try_advisory_xact_lock}.</p>
 *
 * <p>Thông báo trong app luôn có (mỗi quyền học một thông báo); thư gộp theo (học sinh, trung tâm) trong một lượt, liệt kê các khoá; thư chỉ khi tài khoản có email ({@link StudentMailAddresses}: tài khoản cũ chỉ có SĐT thì không). Thông báo
 * không ghi tên giáo viên; thư ghi tên khoá và tên trung tâm.</p>
 */
@Component
class EnrollmentExpiryReminder {

    private static final Logger log = LoggerFactory.getLogger(EnrollmentExpiryReminder.class);
    /** Số quyền học xử lý mỗi lượt (mỗi mốc lặp tới khi hết). Chặn một câu lấy quá nhiều và giữ transaction gọn. */
    static final int BATCH = 500;
    /** Khoá advisory của job (chữ "EXPR"). Mỗi job dùng một khoá riêng. */
    static final long LOCK_KEY = 0x45585052L;
    private static final ZoneId MAIL_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final JdbcClient jdbc;
    private final PlatformSettings settings;
    private final InAppNotifications notifications;
    private final EmailOutbox outbox;
    private final StudentMailAddresses mail;
    private final CourseCatalog courses;
    private final CenterLookup centers;
    private final AppUrls urls;
    private final TransactionTemplate tx;
    private final StudentProfiles profiles;

    EnrollmentExpiryReminder(JdbcClient jdbc, PlatformSettings settings, InAppNotifications notifications, EmailOutbox outbox, StudentMailAddresses mail,
                             CourseCatalog courses, CenterLookup centers, AppUrls urls, TransactionTemplate tx, StudentProfiles profiles) {
        this.profiles = profiles;
        this.jdbc = jdbc;
        this.settings = settings;
        this.notifications = notifications;
        this.outbox = outbox;
        this.mail = mail;
        this.courses = courses;
        this.centers = centers;
        this.urls = urls;
        this.tx = tx;
    }

    @Scheduled(cron = "0 0 9 * * *", zone = "Asia/Ho_Chi_Minh")
    void scheduled() {
        try {
            int reminded = runOnce();
            if (reminded > 0) {
                log.info("Đã nhắc {} quyền học sắp hết hạn", reminded);
            }
        } catch (RuntimeException e) {
            // Lỗi một ngày không được làm hỏng lịch: transaction đã rollback, ngày mai chạy lại (cửa sổ của mốc còn rộng).
            log.warn("Nhắc khoá sắp hết hạn lỗi", e);
        }
    }

    /** @return số quyền học đã xét nhắc (một quyền học nhắc ở hai mốc thì tính hai; khoá đã gỡ được tính vì dòng chiếm vẫn ghi) */
    int runOnce() {
        Integer reminded = tx.execute(status -> {
            boolean locked = Boolean.TRUE.equals(jdbc.sql("SELECT pg_try_advisory_xact_lock(:key)").param("key", LOCK_KEY).query(Boolean.class).single());
            if (!locked) {
                log.info("Instance khác đang nhắc khoá sắp hết hạn, bỏ qua.");
                return 0;
            }
            return remindAll();
        });
        return reminded == null ? 0 : reminded;
    }

    private int remindAll() {
        List<Integer> milestones = milestones();
        int total = 0;
        for (int i = 0; i < milestones.size(); i++) {
            int days = milestones.get(i);
            int lower = i + 1 < milestones.size() ? milestones.get(i + 1) : 0;
            int claimed;
            do {
                claimed = remind(days, lower);
                total += claimed;
            } while (claimed == BATCH);
        }
        // Dòng nhắc của hạn đã qua lâu không còn tác dụng.
        jdbc.sql("DELETE FROM enrollment_expiry_reminders WHERE access_end < now() - interval '30 days'").update();
        return total;
    }

    private List<Integer> milestones() {
        JsonNode value = settings.get("enrollment.expiry_reminder_days");
        List<Integer> out = new ArrayList<>();
        for (JsonNode item : value) {
            out.add(item.intValue());
        }
        return out;
    }

    /** @param language ngôn ngữ em đã chọn cho khoá, null nếu chưa chọn */
    private record Due(UUID studentId, UUID centerId, UUID courseId, Instant accessEnd, String language) {
    }

    /**
     * Chiếm một lô quyền học có hạn trong {@code (lower, days]} ngày tới và chưa nhắc ở mốc này, rồi thông báo và gửi thư cho lô đó. Đã nhắc TRONG cửa sổ này
     * ở một mốc khác cũng tính là đã nhắc: Moov đổi mốc từ 7 thành 10 thì em vừa được nhắc lúc còn 5 ngày không bị nhắc lại.
     */
    private int remind(int days, int lower) {
        List<Due> due = jdbc.sql("""
                        WITH due AS (
                            SELECT e.student_id, e.center_id, e.course_id, e.access_end FROM enrollments e
                             WHERE e.access_end > now() + make_interval(days => :lower) AND e.access_end <= now() + make_interval(days => :days)
                               AND NOT EXISTS (SELECT 1 FROM enrollment_expiry_reminders r
                                                WHERE r.student_id = e.student_id AND r.center_id = e.center_id AND r.course_id = e.course_id
                                                  AND r.access_end = e.access_end
                                                  AND (r.days_before = :days OR r.sent_at >= e.access_end - make_interval(days => :days)))
                             ORDER BY e.access_end, e.id LIMIT :batch)
                        INSERT INTO enrollment_expiry_reminders (student_id, center_id, course_id, access_end, days_before)
                        SELECT student_id, center_id, course_id, access_end, :days FROM due
                        ON CONFLICT DO NOTHING
                        RETURNING student_id, center_id, course_id, access_end,
                                  (SELECT e.language FROM enrollments e WHERE e.student_id = enrollment_expiry_reminders.student_id
                                      AND e.center_id = enrollment_expiry_reminders.center_id AND e.course_id = enrollment_expiry_reminders.course_id) AS language""")
                .param("lower", lower).param("days", days).param("batch", BATCH)
                .query((rs, i) -> new Due(rs.getObject("student_id", UUID.class), rs.getObject("center_id", UUID.class), rs.getObject("course_id", UUID.class),
                        rs.getObject("access_end", OffsetDateTime.class).toInstant(), rs.getString("language")))
                .list();
        if (due.isEmpty()) {
            return 0;
        }
        Set<UUID> courseIds = due.stream().map(Due::courseId).collect(Collectors.toSet());
        // Khoá bị gỡ (Moov admin gỡ khi khiếu nại) thì không nhắc gia hạn một thứ em không còn mở được; dòng chiếm vẫn ghi để không quét lại.
        Set<UUID> live = courses.live(courseIds);
        // Chữ mọi ngôn ngữ đọc một lần cho cả lô, chọn theo từng người nhận bên dưới.
        Map<UUID, CourseCatalog.Localized> texts = courses.publishedTexts(live);
        Map<UUID, String> appLocales = profiles.localesOf(due.stream().map(Due::studentId).collect(Collectors.toSet()));
        Map<UUID, CenterLookup.Brand> brands = centers.brands(due.stream().map(Due::centerId).collect(Collectors.toSet()));
        Map<UUID, StudentMailAddresses.Recipient> recipients = mail.forEmail(new LinkedHashSet<>(due.stream().map(Due::studentId).toList()));
        Instant now = Instant.now();
        // Một thư cho mỗi (học sinh, trung tâm) trong một lượt, liệt kê mọi khoá sắp hết hạn: hạn thường trùng nhau (cả lô mã cùng hạn), một em
        // nhiều khoá thì không nhận cả loạt thư giống nhau.
        record Line(CourseCatalog.Localized course, long daysLeft, Instant accessEnd) {
        }
        Map<List<UUID>, List<Line>> perMail = new LinkedHashMap<>();
        for (Due d : due) {
            if (!live.contains(d.courseId())) {
                continue;
            }
            long daysLeft = Math.max(1, Duration.between(now, d.accessEnd()).plusHours(23).toDays());
            CourseCatalog.Localized course = texts.get(d.courseId());
            // Chuông theo ngôn ngữ em đang học khoá; thư (bên dưới) theo ngôn ngữ của hộp thư nhận. Hai tiếng có thể khác nhau.
            String title = course == null ? "" : course.title(course.studentLocale(d.language(), appLocales.get(d.studentId())));
            Map<String, Object> params = new LinkedHashMap<>();
            params.put("courseId", d.courseId().toString());
            params.put("courseTitle", title);
            params.put("daysLeft", daysLeft);
            params.put("accessEnd", d.accessEnd().toString());
            notifications.push(d.studentId(), d.centerId(), InAppNotifications.Kind.COURSE_EXPIRING, params, "expiring:" + d.courseId() + ":" + d.accessEnd().getEpochSecond() + ":" + days);
            if (!title.isEmpty()) {
                perMail.computeIfAbsent(List.of(d.studentId(), d.centerId()), k -> new ArrayList<>()).add(new Line(course, daysLeft, d.accessEnd()));
            }
        }
        for (Map.Entry<List<UUID>, List<Line>> entry : perMail.entrySet()) {
            StudentMailAddresses.Recipient to = recipients.get(entry.getKey().get(0));
            CenterLookup.Brand center = brands.get(entry.getKey().get(1));
            if (to == null || center == null) {
                continue;
            }
            UiTexts mailTexts = UiTexts.of(to.locale());
            List<Map<String, Object>> lines = new ArrayList<>();
            for (Line line : entry.getValue()) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("courseTitle", line.course().title(mailTexts.language()));
                item.put("daysLeft", line.daysLeft());
                item.put("accessEnd", mailTexts.date("date.expiry").format(line.accessEnd().atZone(MAIL_ZONE)));
                lines.add(item);
            }
            Map<String, Object> mailParams = new LinkedHashMap<>();
            mailParams.put("centerName", center.name());
            mailParams.put("activateUrl", urls.student(center.slug(), "/activate"));
            mailParams.put("courses", lines);
            outbox.enqueue(to.email(), EmailOutbox.EXPIRY_TEMPLATE, mailTexts.language(), EmailOutbox.branded(mailParams, center.hideMoovBadge()));
        }
        return due.size();
    }
}
