package com.moovpark.moovapp.family.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.code.StudentEnrollments;
import com.moovpark.moovapp.learning.ParentReports;
import com.moovpark.moovapp.learning.StudentReports;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.shared.AppUrls;
import com.moovpark.moovapp.student.ParentSettings;
import com.moovpark.moovapp.student.StudentMailAddresses;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Báo cáo học tập tuần qua email (plan GĐ2 B16): tối Chủ nhật theo giờ của từng trung tâm ({@code parent.weekly_report_hour}), cho học sinh đã bật
 * "Báo cáo tuần qua email" ở cài đặt phụ huynh. Mỗi (học sinh, trung tâm, tuần) một thư.
 *
 * <p>Job chạy MỖI GIỜ và xét từng trung tâm theo múi giờ của nó (trung tâm ở múi giờ khác tới giờ báo vào lúc khác). Dòng
 * {@code parent_weekly_reports} là câu chiếm, ghi trong cùng transaction với việc xếp email vào hàng đợi: chạy lại, hai instance chạy cùng lúc không gửi
 * hai lần, lỗi thì rollback cả hai. Chiếm cả khi không gửi (em không học gì ở trung tâm đó tuần này: không gửi thư toàn số 0 về một trung tâm em không dùng),
 * nên mỗi cặp chỉ xét một lần mỗi tuần. Job nghỉ qua tối Chủ nhật thì tuần đó không có báo cáo (không bù). Mỗi cặp chạy trong transaction riêng và lỗi
 * của một cặp được ghi log rồi bỏ qua; dòng chiếm quá {@link #KEEP_WEEKS} tuần được dọn ở cuối mỗi lượt.</p>
 *
 * <p>Địa chỉ nhận là email tài khoản học sinh ({@link StudentMailAddresses}); tài khoản chỉ có SĐT, bị khoá hay có email hỏng thì bỏ qua (không làm hỏng lô).
 * Thư có tên trung tâm do người dùng nhập nên có lời "Moov không xác minh tên trung tâm" và không đưa tên vào tiêu đề.</p>
 */
@Component
class WeeklyReportJob {

    private static final Logger log = LoggerFactory.getLogger(WeeklyReportJob.class);
    /** Số học sinh đọc mỗi trang khi quét keyset. */
    static final int PAGE = 500;
    /** Số tuần giữ dòng chiếm đã gửi. */
    static final int KEEP_WEEKS = 8;
    /** Khoá advisory của job (chữ "WKRP"). Mỗi job dùng một khoá riêng. */
    static final long LOCK_KEY = 0x574B5250L;
    private static final DateTimeFormatter DAY_VI = DateTimeFormatter.ofPattern("dd/MM");
    private static final DateTimeFormatter DAY_VI_YEAR = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final JdbcClient jdbc;
    private final ParentSettings parentSettings;
    private final StudentEnrollments enrollments;
    private final CenterLookup centers;
    private final StudentReports reports;
    private final ParentReports parentReports;
    private final StudentMailAddresses mail;
    private final EmailOutbox outbox;
    private final PlatformSettings settings;
    private final AppUrls urls;
    private final TransactionTemplate tx;
    private final TransactionTemplate perPair;

    WeeklyReportJob(JdbcClient jdbc, ParentSettings parentSettings, StudentEnrollments enrollments, CenterLookup centers, StudentReports reports,
                    ParentReports parentReports, StudentMailAddresses mail, EmailOutbox outbox, PlatformSettings settings, AppUrls urls, TransactionTemplate tx) {
        this.jdbc = jdbc;
        this.parentSettings = parentSettings;
        this.enrollments = enrollments;
        this.centers = centers;
        this.reports = reports;
        this.parentReports = parentReports;
        this.mail = mail;
        this.outbox = outbox;
        this.settings = settings;
        this.urls = urls;
        this.tx = tx;
        this.perPair = new TransactionTemplate(tx.getTransactionManager());
        this.perPair.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Scheduled(cron = "0 10 * * * *", zone = "Asia/Ho_Chi_Minh")
    void scheduled() {
        try {
            int sent = runOnce();
            if (sent > 0) {
                log.info("Đã xếp {} báo cáo tuần vào hàng đợi email", sent);
            }
        } catch (RuntimeException e) {
            // Lỗi một giờ không được làm hỏng lịch: transaction đã rollback, giờ sau chạy lại (vẫn trong tối Chủ nhật).
            log.warn("Báo cáo tuần lỗi", e);
        }
    }

    /** @return số thư đã xếp vào hàng đợi */
    int runOnce() {
        return runOnce(Instant.now());
    }

    /** Như {@link #runOnce()} nhưng tại thời điểm {@code now} (test dựng được "tối Chủ nhật" mà không chờ). */
    int runOnce(Instant now) {
        Integer sent = tx.execute(status -> {
            if (!Boolean.TRUE.equals(jdbc.sql("SELECT pg_try_advisory_xact_lock(:key)").param("key", LOCK_KEY).query(Boolean.class).single())) {
                log.info("Instance khác đang gửi báo cáo tuần, bỏ qua.");
                return 0;
            }
            int queued = reportAll(now);
            // Chỉ tuần hiện tại cần câu chiếm; giữ ít tuần cho dễ điều tra khiếu nại "không nhận được báo cáo", dọn phần còn lại.
            jdbc.sql("DELETE FROM parent_weekly_reports WHERE week_start < :cutoff").param("cutoff", now.atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toLocalDate().minusWeeks(KEEP_WEEKS)).update();
            return queued;
        });
        return sent == null ? 0 : sent;
    }

    private record Due(ZoneId zone, LocalDate monday) {
    }

    private int reportAll(Instant now) {
        int hour = settings.getInt("parent.weekly_report_hour");
        Map<UUID, Due> dueByCenter = new HashMap<>(); // null = chưa tới giờ báo ở trung tâm này; nhớ để không hỏi lại trong một lần chạy
        Map<UUID, Boolean> known = new HashMap<>();
        int sent = 0;
        UUID after = null;
        while (true) {
            List<UUID> students = parentSettings.weeklyReportStudents(after, PAGE);
            if (students.isEmpty()) {
                return sent;
            }
            after = students.get(students.size() - 1);
            Map<UUID, List<UUID>> centersOf = enrollments.centerIdsOf(students);
            for (List<UUID> centerIds : centersOf.values()) {
                for (UUID centerId : centerIds) {
                    if (!known.containsKey(centerId)) {
                        known.put(centerId, true);
                        centers.learningSettings(centerId).ifPresent(s -> {
                            ZonedDateTime local = now.atZone(s.zone());
                            if (local.getDayOfWeek() == DayOfWeek.SUNDAY && local.getHour() >= hour) {
                                dueByCenter.put(centerId, new Due(s.zone(), local.toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))));
                            }
                        });
                    }
                }
            }
            if (dueByCenter.isEmpty()) {
                // Chưa tới giờ báo ở trung tâm nào của trang này: không còn gì để làm (và không đọc thêm gì).
                if (students.size() < PAGE) {
                    return sent;
                }
                continue;
            }
            // Cặp đã được chiếm tuần này (job chạy mỗi giờ suốt tối Chủ nhật): bỏ qua ngay, không mở một transaction riêng chỉ để câu chiếm trả 0 dòng. Câu chiếm trong
            // claimAndSend vẫn là chỗ quyết định duy nhất; đây chỉ là bước lọc rẻ, một câu SELECT cho cả trang.
            Set<String> claimed = claimedPairs(students, dueByCenter.values().stream().map(Due::monday).distinct().toList());
            Map<UUID, StudentMailAddresses.Recipient> recipients = null;
            for (UUID studentId : students) {
                for (UUID centerId : centersOf.getOrDefault(studentId, List.of())) {
                    Due due = dueByCenter.get(centerId);
                    if (due == null || claimed.contains(claimKey(studentId, centerId, due.monday()))) {
                        continue;
                    }
                    if (recipients == null) {
                        recipients = mail.forEmail(students);
                    }
                    StudentMailAddresses.Recipient to = recipients.get(studentId);
                    // Mỗi (học sinh, trung tâm) một transaction riêng: một cặp lỗi chỉ rollback câu chiếm và thư của cặp đó, không kéo cả lượt chạy (và cả tuần)
                    // xuống. Khoá advisory của lượt chạy nằm ở transaction ngoài.
                    try {
                        Boolean queued = perPair.execute(status -> claimAndSend(studentId, centerId, due, to));
                        if (Boolean.TRUE.equals(queued)) {
                            sent++;
                        }
                    } catch (RuntimeException e) {
                        log.warn("Báo cáo tuần của một học sinh ở trung tâm {} lỗi, bỏ qua", centerId, e);
                    }
                }
            }
            if (students.size() < PAGE) {
                return sent;
            }
        }
    }

    private Set<String> claimedPairs(Collection<UUID> students, Collection<LocalDate> mondays) {
        Set<String> out = new HashSet<>();
        jdbc.sql("SELECT student_id, center_id, week_start FROM parent_weekly_reports WHERE student_id IN (:students) AND week_start IN (:weeks)")
                .param("students", students).param("weeks", mondays)
                .query((rs, i) -> out.add(claimKey(rs.getObject("student_id", UUID.class), rs.getObject("center_id", UUID.class), rs.getObject("week_start", LocalDate.class)))).list();
        return out;
    }

    private static String claimKey(UUID studentId, UUID centerId, LocalDate monday) {
        return studentId + ":" + centerId + ":" + monday;
    }

    private boolean claimAndSend(UUID studentId, UUID centerId, Due due, StudentMailAddresses.Recipient to) {
        int claimed = jdbc.sql("INSERT INTO parent_weekly_reports (student_id, center_id, week_start) VALUES (:student, :center, :week) ON CONFLICT DO NOTHING")
                .param("student", studentId).param("center", centerId).param("week", due.monday()).update();
        return claimed > 0 && to != null && send(studentId, centerId, due, to);
    }

    /** @return false nếu em không học gì ở trung tâm này tuần đó (không gửi) */
    private boolean send(UUID studentId, UUID centerId, Due due, StudentMailAddresses.Recipient to) {
        LocalDate sunday = due.monday().plusDays(6);
        int seconds = 0;
        for (StudentReports.DayStat stat : reports.dailyStats(studentId, centerId, due.monday(), sunday)) {
            seconds += stat.seconds();
        }
        int previousSeconds = 0;
        for (StudentReports.DayStat stat : reports.dailyStats(studentId, centerId, due.monday().minusWeeks(1), due.monday().minusDays(1))) {
            previousSeconds += stat.seconds();
        }
        ParentReports.Accuracy accuracy = parentReports.accuracy(studentId, centerId, due.monday(), sunday);
        List<UUID> courseIds = enrollments.list(studentId, centerId).stream().map(StudentEnrollments.Entitlement::courseId).toList();
        Instant from = due.monday().atStartOfDay(due.zone()).toInstant();
        Instant to2 = sunday.plusDays(1).atStartOfDay(due.zone()).toInstant();
        int lessons = 0;
        for (ParentReports.CourseCompletion completion : parentReports.completion(studentId, centerId, courseIds).values()) {
            for (ParentReports.LessonDone done : completion.doneLessons()) {
                if (!done.completedAt().isBefore(from) && done.completedAt().isBefore(to2)) {
                    lessons++;
                }
            }
        }
        if (seconds == 0 && lessons == 0 && accuracy.scored() == 0) {
            return false;
        }
        CenterLookup.Brand center = centers.brands(List.of(centerId)).get(centerId);
        if (center == null) {
            return false;
        }
        boolean en = "en".equals(to.locale());
        int minutes = (int) Math.round(seconds / 60.0);
        int delta = minutes - (int) Math.round(previousSeconds / 60.0);
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("centerName", center.name());
        params.put("weekLabel", DAY_VI.format(due.monday()) + " – " + DAY_VI_YEAR.format(sunday));
        params.put("minutes", minutes);
        params.put("minutesDelta", (delta > 0 ? "+" : "") + delta);
        params.put("lessonsDone", lessons);
        params.put("accuracy", accuracy.scored() == 0 ? "—" : Math.round(100.0 * accuracy.correct() / accuracy.scored()) + "%");
        params.put("streak", parentReports.streak(studentId, centerId, sunday).current());
        params.put("appUrl", urls.student(center.slug(), "/"));
        outbox.enqueue(to.email(), EmailOutbox.WEEKLY_REPORT_TEMPLATE, en ? "en" : "vi", EmailOutbox.branded(params, center.hideMoovBadge()));
        return true;
    }
}
