package com.moovpark.moovapp.family.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.shared.crypto.TokenCodec;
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

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Chế độ phụ huynh (plan GĐ2 B16): tổng quan học tập của con (thời gian, chuỗi, bài học xong, độ đúng so với kỳ trước, khoá và hạn, huy hiệu, khu vườn, kỹ
 * năng, điểm mạnh và cần luyện), cài đặt (kể cả ẩn khỏi bảng xếp hạng theo trung tâm), cổng chặn học theo phút và giờ ngừng học, mọi endpoint cần mở khoá.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ParentFamilyIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String TEXT = "{\"type\":\"TEXT\",\"markdown\":\"Đề\"}";
    private static final String MCQ = "{\"prompt\":[" + TEXT + "],\"options\":[{\"id\":\"a\",\"text\":\"Một\",\"correct\":true},{\"id\":\"b\",\"text\":\"Hai\"}]}";
    private static final String TODAY = "(now() AT TIME ZONE 'Asia/Ho_Chi_Minh')::date";
    private static final String THIS_WEEK = "date_trunc('week', now() AT TIME ZONE 'Asia/Ho_Chi_Minh')::date";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    EmailOutbox outbox;
    final ObjectMapper json = new ObjectMapper();

    UUID centerA;
    UUID centerB;
    Cookie ownerA;
    StudentFixtures.Browser anna;
    StudentFixtures.Browser bob;
    Cookie annaPm;
    UUID course;
    UUID lesson1;
    UUID lesson2;
    /** Ba bài tập của bài học 1, rồi ba của bài học 2. */
    final List<UUID> activities = new ArrayList<>();

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        UUID ownerId = fixtures.createStaff("owner-a@example.com", "NONE");
        fixtures.addMember(centerA, ownerId, "OWNER", "ACTIVE");
        ownerA = fixtures.login("owner-a@example.com");
        StudentFixtures students = new StudentFixtures(mvc, jdbc, outbox);
        anna = students.login("student1@example.com", null);
        bob = students.login("student2@example.com", null);
        annaPm = unlockedCookie(anna);

        course = UUID.fromString(body(staff(post("/api/admin/courses"), Map.of("title", "Starters")).andExpect(status().isCreated())).get("id").asText());
        JsonNode tree = body(staff(post(base() + "/modules"), Map.of("title", "Unit 1")).andExpect(status().isCreated()));
        UUID module = UUID.fromString(tree.get("modules").get(0).get("id").asText());
        lesson1 = addLesson(module, "Động vật");
        lesson2 = addLesson(module, "Màu sắc");
        activities.addAll(jdbc.queryForList("""
                SELECT a.id FROM activities a JOIN lessons l ON l.id = a.lesson_id WHERE a.course_id = ? ORDER BY l.position, a.position""", UUID.class, course));
        staff(post(base() + "/publish"), Map.of()).andExpect(status().isOk());
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')", anna.studentId(), centerA, course);
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')", bob.studentId(), centerA, course);
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
    }

    // ── Cổng ──────────────────────────────────────────────────────────────────

    @Test
    void everyParentEndpointNeedsTheUnlockedSession() throws Exception {
        for (String path : List.of("/api/student/parent/overview", "/api/student/parent/settings")) {
            mvc.perform(get(path).header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("PARENT_LOCKED"));
            mvc.perform(get(path).header("X-Forwarded-Host", host("a"))).andExpect(status().isUnauthorized());
        }
        mvc.perform(put("/api/student/parent/settings").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies()).contentType(MediaType.APPLICATION_JSON)
                .content(settingsBody(null, null, false, true, false))).andExpect(status().isForbidden());
        // Phiên của em khác không mở được dữ liệu của Anna.
        parentWith(get("/api/student/parent/overview"), bob, annaPm).andExpect(status().isForbidden());
    }

    // ── Tổng quan ─────────────────────────────────────────────────────────────

    @Test
    void theOverviewSummarisesTimeStreakLessonsAccuracyCoursesBadgesAndTheGarden() throws Exception {
        // Bài học 1: hai đúng một sai; bài học 2: ba đúng. Thời gian app đo: 3 phút ở bài 1, 6 phút ở bài 2.
        for (int i = 0; i < 3; i++) {
            submit(anna, activities.get(i), i == 2 ? "b" : "a", 60_000);
        }
        for (int i = 3; i < 6; i++) {
            submit(anna, activities.get(i), "a", 120_000);
        }
        // Hôm qua: 10 phút và 2 bài đúng 1 bài sai (kỳ trước của "hôm nay"); hôm kia tính vào kỳ trước của tuần.
        jdbc.update("INSERT INTO study_days (student_id, center_id, day, lesson_id, course_id, activities_done, active_ms, scored_done, first_correct, xp) VALUES (?, ?, " + TODAY + " - 1, ?, ?, 2, 600000, 2, 1, 10)",
                anna.studentId(), centerA, UUID.randomUUID(), course);

        overview(anna, 1).andExpect(status().isOk())
                .andExpect(jsonPath("$.range.days").value(1)).andExpect(jsonPath("$.minutes.length()").value(1)).andExpect(jsonPath("$.minutes[0].minutes").value(9))
                .andExpect(jsonPath("$.totalMinutes").value(9)).andExpect(jsonPath("$.previousMinutes").value(10))
                .andExpect(jsonPath("$.streak.current").value(1)).andExpect(jsonPath("$.streak.best").value(1)).andExpect(jsonPath("$.streak.activeToday").value(true))
                .andExpect(jsonPath("$.lessonsDone").value(2)).andExpect(jsonPath("$.previousLessonsDone").value(0))
                .andExpect(jsonPath("$.lessonsDoneAll").value(2)).andExpect(jsonPath("$.lessonsTotal").value(2))
                .andExpect(jsonPath("$.accuracy.percent").value(83)).andExpect(jsonPath("$.accuracy.scored").value(6)).andExpect(jsonPath("$.accuracy.previousPercent").value(50))
                .andExpect(jsonPath("$.courses.length()").value(1)).andExpect(jsonPath("$.courses[0].title").value("Starters")).andExpect(jsonPath("$.courses[0].percent").value(100))
                .andExpect(jsonPath("$.courses[0].lessonsDone").value(2)).andExpect(jsonPath("$.courses[0].expired").value(false)).andExpect(jsonPath("$.courses[0].daysLeft").value(30))
                .andExpect(jsonPath("$.badges.opened").value(org.hamcrest.Matchers.greaterThanOrEqualTo(1))).andExpect(jsonPath("$.badges.total").value(15))
                .andExpect(jsonPath("$.garden.percent").value(100)).andExpect(jsonPath("$.garden.stage").value(5));
        overview(anna, 7).andExpect(jsonPath("$.minutes.length()").value(7)).andExpect(jsonPath("$.totalMinutes").value(19)).andExpect(jsonPath("$.previousMinutes").value(0))
                .andExpect(jsonPath("$.minutes[6].minutes").value(9)).andExpect(jsonPath("$.minutes[5].minutes").value(10)).andExpect(jsonPath("$.minutes[0].minutes").value(0));
        overview(anna, 30).andExpect(jsonPath("$.minutes.length()").value(30));
    }

    @Test
    void theOverviewNamesCoursesAndLessonsAsTheChildSeesThem() throws Exception {
        List<UUID> lessons = jdbc.queryForList("SELECT l.id FROM lessons l JOIN course_modules m ON m.id = l.module_id WHERE m.course_id = ? ORDER BY l.title = 'Màu sắc'", UUID.class, course);
        staff(post(base() + "/languages"), Map.of("language", "fr")).andExpect(status().isCreated());
        staff(put(base() + "/texts/fr"), Map.of("title", "Débutants", "lessons", List.of(
                Map.of("id", lessons.get(0), "title", "Les animaux"), Map.of("id", lessons.get(1), "title", "Les couleurs")))).andExpect(status().isOk());
        staff(post(base() + "/publish"), Map.of()).andExpect(status().isOk());
        jdbc.update("UPDATE students SET locale = 'fr' WHERE id = ?", anna.studentId());
        for (int i = 0; i < 6; i++) {
            submit(anna, activities.get(i), i == 2 ? "b" : "a", 1000);
        }

        overview(anna, 7).andExpect(jsonPath("$.courses[0].title").value("Débutants"))
                .andExpect(jsonPath("$.strengths[0].courseTitle").value("Débutants")).andExpect(jsonPath("$.strengths[0].lessonTitle").value("Les couleurs"))
                .andExpect(jsonPath("$.needsWork[0].lessonTitle").value("Les animaux"));
        // Con chọn học bản gốc (khoá này gốc tiếng Anh) dù app tiếng Pháp: phụ huynh thấy đúng tên con thấy.
        jdbc.update("UPDATE enrollments SET language = 'en'");
        overview(anna, 7).andExpect(jsonPath("$.courses[0].title").value("Starters")).andExpect(jsonPath("$.strengths[0].lessonTitle").value("Màu sắc"));
    }

    @Test
    void strengthsAndNeedsWorkComeFromFirstTryAccuracyPerLessonWithEnoughAnswers() throws Exception {
        for (int i = 0; i < 3; i++) {
            submit(anna, activities.get(i), i == 2 ? "b" : "a", 1000); // Động vật: 2/3 = 67%
        }
        for (int i = 3; i < 6; i++) {
            submit(anna, activities.get(i), "a", 1000); // Màu sắc: 3/3 = 100%
        }
        overview(anna, 7).andExpect(jsonPath("$.strengths.length()").value(1)).andExpect(jsonPath("$.strengths[0].lessonTitle").value("Màu sắc"))
                .andExpect(jsonPath("$.strengths[0].percent").value(100)).andExpect(jsonPath("$.strengths[0].courseTitle").value("Starters"))
                .andExpect(jsonPath("$.needsWork.length()").value(1)).andExpect(jsonPath("$.needsWork[0].lessonTitle").value("Động vật")).andExpect(jsonPath("$.needsWork[0].percent").value(67))
                .andExpect(jsonPath("$.needsWork[0].scored").value(3)).andExpect(jsonPath("$.needsWork[0].correct").value(2));
    }

    @Test
    void aLessonWithFewerThanThreeScoredAnswersIsNotJudged() throws Exception {
        submit(anna, activities.get(0), "b", 1000);
        submit(anna, activities.get(1), "b", 1000);
        overview(anna, 7).andExpect(jsonPath("$.strengths.length()").value(0)).andExpect(jsonPath("$.needsWork.length()").value(0));
    }

    @Test
    void skillScoresAverageTheSectionsOfTheFirstSubmittedAttemptOfEachExam() throws Exception {
        UUID examLesson = UUID.randomUUID();
        exam(examLesson, "2026-11-01 10:00+07", "[{\"name\":\"Nghe\",\"pointsEarned\":8,\"pointsPossible\":10},{\"name\":\"Đọc\",\"pointsEarned\":5,\"pointsPossible\":10},{\"name\":\"\",\"pointsEarned\":1,\"pointsPossible\":1}]");
        exam(examLesson, "2026-11-05 10:00+07", "[{\"name\":\"Nghe\",\"pointsEarned\":10,\"pointsPossible\":10},{\"name\":\"Đọc\",\"pointsEarned\":10,\"pointsPossible\":10}]"); // thi lại: không tính
        exam(UUID.randomUUID(), "2026-11-02 10:00+07", "[{\"name\":\"Nghe\",\"pointsEarned\":2,\"pointsPossible\":10}]");
        overview(anna, 30).andExpect(jsonPath("$.skills.length()").value(2))
                .andExpect(jsonPath("$.skills[?(@.name == 'Nghe')].percent").value(50)) // (8 + 2) / 20
                .andExpect(jsonPath("$.skills[?(@.name == 'Nghe')].exams").value(2))
                .andExpect(jsonPath("$.skills[?(@.name == 'Đọc')].percent").value(50));
    }

    @Test
    void anExpiredCourseIsListedAsExpiredAndTheDaysLeftCountsDown() throws Exception {
        jdbc.update("UPDATE enrollments SET access_end = now() + interval '9 days' WHERE student_id = ?", anna.studentId());
        overview(anna, 7).andExpect(jsonPath("$.courses[0].daysLeft").value(9)).andExpect(jsonPath("$.courses[0].expired").value(false));
        jdbc.update("UPDATE enrollments SET access_end = now() - interval '1 hour' WHERE student_id = ?", anna.studentId());
        overview(anna, 7).andExpect(jsonPath("$.courses[0].expired").value(true)).andExpect(jsonPath("$.courses[0].daysLeft").value(0));
    }

    @Test
    void theOverviewIsOnlyAboutThisStudentAtThisCenterAndRejectsOtherRanges() throws Exception {
        submit(bob, activities.get(0), "a", 60_000);
        overview(anna, 7).andExpect(jsonPath("$.totalMinutes").value(0)).andExpect(jsonPath("$.lessonsDoneAll").value(0)).andExpect(jsonPath("$.accuracy.percent").doesNotExist());
        mvc.perform(get("/api/student/parent/overview?days=3").header("X-Forwarded-Host", host("a")).cookie(anna.access(), anna.device(), annaPm)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("RANGE_INVALID"));
        // Trung tâm B: Anna chưa học gì ở đó.
        mvc.perform(get("/api/student/parent/overview").header("X-Forwarded-Host", host("b")).cookie(anna.access(), anna.device(), annaPm)).andExpect(status().isOk())
                .andExpect(jsonPath("$.courses.length()").value(0)).andExpect(jsonPath("$.lessonsTotal").value(0));
        // Mặc định 7 ngày.
        mvc.perform(get("/api/student/parent/overview").header("X-Forwarded-Host", host("a")).cookie(anna.access(), anna.device(), annaPm)).andExpect(jsonPath("$.range.days").value(7));
    }

    @Test
    void theOverviewRunsAFixedNumberOfStatementsWhateverTheNumberOfStudyDays() throws Exception {
        submit(anna, activities.get(0), "a", 1000);
        overview(anna, 30).andExpect(status().isOk()); // làm nóng
        int few = QueryCounter.count(() -> overview(anna, 30).andExpect(status().isOk()));
        jdbc.update("INSERT INTO study_days (student_id, center_id, day, lesson_id, course_id, activities_done, active_ms, scored_done, first_correct) "
                + "SELECT ?, ?, " + TODAY + " - g, gen_random_uuid(), ?, 1, 60000, 1, 1 FROM generate_series(1, 50) g", anna.studentId(), centerA, course);
        assertThat(QueryCounter.count(() -> overview(anna, 30).andExpect(status().isOk()))).isEqualTo(few);
    }

    @Test
    void theOverviewRunsAFixedNumberOfStatementsWhateverTheNumberOfCourses() throws Exception {
        submit(anna, activities.get(0), "a", 1000);
        overview(anna, 30).andExpect(status().isOk()); // làm nóng
        int one = QueryCounter.count(() -> overview(anna, 30).andExpect(status().isOk()));
        for (int i = 0; i < 3; i++) {
            enrollInAnotherPublishedCourse("Khoá thêm " + i);
        }
        overview(anna, 30).andExpect(status().isOk()).andExpect(jsonPath("$.courses.length()").value(4));
        // Điểm kỹ năng (lần thi) và độ đúng theo bài học gộp một câu SELECT cho mọi khoá, không phải một câu mỗi khoá.
        assertThat(QueryCounter.count(() -> overview(anna, 30).andExpect(status().isOk()))).isEqualTo(one);
    }

    // ── Cài đặt ───────────────────────────────────────────────────────────────

    @Test
    void settingsStartAtTheDefaultsAndRoundTrip() throws Exception {
        settings(anna).andExpect(status().isOk()).andExpect(jsonPath("$.dailyLimitMinutes").doesNotExist()).andExpect(jsonPath("$.curfewFrom").doesNotExist())
                .andExpect(jsonPath("$.leaderboardHidden").value(false)).andExpect(jsonPath("$.aiEnabled").value(true)).andExpect(jsonPath("$.weeklyReport").value(false))
                .andExpect(jsonPath("$.sensorsEnabled").value(false)) // cảm biến mặc định TẮT: phụ huynh phải chủ động bật
                .andExpect(jsonPath("$.emailHint").value("s•••@example.com"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_parent_settings", Long.class)).isZero(); // đọc mặc định không tạo dòng
        saveSettings(anna, "host-a", settingsBody(60, "21:00", true, false, true)).andExpect(status().isOk())
                .andExpect(jsonPath("$.dailyLimitMinutes").value(60)).andExpect(jsonPath("$.curfewFrom").value("21:00")).andExpect(jsonPath("$.leaderboardHidden").value(true))
                .andExpect(jsonPath("$.aiEnabled").value(false)).andExpect(jsonPath("$.weeklyReport").value(true));
        settings(anna).andExpect(jsonPath("$.dailyLimitMinutes").value(60)).andExpect(jsonPath("$.aiEnabled").value(false)).andExpect(jsonPath("$.sensorsEnabled").value(false));
        saveSettings(anna, "host-a", settingsBody(60, "21:00", true, false, true, true)).andExpect(status().isOk()).andExpect(jsonPath("$.sensorsEnabled").value(true));
        saveSettings(anna, "host-a", settingsBody(null, null, false, true, false)).andExpect(jsonPath("$.dailyLimitMinutes").doesNotExist()).andExpect(jsonPath("$.curfewFrom").doesNotExist());
    }

    @Test
    void invalidSettingsAreRefusedAndNothingIsSaved() throws Exception {
        saveSettings(anna, "host-a", settingsBody(9, null, false, true, false)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("SETTINGS_INVALID"));
        saveSettings(anna, "host-a", settingsBody(721, null, false, true, false)).andExpect(status().isBadRequest());
        saveSettings(anna, "host-a", settingsBody(30, "25:00", false, true, false)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("SETTINGS_INVALID"));
        saveSettings(anna, "host-a", settingsBody(30, "9pm", false, true, false)).andExpect(status().isBadRequest());
        saveSettings(anna, "host-a", "{\"dailyLimitMinutes\":30}").andExpect(status().isBadRequest()); // thiếu cờ: không lặng lẽ đặt lại về mặc định
        // Tab mở từ trước K9a gửi thiếu sensorsEnabled: 400, không lặng lẽ tắt hay bật cảm biến.
        saveSettings(anna, "host-a", "{\"dailyLimitMinutes\":null,\"curfewFrom\":null,\"leaderboardHidden\":false,\"aiEnabled\":true,\"weeklyReport\":false}").andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_parent_settings", Long.class)).isZero();
    }

    @Test
    void hidingFromTheLeaderboardIsPerCenterAndOthersRankAsIfTheStudentWereNotThere() throws Exception {
        jdbc.update("INSERT INTO student_stats (student_id, center_id, nickname) VALUES (?, ?, 'Anna'), (?, ?, 'Bob')", anna.studentId(), centerA, bob.studentId(), centerA);
        jdbc.update("INSERT INTO weekly_xp (center_id, week_start, student_id, course_id, xp) VALUES (?, " + THIS_WEEK + ", ?, ?, 90), (?, " + THIS_WEEK + ", ?, ?, 50)",
                centerA, anna.studentId(), course, centerA, bob.studentId(), course);
        leaderboard(bob).andExpect(jsonPath("$.entries.length()").value(2)).andExpect(jsonPath("$.entries[0].nickname").value("Anna"));
        saveSettings(anna, "host-a", settingsBody(null, null, true, true, false)).andExpect(status().isOk());
        leaderboard(bob).andExpect(jsonPath("$.entries.length()").value(1)).andExpect(jsonPath("$.entries[0].nickname").value("Bob")).andExpect(jsonPath("$.entries[0].rank").value(1))
                .andExpect(jsonPath("$.me.rank").value(1));
        // Anna vẫn thấy bảng và thấy chính mình, với hạng như bình thường.
        leaderboard(anna).andExpect(jsonPath("$.entries.length()").value(2)).andExpect(jsonPath("$.me.rank").value(1)).andExpect(jsonPath("$.me.nickname").value("Anna"));
        // Cờ theo trung tâm: ở B không có dòng thống kê nào bị ẩn.
        assertThat(jdbc.queryForList("SELECT center_id FROM student_stats WHERE student_id = ? AND leaderboard_hidden", UUID.class, anna.studentId())).containsExactly(centerA);
        saveSettings(anna, "host-a", settingsBody(null, null, false, true, false)).andExpect(status().isOk());
        leaderboard(bob).andExpect(jsonPath("$.entries.length()").value(2));
    }

    // ── Chặn học ──────────────────────────────────────────────────────────────

    @Test
    void theDailyLimitBlocksOpeningALessonButNotSubmittingAnAnswer() throws Exception {
        saveSettings(anna, "host-a", settingsBody(10, null, false, true, false)).andExpect(status().isOk());
        lesson(anna).andExpect(status().isOk()); // chưa học phút nào
        submit(anna, activities.get(0), "a", 9 * 60_000);
        lesson(anna).andExpect(status().isOk()); // 9 phút < 10
        submit(anna, activities.get(1), "a", 60_000); // đủ 10 phút: nộp bài VẪN được
        lesson(anna).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STUDY_LIMIT_REACHED"));
        submit(anna, activities.get(2), "a", 1000); // nộp nốt câu đang làm vẫn nhận
        // Bob không bị giới hạn của Anna; xoá giới hạn thì mở lại được.
        lesson(bob).andExpect(status().isOk());
        saveSettings(anna, "host-a", settingsBody(null, null, false, true, false)).andExpect(status().isOk());
        lesson(anna).andExpect(status().isOk());
    }

    @Test
    void theLimitCountsTheDaysStudyAtEveryCenterAndNotOtherDays() throws Exception {
        saveSettings(anna, "host-a", settingsBody(10, null, false, true, false)).andExpect(status().isOk());
        jdbc.update("INSERT INTO study_days (student_id, center_id, day, lesson_id, course_id, active_ms) VALUES (?, ?, " + TODAY + " - 1, ?, ?, 99999999)", anna.studentId(), centerA, UUID.randomUUID(), course);
        lesson(anna).andExpect(status().isOk()); // hôm qua không tính
        jdbc.update("INSERT INTO study_days (student_id, center_id, day, lesson_id, course_id, active_ms) VALUES (?, ?, " + TODAY + ", ?, ?, 600000)", anna.studentId(), centerB, UUID.randomUUID(), UUID.randomUUID());
        lesson(anna).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STUDY_LIMIT_REACHED")); // 10 phút ở trung tâm khác cũng tính
    }

    @Test
    void aLessonBlockedByTheParentLimitDoesNotClaimTheActiveDeviceSlotNorMarkTheDeviceAsUsed() throws Exception {
        saveSettings(anna, "host-a", settingsBody(10, null, false, true, false)).andExpect(status().isOk());
        jdbc.update("INSERT INTO study_days (student_id, center_id, day, lesson_id, course_id, active_ms) VALUES (?, ?, " + TODAY + ", ?, ?, 600000)", anna.studentId(), centerA, UUID.randomUUID(), course);
        lesson(anna).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STUDY_LIMIT_REACHED"));
        assertThat(jdbc.queryForObject("SELECT active_device_id IS NULL FROM students WHERE id = ?", Boolean.class, anna.studentId())).isTrue();
        assertThat(jdbc.queryForObject("SELECT first_learned_at IS NULL FROM devices WHERE student_id = ?", Boolean.class, anna.studentId())).isTrue();
        // Bỏ giới hạn thì mở được, và lúc đó mới giành chỗ.
        saveSettings(anna, "host-a", settingsBody(null, null, false, true, false)).andExpect(status().isOk());
        lesson(anna).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT active_device_id IS NOT NULL FROM students WHERE id = ?", Boolean.class, anna.studentId())).isTrue();
    }

    @Test
    void theCurfewBlocksOpeningALessonDuringTheQuietHours() throws Exception {
        // Hết giờ ngừng học lúc 00:00 (setting): từ "một phút trước" luôn nằm trong khoảng qua nửa đêm, không dính biên 05:00 của giá trị mặc định.
        jdbc.update("UPDATE platform_settings SET value = '0' WHERE key = 'parent.curfew_until_hour'");
        LocalTime now = LocalTime.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh"));
        LocalTime start = now.minusMinutes(1).isAfter(now) || now.minusMinutes(1).equals(LocalTime.MIDNIGHT) ? now : now.minusMinutes(1); // sát nửa đêm thì dùng đúng lúc này
        String justPassed = start.format(DateTimeFormatter.ofPattern("HH:mm"));
        saveSettings(anna, "host-a", settingsBody(null, justPassed, false, true, false)).andExpect(status().isOk());
        lesson(anna).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STUDY_CURFEW"));
        submit(anna, activities.get(0), "a", 1000); // nộp bài vẫn được
        lesson(bob).andExpect(status().isOk());
        saveSettings(anna, "host-a", settingsBody(null, null, false, true, false)).andExpect(status().isOk());
        lesson(anna).andExpect(status().isOk());
        jdbc.update("UPDATE platform_settings SET value = '5' WHERE key = 'parent.curfew_until_hour'");
    }

    @Test
    void aCurfewStartingExactlyAtTheMorningHourIsRefusedBecauseItWouldNeverBlock() throws Exception {
        saveSettings(anna, "host-a", settingsBody(null, "05:00", false, true, false)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("SETTINGS_INVALID"));
        saveSettings(anna, "host-a", settingsBody(null, "05:01", false, true, false)).andExpect(status().isOk());
    }

    @Test
    void hidingFromTheLeaderboardOfACenterTheStudentNeverJoinedIsRefusedAndLeavesNoRow() throws Exception {
        mvc.perform(put("/api/student/parent/settings").header("X-Forwarded-Host", host("b")).header("Origin", ORIGIN).cookie(anna.access(), anna.device(), annaPm)
                .contentType(MediaType.APPLICATION_JSON).content(settingsBody(null, null, true, true, false))).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("PROFILE_NOT_FOUND"));
        mvc.perform(put("/api/student/parent/settings").header("X-Forwarded-Host", host("b")).header("Origin", ORIGIN).cookie(anna.access(), anna.device(), annaPm)
                .contentType(MediaType.APPLICATION_JSON).content(settingsBody(30, null, false, true, false))).andExpect(status().isOk()); // không ẩn: cài đặt theo học sinh vẫn lưu
        assertThat(jdbc.queryForObject("SELECT count(*) FROM student_stats WHERE center_id = ?", Long.class, centerB)).isZero();
    }

    @Test
    void theEmailHintIsAboutTheEmailOnlyEvenForAnAccountThatAlsoHasAPhone() throws Exception {
        jdbc.update("UPDATE students SET phone_enc = decode('00', 'hex'), phone_idx = 'p-' || id WHERE id = ?", anna.studentId());
        settings(anna).andExpect(jsonPath("$.emailHint").value("s•••@example.com"));
    }

    // ── Giúp việc ─────────────────────────────────────────────────────────────

    /** Phiên mở khoá dựng thẳng trong DB (luồng PIN đã có {@code ParentModeIT}): cookie là token thô, DB chỉ có hash của nó. */
    private Cookie unlockedCookie(StudentFixtures.Browser student) {
        String token = TokenCodec.newRawToken();
        jdbc.update("INSERT INTO parent_mode_sessions (student_id, device_uid, token_hash, expires_at) VALUES (?, ?, ?, now() + interval '15 minutes')",
                student.studentId(), UUID.fromString(student.device().getValue()), TokenCodec.hash(token));
        return new Cookie("moov_pm", token);
    }

    private void exam(UUID lessonId, String startedAt, String sections) {
        jdbc.update("""
                INSERT INTO exam_attempts (student_id, center_id, course_id, lesson_id, version_id, status, started_at, deadline_at, submitted_at, result, points_earned, points_possible)
                VALUES (?, ?, ?, ?, gen_random_uuid(), 'SUBMITTED', CAST(? AS timestamptz), CAST(? AS timestamptz) + interval '1 hour', CAST(? AS timestamptz) + interval '30 minutes',
                        CAST(? AS jsonb), 10, 20)""", anna.studentId(), centerA, course, lessonId, startedAt, startedAt, startedAt, "{\"sections\":" + sections + "}");
    }

    /** Khoá thứ hai, thứ ba...: tạo, xuất bản và cho Anna quyền học (đổi tạm {@code course} vì {@code base()} và {@code addLesson} dùng nó). */
    private void enrollInAnotherPublishedCourse(String title) throws Exception {
        UUID main = course;
        try {
            course = UUID.fromString(body(staff(post("/api/admin/courses"), Map.of("title", title)).andExpect(status().isCreated())).get("id").asText());
            UUID module = UUID.fromString(body(staff(post(base() + "/modules"), Map.of("title", "Unit 1")).andExpect(status().isCreated())).get("modules").get(0).get("id").asText());
            addLesson(module, "Bài của " + title);
            staff(post(base() + "/publish"), Map.of()).andExpect(status().isOk());
            jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')",
                    anna.studentId(), centerA, course);
        } finally {
            course = main;
        }
    }

    private UUID addLesson(UUID moduleId, String title) throws Exception {
        staff(post(base() + "/modules/" + moduleId + "/lessons"), Map.of("title", title, "kind", "STANDARD")).andExpect(status().isCreated());
        UUID id = jdbc.queryForObject("SELECT id FROM lessons WHERE module_id = ? AND title = ?", UUID.class, moduleId, title);
        for (int i = 0; i < 3; i++) {
            staff(post(base() + "/lessons/" + id + "/activities"), Map.of("type", "MCQ", "title", "Câu " + (i + 1), "content", json.readTree(MCQ))).andExpect(status().isCreated());
        }
        return id;
    }

    private ResultActions overview(StudentFixtures.Browser by, int days) throws Exception {
        return mvc.perform(get("/api/student/parent/overview?days=" + days).header("X-Forwarded-Host", host("a")).cookie(by.access(), by.device(), cookieFor(by)));
    }

    private ResultActions settings(StudentFixtures.Browser by) throws Exception {
        return mvc.perform(get("/api/student/parent/settings").header("X-Forwarded-Host", host("a")).cookie(by.access(), by.device(), cookieFor(by)));
    }

    private ResultActions saveSettings(StudentFixtures.Browser by, String hostKey, String body) throws Exception {
        return mvc.perform(put("/api/student/parent/settings").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(by.access(), by.device(), cookieFor(by))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private Cookie cookieFor(StudentFixtures.Browser by) {
        return by == anna ? annaPm : unlockedCookie(by);
    }

    private static String settingsBody(Integer limit, String curfew, boolean hidden, boolean ai, boolean weekly) {
        return settingsBody(limit, curfew, hidden, ai, weekly, false);
    }

    private static String settingsBody(Integer limit, String curfew, boolean hidden, boolean ai, boolean weekly, boolean sensors) {
        return "{\"dailyLimitMinutes\":" + limit + ",\"curfewFrom\":" + (curfew == null ? "null" : "\"" + curfew + "\"") + ",\"leaderboardHidden\":" + hidden
                + ",\"aiEnabled\":" + ai + ",\"weeklyReport\":" + weekly + ",\"sensorsEnabled\":" + sensors + "}";
    }

    private ResultActions parentWith(MockHttpServletRequestBuilder request, StudentFixtures.Browser by, Cookie pm) throws Exception {
        return mvc.perform(request.header("X-Forwarded-Host", host("a")).cookie(by.access(), by.device(), pm));
    }

    private ResultActions leaderboard(StudentFixtures.Browser by) throws Exception {
        return mvc.perform(get("/api/student/leaderboard").header("X-Forwarded-Host", host("a")).cookie(by.cookies()));
    }

    private ResultActions lesson(StudentFixtures.Browser by) throws Exception {
        return mvc.perform(get("/api/student/courses/" + course + "/lessons/" + lesson1).header("X-Forwarded-Host", host("a")).cookie(by.cookies()));
    }

    private ResultActions submit(StudentFixtures.Browser by, UUID activityId, String option, int activeMs) throws Exception {
        return mvc.perform(post("/api/student/courses/" + course + "/activities/" + activityId + "/attempts")
                .header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(by.cookies()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"clientAttemptId\":\"" + UUID.randomUUID() + "\",\"activeMs\":" + activeMs + ",\"answer\":{\"optionIds\":[\"" + option + "\"]}}")).andExpect(status().isOk());
    }

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private String base() {
        return "/api/admin/courses" + (course == null ? "" : "/" + course);
    }

    private ResultActions staff(MockHttpServletRequestBuilder request, Object body) throws Exception {
        MockHttpServletRequestBuilder withHeaders = request.header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA);
        return mvc.perform(withHeaders.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
