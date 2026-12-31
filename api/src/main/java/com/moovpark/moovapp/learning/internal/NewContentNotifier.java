package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.code.StudentEnrollments;
import com.moovpark.moovapp.content.CourseCatalog;
import com.moovpark.moovapp.notification.InAppNotifications;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.student.StudentProfiles;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Báo "khoá có nội dung mới" cho học sinh đang học khoá đó (B15, nguồn 1). Đọc các bản xuất bản mới qua API công khai của {@code content}
 * ({@link CourseCatalog#publishedSince}, {@link CourseCatalog#newContent}); chỉ báo khi bản mới có chặng hoặc bài học có id chưa từng có ở
 * bản trước (sửa chữ, sắp xếp lại, thêm bài tập vào bài cũ thì không báo). Người nhận: mọi em còn hạn học khoá ở mọi trung tâm
 * ({@link StudentEnrollments#activeLearners}, quét keyset), trừ em bắt đầu quyền học SAU khi bản đó xuất bản (chưa từng thiếu gì).
 *
 * <p>Dòng {@code course_version_notices} là câu chiếm: bản đã xét (có báo hay không) không xét lại. Cả một lần chạy là một transaction giữ
 * {@code pg_try_advisory_xact_lock}; lỗi thì rollback hết (cả dòng chiếm) và lần sau chạy lại. Chỉ xét bản trong
 * {@code notification.new_content_days} ngày gần đây: job nghỉ lâu rồi chạy lại không đào chuyện cũ lên.</p>
 */
@Component
class NewContentNotifier {

    private static final Logger log = LoggerFactory.getLogger(NewContentNotifier.class);
    /** Số bản xuất bản CHƯA xét mỗi lần chạy; còn thì lần sau (15 phút) xét tiếp. */
    static final int VERSIONS_PER_RUN = 200;
    /** Số bản xuất bản đọc mỗi lần khi quét (chưa đọc snapshot, rẻ). */
    static final int SCAN_PAGE = 200;
    static final int PAGE = 500;
    /** Khoá advisory của job (chữ "NWCT"). Mỗi job dùng một khoá riêng. */
    static final long LOCK_KEY = 0x4E574354L;

    private final JdbcClient jdbc;
    private final CourseCatalog courses;
    private final StudentEnrollments enrollments;
    private final InAppNotifications notifications;
    private final PlatformSettings settings;
    private final TransactionTemplate tx;
    private final StudentProfiles profiles;

    NewContentNotifier(JdbcClient jdbc, CourseCatalog courses, StudentEnrollments enrollments, InAppNotifications notifications, PlatformSettings settings,
                       TransactionTemplate tx, StudentProfiles profiles) {
        this.profiles = profiles;
        this.jdbc = jdbc;
        this.courses = courses;
        this.enrollments = enrollments;
        this.notifications = notifications;
        this.settings = settings;
        this.tx = tx;
    }

    @Scheduled(fixedDelayString = "PT15M", initialDelayString = "PT4M")
    void scheduled() {
        try {
            int pushed = runOnce();
            if (pushed > 0) {
                log.info("Đã báo nội dung mới: {} thông báo", pushed);
            }
        } catch (RuntimeException e) {
            // Lỗi một lần không được làm hỏng lịch: transaction đã rollback, 15 phút sau chạy lại.
            log.warn("Báo nội dung mới lỗi", e);
        }
    }

    /** @return số thông báo đã đẩy */
    int runOnce() {
        Integer pushed = tx.execute(status -> {
            boolean locked = Boolean.TRUE.equals(jdbc.sql("SELECT pg_try_advisory_xact_lock(:key)").param("key", LOCK_KEY).query(Boolean.class).single());
            if (!locked) {
                log.info("Instance khác đang báo nội dung mới, bỏ qua.");
                return 0;
            }
            return notifyNew();
        });
        return pushed == null ? 0 : pushed;
    }

    private int notifyNew() {
        Instant since = Instant.now().minus(Duration.ofDays(settings.getInt("notification.new_content_days")));
        int total = 0;
        int examined = 0;
        CourseCatalog.PublishedVersion cursor = null;
        // Quét keyset hết khoảng thời gian: bản đã xét xếp trước không che các bản mới hơn. Trần VERSIONS_PER_RUN chỉ tính bản CHƯA xét.
        while (examined < VERSIONS_PER_RUN) {
            List<CourseCatalog.PublishedVersion> page = courses.publishedSince(since, cursor, SCAN_PAGE);
            if (page.isEmpty()) {
                break;
            }
            cursor = page.get(page.size() - 1);
            List<UUID> unseen = jdbc.sql("""
                            SELECT v FROM unnest(CAST(:ids AS uuid[])) AS v WHERE NOT EXISTS (SELECT 1 FROM course_version_notices n WHERE n.version_id = v)""")
                    .param("ids", page.stream().map(CourseCatalog.PublishedVersion::versionId).toArray(UUID[]::new)).query(UUID.class).list();
            if (!unseen.isEmpty()) {
                total += notifyPage(page, unseen);
                examined += unseen.size();
            }
            if (page.size() < SCAN_PAGE) {
                break;
            }
        }
        return total;
    }

    private int notifyPage(List<CourseCatalog.PublishedVersion> page, List<UUID> unseen) {
        Map<UUID, CourseCatalog.NewContent> fresh = new LinkedHashMap<>();
        courses.newContent(unseen).forEach(n -> fresh.put(n.versionId(), n));
        // Tên khoá mọi ngôn ngữ, một câu cho cả trang bản xuất bản.
        Map<UUID, CourseCatalog.Localized> names = courses.publishedTexts(fresh.values().stream().map(CourseCatalog.NewContent::courseId).distinct().toList());
        Map<UUID, CourseCatalog.PublishedVersion> byId = new LinkedHashMap<>();
        page.forEach(v -> byId.put(v.versionId(), v));
        int total = 0;
        for (UUID versionId : unseen) {
            CourseCatalog.NewContent news = fresh.get(versionId);
            int count = 0;
            if (news != null && (news.newModules() > 0 || news.newLessons() > 0)) {
                count = push(news, names.get(news.courseId()), byId.get(versionId));
            }
            jdbc.sql("INSERT INTO course_version_notices (version_id, notified) VALUES (:id, :count) ON CONFLICT DO NOTHING")
                    .param("id", versionId).param("count", count).update();
            total += count;
        }
        return total;
    }

    private int push(CourseCatalog.NewContent news, CourseCatalog.Localized course, CourseCatalog.PublishedVersion published) {
        String key = "content:" + news.courseId() + ":" + published.version();
        int count = 0;
        UUID after = null;
        while (true) {
            List<StudentEnrollments.Learner> page = enrollments.activeLearners(news.courseId(), published.publishedAt(), after, PAGE);
            if (page.isEmpty()) {
                return count;
            }
            // Mỗi em một tiếng: gom theo tên khoá, mỗi tên một lượt đẩy (tối đa vài lượt mỗi trang). Khoá chống trùng giữ nguyên, vì mỗi em chỉ nằm trong một nhóm.
            Map<UUID, String> appLocales = profiles.localesOf(page.stream().map(StudentEnrollments.Learner::studentId).toList());
            Map<String, List<InAppNotifications.Target>> byTitle = new LinkedHashMap<>();
            for (StudentEnrollments.Learner learner : page) {
                String title = course == null ? news.title() : course.title(course.studentLocale(learner.language(), appLocales.get(learner.studentId())));
                byTitle.computeIfAbsent(title, k -> new ArrayList<>()).add(new InAppNotifications.Target(learner.studentId(), learner.centerId()));
            }
            for (Map.Entry<String, List<InAppNotifications.Target>> group : byTitle.entrySet()) {
                Map<String, Object> params = new LinkedHashMap<>();
                params.put("courseId", news.courseId().toString());
                params.put("courseTitle", group.getKey());
                params.put("newModules", news.newModules());
                params.put("newLessons", news.newLessons());
                count += notifications.pushAll(group.getValue(), InAppNotifications.Kind.CONTENT_NEW, params, key);
            }
            after = page.get(page.size() - 1).id();
            if (page.size() < PAGE) {
                return count;
            }
        }
    }
}
