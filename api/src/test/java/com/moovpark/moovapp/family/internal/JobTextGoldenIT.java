package com.moovpark.moovapp.family.internal;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.moovpark.moovapp.ai.ParentPulseAi;
import com.moovpark.moovapp.content.PublishedCourses;
import com.moovpark.moovapp.learning.ParentPulseSource;
import com.moovpark.moovapp.learning.ParentReports;
import com.moovpark.moovapp.learning.StudentReports;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.shared.crypto.TokenCodec;
import com.moovpark.moovapp.testsupport.Golden;
import com.moovpark.moovapp.testsupport.StaffFixtures;
import com.moovpark.moovapp.testsupport.StudentFixtures;
import com.moovpark.moovapp.testsupport.TestDb;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Chữ và ngày tháng do job dựng rồi đặt vào thư (Parent Pulse, báo cáo tuần, nhắc hết hạn khoá, gói dung lượng, mức nạp tối thiểu) ở tiếng Việt và Anh phải
 * đúng như trước khi chữ chuyển ra file theo tiếng (B29). Ngày theo "hôm nay" được thay bằng tên khuôn ngày, nên khuôn đổi là test đỏ.
 */
@SpringBootTest
@AutoConfigureMockMvc
class JobTextGoldenIT {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder encoder;
    @Autowired EmailOutbox outbox;
    @Autowired ParentPulseJob pulse;
    @Autowired WeeklyReportJob weekly;
    @Autowired ApplicationContext context;

    @MockitoBean ParentPulseSource exams;
    @MockitoBean ParentReports parentReports;
    @MockitoBean StudentReports studentReports;
    @MockitoBean PublishedCourses published;
    @MockitoBean ParentPulseAi ai;

