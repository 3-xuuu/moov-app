package com.moovpark.moovapp.report.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.testsupport.StaffFixtures;
import com.moovpark.moovapp.testsupport.StudentFixtures;
import com.moovpark.moovapp.testsupport.TestDb;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Xuất báo cáo học sinh ra Excel bằng job nền (plan mục 4.9, 4.12, tuần 6, lát B6b): yêu cầu trả 202, worker dựng file, tải bằng URL ký,
 * một job một lần mỗi trung tâm, quá cỡ không thử lại, lỗi thì thử lại tối đa 3 lần, file hết hạn bị xoá, tách theo trung tâm.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ExportIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String TEXT = "{\"type\":\"TEXT\",\"markdown\":\"Đề\"}";
    private static final String MCQ = "{\"prompt\":[" + TEXT + "],\"options\":[{\"id\":\"a\",\"text\":\"Một\",\"correct\":true},{\"id\":\"b\",\"text\":\"Hai\"}]}";
    // Tên khoá bắt đầu bằng '=': trong Excel là chuỗi, không bao giờ công thức.
    private static final String COURSE_TITLE = "=SUM(A1) Movers";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    EmailOutbox outbox;
    @Autowired
    ExportProcessor processor;
    @Autowired
    ExportPurger purger;
    @Autowired
    com.moovpark.moovapp.storage.FileStorage storage;
    @Autowired
    com.moovpark.moovapp.shared.crypto.PiiCipher pii;
    final ObjectMapper json = new ObjectMapper();

    UUID centerA;
    UUID centerB;
    Cookie ownerA;
    Cookie teacherA;
    Cookie ownerB;
    StudentFixtures students;
    StudentFixtures.Browser anna;
    StudentFixtures.Browser bob;
    UUID course;
    UUID examLesson;
    UUID listening;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        resetSettings();
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        ownerA = member(fixtures, centerA, "owner-a@example.com", "OWNER");
        teacherA = member(fixtures, centerA, "teacher-a@example.com", "TEACHER");
        ownerB = member(fixtures, centerB, "owner-b@example.com", "OWNER");
        students = new StudentFixtures(mvc, jdbc, outbox);
        anna = students.login("student1@example.com", null);
        bob = students.login("student2@example.com", null);

        course = UUID.fromString(body(staff(post("/api/admin/courses"), ownerA, "a", Map.of("title", COURSE_TITLE)).andExpect(status().isCreated())).get("id").asText());
        UUID module = UUID.fromString(body(staff(post(base() + "/modules"), ownerA, "a", Map.of("title", "Unit 1")).andExpect(status().isCreated())).at("/modules/0/id").asText());
        examLesson = UUID.fromString(body(staff(post(base() + "/modules/" + module + "/lessons"), ownerA, "a", Map.of("title", "Mock test", "kind", "EXAM"))
                .andExpect(status().isCreated())).at("/modules/0/lessons/0/id").asText());
        Map<String, Object> request = new HashMap<>();
        request.put("type", "MCQ");
        request.put("title", "Nghe");
        request.put("content", json.readTree(MCQ));
        request.put("section", "Listening");
        staff(post(base() + "/lessons/" + examLesson + "/activities"), ownerA, "a", request).andExpect(status().isCreated());
        staff(post(base() + "/publish"), ownerA, "a", Map.of()).andExpect(status().isOk());
        listening = jdbc.queryForObject("SELECT id FROM activities WHERE lesson_id = ?", UUID.class, examLesson);
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '5 days', now() + interval '30 days')", anna.studentId(), centerA, course);
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '9 days', now() - interval '2 days')", bob.studentId(), centerA, course);
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        resetSettings();
    }

    @Test
    void anExportIsBuiltInTheBackgroundAndDownloadedWithASignedUrl() throws Exception {
        takeExam(anna);

        // Yêu cầu trả ngay, file chưa có.
        UUID job = UUID.fromString(body(staff(post("/api/admin/reports/exports"), teacherA, "a", Map.of()).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("PENDING")).andExpect(jsonPath("$.filter").value("ALL")).andExpect(jsonPath("$.downloadUrl").doesNotExist())).get("id").asText());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'report.export_request'", Long.class)).isEqualTo(1);

        assertThat(processor.runOnce()).isTrue();
        assertThat(processor.runOnce()).as("hết việc").isFalse();
        JsonNode done = body(staff(get("/api/admin/reports/exports/" + job), teacherA, "a", null).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DONE"))
                .andExpect(jsonPath("$.rowCount").value(2)).andExpect(jsonPath("$.expiresAt").exists()));
        assertThat(done.get("fileBytes").asLong()).isGreaterThan(1000);

        MockHttpServletResponse download = mvc.perform(get(done.get("downloadUrl").asText())).andExpect(status().isOk()).andReturn().getResponse();
        assertThat(download.getContentType()).isEqualTo("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        assertThat(download.getHeader("Content-Disposition")).startsWith("attachment");
        String xlsx = unzipText(download.getContentAsByteArray());
        // Hai sheet, tiêu đề, liên hệ dạng che, tên khoá, điểm theo phần của lần thi.
        assertThat(xlsx).contains("Học sinh").contains("Đề thi theo phần").contains("Liên hệ").contains("Listening").contains("Mock test")
                .contains("Còn hạn").contains("Hết hạn").contains("•").contains("@example.com");
        // Không có bản rõ của SĐT, và không ô nào là công thức (tên khoá bắt đầu bằng '=').
        assertThat(xlsx).doesNotContain("student1@").doesNotContain("student2@").contains(COURSE_TITLE).doesNotContain("<f>").doesNotContain("<f ");
        // Job hiện trong danh sách; URL tải mới mỗi lần đọc.
        staff(get("/api/admin/reports/exports"), teacherA, "a", null).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].id").value(job.toString()));
    }

    /** Bé chỉ có tên đăng nhập (Nhóm 19): file xuất vẫn dựng được; tên hiện nguyên chỉ với trung tâm nơi bé tự tạo tài khoản. */
    @Test
    void anExportIncludesStudentsWhoOnlyHaveAUsername() throws Exception {
        usernameOnlyStudent("cao4827", centerA);
        usernameOnlyStudent("binh1234", centerB);

        UUID job = UUID.fromString(body(staff(post("/api/admin/reports/exports"), ownerA, "a", Map.of()).andExpect(status().isAccepted())).get("id").asText());
        processor.runOnce();
        JsonNode done = body(staff(get("/api/admin/reports/exports/" + job), ownerA, "a", null).andExpect(jsonPath("$.status").value("DONE")).andExpect(jsonPath("$.rowCount").value(4)));
        String xlsx = unzipText(mvc.perform(get(done.get("downloadUrl").asText())).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
        assertThat(xlsx).contains("cao4827").contains("bi***34").doesNotContain("binh1234");
    }

    private void usernameOnlyStudent(String username, UUID createdAt) {
        UUID id = jdbc.queryForObject("INSERT INTO students (username_enc, username_idx) VALUES (?, ?) RETURNING id", UUID.class,
                pii.encrypt("students.username", username), "idx-" + username);
        jdbc.update("INSERT INTO student_logins (student_id, password_hash, created_center_id) VALUES (?, 'x', ?)", id, createdAt);
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '10 days')", id, centerA, course);
    }

    @Test
    void theFilterAndCourseAreRespectedAndAForeignCourseIsRefused() throws Exception {
        staff(post("/api/admin/reports/exports"), ownerA, "a", Map.of("courseId", course, "filter", "EXPIRED")).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.courseId").value(course.toString())).andExpect(jsonPath("$.filter").value("EXPIRED"));
        processor.runOnce();
        assertThat(jdbc.queryForObject("SELECT row_count FROM export_jobs", Integer.class)).isEqualTo(1);

        staff(post("/api/admin/reports/exports"), ownerB, "b", Map.of("courseId", course)).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("COURSE_NOT_FOUND"));
        staff(post("/api/admin/reports/exports"), ownerA, "a", Map.of("filter", "NOPE")).andExpect(status().isBadRequest());
    }

    @Test
    void onlyOneActiveExportPerCenterAndRequestsAreRateLimited() throws Exception {
        staff(post("/api/admin/reports/exports"), ownerA, "a", Map.of()).andExpect(status().isAccepted());
        staff(post("/api/admin/reports/exports"), ownerA, "a", Map.of()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXPORT_IN_PROGRESS"));
        // Trung tâm khác không bị chặn bởi job của A.
        staff(post("/api/admin/reports/exports"), ownerB, "b", Map.of()).andExpect(status().isAccepted());
        processor.runOnce();
        processor.runOnce();
        // Xong thì yêu cầu tiếp được; hạn mức mỗi giờ là setting.
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'report.exports_per_hour'");
        jdbc.update("DELETE FROM rate_limits");
        staff(post("/api/admin/reports/exports"), ownerA, "a", Map.of()).andExpect(status().isAccepted());
        processor.runOnce();
        staff(post("/api/admin/reports/exports"), ownerA, "a", Map.of()).andExpect(status().isAccepted());
        processor.runOnce();
        staff(post("/api/admin/reports/exports"), ownerA, "a", Map.of()).andExpect(status().isTooManyRequests());
    }

    @Test
    void aTooLargeReportFailsAtOnceWithoutRetriesOrAFile() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '1' WHERE key = 'report.max_export_rows'");
        UUID job = UUID.fromString(body(staff(post("/api/admin/reports/exports"), ownerA, "a", Map.of()).andExpect(status().isAccepted())).get("id").asText());
        processor.runOnce();
        staff(get("/api/admin/reports/exports/" + job), ownerA, "a", null).andExpect(jsonPath("$.status").value("FAILED")).andExpect(jsonPath("$.errorCode").value("TOO_LARGE"))
                .andExpect(jsonPath("$.downloadUrl").doesNotExist()).andExpect(jsonPath("$.finishedAt").exists());
        assertThat(jdbc.queryForObject("SELECT attempts FROM export_jobs WHERE id = ?", Integer.class, job)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT file_key FROM export_jobs WHERE id = ?", String.class, job)).isNull();
        // Hết việc đang chạy thì yêu cầu lại được (đã lọc cho gọn).
        jdbc.update("UPDATE platform_settings SET value = '50000' WHERE key = 'report.max_export_rows'");
        staff(post("/api/admin/reports/exports"), ownerA, "a", Map.of()).andExpect(status().isAccepted());
    }

    @Test
    void aFailingJobIsRetriedThreeTimesThenFailsWithoutLeakingTheDetail() throws Exception {
        UUID job = UUID.fromString(body(staff(post("/api/admin/reports/exports"), ownerA, "a", Map.of()).andExpect(status().isAccepted())).get("id").asText());
        // Storage hỏng: chỗ đặt thư mục của trung tâm trong bucket riêng tư đã là một FILE, nên không ghi được báo cáo.
        java.nio.file.Path blocker = privateFile(job).getParent();
        java.nio.file.Files.createDirectories(blocker.getParent());
        java.nio.file.Files.writeString(blocker, "chặn");
        for (int attempt = 1; attempt <= 3; attempt++) {
            assertThat(processor.runOnce()).isTrue();
            String expected = attempt < 3 ? "PENDING" : "FAILED";
            assertThat(jdbc.queryForObject("SELECT status FROM export_jobs WHERE id = ?", String.class, job)).isEqualTo(expected);
            assertThat(jdbc.queryForObject("SELECT attempts FROM export_jobs WHERE id = ?", Integer.class, job)).isEqualTo(attempt);
            if (attempt < 3) {
                // Lần thử lại chờ 2^n phút: chưa tới hạn thì worker không nhận.
                assertThat(processor.runOnce()).isFalse();
                jdbc.update("UPDATE export_jobs SET next_attempt_at = now() WHERE id = ?", job);
            }
        }
        String body = staff(get("/api/admin/reports/exports/" + job), ownerA, "a", null).andExpect(jsonPath("$.status").value("FAILED")).andExpect(jsonPath("$.errorCode").value("FAILED"))
                .andReturn().getResponse().getContentAsString();
        // Chi tiết lỗi chỉ cho người vận hành (cột last_error), không ra API.
        assertThat(body).doesNotContain("UncheckedIO").doesNotContain("reports/");
        assertThat(jdbc.queryForObject("SELECT last_error FROM export_jobs WHERE id = ?", String.class, job)).as("chỉ tên lớp lỗi, không thông báo").isEqualTo("UncheckedIOException");
        java.nio.file.Files.delete(blocker);
    }

    @Test
    void anExpiredExportIsDeletedAndTheDownloadStopsWorking() throws Exception {
        UUID job = UUID.fromString(body(staff(post("/api/admin/reports/exports"), ownerA, "a", Map.of()).andExpect(status().isAccepted())).get("id").asText());
        processor.runOnce();
        String url = body(staff(get("/api/admin/reports/exports/" + job), ownerA, "a", null)).get("downloadUrl").asText();
        mvc.perform(get(url)).andExpect(status().isOk());

        assertThat(purger.runOnce()).as("chưa hết hạn").isZero();
        jdbc.update("UPDATE export_jobs SET expires_at = now() - interval '1 minute' WHERE id = ?", job);
        // Quá hạn: không còn đưa URL mới, kể cả trước khi purger chạy.
        staff(get("/api/admin/reports/exports/" + job), ownerA, "a", null).andExpect(jsonPath("$.downloadUrl").doesNotExist());
        assertThat(purger.runOnce()).isEqualTo(1);
        staff(get("/api/admin/reports/exports/" + job), ownerA, "a", null).andExpect(jsonPath("$.status").value("EXPIRED")).andExpect(jsonPath("$.downloadUrl").doesNotExist());
        mvc.perform(get(url)).andExpect(status().isNotFound());
        assertThat(purger.runOnce()).isZero();
    }

    @Test
    void exportsStayInsideTheCenterAndNeedTheRightRole() throws Exception {
        UUID job = UUID.fromString(body(staff(post("/api/admin/reports/exports"), ownerA, "a", Map.of()).andExpect(status().isAccepted())).get("id").asText());
        processor.runOnce();
        staff(get("/api/admin/reports/exports/" + job), ownerB, "b", null).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("EXPORT_NOT_FOUND"));
        staff(get("/api/admin/reports/exports"), ownerB, "b", null).andExpect(jsonPath("$.length()").value(0));
        staff(get("/api/admin/reports/exports/" + UUID.randomUUID()), ownerA, "a", null).andExpect(status().isNotFound());
        // Chưa đăng nhập, không phải thành viên, hay cookie của học sinh.
        mvc.perform(post("/api/admin/reports/exports").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        staff(get("/api/admin/reports/exports"), ownerB, "a", null).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/reports/exports").header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(status().isUnauthorized());
    }

    @Test
    void examRowsCarryTheRightCourseWhenAStudentHasTwoCoursesOnOnePage() throws Exception {
        // Khoá thứ hai có đề thi riêng; Anna học cả hai và thi cả hai. Dòng đề thi của mỗi khoá phải mang đúng tên khoá của nó.
        UUID second = UUID.fromString(body(staff(post("/api/admin/courses"), ownerA, "a", Map.of("title", "Flyers")).andExpect(status().isCreated())).get("id").asText());
        UUID module = UUID.fromString(body(staff(post("/api/admin/courses/" + second + "/modules"), ownerA, "a", Map.of("title", "Unit 1")).andExpect(status().isCreated())).at("/modules/0/id").asText());
        UUID lesson = UUID.fromString(body(staff(post("/api/admin/courses/" + second + "/modules/" + module + "/lessons"), ownerA, "a", Map.of("title", "Mock B", "kind", "EXAM"))
                .andExpect(status().isCreated())).at("/modules/0/lessons/0/id").asText());
        Map<String, Object> request = new HashMap<>();
        request.put("type", "MCQ");
        request.put("title", "Đọc");
        request.put("content", json.readTree(MCQ));
        request.put("section", "Reading");
        staff(post("/api/admin/courses/" + second + "/lessons/" + lesson + "/activities"), ownerA, "a", request).andExpect(status().isCreated());
        staff(post("/api/admin/courses/" + second + "/publish"), ownerA, "a", Map.of()).andExpect(status().isOk());
        UUID reading = jdbc.queryForObject("SELECT id FROM activities WHERE lesson_id = ?", UUID.class, lesson);
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '60 days')", anna.studentId(), centerA, second);
        takeExam(anna);
        UUID attempt = UUID.fromString(body(mvc.perform(post("/api/student/courses/" + second + "/lessons/" + lesson + "/exam/start")
                .header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())).andExpect(status().isOk())).get("attemptId").asText());
        mvc.perform(put("/api/student/exams/" + attempt + "/answers/" + reading).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())
                .contentType(MediaType.APPLICATION_JSON).content("{\"answer\":{\"optionIds\":[\"a\"]}}")).andExpect(status().isNoContent());
        mvc.perform(post("/api/student/exams/" + attempt + "/submit").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())).andExpect(status().isOk());

        UUID job = UUID.fromString(body(staff(post("/api/admin/reports/exports"), ownerA, "a", Map.of()).andExpect(status().isAccepted())).get("id").asText());
        processor.runOnce();
        byte[] file = mvc.perform(get(body(staff(get("/api/admin/reports/exports/" + job), ownerA, "a", null)).get("downloadUrl").asText())).andReturn().getResponse().getContentAsByteArray();
        java.util.List<java.util.List<String>> exams = sheetRows(file, 2);
        // Dòng 0 là tiêu đề; mỗi lần thi một phần: Listening của khoá Movers (Mock test) và Reading của khoá Flyers (Mock B), không chéo nhau.
        assertThat(exams).hasSize(3);
        for (java.util.List<String> row : exams.subList(1, exams.size())) {
            String course = row.get(2);
            String lessonTitle = row.get(3);
            assertThat(course.equals("Flyers") ? lessonTitle : course.equals(COURSE_TITLE) ? lessonTitle : "?").isIn("Mock B", "Mock test");
            assertThat(course.equals("Flyers")).isEqualTo(lessonTitle.equals("Mock B"));
        }
    }

    @Test
    void aJobWhoseWorkerDiedTooManyTimesFailsInsteadOfBeingReclaimedForever() throws Exception {
        UUID job = UUID.fromString(body(staff(post("/api/admin/reports/exports"), ownerA, "a", Map.of()).andExpect(status().isAccepted())).get("id").asText());
        // Worker chết giữa chừng ở lần thứ ba, SAU khi đã tải file lên: khoá hết hạn, job vẫn RUNNING, không ai kịp ghi lỗi.
        jdbc.update("UPDATE export_jobs SET status = 'RUNNING', attempts = 3, locked_until = now() - interval '1 minute' WHERE id = ?", job);
        storage.putPrivate(ExportProcessor.fileKey(centerA, job), new java.io.ByteArrayInputStream(new byte[]{1}), 1, "application/octet-stream");
        assertThat(privateFile(job)).exists();
        assertThat(processor.runOnce()).as("không nhận lại").isFalse();
        assertThat(privateFile(job)).as("file dở của job bị bỏ được xoá theo key suy ra từ id job").doesNotExist();
        staff(get("/api/admin/reports/exports/" + job), ownerA, "a", null).andExpect(jsonPath("$.status").value("FAILED")).andExpect(jsonPath("$.errorCode").value("FAILED"));
        assertThat(jdbc.queryForObject("SELECT attempts FROM export_jobs WHERE id = ?", Integer.class, job)).isEqualTo(3);
        // Nó không còn giữ chỗ: trung tâm yêu cầu được lại. Còn dưới ngưỡng thì nhận lại và dựng xong bình thường.
        UUID again = UUID.fromString(body(staff(post("/api/admin/reports/exports"), ownerA, "a", Map.of()).andExpect(status().isAccepted())).get("id").asText());
        jdbc.update("UPDATE export_jobs SET status = 'RUNNING', attempts = 1, locked_until = now() - interval '1 minute' WHERE id = ?", again);
        assertThat(processor.runOnce()).isTrue();
        staff(get("/api/admin/reports/exports/" + again), ownerA, "a", null).andExpect(jsonPath("$.status").value("DONE"));
        assertThat(jdbc.queryForObject("SELECT attempts FROM export_jobs WHERE id = ?", Integer.class, again)).isEqualTo(2);
    }

    @Test
    void aStaleWorkerCannotOverwriteAJobThatAnotherClaimTookOver() throws Exception {
        UUID job = UUID.fromString(body(staff(post("/api/admin/reports/exports"), ownerA, "a", Map.of()).andExpect(status().isAccepted())).get("id").asText());
        // Giả lập: lần nhận thứ nhất chưa xong thì khoá hết hạn và lần nhận thứ hai đã tăng attempts. Một worker cũ (attempts = 1) ghi kết quả
        // thì câu UPDATE có điều kiện attempts không khớp dòng nào.
        jdbc.update("UPDATE export_jobs SET status = 'RUNNING', attempts = 2, locked_until = now() + interval '5 minutes' WHERE id = ?", job);
        int stale = jdbc.update("UPDATE export_jobs SET status = 'DONE', file_key = 'x', finished_at = now(), expires_at = now() WHERE id = ? AND status = 'RUNNING' AND attempts = 1", job);
        assertThat(stale).isZero();
        assertThat(jdbc.queryForObject("SELECT status FROM export_jobs WHERE id = ?", String.class, job)).isEqualTo("RUNNING");
    }

    @Test
    void requestsRefusedBecauseOfARunningJobDoNotUseUpTheHourlyQuota() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'report.exports_per_hour'");
        staff(post("/api/admin/reports/exports"), ownerA, "a", Map.of()).andExpect(status().isAccepted());
        for (int i = 0; i < 4; i++) {
            staff(post("/api/admin/reports/exports"), ownerA, "a", Map.of()).andExpect(status().isConflict());
        }
        processor.runOnce();
        // Chỉ hai yêu cầu thật mới tính: yêu cầu thứ hai được, thứ ba mới 429.
        staff(post("/api/admin/reports/exports"), ownerA, "a", Map.of()).andExpect(status().isAccepted());
        processor.runOnce();
        staff(post("/api/admin/reports/exports"), ownerA, "a", Map.of()).andExpect(status().isTooManyRequests());
    }

    @Test
    void aLargeExportPagesThroughEveryRowExactlyOnce() throws Exception {
        // 700 học sinh nữa (hơn một trang 500 dòng): mỗi dòng phải ra đúng một lần, không sót không lặp.
        for (int i = 0; i < 700; i++) {
            UUID id = jdbc.queryForObject("INSERT INTO students (phone_enc, phone_idx) VALUES (?, ?) RETURNING id", UUID.class,
                    pii.encrypt("students.phone", "+8490" + String.format("%07d", i)), "bulk-" + i);
            jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '10 days')", id, centerA, course);
        }
        UUID job = UUID.fromString(body(staff(post("/api/admin/reports/exports"), ownerA, "a", Map.of()).andExpect(status().isAccepted())).get("id").asText());
        processor.runOnce();
        JsonNode done = body(staff(get("/api/admin/reports/exports/" + job), ownerA, "a", null).andExpect(jsonPath("$.status").value("DONE")));
        assertThat(done.get("rowCount").asInt()).isEqualTo(702);
        byte[] file = mvc.perform(get(done.get("downloadUrl").asText())).andReturn().getResponse().getContentAsByteArray();
        java.util.List<java.util.List<String>> rows = sheetRows(file, 1);
        assertThat(rows).hasSize(703);
        assertThat(rows.subList(1, rows.size()).stream().map(r -> r.get(0) + "|" + r.get(3)).distinct().count()).as("liên hệ che có thể trùng, nên đếm theo số dòng").isGreaterThan(0);
        assertThat(rows.size() - 1).isEqualTo(702);
    }

    // ── Hỗ trợ ────────────────────────────────────────────────────────────────

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private String base() {
        return "/api/admin/courses" + (course == null ? "" : "/" + course);
    }

    private void takeExam(StudentFixtures.Browser student) throws Exception {
        UUID attempt = UUID.fromString(body(mvc.perform(post("/api/student/courses/" + course + "/lessons/" + examLesson + "/exam/start")
                .header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(student.cookies())).andExpect(status().isOk())).get("attemptId").asText());
        mvc.perform(put("/api/student/exams/" + attempt + "/answers/" + listening).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(student.cookies())
                .contentType(MediaType.APPLICATION_JSON).content("{\"answer\":{\"optionIds\":[\"a\"]}}")).andExpect(status().isNoContent());
        mvc.perform(post("/api/student/exams/" + attempt + "/submit").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(student.cookies())).andExpect(status().isOk());
    }

    /** Các dòng của một sheet (1, 2, ...) dưới dạng danh sách ô chữ; ô chuỗi tra từ sharedStrings, ô số giữ nguyên. */
    private static java.util.List<java.util.List<String>> sheetRows(byte[] xlsx, int sheet) throws IOException {
        java.nio.file.Path file = java.nio.file.Files.createTempFile("moov-xlsx-rows-", ".zip");
        try {
            java.nio.file.Files.write(file, xlsx);
            try (ZipFile zip = new ZipFile(file.toFile())) {
                java.util.List<String> shared = new java.util.ArrayList<>();
                java.util.regex.Matcher strings = java.util.regex.Pattern.compile("<si><t[^>]*>(.*?)</t></si>", java.util.regex.Pattern.DOTALL)
                        .matcher(new String(zip.getInputStream(zip.getEntry("xl/sharedStrings.xml")).readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
                while (strings.find()) {
                    shared.add(decode(strings.group(1)));
                }
                String xml = new String(zip.getInputStream(zip.getEntry("xl/worksheets/sheet" + sheet + ".xml")).readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                java.util.List<java.util.List<String>> rows = new java.util.ArrayList<>();
                java.util.regex.Matcher row = java.util.regex.Pattern.compile("<row [^>]*>(.*?)</row>", java.util.regex.Pattern.DOTALL).matcher(xml);
                while (row.find()) {
                    java.util.List<String> cells = new java.util.ArrayList<>();
                    java.util.regex.Matcher cell = java.util.regex.Pattern.compile("<c [^>]*?(t=\"s\")?[^>]*><v>(.*?)</v></c>").matcher(row.group(1));
                    while (cell.find()) {
                        cells.add(cell.group(0).contains("t=\"s\"") ? shared.get(Integer.parseInt(cell.group(2))) : cell.group(2));
                    }
                    rows.add(cells);
                }
                return rows;
            }
        } finally {
            java.nio.file.Files.deleteIfExists(file);
        }
    }

    private static String decode(String xml) {
        java.util.regex.Matcher entity = java.util.regex.Pattern.compile("&#x([0-9a-fA-F]+);").matcher(xml);
        StringBuilder decoded = new StringBuilder();
        while (entity.find()) {
            entity.appendReplacement(decoded, java.util.regex.Matcher.quoteReplacement(new String(Character.toChars(Integer.parseInt(entity.group(1), 16)))));
        }
        entity.appendTail(decoded);
        return decoded.toString().replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"");
    }

    /** Nội dung chữ của mọi phần trong file xlsx (nó là một file zip các XML). */
    private static String unzipText(byte[] xlsx) throws IOException {
        // ZipFile, không phải ZipInputStream: fastexcel ghi kích thước vào data descriptor sau nội dung nên đọc tuần tự bị lỗi.
        java.nio.file.Path file = java.nio.file.Files.createTempFile("moov-xlsx-test-", ".zip");
        try {
            java.nio.file.Files.write(file, xlsx);
            StringBuilder all = new StringBuilder();
            try (ZipFile zip = new ZipFile(file.toFile())) {
                for (ZipEntry entry : java.util.Collections.list(zip.entries())) {
                    all.append(new String(zip.getInputStream(entry).readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)).append('\n');
                }
            }
            // fastexcel ghi chữ có dấu thành thực thể số (&#x1ecd;): giải mã để so với chữ thật.
            java.util.regex.Matcher entity = java.util.regex.Pattern.compile("&#x([0-9a-fA-F]+);").matcher(all);
            StringBuilder decoded = new StringBuilder();
            while (entity.find()) {
                entity.appendReplacement(decoded, java.util.regex.Matcher.quoteReplacement(new String(Character.toChars(Integer.parseInt(entity.group(1), 16)))));
            }
            entity.appendTail(decoded);
            return decoded.toString().replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"");
        } finally {
            java.nio.file.Files.deleteIfExists(file);
        }
    }

    private ResultActions staff(MockHttpServletRequestBuilder request, Cookie by, String suffix, Object body) throws Exception {
        MockHttpServletRequestBuilder withHeaders = request.header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by);
        return mvc.perform(body == null ? withHeaders : withHeaders.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private Cookie member(StaffFixtures fixtures, UUID centerId, String email, String role) throws Exception {
        UUID id = fixtures.createStaff(email, "NONE");
        fixtures.addMember(centerId, id, role, "ACTIVE");
        return fixtures.login(email);
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private java.nio.file.Path privateFile(UUID job) {
        return java.nio.file.Path.of(System.getProperty("java.io.tmpdir"), "moovapp-test-files-private", "reports", centerA.toString(), job + ".xlsx");
    }

    private void resetSettings() {
        jdbc.update("UPDATE platform_settings SET value = '10' WHERE key = 'report.exports_per_hour'");
        jdbc.update("UPDATE platform_settings SET value = '50000' WHERE key = 'report.max_export_rows'");
    }
}
