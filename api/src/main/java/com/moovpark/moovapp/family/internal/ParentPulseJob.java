package com.moovpark.moovapp.family.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.code.StudentEnrollments;
import com.moovpark.moovapp.content.PublishedCourses;
import com.moovpark.moovapp.learning.ParentPulseSource;
import com.moovpark.moovapp.learning.ParentReports;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.shared.AppUrls;
import com.moovpark.moovapp.shared.text.FreeTextPolicy;
import com.moovpark.moovapp.student.ParentContacts;
import com.moovpark.moovapp.workshop.ProjectShares;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Parent Pulse (Nhóm 11, K7a): email theo sự kiện tới email RIÊNG của phụ huynh đã đồng ý ({@link ParentContacts}), theo ngôn ngữ của họ. Sự kiện: em xong một chặng (mọi bài học của chặng, trừ đề thi),
 * nộp thử thách chặng, thi thử hay thi chứng chỉ. Gộp mọi sự kiện đang chờ của một (học sinh, trung tâm) vào MỘT thư và tối đa một thư mỗi {@code parent.pulse_min_interval_hours} giờ (mặc định 24).
 *
 * <p>Không có chuyện gửi trùng hay bỏ sót: dòng {@code parent_pulse_state} (khoá {@code FOR UPDATE}) giữ mốc {@code scanned_at}; mốc chỉ nhích khi đã xếp thư hoặc không có gì để gửi, nên sự kiện
 * bị hoãn vì giới hạn một thư mỗi ngày dồn sang lượt sau. Mốc đầu tiên là lúc phụ huynh đồng ý: không gửi bù những gì có trước đó. Mỗi cặp chạy trong transaction riêng, một cặp lỗi chỉ bị ghi log.
 * Chữ do giáo viên đặt (tên chặng, tên đề) chỉ vào thư khi không mang liên hệ (đường dẫn, email, số điện thoại): thư gửi từ địa chỉ của Moov.</p>
 */
@Component
class ParentPulseJob {

    private static final Logger log = LoggerFactory.getLogger(ParentPulseJob.class);
    static final int PAGE = 500;
    /** Khoá advisory của job (chữ "PPLS"). */
    static final long LOCK_KEY = 0x50504C53L;

    private record Event(String kind, Instant at, String line) {
    }

    /** Link chạy thử đã tạo cho một sự kiện chặng xong; tối đa {@link #MAX_PLAY_LINKS} link mỗi thư. */
    private record Play(String token, String title) {
    }

    private static final int MAX_PLAY_LINKS = 2;
    private static final Set<String> PROJECT_TYPES = Set.of("APP_BUILDER", "BLOCK_STAGE", "BLOCK_JR");

    private final JdbcClient jdbc;
    private final ParentContacts contacts;
    private final StudentEnrollments enrollments;
    private final CenterLookup centers;
    private final ParentPulseSource exams;
    private final ParentReports reports;
    private final ProjectShares shares;
    private final PublishedCourses published;
    private final EmailOutbox outbox;
    private final PlatformSettings settings;
    private final AppUrls urls;
    private final TransactionTemplate tx;
    private final TransactionTemplate perPair;

