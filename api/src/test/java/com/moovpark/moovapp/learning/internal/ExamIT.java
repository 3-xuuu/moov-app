package com.moovpark.moovapp.learning.internal;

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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Làm bài thi (plan mục 4.9, tuần 5, lát B4b): giờ tính ở server, lưu nháp không lộ đáp án, nộp chấm cả đề theo phần, hết giờ
 * tự nộp phần đã lưu, đề bị khoá theo bản lúc bắt đầu, tiến độ ghi như bài thường, tách học sinh và trung tâm.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ExamIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String TEXT = "{\"type\":\"TEXT\",\"markdown\":\"Đề\"}";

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
    StudentFixtures students;
    StudentFixtures.Browser anna;
    UUID course;
    UUID examLesson;
    UUID standardLesson;
    UUID standardActivity;
    UUID content;
    UUID listening;
    UUID reading;
    UUID fill;
    UUID writing;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        resetSettings();
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        UUID owner = fixtures.createStaff("owner-a@example.com", "NONE");
        fixtures.addMember(centerA, owner, "OWNER", "ACTIVE");
        ownerA = fixtures.login("owner-a@example.com");
        students = new StudentFixtures(mvc, jdbc, outbox);
        anna = students.login("student1@example.com", null);

        course = UUID.fromString(body(staff(post(base("")), Map.of("title", "Movers")).andExpect(status().isCreated())).get("id").asText());
        UUID module = UUID.fromString(body(staff(post(base("/modules")), Map.of("title", "Unit 1")).andExpect(status().isCreated())).at("/modules/0/id").asText());
        examLesson = lesson(module, "Mock test", "EXAM");
        standardLesson = lesson(module, "Bài thường", "STANDARD");
        content = activity(examLesson, "CONTENT", "{\"blocks\":[" + TEXT + "]}", null);
        listening = activity(examLesson, "MCQ", "{\"prompt\":[" + TEXT + "],\"options\":[{\"id\":\"a\",\"text\":\"One\",\"correct\":true},{\"id\":\"b\",\"text\":\"Two\"}],\"explanation\":\"EXPL-L-secret\"}", "Listening");
        reading = activity(examLesson, "MCQ", "{\"prompt\":[" + TEXT + "],\"options\":[{\"id\":\"a\",\"text\":\"Red\"},{\"id\":\"b\",\"text\":\"Blue\",\"correct\":true}]}", "Reading");
        fill = activity(examLesson, "FILL_BLANK", "{\"text\":\"I {{1}} home.\",\"blanks\":[{\"answers\":[\"go-secret\"]}],\"explanation\":\"EXPL-F-secret\"}", "Reading");
        writing = activity(examLesson, "WRITING", "{\"prompt\":[" + TEXT + "],\"maxWords\":30}", "Writing");
        standardActivity = activity(standardLesson, "MCQ", "{\"prompt\":[" + TEXT + "],\"options\":[{\"id\":\"a\",\"text\":\"X\",\"correct\":true},{\"id\":\"b\",\"text\":\"Y\"}]}", null);
        staff(post(base("/publish")), Map.of()).andExpect(status().isOk());
        enroll(anna, centerA, "now() + interval '30 days'");
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        resetSettings();
    }

    // ── Bắt đầu, mở lại ───────────────────────────────────────────────────────

    @Test
    void startDeliversTheExamWithoutAnswersAndReopeningKeepsTheSameClockAndSavedAnswers() throws Exception {
        String started = start(anna, "a").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.lessonTitle").value("Mock test"))
                .andExpect(jsonPath("$.timeLimitMinutes").value(30))
                .andExpect(jsonPath("$.sections.length()").value(4))
                .andReturn().getResponse().getContentAsString();
        JsonNode state = json.readTree(started);
        assertThat(started).as("không lộ đáp án giữa lúc thi").doesNotContain("secret").doesNotContain("\"correct\"").doesNotContain("explanation").doesNotContain("go-");
        // Phần theo thứ tự xuất hiện; bài không đặt phần thuộc phần chung (không có tên).
        assertThat(state.at("/sections/0/name").isNull() || state.at("/sections/0/name").isMissingNode()).isTrue();
        assertThat(state.at("/sections/1/name").asText()).isEqualTo("Listening");
        assertThat(state.at("/sections/2/name").asText()).isEqualTo("Reading");
        assertThat(state.at("/sections/2/activities").size()).isEqualTo(2);
        assertThat(state.at("/sections/3/name").asText()).isEqualTo("Writing");
        assertThat(state.at("/sections/3/activities/0/content/maxWords").asInt()).isEqualTo(30);
        // Giờ chạy từ server: hạn = bắt đầu + 30 phút.
        Instant startedAt = Instant.parse(state.get("startedAt").asText());
        assertThat(Duration.between(startedAt, Instant.parse(state.get("deadlineAt").asText()))).isBetween(Duration.ofMinutes(30), Duration.ofMinutes(30).plusSeconds(2));
        UUID attempt = UUID.fromString(state.get("attemptId").asText());

        save(anna, "a", attempt, listening, "{\"optionIds\":[\"a\"]}").andExpect(status().isNoContent());
        JsonNode again = body(start(anna, "a").andExpect(status().isOk()));
        assertThat(again.get("attemptId").asText()).isEqualTo(attempt.toString());
        assertThat(again.get("deadlineAt").asText()).isEqualTo(state.get("deadlineAt").asText());
        assertThat(again.at("/answers/" + listening + "/optionIds/0").asText()).isEqualTo("a");
        assertThat(count("exam_attempts")).isEqualTo(1);
        // Lưu nháp không chạm vào bảng tiến độ và không chấm.
        assertThat(count("activity_attempts")).isZero();
        assertThat(count("activity_progress")).isZero();
    }

    // ── Nộp, chấm theo phần, tiến độ ──────────────────────────────────────────

    @Test
    void submitScoresBySectionRecordsProgressAndRevealsTheAnswersOnlyAfterwards() throws Exception {
        UUID attempt = attemptId(start(anna, "a"));
        save(anna, "a", attempt, listening, "{\"optionIds\":[\"a\"]}").andExpect(status().isNoContent());
        save(anna, "a", attempt, reading, "{\"optionIds\":[\"a\"]}").andExpect(status().isNoContent());
        save(anna, "a", attempt, fill, "{\"answers\":[\"  GO-secret \"]}").andExpect(status().isNoContent());
        save(anna, "a", attempt, writing, "{\"text\":\"My name is An.\"}").andExpect(status().isNoContent());

        String submitted = submit(anna, "a", attempt).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUBMITTED"))
                .andExpect(jsonPath("$.autoSubmitted").value(false))
                .andExpect(jsonPath("$.result.pointsEarned").value(20))
                .andExpect(jsonPath("$.result.pointsPossible").value(30))
                .andReturn().getResponse().getContentAsString();
        JsonNode result = json.readTree(submitted).get("result");
        // Điểm theo phần: Listening 10/10, Reading 10/20 (đúng điền từ, sai trắc nghiệm), Writing 0/0 nhưng có 1 bài chờ giáo viên xem.
        Map<String, JsonNode> sections = new HashMap<>();
        result.get("sections").forEach(s -> sections.put(s.has("name") ? s.get("name").asText() : "", s));
        assertThat(sections.get("Listening").get("pointsEarned").asInt()).isEqualTo(10);
        assertThat(sections.get("Listening").get("pointsPossible").asInt()).isEqualTo(10);
        assertThat(sections.get("Reading").get("pointsEarned").asInt()).isEqualTo(10);
        assertThat(sections.get("Reading").get("pointsPossible").asInt()).isEqualTo(20);
        assertThat(sections.get("Writing").get("pointsPossible").asInt()).isZero();
        assertThat(sections.get("Writing").get("ungradedAnswers").asInt()).isEqualTo(1);
        // Đáp án đúng và lời giải chỉ lộ sau khi nộp.
        assertThat(submitted).contains("EXPL-L-secret").contains("go-secret");
        assertThat(result.at("/activities/2/correct").asBoolean()).as("Reading MCQ chọn sai").isFalse();
        assertThat(result.at("/activities/1/correct").asBoolean()).isTrue();

        // Mỗi bài ĐÃ TRẢ LỜI (4 bài, kể cả bài viết) có một lần nộp và một dòng tiến độ; bài chép chưa xem thì không ghi gì.
        assertThat(count("activity_attempts")).isEqualTo(4);
        assertThat(count("activity_progress")).isEqualTo(4);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activity_attempts WHERE counted", Long.class)).isEqualTo(4);
        // Ngày học (B11): một dòng cho cả đề, 4 bài làm lần đầu, điểm 20/30 (bài viết không có điểm tối đa), thời gian đề cộng một lần.
        assertThat(jdbc.queryForMap("SELECT activities_done, first_points, max_points, first_correct FROM study_days WHERE student_id = ?", anna.studentId()))
                .containsEntry("activities_done", 4).containsEntry("first_points", 20).containsEntry("max_points", 30).containsEntry("first_correct", 2);
        assertThat(count("study_days")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT answer->>'text' FROM activity_attempts WHERE activity_id = ?", String.class, writing)).isEqualTo("My name is An.");
        // Đề đã nộp tính là xong dù em chỉ trả lời 4 bài (bài chép chưa xem): số bài xong bằng tổng số bài của đề, không phải 4.
        JsonNode lessonState = body(mvc.perform(getS("/api/student/courses/" + course, anna, "a")).andExpect(status().isOk())).at("/modules/0/lessons/0");
        assertThat(lessonState.get("activitiesDone").asInt()).isEqualTo(lessonState.get("activitiesTotal").asInt());

        // Nộp lần hai trả đúng kết quả đã có, không ghi thêm; xem lại bằng GET cũng vậy; lưu nháp sau khi nộp là 409.
        JsonNode second = body(submit(anna, "a", attempt).andExpect(status().isOk()));
        assertThat(second.get("result")).isEqualTo(result);
        assertThat(count("activity_attempts")).isEqualTo(4);
        get(anna, "a", attempt).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("SUBMITTED")).andExpect(jsonPath("$.result.pointsEarned").value(20));
        save(anna, "a", attempt, listening, "{\"optionIds\":[\"b\"]}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXAM_SUBMITTED"));
    }

    @Test
    void clearingADraftMakesTheActivityUnansweredAndIsRefusedOnceTheExamIsOver() throws Exception {
        UUID attempt = attemptId(start(anna, "a"));
        save(anna, "a", attempt, listening, "{\"optionIds\":[\"a\"]}").andExpect(status().isNoContent());
        save(anna, "a", attempt, reading, "{\"optionIds\":[\"b\"]}").andExpect(status().isNoContent());
        // Bỏ hết lựa chọn: câu thành bỏ trống, không nộp câu cũ. Xoá câu chưa từng lưu cũng không lỗi.
        clear(anna, "a", attempt, listening).andExpect(status().isNoContent());
        clear(anna, "a", attempt, fill).andExpect(status().isNoContent());
        JsonNode reopened = body(start(anna, "a").andExpect(status().isOk()));
        assertThat(reopened.at("/answers/" + listening).isMissingNode()).isTrue();
        assertThat(reopened.at("/answers/" + reading + "/optionIds/0").asText()).isEqualTo("b");
        // Người khác hay trang trung tâm khác không xoá được.
        StudentFixtures.Browser bob = students.login("student2@example.com", null);
        enroll(bob, centerA, "now() + interval '30 days'");
        clear(bob, "a", attempt, reading).andExpect(status().isNotFound());
        clear(anna, "b", attempt, reading).andExpect(status().isNotFound());

        submit(anna, "a", attempt).andExpect(status().isOk())
                .andExpect(jsonPath("$.result.activities[1].answered").value(false))
                .andExpect(jsonPath("$.result.activities[2].answered").value(true));
        clear(anna, "a", attempt, reading).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXAM_SUBMITTED"));

        // Quá giờ: không xoá được, lần thi nộp với đúng những gì đã lưu.
        UUID late = attemptId(start(anna, "a"));
        save(anna, "a", late, reading, "{\"optionIds\":[\"b\"]}").andExpect(status().isNoContent());
        setDeadlineSecondsAgo(late, 31);
        clear(anna, "a", late, reading).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXAM_TIME_UP"));
        get(anna, "a", late).andExpect(jsonPath("$.status").value("SUBMITTED")).andExpect(jsonPath("$.result.activities[2].answered").value(true));
    }

    @Test
    void aManualSubmitAddsTheExamTimeOnceCappedAtTheTimeLimit() throws Exception {
        UUID attempt = attemptId(start(anna, "a"));
        save(anna, "a", attempt, listening, "{\"optionIds\":[\"a\"]}").andExpect(status().isNoContent());
        // Bắt đầu cách đây 10 phút (deadline vẫn còn): thời gian đề là khoảng 10 phút.
        jdbc.update("UPDATE exam_attempts SET started_at = now() - interval '10 minutes' WHERE id = ?", attempt);
        submit(anna, "a", attempt).andExpect(status().isOk()).andExpect(jsonPath("$.autoSubmitted").value(false));
        assertThat(jdbc.queryForObject("SELECT active_ms FROM study_days WHERE student_id = ?", Integer.class, anna.studentId())).isBetween(600_000, 640_000);
        // Nộp lại không cộng thêm.
        submit(anna, "a", attempt).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT active_ms FROM study_days WHERE student_id = ?", Integer.class, anna.studentId())).isBetween(600_000, 640_000);
    }

    @Test
    void anEmptySubmissionScoresZeroMarksEveryActivityUnansweredAndRecordsNothing() throws Exception {
        UUID attempt = attemptId(start(anna, "a"));
        submit(anna, "a", attempt).andExpect(status().isOk())
                .andExpect(jsonPath("$.result.pointsEarned").value(0))
                .andExpect(jsonPath("$.result.pointsPossible").value(30))
                .andExpect(jsonPath("$.result.activities[1].answered").value(false))
                .andExpect(jsonPath("$.result.activities[1].feedback.unanswered").value(true));
        // Nộp trắng không ghi lần nộp hay tiến độ nào, không XP, không streak, không huy hiệu, và không đốt "lần làm đầu" của bài nào.
        assertThat(count("activity_attempts")).isZero();
        assertThat(count("activity_progress")).isZero();
        assertThat(count("student_stats")).isZero();
        assertThat(count("student_badges")).isZero();
        assertThat(count("study_days")).as("nộp trắng không thành một ngày học").isZero();
        // Bài bỏ trống không lộ đáp án đúng.
        assertThat(jdbc.queryForObject("SELECT result::text FROM exam_attempts WHERE id = ?", String.class, attempt)).doesNotContain("secret");
    }

    @Test
    void badAnswersAndForeignActivitiesAreRejectedAndNothingIsStored() throws Exception {
        UUID attempt = attemptId(start(anna, "a"));
        save(anna, "a", attempt, listening, "{\"optionIds\":[\"zz\"]}").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ANSWER_INVALID"));
        save(anna, "a", attempt, listening, "{}").andExpect(status().isBadRequest());
        save(anna, "a", attempt, writing, "{\"text\":\"\"}").andExpect(status().isBadRequest());
        // Bài tập của bài học khác hoặc không có: 404.
        save(anna, "a", attempt, standardActivity, "{\"optionIds\":[\"a\"]}").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("ACTIVITY_NOT_FOUND"));
        save(anna, "a", attempt, UUID.randomUUID(), "{\"optionIds\":[\"a\"]}").andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("SELECT answers::text FROM exam_attempts WHERE id = ?", String.class, attempt)).isEqualTo("{}");
    }

    // ── Hết giờ ───────────────────────────────────────────────────────────────

    @Test
    void afterTheDeadlineAndGraceTheServerSubmitsWhatWasSavedAndRefusesMore() throws Exception {
        UUID attempt = attemptId(start(anna, "a"));
        save(anna, "a", attempt, listening, "{\"optionIds\":[\"a\"]}").andExpect(status().isNoContent());
        // Còn trong dung sai (30 giây): vẫn lưu được.
        setDeadlineSecondsAgo(attempt, 5);
        save(anna, "a", attempt, reading, "{\"optionIds\":[\"b\"]}").andExpect(status().isNoContent());
        // Quá dung sai: không nhận thêm, lần thi được nộp tự động với đúng những gì đã lưu.
        setDeadlineSecondsAgo(attempt, 31);
        save(anna, "a", attempt, fill, "{\"answers\":[\"go-secret\"]}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXAM_TIME_UP"));

        get(anna, "a", attempt).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUBMITTED"))
                .andExpect(jsonPath("$.autoSubmitted").value(true))
                .andExpect(jsonPath("$.result.pointsEarned").value(20))
                .andExpect(jsonPath("$.result.activities[3].answered").value(false));
        submit(anna, "a", attempt).andExpect(status().isOk()).andExpect(jsonPath("$.autoSubmitted").value(true));
        assertThat(count("activity_progress")).as("chỉ 2 bài đã lưu").isEqualTo(2);
        // Server nộp thay (em không ở đó) thì không cộng thời gian đề: đồng hồ thật không phải thời gian đang mở.
        assertThat(jdbc.queryForObject("SELECT active_ms FROM study_days WHERE student_id = ?", Integer.class, anna.studentId())).isZero();
    }

    @Test
    void comingBackAfterTimeUpShowsTheResultAndStartingAgainOpensAFreshAttempt() throws Exception {
        UUID attempt = attemptId(start(anna, "a"));
        save(anna, "a", attempt, listening, "{\"optionIds\":[\"a\"]}").andExpect(status().isNoContent());
        setDeadlineSecondsAgo(attempt, 120);

        // GET chấm nốt lần thi quá hạn rồi trả kết quả.
        get(anna, "a", attempt).andExpect(jsonPath("$.status").value("SUBMITTED")).andExpect(jsonPath("$.autoSubmitted").value(true));
        // Quá hạn chưa ai mở: start chấm nốt rồi mở lần mới.
        UUID second = attemptId(start(anna, "a"));
        UUID third;
        setDeadlineSecondsAgo(second, 120);
        third = attemptId(start(anna, "a"));
        assertThat(List.of(attempt, second, third)).doesNotHaveDuplicates();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM exam_attempts WHERE status = 'SUBMITTED' AND auto_submitted", Long.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM exam_attempts WHERE status = 'IN_PROGRESS'", Long.class)).isEqualTo(1);
    }

    @Test
    void submittingInsideTheGraceWindowIsManualAndOnlyALateSubmitIsMarkedAutomatic() throws Exception {
        UUID attempt = attemptId(start(anna, "a"));
        setDeadlineSecondsAgo(attempt, 5);
        submit(anna, "a", attempt).andExpect(status().isOk()).andExpect(jsonPath("$.autoSubmitted").value(false));

        UUID second = attemptId(start(anna, "a"));
        setDeadlineSecondsAgo(second, 31);
        submit(anna, "a", second).andExpect(status().isOk()).andExpect(jsonPath("$.autoSubmitted").value(true));
    }

    @Test
    void anEssayWithManyEscapedCharactersStillFitsAndSavingsHaveTheirOwnLimit() throws Exception {
        UUID attempt = attemptId(start(anna, "a"));
        // 5.500 dấu ngoặc kép: 5.500 ký tự gốc (dưới trần 6.000 của bài viết) nhưng hơn 11.000 sau khi escape trong JSON.
        String text = "\\\"".repeat(5_500);
        save(anna, "a", attempt, writing, "{\"text\":\"" + text + "\"}").andExpect(status().isNoContent());
        // Hạn mức lưu nháp là setting riêng, không dùng chung với nộp bài thường (learning.attempts_per_hour).
        jdbc.update("UPDATE platform_settings SET value = '1' WHERE key = 'learning.attempts_per_hour'");
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'exam.saves_per_hour'");
        try {
            save(anna, "a", attempt, listening, "{\"optionIds\":[\"a\"]}").andExpect(status().isNoContent());
            save(anna, "a", attempt, listening, "{\"optionIds\":[\"b\"]}").andExpect(status().isTooManyRequests());
        } finally {
            jdbc.update("UPDATE platform_settings SET value = '600' WHERE key = 'learning.attempts_per_hour'");
        }
    }

    @Test
    void anExamPublishedBeforeTimeLimitsExistedStillOpensWithTheDefaultTime() throws Exception {
        // Mô phỏng bản xuất bản cũ (schema 2): không có timeLimitMinutes trong snapshot.
        jdbc.update("UPDATE course_versions SET snapshot = jsonb_set(snapshot #- '{modules,0,lessons,0,timeLimitMinutes}', '{schema}', '2') WHERE course_id = ?", course);
        start(anna, "a").andExpect(status().isOk()).andExpect(jsonPath("$.timeLimitMinutes").value(30));
        // Học sinh đang ở đúng bài đó trên trang chủ: gợi ý "học tiếp" cho biết đây là đề thi và giờ làm bài.
        mvc.perform(getS("/api/student/home", anna, "a")).andExpect(status().isOk())
                .andExpect(jsonPath("$.resume.lessonKind").value("EXAM")).andExpect(jsonPath("$.resume.timeLimitMinutes").value(30));
    }

    @Test
    void thePerfectExamBadgeGoesToTheFirstAttemptOnlyAndXpToo() throws Exception {
        // Lần thi đầu sai một câu: có XP của phần đúng, không có huy hiệu điểm tuyệt đối.
        UUID first = attemptId(start(anna, "a"));
        answerAll(anna, first, "a", "a");
        submit(anna, "a", first).andExpect(status().isOk())
                .andExpect(jsonPath("$.result.xpGained").value(20)).andExpect(jsonPath("$.result.streak").value(1))
                .andExpect(jsonPath("$.result.newBadges[?(@=='FIRST_ACTIVITY')]").exists())
                .andExpect(jsonPath("$.result.newBadges[?(@=='EXAM_PERFECT')]").doesNotExist());
        // Thi lại đúng hết: đã thấy đáp án nên không có XP lẫn huy hiệu (chỉ lần thi đầu tính).
        UUID second = attemptId(start(anna, "a"));
        answerAll(anna, second, "a", "b");
        submit(anna, "a", second).andExpect(status().isOk())
                .andExpect(jsonPath("$.result.xpGained").value(0)).andExpect(jsonPath("$.result.newBadges[?(@=='EXAM_PERFECT')]").doesNotExist());
        assertThat(jdbc.queryForObject("SELECT xp_total FROM student_stats WHERE student_id = ?", Integer.class, anna.studentId())).isEqualTo(20);

        // Một học sinh khác thi đúng hết ngay lần đầu: XP đủ và huy hiệu của đề này.
        StudentFixtures.Browser carol = students.login("student3@example.com", null);
        enroll(carol, centerA, "now() + interval '30 days'");
        UUID perfect = attemptId(start(carol, "a"));
        answerAll(carol, perfect, "a", "b");
        submit(carol, "a", perfect).andExpect(status().isOk())
                .andExpect(jsonPath("$.result.xpGained").value(30)).andExpect(jsonPath("$.result.newBadges[?(@=='EXAM_PERFECT')]").exists());
        assertThat(jdbc.queryForObject("SELECT scope FROM student_badges WHERE badge = 'EXAM_PERFECT'", String.class)).isEqualTo(examLesson.toString());
        // Nộp trắng không bao giờ là điểm tuyệt đối.
        StudentFixtures.Browser bob = students.login("student2@example.com", null);
        enroll(bob, centerA, "now() + interval '30 days'");
        submit(bob, "a", attemptId(start(bob, "a"))).andExpect(jsonPath("$.result.newBadges.length()").value(0));
    }

    @Test
    void blankExamActivitiesNeitherBurnTheFirstAttemptNorCountTowardsBadges() throws Exception {
        // Trả lời đúng một câu rồi nộp: chỉ câu đó có XP, huy hiệu khoá tính trên 1 bài trong 5 (20%), không phải cả đề.
        UUID first = attemptId(start(anna, "a"));
        save(anna, "a", first, listening, "{\"optionIds\":[\"a\"]}").andExpect(status().isNoContent());
        submit(anna, "a", first).andExpect(status().isOk()).andExpect(jsonPath("$.result.xpGained").value(10))
                .andExpect(jsonPath("$.result.newBadges[?(@=='COURSE_25')]").doesNotExist());
        assertThat(jdbc.queryForObject("SELECT activities_completed FROM student_stats WHERE student_id = ?", Integer.class, anna.studentId())).isEqualTo(1);
        // Bài đã bỏ trống ở lần thi đầu vẫn còn "lần làm đầu" cho lần thi sau: trả lời đúng sẽ có XP.
        UUID second = attemptId(start(anna, "a"));
        save(anna, "a", second, reading, "{\"optionIds\":[\"b\"]}").andExpect(status().isNoContent());
        submit(anna, "a", second).andExpect(status().isOk()).andExpect(jsonPath("$.result.xpGained").value(10));
        assertThat(jdbc.queryForObject("SELECT xp_total FROM student_stats WHERE student_id = ?", Integer.class, anna.studentId())).isEqualTo(20);
    }

    // ── Bản đề khoá lúc bắt đầu, thi lại ──────────────────────────────────────

    @Test
    void theExamIsScoredAgainstTheVersionItStartedOn() throws Exception {
        UUID attempt = attemptId(start(anna, "a"));
        save(anna, "a", attempt, listening, "{\"optionIds\":[\"a\"]}").andExpect(status().isNoContent());
        // Giáo viên đổi đáp án đúng sang "b" và xuất bản lại giữa lúc đang thi.
        staff(put(base("/activities/" + listening)), activityRequest("MCQ", "{\"prompt\":[" + TEXT + "],\"options\":[{\"id\":\"a\",\"text\":\"One\"},{\"id\":\"b\",\"text\":\"Two\",\"correct\":true}]}", "Listening"))
                .andExpect(status().isOk());
        staff(post(base("/publish")), Map.of()).andExpect(status().isOk());

        submit(anna, "a", attempt).andExpect(status().isOk()).andExpect(jsonPath("$.result.activities[1].correct").value(true));
        // Lần thi mới (thi lại) dùng bản mới: "a" giờ là sai. Chỉ lần thi đầu tính điểm vào tiến độ.
        UUID retake = attemptId(start(anna, "a"));
        save(anna, "a", retake, listening, "{\"optionIds\":[\"a\"]}").andExpect(status().isNoContent());
        submit(anna, "a", retake).andExpect(status().isOk()).andExpect(jsonPath("$.result.activities[1].correct").value(false));
        assertThat(jdbc.queryForObject("SELECT first_fraction FROM activity_progress WHERE activity_id = ?", Double.class, listening)).isEqualTo(1.0);
        assertThat(jdbc.queryForObject("SELECT attempts FROM activity_progress WHERE activity_id = ?", Integer.class, listening)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activity_attempts WHERE activity_id = ? AND counted", Long.class, listening)).isEqualTo(1);
    }

    // ── Quyền, tách trung tâm, giới hạn ───────────────────────────────────────

    @Test
    void anAttemptBelongsToItsStudentAndCenterOnly() throws Exception {
        UUID attempt = attemptId(start(anna, "a"));
        StudentFixtures.Browser bob = students.login("student2@example.com", null);
        enroll(bob, centerA, "now() + interval '30 days'");

        get(bob, "a", attempt).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("EXAM_NOT_FOUND"));
        save(bob, "a", attempt, listening, "{\"optionIds\":[\"a\"]}").andExpect(status().isNotFound());
        submit(bob, "a", attempt).andExpect(status().isNotFound());
        // Cùng học sinh nhưng từ trang của trung tâm khác: cũng không thấy.
        get(anna, "b", attempt).andExpect(status().isNotFound());
        submit(anna, "b", attempt).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("SELECT status FROM exam_attempts WHERE id = ?", String.class, attempt)).isEqualTo("IN_PROGRESS");
        // Bob có lần thi riêng, không đụng của Anna.
        UUID bobAttempt = attemptId(start(bob, "a"));
        assertThat(bobAttempt).isNotEqualTo(attempt);
        assertThat(count("exam_attempts")).isEqualTo(2);
        // Chưa đăng nhập: 401.
        mvc.perform(post("/api/student/exams/" + attempt + "/submit").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN)).andExpect(status().isUnauthorized());
    }

    @Test
    void startNeedsAnActiveEnrollmentAndAnExamLesson() throws Exception {
        // Bài học thường không phải đề thi.
        mvc.perform(post("/api/student/courses/" + course + "/lessons/" + standardLesson + "/exam/start").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies()))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("EXAM_NOT_FOUND"));
        mvc.perform(post("/api/student/courses/" + course + "/lessons/" + UUID.randomUUID() + "/exam/start").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies()))
                .andExpect(status().isNotFound());
        // Chưa kích hoạt khoá, hoặc đã hết hạn.
        StudentFixtures.Browser bob = students.login("student2@example.com", null);
        start(bob, "a").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("COURSE_NOT_FOUND"));
        jdbc.update("UPDATE enrollments SET access_end = now() - interval '1 day' WHERE student_id = ?", anna.studentId());
        start(anna, "a").andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ENROLLMENT_EXPIRED"));
        assertThat(count("exam_attempts")).isZero();
    }

    @Test
    void startsAreRateLimitedPerStudent() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'exam.starts_per_hour'");
        start(anna, "a").andExpect(status().isOk());
        start(anna, "a").andExpect(status().isOk());
        start(anna, "a").andExpect(status().isTooManyRequests());
    }

    @Test
    void parallelSubmitsGradeTheExamExactlyOnce() throws Exception {
        UUID attempt = attemptId(start(anna, "a"));
        save(anna, "a", attempt, listening, "{\"optionIds\":[\"a\"]}").andExpect(status().isNoContent());
        List<Integer> statuses = inParallel(8, () -> submit(anna, "a", attempt).andReturn().getResponse().getStatus());
        assertThat(statuses).containsOnly(200);
        assertThat(count("activity_attempts")).isEqualTo(1);
        assertThat(count("activity_progress")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT attempts FROM activity_progress WHERE activity_id = ?", Integer.class, listening)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM exam_attempts WHERE status = 'SUBMITTED'", Long.class)).isEqualTo(1);
    }

    // ── Hỗ trợ ────────────────────────────────────────────────────────────────

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private String base(String path) {
        return "/api/admin/courses" + (path.isEmpty() ? "" : "/" + course + path);
    }

    private void setDeadlineSecondsAgo(UUID attempt, int seconds) {
        // started_at phải nhỏ hơn deadline_at (ck_exam_attempts_deadline): lùi cả hai.
        jdbc.update("UPDATE exam_attempts SET started_at = now() - make_interval(secs => ?) - interval '30 minutes', deadline_at = now() - make_interval(secs => ?) WHERE id = ?",
                (double) seconds, (double) seconds, attempt);
    }

    /** Trả lời hết ba bài chấm được (Listening "a" đúng, Reading theo {@code reading}, điền từ đúng) trong một lần thi. */
    private void answerAll(StudentFixtures.Browser by, UUID attempt, String suffix, String readingOption) throws Exception {
        save(by, suffix, attempt, listening, "{\"optionIds\":[\"a\"]}").andExpect(status().isNoContent());
        save(by, suffix, attempt, reading, "{\"optionIds\":[\"" + readingOption + "\"]}").andExpect(status().isNoContent());
        save(by, suffix, attempt, fill, "{\"answers\":[\"go-secret\"]}").andExpect(status().isNoContent());
    }

    private ResultActions start(StudentFixtures.Browser by, String suffix) throws Exception {
        return mvc.perform(post("/api/student/courses/" + course + "/lessons/" + examLesson + "/exam/start")
                .header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by.cookies()));
    }

    private ResultActions save(StudentFixtures.Browser by, String suffix, UUID attempt, UUID activityId, String answerJson) throws Exception {
        return mvc.perform(put("/api/student/exams/" + attempt + "/answers/" + activityId)
                .header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by.cookies()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"answer\":" + answerJson + "}"));
    }

    private ResultActions clear(StudentFixtures.Browser by, String suffix, UUID attempt, UUID activityId) throws Exception {
        return mvc.perform(delete("/api/student/exams/" + attempt + "/answers/" + activityId)
                .header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by.cookies()));
    }

    private ResultActions submit(StudentFixtures.Browser by, String suffix, UUID attempt) throws Exception {
        return mvc.perform(post("/api/student/exams/" + attempt + "/submit").header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by.cookies()));
    }

    private ResultActions get(StudentFixtures.Browser by, String suffix, UUID attempt) throws Exception {
        return mvc.perform(getS("/api/student/exams/" + attempt, by, suffix));
    }

    private MockHttpServletRequestBuilder getS(String path, StudentFixtures.Browser by, String suffix) {
        return MockMvcRequestBuildersHolder.get(path).header("X-Forwarded-Host", host(suffix)).cookie(by.cookies());
    }

    private UUID attemptId(ResultActions result) throws Exception {
        return UUID.fromString(body(result.andExpect(status().isOk())).get("attemptId").asText());
    }

    private void enroll(StudentFixtures.Browser student, UUID center, String endExpression) {
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', " + endExpression + ")",
                student.studentId(), center, course);
    }

    private UUID lesson(UUID module, String title, String kind) throws Exception {
        JsonNode tree = body(staff(post(base("/modules/" + module + "/lessons")), Map.of("title", title, "kind", kind)).andExpect(status().isCreated()));
        JsonNode lessons = tree.at("/modules/0/lessons");
        return UUID.fromString(lessons.get(lessons.size() - 1).get("id").asText());
    }

    private UUID activity(UUID lesson, String type, String contentJson, String section) throws Exception {
        staff(post(base("/lessons/" + lesson + "/activities")), activityRequest(type, contentJson, section)).andExpect(status().isCreated());
        return jdbc.queryForObject("SELECT id FROM activities WHERE lesson_id = ? ORDER BY position DESC LIMIT 1", UUID.class, lesson);
    }

    private Map<String, Object> activityRequest(String type, String contentJson, String section) throws Exception {
        Map<String, Object> request = new HashMap<>();
        request.put("type", type);
        request.put("title", "Bài tập");
        request.put("content", json.readTree(contentJson));
        request.put("section", section);
        return request;
    }

    private ResultActions staff(MockHttpServletRequestBuilder request, Object body) throws Exception {
        return mvc.perform(request.header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }

    private void resetSettings() {
        jdbc.update("UPDATE platform_settings SET value = '20' WHERE key = 'exam.starts_per_hour'");
        jdbc.update("UPDATE platform_settings SET value = '3000' WHERE key = 'exam.saves_per_hour'");
    }

    private <T> List<T> inParallel(int threads, Callable<T> task) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get());
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    /** {@code get} tĩnh trùng tên với phương thức {@code get(...)} của lớp này: gọi qua lớp trung gian. */
    private static final class MockMvcRequestBuildersHolder {
        static MockHttpServletRequestBuilder get(String path) {
            return org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(path);
        }
    }
}
