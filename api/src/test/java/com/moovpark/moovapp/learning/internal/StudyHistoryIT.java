package com.moovpark.moovapp.learning.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.learning.StudentReports;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.testsupport.QueryCounter;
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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Thời gian học, ngày học, lịch sử học và cấp độ (plan GĐ2, lát B11): thời gian do client đo bị chặn và không cộng khi gửi lại, ngày học
 * chỉ đếm lần làm đầu, lịch sử ghép tên khoá và bài học bằng số câu SQL cố định, cấp độ là hàm của XP theo setting.
 */
@SpringBootTest
@AutoConfigureMockMvc
class StudyHistoryIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String TEXT = "{\"type\":\"TEXT\",\"markdown\":\"Đề\"}";
    private static final String MCQ = "{\"prompt\":[" + TEXT + "],\"options\":[{\"id\":\"a\",\"text\":\"Một\",\"correct\":true},{\"id\":\"b\",\"text\":\"Hai\"}]}";
    private static final String TODAY = "(now() AT TIME ZONE 'Asia/Ho_Chi_Minh')::date";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    EmailOutbox outbox;
    @Autowired
    StudentReports reports;
    final ObjectMapper json = new ObjectMapper();

    UUID centerA;
    UUID centerB;
    Cookie ownerA;
    StudentFixtures.Browser anna;
    StudentFixtures.Browser bob;
    UUID course;
    UUID lesson;
    final List<UUID> activities = new ArrayList<>();

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        UUID owner = fixtures.createStaff("owner-a@example.com", "NONE");
        fixtures.addMember(centerA, owner, "OWNER", "ACTIVE");
        ownerA = fixtures.login("owner-a@example.com");
        StudentFixtures students = new StudentFixtures(mvc, jdbc, outbox);
        anna = students.login("student1@example.com", null);
        bob = students.login("student2@example.com", null);

        course = UUID.fromString(body(staff(post("/api/admin/courses"), Map.of("title", "Starters")).andExpect(status().isCreated())).get("id").asText());
        UUID module = UUID.fromString(body(staff(post(base() + "/modules"), Map.of("title", "Unit 1")).andExpect(status().isCreated())).at("/modules/0/id").asText());
        lesson = UUID.fromString(body(staff(post(base() + "/modules/" + module + "/lessons"), Map.of("title", "Bài 1", "kind", "STANDARD"))
                .andExpect(status().isCreated())).at("/modules/0/lessons/0/id").asText());
        for (int i = 0; i < 3; i++) {
            staff(post(base() + "/lessons/" + lesson + "/activities"), Map.of("type", "MCQ", "title", "Câu " + (i + 1), "content", json.readTree(MCQ))).andExpect(status().isCreated());
        }
        // Bài thứ 4 là bài đọc (không chấm điểm): đếm vào số bài làm nhưng không vào mẫu số của độ đúng.
        staff(post(base() + "/lessons/" + lesson + "/activities"), Map.of("type", "CONTENT", "title", "Đọc", "content", json.readTree("{\"blocks\":[" + TEXT + "]}"))).andExpect(status().isCreated());
        activities.addAll(jdbc.queryForList("SELECT id FROM activities WHERE course_id = ? ORDER BY position", UUID.class, course));
        staff(post(base() + "/publish"), Map.of()).andExpect(status().isOk());
        for (StudentFixtures.Browser student : List.of(anna, bob)) {
            jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')",
                    student.studentId(), centerA, course);
        }
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
    }

    // ── Ghi ───────────────────────────────────────────────────────────────────

    @Test
    void activeTimeIsClampedAndNeverAddedByAReplayAndOnlyFirstAttemptsCountTowardsTheDay() throws Exception {
        UUID first = UUID.randomUUID();
        submit(anna, activities.get(0), first, "a", 5_000).andExpect(status().isOk());
        // Gửi lại cùng id với thời gian khác: không cộng thêm.
        submit(anna, activities.get(0), first, "a", 9_000).andExpect(status().isOk()).andExpect(jsonPath("$.replay").value(true));
        // Bài sai, thời gian vô lý: chặn ở learning.max_active_ms (600.000).
        submit(anna, activities.get(1), UUID.randomUUID(), "b", 2_000_000_000).andExpect(status().isOk());
        // Làm lại bài 1 (không phải lần đầu): chỉ cộng thời gian. Số âm hay vắng cũng không làm hỏng, chỉ tính 0.
        submit(anna, activities.get(0), UUID.randomUUID(), "a", 1_000).andExpect(status().isOk());
        submit(anna, activities.get(0), UUID.randomUUID(), "a", -50).andExpect(status().isOk());
        submit(anna, activities.get(0), UUID.randomUUID(), "a", null).andExpect(status().isOk());
        // Bài đọc: đếm vào số bài làm nhưng không có điểm, nên không vào scored_done và first_correct.
        mvc.perform(post("/api/student/courses/" + course + "/activities/" + activities.get(3) + "/attempts").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN)
                .cookie(anna.cookies()).contentType(MediaType.APPLICATION_JSON).content("{\"clientAttemptId\":\"" + UUID.randomUUID() + "\",\"answer\":{}}")).andExpect(status().isOk());

        Map<String, Object> day = jdbc.queryForMap("SELECT * FROM study_days WHERE student_id = ?", anna.studentId());
        assertThat(day).containsEntry("activities_done", 3).containsEntry("scored_done", 2).containsEntry("first_points", 10).containsEntry("max_points", 20)
                .containsEntry("first_correct", 1).containsEntry("xp", 10).containsEntry("active_ms", 5_000 + 600_000 + 1_000);
        assertThat(day.get("course_id")).isEqualTo(course);
        assertThat(day.get("lesson_id")).isEqualTo(lesson);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM study_days WHERE student_id = ?", Long.class, bob.studentId())).isZero();
        assertThat(jdbc.queryForObject("SELECT sum(active_ms) FROM activity_attempts WHERE student_id = ?", Long.class, anna.studentId())).isEqualTo(606_000L);
    }

    @Test
    void dailyActiveTimeOfOneLessonIsCappedBySetting() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '700000' WHERE key = 'learning.max_active_ms_per_day'");
        try {
            for (int i = 0; i < 3; i++) {
                submit(anna, activities.get(0), UUID.randomUUID(), "a", 600_000).andExpect(status().isOk());
            }
            assertThat(jdbc.queryForObject("SELECT active_ms FROM study_days WHERE student_id = ?", Integer.class, anna.studentId())).isEqualTo(700_000);
        } finally {
            jdbc.update("UPDATE platform_settings SET value = '28800000' WHERE key = 'learning.max_active_ms_per_day'");
        }
    }

    // ── Lịch sử ───────────────────────────────────────────────────────────────

    @Test
    void historyListsEachLessonOfEachDayWithTitlesAndStaysInsideTheRange() throws Exception {
        submit(anna, activities.get(0), UUID.randomUUID(), "a", 61_000).andExpect(status().isOk());
        // Một ngày cũ hơn: nằm ngoài khoảng mặc định 30 ngày nhưng trong khoảng được hỏi.
        jdbc.update("INSERT INTO study_days (student_id, center_id, day, lesson_id, course_id, activities_done, scored_done, first_points, max_points, first_correct, xp, active_ms) VALUES (?, ?, " + TODAY + " - 40, ?, ?, 3, 3, 25, 30, 2, 25, 120000)",
                anna.studentId(), centerA, lesson, course);

        mvc.perform(get("/api/student/history").header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(status().isOk())
                .andExpect(jsonPath("$.entries.length()").value(1)).andExpect(jsonPath("$.truncated").value(false))
                .andExpect(jsonPath("$.entries[0].scored").value(1))
                .andExpect(jsonPath("$.entries[0].courseTitle").value("Starters")).andExpect(jsonPath("$.entries[0].lessonTitle").value("Bài 1"))
                .andExpect(jsonPath("$.entries[0].activities").value(1)).andExpect(jsonPath("$.entries[0].seconds").value(61))
                .andExpect(jsonPath("$.entries[0].points").value(10)).andExpect(jsonPath("$.entries[0].pointsPossible").value(10))
                .andExpect(jsonPath("$.entries[0].correct").value(1)).andExpect(jsonPath("$.entries[0].xp").value(10));
        LocalDate today = jdbc.queryForObject("SELECT " + TODAY, LocalDate.class);
        mvc.perform(get("/api/student/history?from=" + today.minusDays(50) + "&to=" + today).header("X-Forwarded-Host", host("a")).cookie(anna.cookies()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.entries.length()").value(2))
                .andExpect(jsonPath("$.entries[1].activities").value(3)).andExpect(jsonPath("$.entries[1].day").value(today.minusDays(40).toString()));
        // Bob chưa học gì; trung tâm khác không thấy dòng của trung tâm A.
        mvc.perform(get("/api/student/history").header("X-Forwarded-Host", host("a")).cookie(bob.cookies())).andExpect(jsonPath("$.entries.length()").value(0));
        mvc.perform(get("/api/student/history").header("X-Forwarded-Host", host("b")).cookie(anna.cookies())).andExpect(jsonPath("$.entries.length()").value(0));
    }

    @Test
    void historyRefusesBadRangesAndNeedsALogin() throws Exception {
        LocalDate today = jdbc.queryForObject("SELECT " + TODAY, LocalDate.class);
        mvc.perform(get("/api/student/history?from=" + today + "&to=" + today.minusDays(1)).header("X-Forwarded-Host", host("a")).cookie(anna.cookies()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("RANGE_INVALID"));
        mvc.perform(get("/api/student/history?from=" + today.minusDays(92) + "&to=" + today).header("X-Forwarded-Host", host("a")).cookie(anna.cookies()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("RANGE_INVALID"));
        mvc.perform(get("/api/student/history?from=" + today.minusDays(91) + "&to=" + today).header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(status().isOk());
        mvc.perform(get("/api/student/history?from=không-phải-ngày").header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(status().isBadRequest());
        mvc.perform(get("/api/student/history").header("X-Forwarded-Host", host("a"))).andExpect(status().isUnauthorized());
    }

    @Test
    void historyFlagsWhenTheOldestRowsAreCutOff() throws Exception {
        // 92 ngày x 12 bài học = 1.104 dòng, hơn trần 1.000: các ngày cũ nhất bị cắt và phải có cờ.
        jdbc.update("INSERT INTO study_days (student_id, center_id, day, lesson_id, course_id, activities_done, scored_done, first_points, max_points, first_correct, xp, active_ms) "
                + "SELECT ?, ?, " + TODAY + " - d, gen_random_uuid(), ?, 1, 1, 1, 1, 1, 1, 1000 FROM generate_series(0, 91) d, generate_series(1, 12) l", anna.studentId(), centerA, course);
        LocalDate today = jdbc.queryForObject("SELECT " + TODAY, LocalDate.class);
        mvc.perform(get("/api/student/history?from=" + today.minusDays(91) + "&to=" + today).header("X-Forwarded-Host", host("a")).cookie(anna.cookies()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.truncated").value(true)).andExpect(jsonPath("$.entries.length()").value(1000))
                .andExpect(jsonPath("$.entries[0].day").value(today.toString()));
        // Khoảng ngắn hơn thì đủ và không có cờ.
        mvc.perform(get("/api/student/history?from=" + today.minusDays(6) + "&to=" + today).header("X-Forwarded-Host", host("a")).cookie(anna.cookies()))
                .andExpect(jsonPath("$.truncated").value(false)).andExpect(jsonPath("$.entries.length()").value(84));
    }

    @Test
    void historyQueryCountDoesNotGrowWithTheRows() throws Exception {
        submit(anna, activities.get(0), UUID.randomUUID(), "a", 1_000).andExpect(status().isOk());
        int few = QueryCounter.count(() -> mvc.perform(get("/api/student/history").header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(status().isOk()));
        // Thêm nhiều ngày và bài học đã bị xoá (không có tên): vẫn đúng số câu SQL.
        for (int i = 1; i <= 12; i++) {
            jdbc.update("INSERT INTO study_days (student_id, center_id, day, lesson_id, course_id, activities_done, scored_done, first_points, max_points, first_correct, xp, active_ms) VALUES (?, ?, " + TODAY + " - ?, ?, ?, 1, 1, 1, 1, 1, 1, 1000)",
                    anna.studentId(), centerA, i, i % 2 == 0 ? lesson : UUID.randomUUID(), i % 3 == 0 ? UUID.randomUUID() : course);
        }
        int many = QueryCounter.count(() -> mvc.perform(get("/api/student/history").header("X-Forwarded-Host", host("a")).cookie(anna.cookies()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.entries.length()").value(13)));
        assertThat(many).isEqualTo(few);
    }

    // ── Cấp độ và tuần ────────────────────────────────────────────────────────

    @Test
    void levelIsAFunctionOfXpAndTheWeekShowsTheDaysLearned() throws Exception {
        // Cấp 1 tới 2 cần 100, 2 tới 3 cần 150, 3 tới 4 cần 200 (setting mặc định base 100, step 50).
        assertThat(Gamification.levelOf(0, 100, 50)).isEqualTo(new Gamification.Level(1, 0, 100));
        assertThat(Gamification.levelOf(99, 100, 50)).isEqualTo(new Gamification.Level(1, 99, 100));
        assertThat(Gamification.levelOf(100, 100, 50)).isEqualTo(new Gamification.Level(2, 0, 150));
        assertThat(Gamification.levelOf(249, 100, 50)).isEqualTo(new Gamification.Level(2, 149, 150));
        assertThat(Gamification.levelOf(250, 100, 50)).isEqualTo(new Gamification.Level(3, 0, 200));
        assertThat(Gamification.levelOf(1_000_000, 1, 0)).isEqualTo(new Gamification.Level(1_000_001, 0, 1));
        // Công thức đóng khớp với cách đi từng cấp, kể cả sát các mốc và với mức XP rất lớn (không lặp theo cấp).
        for (int[] setting : new int[][]{{100, 50}, {1, 0}, {1, 1}, {7, 3}, {100, 0}, {1, 100_000}}) {
            long xp = 0;
            long start = 0;
            long span = setting[0];
            int level = 1;
            for (int i = 0; i < 400; i++) {
                for (long probe : new long[]{start, start + span - 1}) {
                    assertThat(Gamification.levelOf(probe, setting[0], setting[1]))
                            .as("xp %s, base %s, step %s", probe, setting[0], setting[1])
                            .isEqualTo(new Gamification.Level(level, (int) (probe - start), (int) span));
                }
                start += span;
                level++;
                span = setting[0] + (long) setting[1] * (level - 1);
            }
        }
        assertThat(Gamification.levelOf(Integer.MAX_VALUE, 1, 0).level()).isEqualTo(Integer.MAX_VALUE);
        assertThat(Gamification.levelOf(Integer.MAX_VALUE, 1, 1).level()).isLessThan(70_000);

        submit(anna, activities.get(0), UUID.randomUUID(), "a", 1_000).andExpect(status().isOk());
        String today = jdbc.queryForObject("SELECT " + TODAY, LocalDate.class).toString();
        mvc.perform(get("/api/student/progress").header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(status().isOk())
                .andExpect(jsonPath("$.level").value(1)).andExpect(jsonPath("$.levelXp").value(10)).andExpect(jsonPath("$.nextLevelXp").value(100))
                .andExpect(jsonPath("$.weekDays.length()").value(1)).andExpect(jsonPath("$.weekDays[0]").value(today));
        jdbc.update("UPDATE student_stats SET xp_total = 260 WHERE student_id = ?", anna.studentId());
        mvc.perform(get("/api/student/progress").header("X-Forwarded-Host", host("a")).cookie(anna.cookies()))
                .andExpect(jsonPath("$.level").value(3)).andExpect(jsonPath("$.levelXp").value(10)).andExpect(jsonPath("$.nextLevelXp").value(200));
        // Đổi setting thì cấp đổi theo, không cần migration.
        jdbc.update("UPDATE platform_settings SET value = '50' WHERE key = 'gamification.level_base_xp'");
        try {
            mvc.perform(get("/api/student/progress").header("X-Forwarded-Host", host("a")).cookie(anna.cookies()))
                    .andExpect(jsonPath("$.level").value(3)).andExpect(jsonPath("$.nextLevelXp").value(150));
        } finally {
            jdbc.update("UPDATE platform_settings SET value = '100' WHERE key = 'gamification.level_base_xp'");
        }
        // Bob chưa học: cấp 1, tuần trống.
        mvc.perform(get("/api/student/progress").header("X-Forwarded-Host", host("a")).cookie(bob.cookies()))
                .andExpect(jsonPath("$.level").value(1)).andExpect(jsonPath("$.levelXp").value(0)).andExpect(jsonPath("$.weekDays.length()").value(0));
    }

    // ── Số liệu cho dashboard phụ huynh (B16) ─────────────────────────────────

    @Test
    void reportsGiveDailyTotalsAndLessonAccuracy() throws Exception {
        submit(anna, activities.get(0), UUID.randomUUID(), "a", 30_000).andExpect(status().isOk());
        submit(anna, activities.get(1), UUID.randomUUID(), "b", 20_000).andExpect(status().isOk());
        LocalDate today = jdbc.queryForObject("SELECT " + TODAY, LocalDate.class);

        List<StudentReports.DayStat> days = reports.dailyStats(anna.studentId(), centerA, today.minusDays(6), today);
        assertThat(days).containsExactly(new StudentReports.DayStat(today, 2, 50, 10));
        assertThat(reports.dailyStats(anna.studentId(), centerB, today.minusDays(6), today)).isEmpty();
        assertThat(reports.lessonAccuracy(anna.studentId(), centerA, course)).containsExactly(new StudentReports.LessonAccuracy(lesson, 2, 1, 10, 20));
        assertThat(reports.lessonAccuracy(bob.studentId(), centerA, course)).isEmpty();
        assertThat(reports.lessonAccuracy(anna.studentId(), centerB, course)).isEmpty();
    }

    // ── Hỗ trợ ────────────────────────────────────────────────────────────────

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private String base() {
        return "/api/admin/courses" + (course == null ? "" : "/" + course);
    }

    private ResultActions submit(StudentFixtures.Browser by, UUID activityId, UUID attemptId, String option, Integer activeMs) throws Exception {
        String time = activeMs == null ? "" : ",\"activeMs\":" + activeMs;
        return mvc.perform(post("/api/student/courses/" + course + "/activities/" + activityId + "/attempts")
                .header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(by.cookies()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"clientAttemptId\":\"" + attemptId + "\",\"answer\":{\"optionIds\":[\"" + option + "\"]}" + time + "}"));
    }

    private ResultActions staff(MockHttpServletRequestBuilder request, Object body) throws Exception {
        MockHttpServletRequestBuilder withHeaders = request.header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA);
        return mvc.perform(withHeaders.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