    ParentPulseJob(JdbcClient jdbc, ParentContacts contacts, StudentEnrollments enrollments, CenterLookup centers, ParentPulseSource exams, ParentReports reports, ProjectShares shares, PublishedCourses published,
                   EmailOutbox outbox, PlatformSettings settings, AppUrls urls, TransactionTemplate tx) {
        this.jdbc = jdbc;
        this.contacts = contacts;
        this.enrollments = enrollments;
        this.centers = centers;
        this.exams = exams;
        this.reports = reports;
        this.shares = shares;
        this.published = published;
        this.outbox = outbox;
        this.settings = settings;
        this.urls = urls;
        this.tx = tx;
        this.perPair = new TransactionTemplate(tx.getTransactionManager());
        this.perPair.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Scheduled(cron = "0 20,50 * * * *", zone = "Asia/Ho_Chi_Minh")
    void scheduled() {
        try {
            int sent = runOnce(Instant.now());
            if (sent > 0) {
                log.info("Đã xếp {} email Parent Pulse vào hàng đợi", sent);
            }
        } catch (RuntimeException e) {
            log.warn("Parent Pulse lỗi", e);
        }
    }

    /** @return số thư đã xếp vào hàng đợi */
    int runOnce(Instant now) {
        Integer sent = tx.execute(status -> {
            if (!Boolean.TRUE.equals(jdbc.sql("SELECT pg_try_advisory_xact_lock(:key)").param("key", LOCK_KEY).query(Boolean.class).single())) {
                return 0;
            }
            int queued = 0;
            UUID after = null;
            while (true) {
                List<UUID> students = contacts.students(after, PAGE);
                if (students.isEmpty()) {
                    return queued;
                }
                after = students.get(students.size() - 1);
                Map<UUID, ParentContacts.Recipient> recipients = contacts.recipients(students);
                Map<UUID, List<UUID>> centersOf = enrollments.centerIdsOf(students);
                for (UUID studentId : students) {
                    ParentContacts.Recipient to = recipients.get(studentId);
                    if (to == null) {
                        continue;
                    }
                    for (UUID centerId : centersOf.getOrDefault(studentId, List.of())) {
                        try {
                            if (Boolean.TRUE.equals(perPair.execute(status2 -> pulse(studentId, centerId, to, now)))) {
                                queued++;
                            }
                        } catch (RuntimeException e) {
                            log.warn("Parent Pulse của một học sinh ở trung tâm {} lỗi, bỏ qua", centerId, e);
                        }
                    }
                }
                if (students.size() < PAGE) {
                    return queued;
                }
            }
        });
        return sent == null ? 0 : sent;
    }

    private boolean pulse(UUID studentId, UUID centerId, ParentContacts.Recipient to, Instant now) {
        jdbc.sql("INSERT INTO parent_pulse_state (student_id, center_id, scanned_at) VALUES (:student, :center, :since) ON CONFLICT DO NOTHING")
                .param("student", studentId).param("center", centerId).param("since", utc(to.consentAt())).update();
        record State(Instant scannedAt, Instant lastSentAt) {
        }
        State state = jdbc.sql("SELECT scanned_at, last_sent_at FROM parent_pulse_state WHERE student_id = :student AND center_id = :center FOR UPDATE")
                .param("student", studentId).param("center", centerId)
                .query((rs, i) -> new State(rs.getObject("scanned_at", OffsetDateTime.class).toInstant(), rs.getObject("last_sent_at", OffsetDateTime.class) == null ? null
                        : rs.getObject("last_sent_at", OffsetDateTime.class).toInstant())).single();
        // Phụ huynh đổi email (mốc đồng ý mới hơn mốc đã quét): quét từ mốc đồng ý, không gửi bù cho người nhận mới.
        Instant since = state.scannedAt().isBefore(to.consentAt()) ? to.consentAt() : state.scannedAt();
        if (state.lastSentAt() != null && state.lastSentAt().plus(Duration.ofHours(settings.getInt("parent.pulse_min_interval_hours"))).isAfter(now)) {
            return false;
        }
        // Trung tâm không còn hoạt động thì không gửi (link chạy thử của nó mở không được); khoá hết hạn thì không báo tiến độ của khoá đó.
        if (!centers.findById(centerId).map(CenterLookup.CenterRef::active).orElse(false)) {
            return false;
        }
        boolean en = "en".equals(to.locale());
        List<Play> plays = new ArrayList<>();
        List<Event> events = collect(studentId, centerId, since, now, en, plays);
        if (events.isEmpty()) {
            // Không ghi gì: mốc quét đứng yên nên không có bản ghi mới mỗi 30 phút, và sự kiện có thời điểm ghi trước lúc quét mà commit sau lúc quét vẫn được thấy ở lượt kế.
            return false;
        }
        CenterLookup.Brand center = centers.brands(List.of(centerId)).get(centerId);
        if (center == null) {
            advance(studentId, centerId, now, false);
            return false;
        }
        int max = settings.getInt("parent.pulse_max_events");
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("centerName", center.name());
        // Quá `max` sự kiện thì giữ các sự kiện MỚI nhất (cũ nhất bị bỏ), không phải ngược lại; gợi ý theo sự kiện mới nhất.
        List<Event> shown = events.size() > max ? events.subList(events.size() - max, events.size()) : events;
        for (int i = 0; i < shown.size(); i++) {
            params.put("ev" + (i + 1), shown.get(i).line());
        }
        for (int i = 0; i < plays.size(); i++) {
            params.put("play" + (i + 1) + "Url", urls.student(center.slug(), "/play/" + plays.get(i).token()));
            if (!plays.get(i).title().isBlank() && !FreeTextPolicy.hasContact(plays.get(i).title())) {
                params.put("play" + (i + 1) + "Title", plays.get(i).title());
            }
        }
        params.put("tip", tip(shown.get(shown.size() - 1).kind(), en));
        params.put("playDays", settings.getInt("workshop.share_days"));
        params.put("appUrl", urls.student(center.slug(), "/"));
        outbox.enqueue(to.email(), EmailOutbox.PARENT_PULSE_TEMPLATE, en ? "en" : "vi", EmailOutbox.branded(params, center.hideMoovBadge()));
        advance(studentId, centerId, now, true);
        return true;
    }

    private void advance(UUID studentId, UUID centerId, Instant now, boolean sent) {
        jdbc.sql("UPDATE parent_pulse_state SET scanned_at = :now, last_sent_at = CASE WHEN :sent THEN :now ELSE last_sent_at END WHERE student_id = :student AND center_id = :center")
                .param("now", utc(now)).param("sent", sent).param("student", studentId).param("center", centerId).update();
    }

    private List<Event> collect(UUID studentId, UUID centerId, Instant since, Instant until, boolean en, List<Play> plays) {
        List<Event> out = new ArrayList<>();
        for (ParentPulseSource.ExamResult result : exams.examResults(studentId, centerId, since, until)) {
            String title = safe(result.title(), en ? "the test" : "bài kiểm tra");
            String score = result.percent() == null ? "" : ": " + Math.round(result.percent()) + "%";
            String label = switch (result.role()) {
                case "CHECKPOINT" -> en ? "Stage challenge" : "Thử thách chặng";
                case "MOCK" -> en ? "Mock exam" : "Thi thử";
                default -> en ? "Certificate exam" : "Thi chứng chỉ";
            };
            out.add(new Event(result.role(), result.submittedAt(), label + " \"" + title + "\"" + score));
        }
        List<UUID> courseIds = enrollments.list(studentId, centerId).stream().filter(e -> e.activeAt(until)).map(StudentEnrollments.Entitlement::courseId).toList();
        Map<UUID, ParentReports.CourseCompletion> completion = reports.completion(studentId, centerId, courseIds);
        for (UUID courseId : courseIds) {
            Optional<PublishedCourses.Outline> outline = published.outline(centerId, courseId);
            ParentReports.CourseCompletion done = completion.get(courseId);
            if (outline.isEmpty() || done == null) {
                continue;
            }
            Map<UUID, Instant> doneAt = done.doneLessons().stream().collect(Collectors.toMap(ParentReports.LessonDone::lessonId, ParentReports.LessonDone::completedAt, (a, b) -> a));
            for (PublishedCourses.ModuleOutline module : outline.get().modules()) {
                // Chặng xong khi mọi bài học thường có bài tập đều xong; đề thi không tính (có lời nhắn riêng khi nộp).
                List<PublishedCourses.LessonOutline> required = module.lessons().stream().filter(l -> !"EXAM".equals(l.kind()) && !l.activities().isEmpty()).toList();
                if (required.isEmpty() || !doneAt.keySet().containsAll(required.stream().map(PublishedCourses.LessonOutline::id).collect(Collectors.toSet()))) {
                    continue;
                }
                Instant finished = required.stream().map(l -> doneAt.get(l.id())).max(Instant::compareTo).orElseThrow();
                if (finished.isAfter(since) && !finished.isAfter(until)) {
                    out.add(new Event("STAGE", finished, (en ? "Finished the stage \"" : "Hoàn thành chặng \"") + safe(module.title(), en ? "a stage" : "một chặng") + "\""));
                    // Sản phẩm em đã lưu trong chặng này: link chạy thử cho phụ huynh (chỉ tạo khi sắp gửi thư, tối đa MAX_PLAY_LINKS).
                    for (PublishedCourses.LessonOutline lesson : required) {
                        for (PublishedCourses.ActivityOutline activity : lesson.activities()) {
                            if (plays.size() < MAX_PLAY_LINKS && PROJECT_TYPES.contains(activity.type())) {
                                shares.create(studentId, centerId, courseId, activity.id()).ifPresent(share -> plays.add(new Play(share.token(), share.title())));
                            }
                        }
                    }
                }
            }
        }
        out.sort(java.util.Comparator.comparing(Event::at));
        return out;
    }

    /** Chữ giáo viên đặt chỉ vào thư khi không mang liên hệ; không thì dùng nhãn chung. */
    private static String safe(String text, String fallback) {
        return text == null || text.isBlank() || FreeTextPolicy.hasContact(text) ? fallback : text.strip();
    }

    private static final Map<String, String[]> TIPS = Map.of(
            "STAGE", new String[]{"Ask your child to show you what they built in this stage and explain one block in their own words.",
                    "Nhờ con cho bạn xem sản phẩm của chặng này và tự giải thích một khối bằng lời của con."},
            "CHECKPOINT", new String[]{"Ask which question was the trickiest and how they figured it out. Do not fix it for them.",
                    "Hỏi con câu nào khó nhất và con đã nghĩ ra cách nào. Đừng giải hộ con."},
            "MOCK", new String[]{"Sit with your child and look at the questions they missed together. Praise the effort first, then the next step.",
                    "Ngồi cùng con xem lại các câu chưa đúng. Khen nỗ lực trước, rồi cùng chọn bước tiếp theo."},
            "CERT", new String[]{"Celebrate the finish line. Ask your child what they would like to build next.",
                    "Cùng con ăn mừng chặng cuối. Hỏi con muốn làm sản phẩm gì tiếp theo."});

    private static String tip(String kind, boolean en) {
        String[] pair = TIPS.getOrDefault(kind, TIPS.get("STAGE"));
        return en ? pair[0] : pair[1];
    }

    private static OffsetDateTime utc(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
