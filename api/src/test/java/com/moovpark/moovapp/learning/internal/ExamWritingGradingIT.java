package com.moovpark.moovapp.learning.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Chấm bài viết theo tiêu chí (Nhóm 15, P2): luật thang lúc xuất bản, điểm từng hệ, hàng chờ chấm, điểm em xem và chuông báo. */
@SpringBootTest
@AutoConfigureMockMvc
class ExamWritingGradingIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String QUEUE = "/api/admin/reports/exam-writings";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder encoder;
    @Autowired EmailOutbox outbox;
    @Autowired ExamGradingService grading;
    @Autowired PlatformTransactionManager transactions;
    final ObjectMapper json = new ObjectMapper();

    UUID centerA;
    UUID centerB;
    Cookie ownerA;
    Cookie ownerB;
    StaffFixtures fixtures;
    StudentFixtures.Browser anna;
    UUID course;
    UUID module;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("UPDATE platform_settings SET value = '3000' WHERE key = 'exam.saves_per_hour'");
        jdbc.update("UPDATE platform_settings SET value = '50' WHERE key = 'exam.starts_per_hour'");
        fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        ownerA = owner(centerA, "owner-a@example.com");
        ownerB = owner(centerB, "owner-b@example.com");
        anna = new StudentFixtures(mvc, jdbc, outbox).login("student1@example.com", null);
        course = UUID.fromString(body(staff(post(base("")), Map.of("title", "Luyện viết")).andExpect(status().isCreated())).get("id").asText());
        module = UUID.fromString(body(staff(post(base("/modules")), Map.of("title", "Mock")).andExpect(status().isCreated())).at("/modules/0/id").asText());
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')",
                anna.studentId(), centerA, course);
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("UPDATE platform_settings SET value = '20' WHERE key = 'exam.starts_per_hour'");
    }

    @Test
    void publishingRefusesAScaleThatDoesNotFitTheRubricOfTheWriting() throws Exception {
        UUID lesson = lesson("Đề viết");
        UUID writing = writing(lesson, "IELTS_GENERAL", "IELTS_TASK_2");
        for (String scale : List.of("NONE", "TOEIC_SCALED", "TOEIC_RAW")) {
            configure(lesson, scale);
            publish().andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXAM_CONFIG_MISMATCH"))
                    .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("IELTS_BAND")));
        }
        configure(lesson, "IELTS_BAND");
        publish().andExpect(status().isOk());

        // Cambridge: đề không được đặt thang. TOEIC Viết: phải là thang điểm thô.
        jdbc.update("UPDATE activities SET content = jsonb_set(content, '{aiGuide,rubric}', '\"CAMBRIDGE_A2_KEY\"') WHERE id = ?", writing);
        jdbc.update("UPDATE activities SET content = jsonb_set(content, '{aiGuide,taskType}', '\"EMAIL\"') WHERE id = ?", writing);
        publish().andExpect(status().isConflict()).andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("NONE")));
        configure(lesson, "NONE");
        publish().andExpect(status().isOk());
        jdbc.update("UPDATE activities SET content = jsonb_set(content, '{aiGuide,rubric}', '\"TOEIC_SW\"') WHERE id = ?", writing);
        jdbc.update("UPDATE activities SET content = jsonb_set(content, '{aiGuide,taskType}', '\"TOEIC_W_OPINION_ESSAY\"') WHERE id = ?", writing);
        publish().andExpect(status().isConflict()).andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("TOEIC_RAW")));
        configure(lesson, "TOEIC_RAW");
        publish().andExpect(status().isOk());

        // Thang điểm thô: mọi bài viết phải có dạng TOEIC, và không có bảng quy đổi.
        writing(lesson, null, null);
        publish().andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXAM_CONFIG_MISMATCH"));
        mvc.perform(put(base("/lessons/" + lesson + "/exam-config")).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA).contentType(MediaType.APPLICATION_JSON)
                .content("{\"sections\":[],\"scoreScale\":\"TOEIC_RAW\",\"scoreTable\":{\"Writing\":[{\"min\":0,\"score\":0}]}}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("EXAM_CONFIG_INVALID"));
    }

    @Test
    void ieltsIsGradedByCriteriaTheStudentSeesThemAndTheBellRingsOnce() throws Exception {
        UUID lesson = lesson("IELTS General");
        UUID task1 = writing(lesson, "IELTS_GENERAL", "IELTS_TASK_1");
        UUID task2 = writing(lesson, "IELTS_GENERAL", "IELTS_TASK_2");
        configure(lesson, "IELTS_BAND");
        publish().andExpect(status().isOk());
        UUID attempt = take(lesson, Map.of(task1, "Dear Sir, I am writing to complain.", task2, "Some people agree."));
        assertThat(startedScale).as("phòng viết cần thang điểm để biết Task 2 tính gấp đôi").isEqualTo("IELTS_BAND");

        JsonNode queue = queue("");
        assertThat(queue.get("total").asLong()).isEqualTo(2);
        assertThat(queue.get("systemCounts").get("IELTS").asLong()).isEqualTo(2);
        JsonNode first = queue.at("/items/0");
        assertThat(first.get("rubric").asText()).isEqualTo("IELTS_GENERAL");
        assertThat(first.get("taskType").asText()).isEqualTo("IELTS_TASK_1");
        assertThat(first.get("system").asText()).isEqualTo("IELTS");
        assertThat(first.get("criteria").toString()).isEqualTo("[{\"code\":\"TASK_ACHIEVEMENT\",\"max\":9},{\"code\":\"COHERENCE_COHESION\",\"max\":9},"
                + "{\"code\":\"LEXICAL_RESOURCE\",\"max\":9},{\"code\":\"GRAMMAR\",\"max\":9}]");
        assertThat(first.get("grades").isNull()).isTrue();
        assertThat(first.get("wordCount").asInt()).isEqualTo(7);
        assertThat(first.get("minWords").asInt()).isEqualTo(150);
        assertThat(first.get("hasDraft").asBoolean()).isFalse();
        assertThat(first.get("courseTitle").asText()).isEqualTo("Luyện viết");

        // Chỉ nhận đúng bộ tiêu chí: điểm một số, thiếu mã, thừa mã, vượt max, số lẻ, cả hai cùng lúc đều bị từ chối.
        for (String bad : List.of("{\"score\":6.5}", "{}", "{\"criteria\":{\"TASK_ACHIEVEMENT\":6,\"COHERENCE_COHESION\":6,\"LEXICAL_RESOURCE\":6}}",
                "{\"criteria\":{\"TASK_ACHIEVEMENT\":6,\"COHERENCE_COHESION\":6,\"LEXICAL_RESOURCE\":6,\"GRAMMAR\":6,\"CONTENT\":1}}",
                "{\"criteria\":{\"TASK_RESPONSE\":6,\"COHERENCE_COHESION\":6,\"LEXICAL_RESOURCE\":6,\"GRAMMAR\":6}}",
                "{\"criteria\":{\"TASK_ACHIEVEMENT\":10,\"COHERENCE_COHESION\":6,\"LEXICAL_RESOURCE\":6,\"GRAMMAR\":6}}",
                "{\"criteria\":{\"TASK_ACHIEVEMENT\":6.5,\"COHERENCE_COHESION\":6,\"LEXICAL_RESOURCE\":6,\"GRAMMAR\":6}}",
                "{\"criteria\":{\"TASK_ACHIEVEMENT\":null,\"COHERENCE_COHESION\":6,\"LEXICAL_RESOURCE\":6,\"GRAMMAR\":6}}",
                "{\"score\":6,\"criteria\":{\"TASK_ACHIEVEMENT\":6,\"COHERENCE_COHESION\":6,\"LEXICAL_RESOURCE\":6,\"GRAMMAR\":6}}")) {
            gradeRaw("a", ownerA, attempt, task1, bad).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("GRADE_INVALID"));
        }
        // Trước khi giáo viên lưu: em không thấy điểm, tiêu chí, ý bắt buộc hay chuông.
        assertThat(examState(attempt)).doesNotContain("criteria").doesNotContain("aiGuide").doesNotContain("SECRET").doesNotContain("\"overall\"");
        assertThat(bells()).isEmpty();

        grade(attempt, task1, Map.of("TASK_ACHIEVEMENT", 6, "COHERENCE_COHESION", 6, "LEXICAL_RESOURCE", 6, "GRAMMAR", 6)).andExpect(status().isOk())
                .andExpect(jsonPath("$.score").value(6.0)).andExpect(jsonPath("$.grades.GRAMMAR").value(6)).andExpect(jsonPath("$.status").value("GRADED"));
        assertThat(bells()).isEmpty();
        grade(attempt, task2, Map.of("TASK_RESPONSE", 6, "COHERENCE_COHESION", 7, "LEXICAL_RESOURCE", 6, "GRAMMAR", 6)).andExpect(status().isOk()).andExpect(jsonPath("$.score").value(6.5));
        assertThat(bells()).hasSize(1);
        JsonNode params = json.readTree(bells().get(0));
        assertThat(params.fieldNames()).toIterable().containsExactlyInAnyOrder("courseId", "lessonId", "attemptId", "lessonTitle");
        assertThat(params.get("lessonTitle").asText()).isEqualTo("IELTS General");
        assertThat(params.get("courseId").asText()).isEqualTo(course.toString());
        assertThat(params.get("lessonId").asText()).isEqualTo(lesson.toString());

        JsonNode state = json.readTree(examState(attempt));
        assertThat(state.at("/scale/overall").asDouble()).isEqualTo(6.5);
        assertThat(state.at("/writing/0/criteria/0").toString()).isEqualTo("{\"code\":\"TASK_ACHIEVEMENT\",\"max\":9,\"score\":6}");
        assertThat(state.at("/writing/1/criteria/1/score").asInt()).isEqualTo(7);
        assertThat(state.toString()).doesNotContain("aiGuide").doesNotContain("SECRET");
        assertThat(jdbc.queryForObject("SELECT payload ->> 'criteria' FROM audit_log WHERE action = 'exam.writing_grade' ORDER BY id DESC LIMIT 1", String.class)).contains("TASK_RESPONSE");

        // Chấm lại không báo nữa, kể cả khi thông báo cũ đã bị dọn khỏi hộp thư.
        grade(attempt, task2, Map.of("TASK_RESPONSE", 8, "COHERENCE_COHESION", 8, "LEXICAL_RESOURCE", 8, "GRAMMAR", 8)).andExpect(status().isOk());
        assertThat(bells()).hasSize(1);
        jdbc.update("DELETE FROM student_notifications");
        grade(attempt, task2, Map.of("TASK_RESPONSE", 7, "COHERENCE_COHESION", 7, "LEXICAL_RESOURCE", 7, "GRAMMAR", 7)).andExpect(status().isOk());
        assertThat(bells()).isEmpty();
        assertThat(queue("?status=GRADED").at("/items/1/grades/TASK_RESPONSE").asInt()).isEqualTo(7);
    }

    @Test
    void toeicEightQuestionsAddUpTo28() throws Exception {
        UUID lesson = lesson("TOEIC Viết");
        List<UUID> questions = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            questions.add(writing(lesson, "TOEIC_SW", i < 5 ? "TOEIC_W_PICTURE_SENTENCE" : i < 7 ? "TOEIC_W_WRITTEN_REQUEST" : "TOEIC_W_OPINION_ESSAY"));
        }
        configure(lesson, "TOEIC_RAW");
        publish().andExpect(status().isOk());
        Map<UUID, String> answers = new LinkedHashMap<>();
        questions.forEach(id -> answers.put(id, "The man is reading."));
        UUID attempt = take(lesson, answers);
        JsonNode before = json.readTree(examState(attempt));
        assertThat(before.at("/scale/kind").asText()).isEqualTo("TOEIC_RAW");
        assertThat(before.at("/scale/max").asInt()).isEqualTo(28);
        assertThat(before.at("/scale/pendingWriting").asBoolean()).isTrue();
        gradeRaw("a", ownerA, attempt, questions.get(0), "{\"score\":3}").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("GRADE_INVALID"));
        gradeRaw("a", ownerA, attempt, questions.get(0), "{\"criteria\":{\"HOLISTIC\":4}}").andExpect(status().isBadRequest());
        for (int i = 0; i < 8; i++) {
            grade(attempt, questions.get(i), Map.of("HOLISTIC", i < 5 ? 3 : i < 7 ? 4 : 5)).andExpect(status().isOk()).andExpect(jsonPath("$.minWords").value(i < 7 ? null : 300));
        }
        JsonNode after = json.readTree(examState(attempt));
        assertThat(after.at("/scale/overall").asInt()).isEqualTo(28);
        assertThat(after.at("/scale/max").asInt()).isEqualTo(28);
        assertThat(bells()).hasSize(1);
        mvc.perform(get("/api/student/exams").header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].last.overall").value(28.0)).andExpect(jsonPath("$[0].last.overallMax").value(28));
    }

    @Test
    void anExamPublishedBeforeTheRuleIsStillGradedWithOneNumber() throws Exception {
        UUID lesson = lesson("Đề cũ");
        UUID writing = writing(lesson, "IELTS_GENERAL", "IELTS_TASK_2");
        configure(lesson, "IELTS_BAND");
        publish().andExpect(status().isOk());
        // Giả bản xuất bản từ trước luật mới: bài IELTS trong đề không thang (sửa snapshot trước khi có ai đọc bản này).
        assertThat(jdbc.update("UPDATE course_versions SET snapshot = CAST(replace(snapshot::text, '\"IELTS_BAND\"', '\"NONE\"') AS jsonb) WHERE course_id = ?", course)).isEqualTo(1);
        UUID attempt = take(lesson, Map.of(writing, "Some people agree."));

        JsonNode item = queue("").at("/items/0");
        assertThat(item.get("scoreScale").asText()).isEqualTo("NONE");
        assertThat(item.get("rubric").asText()).isEqualTo("IELTS_GENERAL");
        assertThat(item.get("criteria").isNull()).isTrue();
        gradeRaw("a", ownerA, attempt, writing, "{\"criteria\":{\"TASK_RESPONSE\":6,\"COHERENCE_COHESION\":6,\"LEXICAL_RESOURCE\":6,\"GRAMMAR\":6}}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("GRADE_INVALID"));
        gradeRaw("a", ownerA, attempt, writing, "{\"score\":70}").andExpect(status().isOk()).andExpect(jsonPath("$.score").value(70.0));
        assertThat(examState(attempt)).doesNotContain("criteria");
        assertThat(bells()).hasSize(1);
    }

    @Test
    void theQueueFiltersBySystemSortsAndPagesWithAFixedNumberOfQueries() throws Exception {
        UUID lesson = lesson("Cambridge");
        UUID ket = writing(lesson, "CAMBRIDGE_A2_KEY", "EMAIL");
        UUID pet = writing(lesson, "CAMBRIDGE_B1_PRELIMINARY", "ARTICLE");
        UUID movers = writing(lesson, "CAMBRIDGE_A1_MOVERS", "MOVERS_WRITE_SENTENCE");
        UUID flyers = writing(lesson, "CAMBRIDGE_A2_FLYERS", "PICTURE_STORY");
        UUID plain = writing(lesson, null, null);
        configure(lesson, "NONE");
        publish().andExpect(status().isOk());
        Map<UUID, String> answers = new LinkedHashMap<>();
        for (UUID id : List.of(ket, pet, movers, flyers, plain)) {
            answers.put(id, "I like my school.");
        }
        UUID older = take(lesson, answers);
        queue("");
        int one = QueryCounter.count(() -> mvc.perform(get(QUEUE).header("X-Forwarded-Host", host("a")).cookie(ownerA)).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(5)));

        // Xuất bản lại rồi thi thêm hai lần: hàng chờ trải trên hai bản, số câu SELECT không đổi. Thêm một bài trắc nghiệm để khoá có thay đổi mà xuất bản.
        staff(post(base("/lessons/" + lesson + "/activities")), Map.of("type", "MCQ", "title", "Chọn", "content", json.readTree(
                "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"?\"}],\"options\":[{\"id\":\"a\",\"text\":\"A\",\"correct\":true},{\"id\":\"b\",\"text\":\"B\"}]}"))).andExpect(status().isCreated());
        publish().andExpect(status().isOk());
        take(lesson, answers);
        UUID newest = take(lesson, answers);
        queue("");
        int many = QueryCounter.count(() -> mvc.perform(get(QUEUE).header("X-Forwarded-Host", host("a")).cookie(ownerA)).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(15)));
        assertThat(many).isEqualTo(one);

        jdbc.update("INSERT INTO ai_writing_drafts (attempt_id, activity_id, center_id, rubric, task_type, result, content_points, created_by) "
                + "VALUES (?, ?, ?, 'CAMBRIDGE_A2_KEY', 'EMAIL', '{}', '[]', gen_random_uuid())", older, ket, centerA);
        JsonNode kets = queue("?system=KET&sort=OLDEST&size=2");
        assertThat(kets.get("total").asLong()).isEqualTo(3);
        assertThat(kets.get("allCount").asLong()).isEqualTo(15);
        assertThat(kets.get("systemCounts").toString()).isEqualTo("{\"MOVERS\":3,\"FLYERS\":3,\"KET\":3,\"PET\":3,\"IELTS\":0,\"TOEIC\":0}");
        assertThat(kets.get("items")).hasSize(2);
        assertThat(kets.at("/items/0/attemptId").asText()).isEqualTo(older.toString());
        assertThat(kets.at("/items/0/hasDraft").asBoolean()).isTrue();
        assertThat(kets.at("/items/1/hasDraft").asBoolean()).isFalse();
        assertThat(queue("?system=KET&sort=OLDEST&size=2&page=1").at("/items/0/attemptId").asText()).isEqualTo(newest.toString());
        assertThat(queue("?system=KET").at("/items/0/attemptId").asText()).isEqualTo(newest.toString());
        assertThat(queue("?system=TOEIC").get("items")).isEmpty();
        assertThat(queue("?attemptId=" + older).get("total").asLong()).isEqualTo(5);
        mvc.perform(get(QUEUE + "?system=SAT").header("X-Forwarded-Host", host("a")).cookie(ownerA)).andExpect(status().isBadRequest());

        // Cambridge: tổng trên tổng tối đa quy về 100; bài không có dạng đề vẫn một điểm số.
        grade(older, ket, Map.of("CONTENT", 4, "ORGANISATION", 3, "LANGUAGE", 5)).andExpect(status().isOk()).andExpect(jsonPath("$.score").value(80.0))
                .andExpect(jsonPath("$.hasDraft").value(true));
        gradeRaw("a", ownerA, older, plain, "{\"criteria\":{\"CONTENT\":1}}").andExpect(status().isBadRequest());
        gradeRaw("a", ownerA, older, plain, "{\"score\":70,\"comment\":\"Tốt\"}").andExpect(status().isOk()).andExpect(jsonPath("$.system").doesNotExist())
                .andExpect(jsonPath("$.criteria").doesNotExist());
        JsonNode graded = queue("?status=GRADED");
        assertThat(graded.get("allCount").asLong()).isEqualTo(2);
        assertThat(graded.get("systemCounts").get("KET").asLong()).isEqualTo(1);

        // Trung tâm khác không thấy, không chấm được; người không thuộc trung tâm là 403.
        mvc.perform(get(QUEUE + "?attemptId=" + older).header("X-Forwarded-Host", host("b")).cookie(ownerB)).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0))
                .andExpect(jsonPath("$.allCount").value(0));
        gradeRaw("b", ownerB, older, pet, "{\"score\":70}").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("WRITING_NOT_FOUND"));
        mvc.perform(get(QUEUE).header("X-Forwarded-Host", host("a")).cookie(ownerB)).andExpect(status().isForbidden());
        gradeRaw("a", ownerB, older, pet, "{\"score\":70}").andExpect(status().isForbidden());
    }

    @Test
    void twoTeachersGradingTheTwoTasksAtOnceRingExactlyOneBell() throws Exception {
        UUID lesson = lesson("Hai câu");
        UUID first = writing(lesson, null, null);
        UUID second = writing(lesson, null, null);
        publish().andExpect(status().isOk());
        UUID attempt = take(lesson, Map.of(first, "One.", second, "Two."));
        UUID staffId = jdbc.queryForObject("SELECT id FROM staff_users WHERE email = 'owner-a@example.com'", UUID.class);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<?>> running = new ArrayList<>();
            // Giữ khoá lần thi cho tới khi CẢ HAI lượt chấm đều đang đợi khoá, rồi thả: chắc chắn hai transaction chạy chồng nhau.
            new TransactionTemplate(transactions).executeWithoutResult(tx -> {
                jdbc.queryForObject("SELECT id FROM exam_attempts WHERE id = ? FOR UPDATE", UUID.class, attempt);
                for (UUID activity : List.of(first, second)) {
                    running.add(pool.submit(() -> grading.grade(centerA, staffId, attempt, activity, 60.0, (Map<String, BigDecimal>) null, null)));
                }
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
                // pg_stat_activity được chụp một lần mỗi transaction: xoá bản chụp trước mỗi lần hỏi.
                while (jdbc.queryForObject("SELECT pg_stat_clear_snapshot()::text", String.class) != null
                        && jdbc.queryForObject("SELECT count(*) FROM pg_stat_activity WHERE datname = current_database() AND wait_event_type = 'Lock'", Long.class) < 2) {
                    assertThat(System.nanoTime()).isLessThan(deadline);
                    Thread.onSpinWait();
                }
            });
            for (Future<?> future : running) {
                future.get(20, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(bells()).hasSize(1);
    }

    // ── Hỗ trợ ────────────────────────────────────────────────────────────────

    private Cookie owner(UUID center, String email) throws Exception {
        UUID id = fixtures.createStaff(email, "NONE");
        fixtures.addMember(center, id, "OWNER", "ACTIVE");
        return fixtures.login(email);
    }

    private UUID lesson(String title) throws Exception {
        staff(post(base("/modules/" + module + "/lessons")), Map.of("title", title, "kind", "EXAM")).andExpect(status().isCreated());
        return jdbc.queryForObject("SELECT id FROM lessons WHERE module_id = ? ORDER BY position DESC LIMIT 1", UUID.class, module);
    }

    /** Bài viết của đề, phần Writing; {@code rubric} null là bài không cài dạng đề. */
    private UUID writing(UUID lesson, String rubric, String taskType) throws Exception {
        Map<String, Object> content = new HashMap<>();
        content.put("prompt", List.of(Map.of("type", "TEXT", "markdown", "Write.")));
        if (rubric != null) {
            content.put("aiGuide", Map.of("rubric", rubric, "taskType", taskType, "visualFacts", "SECRET-FACTS a dog", "contentPoints", List.of("SECRET-POINT")));
        }
        Map<String, Object> request = new HashMap<>();
        request.put("type", "WRITING");
        request.put("title", "Bài viết");
        request.put("content", content);
        request.put("section", "Writing");
        staff(post(base("/lessons/" + lesson + "/activities")), request).andExpect(status().isCreated());
        return jdbc.queryForObject("SELECT id FROM activities WHERE lesson_id = ? ORDER BY position DESC LIMIT 1", UUID.class, lesson);
    }

    private void configure(UUID lesson, String scale) throws Exception {
        mvc.perform(put(base("/lessons/" + lesson + "/exam-config")).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA).contentType(MediaType.APPLICATION_JSON)
                .content("{\"sections\":[],\"scoreScale\":\"" + scale + "\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.scoreScale").value(scale));
    }

    private ResultActions publish() throws Exception {
        return staff(post(base("/publish")), Map.of());
    }

    /** Thang điểm mà phòng thi nhận lúc bắt đầu ({@link #take}). */
    private String startedScale;

    private UUID take(UUID lesson, Map<UUID, String> answers) throws Exception {
        JsonNode started = body(mvc.perform(post("/api/student/courses/" + course + "/lessons/" + lesson + "/exam/start").header("X-Forwarded-Host", host("a"))
                .header("Origin", ORIGIN).cookie(anna.cookies())).andExpect(status().isOk()));
        startedScale = started.path("scoreScale").asText();
        UUID attempt = UUID.fromString(started.get("attemptId").asText());
        for (Map.Entry<UUID, String> answer : answers.entrySet()) {
            mvc.perform(put("/api/student/exams/" + attempt + "/answers/" + answer.getKey()).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())
                    .contentType(MediaType.APPLICATION_JSON).content("{\"answer\":{\"text\":" + json.writeValueAsString(answer.getValue()) + "}}")).andExpect(status().isNoContent());
        }
        mvc.perform(post("/api/student/exams/" + attempt + "/submit").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())).andExpect(status().isOk());
        return attempt;
    }

    private String examState(UUID attempt) throws Exception {
        return mvc.perform(get("/api/student/exams/" + attempt).header("X-Forwarded-Host", host("a")).cookie(anna.cookies())).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private List<String> bells() {
        return jdbc.queryForList("SELECT params::text FROM student_notifications WHERE kind = 'WRITING_GRADED'", String.class);
    }

    private JsonNode queue(String query) throws Exception {
        return body(mvc.perform(get(QUEUE + query).header("X-Forwarded-Host", host("a")).cookie(ownerA)).andExpect(status().isOk()));
    }

    private ResultActions grade(UUID attempt, UUID activity, Map<String, Integer> criteria) throws Exception {
        return gradeRaw("a", ownerA, attempt, activity, json.writeValueAsString(Map.of("criteria", criteria)));
    }

    private ResultActions gradeRaw(String suffix, Cookie teacher, UUID attempt, UUID activity, String body) throws Exception {
        return mvc.perform(put(QUEUE + "/" + attempt + "/" + activity).header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(teacher)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private String base(String path) {
        return "/api/admin/courses" + (path.isEmpty() ? "" : "/" + course + path);
    }

    private ResultActions staff(MockHttpServletRequestBuilder request, Object body) throws Exception {
        return mvc.perform(request.header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