    final ObjectMapper json = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    UUID center;
    UUID owner;
    UUID course;
    StudentFixtures.Browser anna;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("DELETE FROM rate_limits");
        jdbc.update("DELETE FROM email_outbox");
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        center = fixtures.createCenter("center-a");
        owner = fixtures.createStaff("owner-a@example.com", "NONE");
        fixtures.addMember(center, owner, "OWNER", "ACTIVE");
        anna = new StudentFixtures(mvc, jdbc, outbox).login("student1@example.com", null);
        course = UUID.randomUUID();
        jdbc.update("INSERT INTO courses (id, center_id, title, created_by) VALUES (?, ?, 'Starters', ?)", course, center, owner);
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '5 days')",
                anna.studentId(), center, course);
        jdbc.update("DELETE FROM email_outbox");
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("DELETE FROM email_outbox");
        jdbc.update("UPDATE platform_settings SET value = 'false' WHERE key = 'ai.enabled'");
    }

    @Test
    void parentPulse() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = 'true' WHERE key = 'ai.enabled'");
        String token = TokenCodec.newRawToken();
        jdbc.update("INSERT INTO parent_mode_sessions (student_id, device_uid, token_hash, expires_at) VALUES (?, ?, ?, now() + interval '15 minutes')",
                anna.studentId(), UUID.fromString(anna.device().getValue()), TokenCodec.hash(token));
        mvc.perform(put("/api/student/parent/contact").header("X-Forwarded-Host", "center-a.app.moovpark.com").header("Origin", StaffFixtures.ORIGIN).cookie(anna.cookies())
                .cookie(new Cookie("moov_pm", token)).contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"parent@example.com\",\"locale\":\"vi\"}")).andExpect(status().isOk());
        when(ai.available()).thenReturn(true);
        when(ai.summarize(any(), any())).thenReturn(new ParentPulseAi.Result("summary", List.of("s1"), List.of("n1")));

        for (String lang : List.of("vi", "en")) {
            jdbc.update("UPDATE student_parent_contacts SET locale = ?", lang);
            StringBuilder out = new StringBuilder();
            Instant base = Instant.parse("2026-12-01T00:00:00Z");
            var sections = json.readTree("[{\"name\":\"\",\"pointsEarned\":3,\"pointsPossible\":5},{\"name\":\"Đọc\"},7]");
            var checkpoint = new ParentPulseSource.ExamResult(course, UUID.randomUUID(), "CHECKPOINT", null, null, base.plusSeconds(1));
            var mockExam = new ParentPulseSource.ExamResult(course, UUID.randomUUID(), "MOCK", "gọi 0912345678", 66.6, base.plusSeconds(2), sections);
            var cert = new ParentPulseSource.ExamResult(course, UUID.randomUUID(), "CERT", " Đề A <b> ", 100.0, base.plusSeconds(3), sections);
            out.append(run(out, "cert last", List.of(checkpoint, mockExam, cert), null));
            out.append(run(out, "mock last", List.of(mockExam), outline("Khoá một", "Chặng 1", "Bài 1")));
            out.append(run(out, "checkpoint last", List.of(checkpoint), null));
            out.append(run(out, "stage with blank names", List.of(), outline("", " ", "")));
            out.append(run(out, "stage with names", List.of(), outline("Khoá một", "Chặng 1", "Bài 1")));
            Golden.check("i18n/job-parent-pulse-" + lang + ".txt", out.toString());
        }
    }

    /** Một lượt Parent Pulse với đúng các sự kiện này; trả chữ thư và yêu cầu gửi AI. */
    private String run(StringBuilder out, String name, List<ParentPulseSource.ExamResult> results, PublishedCourses.Outline outline) throws Exception {
        jdbc.update("DELETE FROM parent_pulse_state");
        jdbc.update("DELETE FROM email_outbox");
        Mockito.clearInvocations(ai);
        when(exams.examResults(any(), any(), any(), any())).thenReturn(results);
        when(published.outline(any(), any())).thenReturn(java.util.Optional.ofNullable(outline));
        when(published.outline(any(), any(), any())).thenReturn(java.util.Optional.ofNullable(outline));
        Map<UUID, ParentReports.CourseCompletion> completion = Map.of();
        if (outline != null && results.isEmpty()) {
            UUID lesson = outline.modules().getFirst().lessons().getFirst().id();
            completion = Map.of(course, new ParentReports.CourseCompletion(course, 1, 1, 1, 1, List.of(new ParentReports.LessonDone(lesson, Instant.now()))));
        } else if (outline != null) {
            completion = Map.of(course, new ParentReports.CourseCompletion(course, 0, 1, 0, 1, List.of()));
        }
        when(parentReports.completion(any(), any(), any())).thenReturn(completion);
        org.assertj.core.api.Assertions.assertThat(pulse.runOnce(Instant.now())).isEqualTo(1);
        ArgumentCaptor<ParentPulseAi.Request> request = ArgumentCaptor.forClass(ParentPulseAi.Request.class);
        Mockito.verify(ai).summarize(any(), request.capture());
        return "== " + name + "\n" + mail() + "ai " + request.getValue() + "\n";
    }

    private static PublishedCourses.Outline outline(String course, String module, String lesson) {
        PublishedCourses.ActivityOutline activity = mock(PublishedCourses.ActivityOutline.class);
        when(activity.id()).thenReturn(UUID.randomUUID());
        when(activity.type()).thenReturn("MCQ");
        PublishedCourses.LessonOutline l = mock(PublishedCourses.LessonOutline.class);
        when(l.id()).thenReturn(UUID.randomUUID());
        when(l.kind()).thenReturn("STANDARD");
        when(l.title()).thenReturn(lesson);
        when(l.activities()).thenReturn(List.of(activity));
        PublishedCourses.ModuleOutline m = mock(PublishedCourses.ModuleOutline.class);
        when(m.title()).thenReturn(module);
        when(m.lessons()).thenReturn(List.of(l));
        PublishedCourses.Outline o = mock(PublishedCourses.Outline.class);
        when(o.title()).thenReturn(course);
        when(o.modules()).thenReturn(List.of(m));
        return o;
    }

    @Test
    void weeklyReport() throws Exception {
        jdbc.update("INSERT INTO student_parent_settings (student_id, weekly_report) VALUES (?, TRUE)", anna.studentId());
        when(studentReports.dailyStats(any(), any(), any(), any())).thenReturn(List.of(new StudentReports.DayStat(java.time.LocalDate.parse("2026-11-09"), 3, 5400, 10)));
        when(parentReports.accuracy(any(), any(), any(), any())).thenReturn(new ParentReports.Accuracy(0, 0));
        when(parentReports.completion(any(), any(), any())).thenReturn(Map.of());
        when(parentReports.streak(any(), any(), any())).thenReturn(new ParentReports.Streak(2, 3, false));
        for (String lang : List.of("vi", "en")) {
            jdbc.update("UPDATE students SET locale = ?", lang);
            jdbc.update("DELETE FROM parent_weekly_reports");
            jdbc.update("DELETE FROM email_outbox");
            org.assertj.core.api.Assertions.assertThat(weekly.runOnce(Instant.parse("2026-11-15T13:00:00Z"))).isEqualTo(1);
            Golden.check("i18n/job-weekly-report-" + lang + ".txt", mail());
        }
    }

    @Test
    void courseExpiryStorageAndMinimumTopUp() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '{\"period\":\"MONTH\",\"credits\":50,\"grace_days\":30}'::jsonb WHERE key = 'min_topup'");
        for (String lang : List.of("vi", "en")) {
            jdbc.update("UPDATE students SET locale = ?", lang);
            jdbc.update("UPDATE staff_users SET locale = ?", lang);
            jdbc.update("DELETE FROM enrollment_expiry_reminders");
            jdbc.update("DELETE FROM quota_purchases");
            jdbc.update("DELETE FROM min_topup_reminders");
            jdbc.update("DELETE FROM email_outbox");
            run("com.moovpark.moovapp.code.internal.EnrollmentExpiryReminder");
            StringBuilder out = new StringBuilder(mail());

            jdbc.update("DELETE FROM email_outbox");
            for (long[] pack : new long[][]{{1L << 30, 5}, {5L << 29, 20}, {500L << 20, 25}}) {
                jdbc.update("""
                        INSERT INTO quota_purchases (center_id, request_id, kind, quantity, credits, storage_bytes, created_at, expires_at, purchased_by)
                        VALUES (?, gen_random_uuid(), 'STORAGE', 1, 20, ?, now() - interval '300 days', now() + make_interval(days => ?), ?)""", center, pack[0], (int) pack[1], owner);
            }
            run("com.moovpark.moovapp.quota.internal.StorageExpiryReminder");
            out.append(mail());

            jdbc.update("DELETE FROM email_outbox");
            jdbc.update("UPDATE centers SET created_at = now() - interval '40 days' WHERE id = ?", center);
            run("com.moovpark.moovapp.credit.internal.MinTopupService");
            // Số code cần nạp đổi theo lịch tháng, không phải chữ: chỉ giữ ngôn ngữ và khuôn ngày.
            out.append(jdbc.queryForObject("SELECT template || ' ' || locale || ' deadline=' || (payload->>'deadline') FROM email_outbox", String.class)).append('\n');
            Golden.check("i18n/job-reminders-" + lang + ".txt", maskDates(out.toString()));
        }
    }

    private void run(String beanClass) throws Exception {
        Object bean = context.getBean(Class.forName(beanClass));
        // Bean có @Transactional là proxy CGLIB: gọi qua ReflectionTestUtils trên chính proxy để transaction vẫn chạy.
        org.assertj.core.api.Assertions.assertThat(AopUtils.getTargetClass(bean).getName()).isEqualTo(beanClass);
        ReflectionTestUtils.invokeMethod(bean, "runOnce");
    }

    private static String maskDates(String text) {
        return text.replaceAll("\\b\\d{2}/\\d{2}/\\d{4}\\b", "<dd/MM/yyyy>")
                .replaceAll("\\b\\d{4}-\\d{2}-\\d{2}\\b", "<yyyy-MM-dd>")
                .replaceAll("\\b(Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec) \\d{1,2}, \\d{4}\\b", "<MMM d, yyyy>");
    }

    /** Thư duy nhất đang chờ: mẫu, ngôn ngữ và tham số (xếp theo tên để ổn định). */
    private String mail() throws Exception {
        Map<String, Object> row = jdbc.queryForMap("SELECT template, locale, payload::text AS payload FROM email_outbox");
        Map<?, ?> payload = json.readValue((String) row.get("payload"), Map.class);
        return row.get("template") + " " + row.get("locale") + "\n" + json.writeValueAsString(new TreeMap<>(payload)) + "\n";
    }
}
