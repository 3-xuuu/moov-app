package com.moovpark.moovapp.arena.internal;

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
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Đấu thực hành: danh sách bài dự án của khoá em học, tạo và vào trận bằng mã, đua trên cùng một bài (chỉ lần nộp từ lúc trận bắt đầu mới tính), chốt khi có người đạt đủ hay hết giờ,
 * thắng bằng số tiêu chí rồi tới người đạt sớm hơn, thưởng năng lượng đúng một lần, và luật vào trận (phải học khoá đó, không vào trận của chính mình).
 */
@SpringBootTest
@AutoConfigureMockMvc
class PracticeDuelIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String DESIGN = "{\"components\":[{\"id\":\"Button1\",\"type\":\"Button\",\"parent\":null,\"props\":{\"Text\":\"Bấm\"}},{\"id\":\"Label1\",\"type\":\"Label\",\"parent\":null,\"props\":{\"Text\":\"0\"}}]}";
    private static final String CLICK = "[{\"type\":\"event\",\"component\":\"Button1\",\"event\":\"Click\",\"body\":[{\"type\":\"set_prop\",\"component\":\"Label1\",\"prop\":\"Text\",\"value\":{\"type\":\"text\",\"value\":\"đã bấm\"}}]}]";
    private static final String CONTENT = "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Làm app có nút.\"}],\"design\":" + DESIGN + ",\"blocks\":[],"
            + "\"rubric\":{\"requiredComponents\":[\"Button\",\"Label\"],\"requiredEvents\":[\"Button.Click\"],\"minBlocks\":2},\"imageMediaIds\":[],\"audioMediaIds\":[],\"explanation\":\"EXPL-APP-secret\"}";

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
    Cookie ownerB;
    StudentFixtures.Browser anna;
    StudentFixtures.Browser bea;
    StudentFixtures.Browser dan;
    UUID course;
    UUID otherCourse;
    UUID app;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        UUID a = fixtures.createStaff("owner-a@example.com", "NONE");
        fixtures.addMember(centerA, a, "OWNER", "ACTIVE");
        ownerA = fixtures.login("owner-a@example.com");
        UUID b = fixtures.createStaff("owner-b@example.com", "NONE");
        fixtures.addMember(centerB, b, "OWNER", "ACTIVE");
        ownerB = fixtures.login("owner-b@example.com");
        StudentFixtures students = new StudentFixtures(mvc, jdbc, outbox);
        anna = students.login("student1@example.com", null);
        bea = students.login("student2@example.com", null);
        dan = students.login("student3@example.com", null);

        course = UUID.fromString(body(staff("a", ownerA, post("/api/admin/courses"), Map.of("title", "App")).andExpect(status().isCreated())).get("id").asText());
        UUID module = UUID.fromString(body(staff("a", ownerA, post(base("/modules")), Map.of("title", "Bài 1")).andExpect(status().isCreated())).at("/modules/0/id").asText());
        JsonNode tree = body(staff("a", ownerA, post(base("/modules/" + module + "/lessons")), Map.of("title", "App đầu tay", "kind", "STANDARD")).andExpect(status().isCreated()));
        UUID lesson = UUID.fromString(tree.at("/modules/0/lessons/0/id").asText());
        Map<String, Object> request = new HashMap<>();
        request.put("type", "APP_BUILDER");
        request.put("title", "App có nút");
        request.put("content", json.readTree(CONTENT));
        staff("a", ownerA, post(base("/lessons/" + lesson + "/activities")), request).andExpect(status().isCreated());
        app = jdbc.queryForObject("SELECT id FROM activities WHERE lesson_id = ?", UUID.class, lesson);
        staff("a", ownerA, post(base("/publish")), Map.of()).andExpect(status().isOk());
        otherCourse = UUID.fromString(body(staff("a", ownerA, post("/api/admin/courses"), Map.of("title", "Khác")).andExpect(status().isCreated())).get("id").asText());
        for (StudentFixtures.Browser student : new StudentFixtures.Browser[]{anna, bea}) {
            jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')", student.studentId(), centerA, course);
        }
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')", dan.studentId(), centerA, otherCourse);
        for (StudentFixtures.Browser student : new StudentFixtures.Browser[]{anna, bea, dan}) {
            jdbc.update("INSERT INTO student_stats (student_id, center_id, nickname) VALUES (?, ?, ?) ON CONFLICT (student_id, center_id) DO UPDATE SET nickname = EXCLUDED.nickname", student.studentId(), centerA, "Em " + student.studentId().toString().substring(0, 4));
        }
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
    }

    private static final String FULL = "{\"design\":" + DESIGN + ",\"blocks\":" + CLICK + "}";
    private static final String HALF = "{\"design\":" + DESIGN + ",\"blocks\":[]}";

    @Test
    void theTaskListHasTheProjectsOfTheCoursesTheStudentLearnsAndNothingElse() throws Exception {
        mvc.perform(get("/api/student/arena/practice/tasks").header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(status().isOk())
                .andExpect(jsonPath("$.tasks.length()").value(1)).andExpect(jsonPath("$.tasks[0].activityId").value(app.toString())).andExpect(jsonPath("$.tasks[0].type").value("APP_BUILDER"))
                .andExpect(jsonPath("$.tasks[0].title").value("App có nút"));
        // Em chỉ học khoá khác (không có bài dự án đã xuất bản) thì không thấy bài của khoá này.
        mvc.perform(get("/api/student/arena/practice/tasks").header("X-Forwarded-Host", host("a")).cookie(dan.cookies())).andExpect(status().isOk()).andExpect(jsonPath("$.tasks.length()").value(0));
    }

    @Test
    void aFullMarkEndsTheRaceAtOnceTheFasterOneWinsAndTheEnergyIsPaidOnce() throws Exception {
        String code = create(anna).andExpect(status().isOk()).andExpect(jsonPath("$.duel.status").value("WAITING")).andExpect(jsonPath("$.duel.role").value("CREATOR"))
                .andReturn().getResponse().getContentAsString();
        code = json.readTree(code).at("/duel/code").asText();
        assertThat(code).hasSize(6);
        join(bea, "  " + code.toLowerCase() + " ").andExpect(status().isOk()).andExpect(jsonPath("$.duel.status").value("RUNNING")).andExpect(jsonPath("$.duel.role").value("OPPONENT"))
                .andExpect(jsonPath("$.duel.other.nickname").isNotEmpty())
                // Bài Xưởng App (APP_BUILDER) được 25 phút (V145: arena.practice_minutes_app), không còn 10 phút chung cho mọi loại.
                .andExpect(jsonPath("$.duel.remainingSeconds").value(org.hamcrest.Matchers.allOf(org.hamcrest.Matchers.greaterThan(1400), org.hamcrest.Matchers.lessThanOrEqualTo(1500))));
        // Chưa ai nộp: đang chạy, hai bên 0%.
        current(anna).andExpect(jsonPath("$.duel.status").value("RUNNING")).andExpect(jsonPath("$.duel.me.percent").value(0)).andExpect(jsonPath("$.duel.other.percent").value(0));
        submit(anna, HALF);
        current(bea).andExpect(jsonPath("$.duel.status").value("RUNNING")).andExpect(jsonPath("$.duel.other.percent").value(50)).andExpect(jsonPath("$.duel.me.percent").value(0));
        submit(bea, FULL);
        // Bea đạt đủ: trận chốt ngay dù chưa hết giờ.
        current(anna).andExpect(jsonPath("$.duel.status").value("DONE")).andExpect(jsonPath("$.duel.result").value("LOSE")).andExpect(jsonPath("$.duel.energy").value(0))
                .andExpect(jsonPath("$.duel.me.percent").value(50)).andExpect(jsonPath("$.duel.other.percent").value(100));
        current(bea).andExpect(jsonPath("$.duel.result").value("WIN")).andExpect(jsonPath("$.duel.energy").value(30));
        current(bea).andExpect(jsonPath("$.duel.result").value("WIN"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM energy_ledger WHERE kind = 'ARENA' AND student_id = ?", Integer.class, bea.studentId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM energy_ledger WHERE kind = 'ARENA' AND student_id = ?", Integer.class, anna.studentId())).isZero();
    }

    @Test
    void whenTimeIsUpTheHigherMarkWinsAndNoOneScoringIsADrawWithNoEnergy() throws Exception {
        startDuel();
        submit(anna, HALF);
        expire();
        current(bea).andExpect(jsonPath("$.duel.status").value("DONE")).andExpect(jsonPath("$.duel.result").value("LOSE"));
        current(anna).andExpect(jsonPath("$.duel.result").value("WIN")).andExpect(jsonPath("$.duel.energy").value(30));
        // Trận mới, cả hai không nộp gì: hoà, không năng lượng.
        jdbc.update("UPDATE practice_duels SET finished_at = now() - interval '1 day'");
        startDuel();
        expire();
        current(anna).andExpect(jsonPath("$.duel.result").value("DRAW")).andExpect(jsonPath("$.duel.energy").value(0));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM energy_ledger WHERE kind = 'ARENA'", Integer.class)).isEqualTo(1);
    }

    @Test
    void equalMarksGoToWhoReachedThemFirstAndOnlySubmissionsAfterTheStartCount() throws Exception {
        // Anna nộp đủ TRƯỚC khi trận bắt đầu: không tính.
        submit(anna, FULL);
        startDuel();
        current(anna).andExpect(jsonPath("$.duel.status").value("RUNNING")).andExpect(jsonPath("$.duel.me.percent").value(0));
        submit(bea, HALF);
        submit(anna, HALF);
        expire();
        // Cùng 50%: Bea nộp trước nên thắng.
        current(anna).andExpect(jsonPath("$.duel.result").value("LOSE"));
        current(bea).andExpect(jsonPath("$.duel.result").value("WIN"));
    }

    @Test
    void aCodeOnlyWorksForAClassmateOfThatCourseNotForTheCreatorAndNotForAWrongCode() throws Exception {
        String code = json.readTree(create(anna).andReturn().getResponse().getContentAsString()).at("/duel/code").asText();
        join(dan, code).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("PRACTICE_CODE_INVALID"));
        join(anna, code).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("PRACTICE_CODE_INVALID"));
        join(bea, "ZZZZZZ").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("PRACTICE_CODE_INVALID"));
        // Lần vào thất bại không làm mất chỗ: trận vẫn chờ, rồi Bea vào được.
        current(anna).andExpect(jsonPath("$.duel.status").value("WAITING")).andExpect(jsonPath("$.duel.other").doesNotExist());
        join(bea, code).andExpect(status().isOk()).andExpect(jsonPath("$.duel.status").value("RUNNING"));
        // Người thứ ba không vào được trận đã đủ hai người.
        join(bea, code).andExpect(status().isConflict());
    }

    @Test
    void aWaitingDuelCanBeLeftAndOnlyOneDuelRunsAtATime() throws Exception {
        create(anna).andExpect(status().isOk());
        mvc.perform(delete("/api/student/arena/practice/duel").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())).andExpect(status().isOk())
                .andExpect(jsonPath("$.duel").doesNotExist());
        startDuel();
        create(anna).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PRACTICE_IN_PROGRESS"));
        create(dan).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("PRACTICE_TASK_NOT_FOUND"));
    }

    // ── Giúp việc ─────────────────────────────────────────────────────────────

    private void startDuel() throws Exception {
        String code = json.readTree(create(anna).andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).at("/duel/code").asText();
        join(bea, code).andExpect(status().isOk());
    }

    /** Đẩy giờ kết thúc của trận đang chạy về quá khứ (không chờ thật). */
    private void expire() {
        jdbc.update("UPDATE practice_duels SET ends_at = now() - interval '1 second' WHERE status = 'RUNNING'");
    }

    private ResultActions create(StudentFixtures.Browser by) throws Exception {
        return mvc.perform(post("/api/student/arena/practice/duel").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(by.cookies()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"courseId\":\"" + course + "\",\"activityId\":\"" + app + "\"}"));
    }

    private ResultActions join(StudentFixtures.Browser by, String code) throws Exception {
        return mvc.perform(post("/api/student/arena/practice/duel/join").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(by.cookies()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"" + code + "\"}"));
    }

    private ResultActions current(StudentFixtures.Browser by) throws Exception {
        return mvc.perform(get("/api/student/arena/practice/duel").header("X-Forwarded-Host", host("a")).cookie(by.cookies())).andExpect(status().isOk());
    }

    private void submit(StudentFixtures.Browser by, String answer) throws Exception {
        mvc.perform(post("/api/student/courses/" + course + "/activities/" + app + "/attempts").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(by.cookies())
                .contentType(MediaType.APPLICATION_JSON).content("{\"clientAttemptId\":\"" + UUID.randomUUID() + "\",\"answer\":" + answer + "}")).andExpect(status().isOk());
        // Hai lần nộp liền nhau phải có created_at khác nhau để so "ai đạt trước".
        try {
            Thread.sleep(20);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private String base(String path) {
        return "/api/admin/courses/" + course + path;
    }

    private ResultActions staff(String suffix, Cookie owner, MockHttpServletRequestBuilder request, Object body) throws Exception {
        return mvc.perform(request.header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(owner).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
