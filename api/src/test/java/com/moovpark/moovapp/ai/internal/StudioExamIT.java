package com.moovpark.moovapp.ai.internal;

import com.moovpark.moovapp.shared.error.ApiException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.testsupport.StaffFixtures;
import com.moovpark.moovapp.testsupport.TestDb;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * AI tạo trọn đề thi (Nhóm 12, lát X): ngân hàng câu theo độ khó, luật thi và luật bốc dựng vào một chương của khoá nháp. Job nền chạy bằng {@code runOnce()} tay, cổng AI là
 * {@code FakeAiGateway} bọc spy.
 */
@SpringBootTest
@AutoConfigureMockMvc
class StudioExamIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder encoder;
    @Autowired StudioJobProcessor processor;
    @Autowired StudioJobService jobs;
    @Autowired AiMaintenance maintenance;
    @MockitoSpyBean AiGateway gateway;
    final ObjectMapper json = new ObjectMapper();

    UUID centerA;
    UUID centerB;
    Cookie ownerA;
    Cookie ownerB;
    UUID course;
    UUID module;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        resetSettings();
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        ownerA = member(fixtures, centerA, "owner-a@example.com");
        ownerB = member(fixtures, centerB, "owner-b@example.com");
        course = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/courses", Map.of("title", "Movers")).andExpect(status().isCreated())).get("id").asText());
        module = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/courses/" + course + "/modules", Map.of("title", "Unit 1")).andExpect(status().isCreated())).at("/modules/0/id").asText());
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        resetSettings();
    }

    @Test
    void anExamIsBuiltFromAnAiBankWithTheDifficultyMixTheExamRulesAndTheDrawRulesAndItPublishes() throws Exception {
        Map<String, Object> request = examRequest();
        request.put("rules", rules("\"CORRECT_COUNT\"", 3, "AFTER_PASS", 2));
        JsonNode queued = body(postAs(ownerA, "a", "/api/admin/ai/exam", request).andExpect(status().isAccepted()).andExpect(jsonPath("$.kind").value("EXAM")).andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.total").value(10)));
        UUID job = UUID.fromString(queued.get("id").asText());
        assertThat(processor.runOnce()).isTrue();
        getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job).andExpect(jsonPath("$.status").value("DONE")).andExpect(jsonPath("$.done").value(10)).andExpect(jsonPath("$.failed").value(0));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM lessons WHERE kind = 'EXAM'", Long.class)).as("chưa tạo đề nào cho tới khi giáo viên bấm tạo").isZero();

        JsonNode applied = body(postAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job + "/apply", null).andExpect(status().isCreated()).andExpect(jsonPath("$.activities").value(10))
                .andExpect(jsonPath("$.skipped").value(0)).andExpect(jsonPath("$.courseId").value(course.toString())));
        UUID lesson = UUID.fromString(applied.get("lessonId").asText());
        getAs(ownerA, "a", "/api/admin/courses/" + course).andExpect(jsonPath("$.modules[0].lessons[0].kind").value("EXAM")).andExpect(jsonPath("$.modules[0].lessons[0].timeLimitMinutes").value(20))
                .andExpect(jsonPath("$.modules[0].lessons[0].activities.length()").value(10));
        JsonNode config = body(getAs(ownerA, "a", "/api/admin/courses/" + course + "/lessons/" + lesson + "/exam-config").andExpect(status().isOk()).andExpect(jsonPath("$.rules.passMode").value("CORRECT_COUNT"))
                .andExpect(jsonPath("$.rules.passCount").value(3)).andExpect(jsonPath("$.rules.showAnswers").value("AFTER_PASS")).andExpect(jsonPath("$.rules.shuffleQuestions").value(true))
                .andExpect(jsonPath("$.rules.maxAttempts").value(2)));
        // Độ khó 30/50/20 của 10 câu: 3 dễ, 5 vừa, 2 khó; mỗi lần thi 5 câu: 2 dễ, 2 vừa, 1 khó.
        Map<String, Integer> bank = new LinkedHashMap<>();
        config.at("/draw/tags").fields().forEachRemaining(e -> bank.merge(e.getValue().asText(), 1, Integer::sum));
        assertThat(bank).containsEntry("easy", 3).containsEntry("medium", 5).containsEntry("hard", 2);
        Map<String, Integer> drawn = new LinkedHashMap<>();
        config.at("/draw/rules").forEach(rule -> drawn.put(rule.get("tag").asText(), rule.get("count").asInt()));
        assertThat(drawn).containsEntry("easy", 2).containsEntry("medium", 2).containsEntry("hard", 1);
        // Bấm lại: đúng đề cũ, không tạo đề thứ hai.
        postAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job + "/apply", null).andExpect(status().isCreated()).andExpect(jsonPath("$.lessonId").value(lesson.toString()));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM lessons WHERE kind = 'EXAM'", Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'ai.studio_exam_apply'", Long.class)).isEqualTo(1);
        // Đề AI tạo qua được kiểm tra xuất bản (đủ câu cho luật bốc, số câu đúng đạt được).
        postAs(ownerA, "a", "/api/admin/courses/" + course + "/publish", Map.of()).andExpect(status().isOk());
    }

    @Test
    void anExamInPartsDrawsEachPartOnItsOwnTimesItAndAllowsWritingAndReadAloud() throws Exception {
        jdbc.update("UPDATE courses SET subject = 'LANGUAGE' WHERE id = ?", course);
        Map<String, Object> request = examRequest();
        request.put("parts", List.of(
                Map.of("name", "Reading", "types", List.of("MCQ"), "questions", 2, "minutes", 15),
                Map.of("name", "Writing", "types", List.of("WRITING"), "questions", 1, "minutes", 20, "writingTask", "CAMBRIDGE_A2_KEY/EMAIL"),
                Map.of("name", "Speaking", "types", List.of("SPEAKING"), "questions", 1, "minutes", 5)));
        request.put("bankFactor", 2);
        JsonNode queued = body(postAs(ownerA, "a", "/api/admin/ai/exam", request).andExpect(status().isAccepted()).andExpect(jsonPath("$.total").value(8)));
        UUID job = UUID.fromString(queued.get("id").asText());
        assertThat(processor.runOnce()).isTrue();
        getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job).andExpect(jsonPath("$.status").value("DONE")).andExpect(jsonPath("$.done").value(7)).andExpect(jsonPath("$.failed").value(1));
        verify(gateway, atLeastOnce()).generateActivity(any(), argThat(input -> "WRITING".equals(input.requestedType()) && input.examTask() != null && "EMAIL".equals(input.examTask().taskType())));
        // ai-service không nhận SPEAKING cho đề thi: câu đọc to được xin như câu của bài học.
        verify(gateway, atLeastOnce()).generateActivity(any(), argThat(input -> "SPEAKING".equals(input.requestedType()) && "STANDARD".equals(input.lessonKind()) && "en".equals(input.contentLanguage())));

        JsonNode applied = body(postAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job + "/apply", null).andExpect(status().isCreated()).andExpect(jsonPath("$.activities").value(7)));
        UUID lesson = UUID.fromString(applied.get("lessonId").asText());
        getAs(ownerA, "a", "/api/admin/courses/" + course).andExpect(jsonPath("$.modules[0].lessons[0].timeLimitMinutes").value(40));
        assertThat(jdbc.queryForList("SELECT section FROM activities WHERE lesson_id = ? ORDER BY position", String.class, lesson))
                .containsExactly("Reading", "Reading", "Reading", "Reading", "Writing", "Writing", "Speaking");
        JsonNode config = body(getAs(ownerA, "a", "/api/admin/courses/" + course + "/lessons/" + lesson + "/exam-config").andExpect(status().isOk())
                .andExpect(jsonPath("$.sections[0].name").value("Reading")).andExpect(jsonPath("$.sections[1].minutes").value(20)).andExpect(jsonPath("$.sections.length()").value(3)));
        Map<String, Integer> drawn = new LinkedHashMap<>();
        config.at("/draw/rules").forEach(rule -> drawn.merge(rule.get("tag").asText().substring(0, 2), rule.get("count").asInt(), Integer::sum));
        assertThat(drawn).containsExactlyInAnyOrderEntriesOf(Map.of("p0", 2, "p1", 1, "p2", 1));
        postAs(ownerA, "a", "/api/admin/courses/" + course + "/publish", Map.of()).andExpect(status().isOk());
    }

    @Test
    void anIeltsWritingPartSetsTheBandScaleAndOneExamCannotMixScales() throws Exception {
        jdbc.update("UPDATE courses SET subject = 'LANGUAGE' WHERE id = ?", course);
        Map<String, Object> ielts = Map.of("name", "Writing", "types", List.of("WRITING"), "questions", 1, "minutes", 20, "writingTask", "IELTS_ACADEMIC/IELTS_TASK_2");
        Map<String, Object> request = examRequest();
        request.put("parts", List.of(ielts, Map.of("name", "Email", "types", List.of("WRITING"), "questions", 1, "minutes", 20, "writingTask", "CAMBRIDGE_A2_KEY/EMAIL")));
        postAs(ownerA, "a", "/api/admin/ai/exam", request).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("EXAM_WRITING_SCALE_MIXED"));
        request.put("parts", List.of(Map.of("name", "Writing", "types", List.of("WRITING"), "questions", 1, "minutes", 20, "writingTask", "TOEIC_SW/TOEIC_W_OPINION_ESSAY"),
                Map.of("name", "Free", "types", List.of("WRITING"), "questions", 1, "minutes", 10)));
        postAs(ownerA, "a", "/api/admin/ai/exam", request).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("EXAM_WRITING_SCALE_MIXED"));

        request.put("parts", List.of(ielts));
        UUID job = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/exam", request).andExpect(status().isAccepted())).get("id").asText());
        assertThat(processor.runOnce()).isTrue();
        UUID lesson = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job + "/apply", null).andExpect(status().isCreated())).get("lessonId").asText());
        getAs(ownerA, "a", "/api/admin/courses/" + course + "/lessons/" + lesson + "/exam-config").andExpect(jsonPath("$.scoreScale").value("IELTS_BAND"));
        postAs(ownerA, "a", "/api/admin/courses/" + course + "/publish", Map.of()).andExpect(status().isOk());
    }

    @Test
    void partsMustHaveUniqueNamesSupportedTypesAndEitherAllOrNoneATime() throws Exception {
        Map<String, Object> request = examRequest();
        Map<String, Object> reading = Map.of("name", "Reading", "types", List.of("MCQ"), "questions", 2);
        request.put("parts", List.of(reading, reading));
        postAs(ownerA, "a", "/api/admin/ai/exam", request).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        request.put("parts", List.of(reading, Map.of("name", "Writing", "types", List.of("WRITING"), "questions", 1, "minutes", 10)));
        postAs(ownerA, "a", "/api/admin/ai/exam", request).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        // Môn toán không có đọc to.
        jdbc.update("UPDATE courses SET subject = 'MATH' WHERE id = ?", course);
        request.put("parts", List.of(Map.of("name", "Speaking", "types", List.of("SPEAKING"), "questions", 1)));
        postAs(ownerA, "a", "/api/admin/ai/exam", request).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ACTIVITY_TYPE_NOT_SUPPORTED"));
        request.put("parts", List.of(Map.of("name", "Talk", "types", List.of("TALK"), "questions", 1)));
        postAs(ownerA, "a", "/api/admin/ai/exam", request).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ACTIVITY_TYPE_NOT_SUPPORTED"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_studio_jobs", Long.class)).isZero();
    }

    @Test
    void theRequestIsRefusedBeforeAnyJobExistsWhenItCannotWork() throws Exception {
        Map<String, Object> badMix = examRequest();
        badMix.put("easyPercent", 50);
        badMix.put("mediumPercent", 50);
        badMix.put("hardPercent", 10);
        postAs(ownerA, "a", "/api/admin/ai/exam", badMix).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        Map<String, Object> halfMix = examRequest();
        halfMix.put("easyPercent", 100);
        postAs(ownerA, "a", "/api/admin/ai/exam", halfMix).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        Map<String, Object> tooMany = examRequest();
        tooMany.put("perAttempt", 40);
        tooMany.put("bankFactor", 3);
        postAs(ownerA, "a", "/api/admin/ai/exam", tooMany).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("EXAM_TOO_LARGE"));
        Map<String, Object> passTooHigh = examRequest();
        passTooHigh.put("rules", rules("\"CORRECT_COUNT\"", 9, "AFTER_SUBMIT", 2));
        postAs(ownerA, "a", "/api/admin/ai/exam", passTooHigh).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("EXAM_CONFIG_INVALID"));
        Map<String, Object> lastWithoutAttempts = examRequest();
        Map<String, Object> rules = rules("\"PERCENT\"", null, "AFTER_LAST_ATTEMPT", null);
        lastWithoutAttempts.put("rules", rules);
        postAs(ownerA, "a", "/api/admin/ai/exam", lastWithoutAttempts).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("EXAM_CONFIG_INVALID"));
        Map<String, Object> writing = examRequest();
        writing.put("activityTypes", List.of("WRITING"));
        postAs(ownerA, "a", "/api/admin/ai/exam", writing).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ACTIVITY_TYPE_NOT_SUPPORTED"));
        Map<String, Object> noSource = examRequest();
        noSource.remove("topic");
        postAs(ownerA, "a", "/api/admin/ai/exam", noSource).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        Map<String, Object> wrongModule = examRequest();
        wrongModule.put("moduleId", UUID.randomUUID().toString());
        postAs(ownerA, "a", "/api/admin/ai/exam", wrongModule).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("MODULE_NOT_FOUND"));
        // Khoá của trung tâm khác như không tồn tại.
        postAs(ownerB, "b", "/api/admin/ai/exam", examRequest()).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("COURSE_NOT_FOUND"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_studio_jobs", Long.class)).isZero();
    }

    @Test
    void severalFilesBecomeOneSourceAndOneBadFileRefusesTheWholeRequest() throws Exception {
        Map<String, Object> request = examRequest();
        request.remove("topic");
        upload(request, textFile("Bai 1.txt", "Dolphins are mammals."), textFile("C:\\tai lieu\\notes.md", "Sharks are fish.")).andExpect(status().isAccepted());
        assertThat(jdbc.queryForObject("SELECT source_text FROM ai_studio_jobs", String.class))
                .isEqualTo("--- Bai 1.txt ---\nDolphins are mammals.\n\n--- notes.md ---\nSharks are fish.");
        jdbc.update("DELETE FROM ai_studio_jobs");
        upload(request, textFile("ok.txt", "Whales sing."), new MockMultipartFile("file", "anh.png", "image/png", new byte[]{1, 2, 3}))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("FILE_TYPE_UNSUPPORTED")).andExpect(jsonPath("$.details.file").value("anh.png"));
        MockMultipartFile[] six = java.util.stream.IntStream.range(0, 6).mapToObj(i -> textFile(i + ".txt", "x")).toArray(MockMultipartFile[]::new);
        upload(request, six).andExpect(status().isAccepted());
        jdbc.update("DELETE FROM ai_studio_jobs");
        byte[] big = new byte[1];
        upload(request, new MockMultipartFile("file", "a.txt", "text/plain", big) {
            @Override
            public long getSize() {
                return StudioSources.MAX_FILE_BYTES;
            }
        }, new MockMultipartFile("file", "b.txt", "text/plain", big))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("SOURCE_FILES_TOO_LARGE"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_studio_jobs", Long.class)).isZero();
    }

    @Test
    void aBadSourceGivesTheDailySlotBackOnlySoManyTimes() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '1' WHERE key = 'ai.studio_course_jobs_per_day'");
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'ai.studio_source_refunds_per_day'");
        Map<String, Object> request = examRequest();
        request.remove("topic");
        MockMultipartFile bad = new MockMultipartFile("file", "anh.png", "image/png", new byte[]{1, 2, 3});
        upload(request, bad).andExpect(status().isBadRequest());
        upload(request, bad).andExpect(status().isBadRequest());
        // Lần hỏng thứ ba hết lượt trả lại: nó ăn lượt duy nhất trong tháng.
        upload(request, bad).andExpect(status().isBadRequest());
        upload(request, textFile("ok.txt", "Whales sing.")).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("AI_COURSE_QUOTA_EXCEEDED"));
        jdbc.update("DELETE FROM rate_limits WHERE limit_key LIKE 'ai-studio%'");
        upload(request, bad).andExpect(status().isBadRequest());
        upload(request, textFile("ok.txt", "Whales sing.")).andExpect(status().isAccepted());
    }

    @Test
    void readingStopsWhenTheTimeBudgetIsSpentAndTheFirstFileIsAlwaysRead() {
        var files = List.of(new StudioJobService.SourceFile(new org.springframework.core.io.ByteArrayResource("Dolphins".getBytes()), 8, "a.txt", "text/plain"), new StudioJobService.SourceFile(new org.springframework.core.io.ByteArrayResource("Sharks".getBytes()), 6, "b.txt", "text/plain"));
        assertThat(jobs.joinSources(files.subList(0, 1), null, null, 1000, java.time.Duration.ZERO).text()).isEqualTo("Dolphins");
        assertThatThrownBy(() -> jobs.joinSources(files, null, null, 1000, java.time.Duration.ZERO)).isInstanceOfSatisfying(ApiException.class, e -> {
            assertThat(e.code()).isEqualTo("SOURCE_READ_TIMEOUT");
            assertThat(e.details()).containsEntry("file", "b.txt");
        });
    }

    @Test
    void questionsAreSharedEvenlyOverTheChosenChaptersAndEachSeesOnlyItsOwnLesson() throws Exception {
        UUID second = addModule(ownerA, "a", course, "Unit 2");
        addMcq(module, "Which is a cat? https://cdn.example/cat.png", "Tabby");
        addMcq(second, "Which planet is red?", "Mars");
        Map<String, Object> request = examRequest();
        request.remove("topic");
        request.put("moduleIds", List.of(module, second));
        request.put("moduleId", second.toString());
        List<AiGateway.ActivityDraftInput> inputs = new java.util.ArrayList<>();
        doAnswer(invocation -> {
            inputs.add(invocation.getArgument(1));
            return invocation.callRealMethod();
        }).when(gateway).generateActivity(any(), any());
        UUID job = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/exam", request).andExpect(status().isAccepted())).get("id").asText());
        processor.runOnce();

        assertThat(inputs).hasSize(10);
        assertThat(inputs).filteredOn(i -> i.sourceText().contains("Tabby (correct answer)")).hasSize(5).allSatisfy(i -> assertThat(i.sourceText()).doesNotContain("Mars", "https://"));
        assertThat(inputs).filteredOn(i -> i.sourceText().contains("Mars (correct answer)")).hasSize(5);
        assertThat(inputs).allSatisfy(i -> assertThat(i.instructions()).contains("never copy a question"));
        // Mỗi độ khó cũng chia cho cả hai chương.
        assertThat(inputs).filteredOn(i -> "EASY".equals(i.difficulty()) && i.sourceText().contains("Tabby")).isNotEmpty();
        assertThat(inputs).filteredOn(i -> "EASY".equals(i.difficulty()) && i.sourceText().contains("Mars")).isNotEmpty();
        String lesson = body(postAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job + "/apply", null).andExpect(status().isCreated())).get("lessonId").asText();
        assertThat(jdbc.queryForObject("SELECT module_id FROM lessons WHERE id = ?", UUID.class, UUID.fromString(lesson))).isEqualTo(second);
    }

    @Test
    void everyChapterGetsEveryQuestionTypeAndItsNumericAnswers() throws Exception {
        UUID second = addModule(ownerA, "a", course, "Unit 2");
        addMcq(module, "Which is a cat?", "Tabby");
        postAs(ownerA, "a", "/api/admin/courses/" + course + "/modules/" + second + "/lessons", Map.of("title", "Sums", "kind", "STANDARD")).andExpect(status().isCreated());
        UUID lesson = jdbc.queryForObject("SELECT id FROM lessons WHERE module_id = ?", UUID.class, second);
        postAs(ownerA, "a", "/api/admin/courses/" + course + "/lessons/" + lesson + "/activities", Map.of("type", "NUMERIC", "title", "Times", "content", json.readTree("""
                {"prompt":[{"type":"TEXT","markdown":"What is 12 x 8?"}],"answer":96,"tolerance":0,"unit":"cm"}"""))).andExpect(status().isCreated());
        Map<String, Object> request = examRequest();
        request.put("moduleIds", List.of(module, second));
        request.put("activityTypes", List.of("MCQ", "FILL_BLANK"));
        request.put("perAttempt", 10);
        List<AiGateway.ActivityDraftInput> inputs = new java.util.ArrayList<>();
        doAnswer(invocation -> {
            inputs.add(invocation.getArgument(1));
            return invocation.callRealMethod();
        }).when(gateway).generateActivity(any(), any());
        postAs(ownerA, "a", "/api/admin/ai/exam", request).andExpect(status().isAccepted());
        processor.runOnce();

        for (String type : List.of("MCQ", "FILL_BLANK")) {
            assertThat(inputs).filteredOn(i -> type.equals(i.requestedType()) && i.sourceText().contains("Tabby")).hasSizeBetween(4, 6);
            assertThat(inputs).filteredOn(i -> type.equals(i.requestedType()) && i.sourceText().contains("(correct answer: 96 cm)")).hasSizeBetween(4, 6);
        }
    }

    @Test
    void chaptersOfAnotherCourseOrCentreAreRefusedAndEmptyChaptersAloneAreNotASource() throws Exception {
        UUID empty = addModule(ownerA, "a", course, "Unit 2");
        UUID otherCourse = UUID.fromString(body(postAs(ownerB, "b", "/api/admin/courses", Map.of("title", "Của B")).andExpect(status().isCreated())).get("id").asText());
        UUID foreign = addModule(ownerB, "b", otherCourse, "Chương của B");
        Map<String, Object> request = examRequest();
        request.remove("topic");
        request.put("moduleIds", List.of(empty, foreign));
        postAs(ownerA, "a", "/api/admin/ai/exam", request).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("MODULE_NOT_FOUND"));
        request.put("moduleIds", List.of(empty));
        request.put("topic", "Animals");
        postAs(ownerA, "a", "/api/admin/ai/exam", request).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("CHAPTER_NO_TEXT")).andExpect(jsonPath("$.details.chapter").value("Unit 2"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_studio_jobs", Long.class)).isZero();
    }

    @Test
    void aCertificateExamUsesEveryChapterGoesLastAndIsTheOnlyOne() throws Exception {
        UUID second = addModule(ownerA, "a", course, "Unit 2");
        addMcq(module, "What says meow?", "Cat");
        addMcq(second, "What says woof?", "Dog");
        Map<String, Object> request = examRequest();
        request.remove("topic");
        // Client chọn chương đầu và một chương: server vẫn đặt cuối khoá và lấy chữ của mọi chương.
        request.put("moduleIds", List.of(module));
        request.put("certificate", true);
        UUID job = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/exam", request).andExpect(status().isAccepted())).get("id").asText());
        assertThat(jdbc.queryForObject("SELECT jsonb_array_length(params -> 'exam' -> 'chapters') FROM ai_studio_jobs WHERE id = ?", Integer.class, job)).isEqualTo(2);
        assertThat(processor.runOnce()).isTrue();
        // Job thứ hai xếp được khi job đầu chưa áp dụng; áp dụng sau đề đầu thì bị từ chối.
        UUID again = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/exam", request).andExpect(status().isAccepted())).get("id").asText());
        assertThat(processor.runOnce()).isTrue();
        UUID lesson = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job + "/apply", null).andExpect(status().isCreated())).get("lessonId").asText());
        assertThat(jdbc.queryForObject("SELECT module_id FROM lessons WHERE id = ?", UUID.class, lesson)).isEqualTo(second);
        assertThat(jdbc.queryForObject("SELECT exam_role FROM lessons WHERE id = ?", String.class, lesson)).isEqualTo("CERT");
        getAs(ownerA, "a", "/api/admin/courses/" + course + "/lessons/" + lesson + "/exam-config").andExpect(jsonPath("$.rules.passScore").value(70))
                .andExpect(jsonPath("$.rules.maxAttempts").value(3)).andExpect(jsonPath("$.rules.waitHours").value(24));
        postAs(ownerA, "a", "/api/admin/ai/course-jobs/" + again + "/apply", null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CERT_EXAM_EXISTS"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM lessons WHERE exam_role = 'CERT'", Long.class)).isEqualTo(1);
        // Đề chứng chỉ do AI dựng cũng theo luật V153: chưa có dự án và chưa chọn "chỉ cần thi đạt" thì chưa xuất bản được.
        postAs(ownerA, "a", "/api/admin/courses/" + course + "/publish", Map.of()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CERT_PROJECT_MISSING"));
        jdbc.update("UPDATE courses SET cert_exam_only = true WHERE id = ?", course);
        postAs(ownerA, "a", "/api/admin/courses/" + course + "/publish", Map.of()).andExpect(status().isOk());
        postAs(ownerA, "a", "/api/admin/ai/exam", request).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CERT_EXAM_EXISTS"));
    }

    /** Thêm một chương và trả id của nó (chương mới nằm cuối). */
    private UUID addModule(Cookie by, String suffix, UUID target, String title) throws Exception {
        JsonNode tree = body(postAs(by, suffix, "/api/admin/courses/" + target + "/modules", Map.of("title", title)).andExpect(status().isCreated()));
        return UUID.fromString(tree.at("/modules/" + (tree.get("modules").size() - 1) + "/id").asText());
    }

    private void addMcq(UUID chapter, String question, String answer) throws Exception {
        postAs(ownerA, "a", "/api/admin/courses/" + course + "/modules/" + chapter + "/lessons", Map.of("title", "Bài của chương", "kind", "STANDARD")).andExpect(status().isCreated());
        UUID lesson = jdbc.queryForObject("SELECT id FROM lessons WHERE module_id = ?", UUID.class, chapter);
        postAs(ownerA, "a", "/api/admin/courses/" + course + "/lessons/" + lesson + "/activities", Map.of("type", "MCQ", "title", "Quiz", "content", json.readTree("""
                {"prompt":[{"type":"TEXT","markdown":"%s"}],"options":[{"id":"a","text":"%s","correct":true},{"id":"b","text":"Stone","correct":false}],"multiple":false}""".formatted(question, answer))))
                .andExpect(status().isCreated());
    }

    private static MockMultipartFile textFile(String name, String text) {
        return new MockMultipartFile("file", name, "text/plain", text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private ResultActions upload(Map<String, Object> body, MockMultipartFile... files) throws Exception {
        var builder = multipart("/api/admin/ai/exam").file(new MockMultipartFile("request", "", MediaType.APPLICATION_JSON_VALUE, json.writeValueAsBytes(body)));
        for (MockMultipartFile file : files) {
            builder.file(file);
        }
        return mvc.perform(builder.header("X-Forwarded-Host", "center-a.app.moovpark.com").header("Origin", ORIGIN).cookie(ownerA));
    }

    @Test
    void oneJobAtATimeAndNobodyElseCanReadOrApplyIt() throws Exception {
        UUID job = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/exam", examRequest()).andExpect(status().isAccepted())).get("id").asText());
        postAs(ownerA, "a", "/api/admin/ai/exam", examRequest()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STUDIO_JOB_IN_PROGRESS"));
        getAs(ownerB, "b", "/api/admin/ai/course-jobs/" + job).andExpect(status().isNotFound());
        processor.runOnce();
        postAs(ownerB, "b", "/api/admin/ai/course-jobs/" + job + "/apply", null).andExpect(status().isNotFound());
        // Chưa xong thì chưa tạo được (ở đây đã xong; kiểm tra trạng thái trước khi xong bằng job mới).
        jdbc.update("UPDATE ai_studio_jobs SET status = 'PENDING', finished_at = NULL WHERE id = ?", job);
        postAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job + "/apply", null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("JOB_NOT_READY"));
    }

    @Test
    void failedQuestionsShrinkTheBankAndTheDrawNeverAsksForMoreThanWasMade() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        doAnswer(invocation -> {
            if (calls.incrementAndGet() % 4 == 0) {
                throw new AiGatewayException("INVALID_OUTPUT", "câu không hợp lệ");
            }
            return invocation.callRealMethod();
        }).when(gateway).generateActivity(any(), any());
        UUID job = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/exam", examRequest()).andExpect(status().isAccepted())).get("id").asText());
        processor.runOnce();
        getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job).andExpect(jsonPath("$.status").value("DONE")).andExpect(jsonPath("$.done").value(8)).andExpect(jsonPath("$.failed").value(2));
        JsonNode applied = body(postAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job + "/apply", null).andExpect(status().isCreated()).andExpect(jsonPath("$.activities").value(8)).andExpect(jsonPath("$.skipped").value(2)));
        UUID lesson = UUID.fromString(applied.get("lessonId").asText());
        JsonNode config = body(getAs(ownerA, "a", "/api/admin/courses/" + course + "/lessons/" + lesson + "/exam-config").andExpect(status().isOk()));
        int total = 0;
        for (JsonNode rule : config.at("/draw/rules")) {
            long inBank = 0;
            for (JsonNode tag : config.at("/draw/tags")) {
                inBank += tag.asText().equals(rule.get("tag").asText()) ? 1 : 0;
            }
            assertThat(rule.get("count").asInt()).isLessThanOrEqualTo((int) inBank);
            total += rule.get("count").asInt();
        }
        assertThat(total).isLessThanOrEqualTo(5);
        postAs(ownerA, "a", "/api/admin/courses/" + course + "/publish", Map.of()).andExpect(status().isOk());
    }

    /** {@code failures} lời gọi đầu hỏng với lỗi đã cho, các lời gọi sau chạy thật; trả bộ đếm số lời gọi. */
    private AtomicInteger failFirstCalls(int failures, AiGatewayException error) {
        AtomicInteger calls = new AtomicInteger();
        doAnswer(invocation -> {
            if (calls.incrementAndGet() <= failures) {
                throw error;
            }
            return invocation.callRealMethod();
        }).when(gateway).generateActivity(any(), any());
        return calls;
    }

    @Test
    void threeQuestionsTheAiCannotWriteInTheirTypeDoNotStopTheOtherQuestions() throws Exception {
        AtomicInteger calls = failFirstCalls(3, new AiGatewayException("ACTIVITY_GENERATION_INVALID", "hỏng", null, new FailureHelp("TYPE_FAILED", List.of(), List.of())));
        UUID job = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/exam", examRequest()).andExpect(status().isAccepted())).get("id").asText());
        processor.runOnce();
        getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job).andExpect(jsonPath("$.status").value("DONE")).andExpect(jsonPath("$.done").value(7)).andExpect(jsonPath("$.failed").value(3));
        assertThat(calls.get()).isEqualTo(10);
    }

    @Test
    void suggestedTopicsOfAnExamJobAreErasedAfterADayToo() throws Exception {
        failFirstCalls(1, new AiGatewayException("SOURCE_NO_CONTENT", "hỏng", null, new FailureHelp("TOPIC_NOT_IN_SOURCE", List.of(), List.of("Phép nhân"))));
        postAs(ownerA, "a", "/api/admin/ai/exam", examRequest()).andExpect(status().isAccepted());
        processor.runOnce();
        assertThat(jdbc.queryForObject("SELECT result::text FROM ai_studio_jobs", String.class)).contains("Phép nhân");
        jdbc.update("UPDATE ai_studio_jobs SET finished_at = now() - interval '25 hours'");
        maintenance.runOnce();
        assertThat(jdbc.queryForObject("SELECT result::text FROM ai_studio_jobs", String.class)).doesNotContain("Phép nhân").contains("TOPIC_NOT_IN_SOURCE");
    }

    @Test
    void anAnswerThatRepeatsAnExistingQuestionIsDroppedSoTheBankHasNoDuplicates() throws Exception {
        AiGateway.GeneratedActivity same = new AiGateway.GeneratedActivity("MCQ", "Câu giống nhau", null, null, json.readTree(
                "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Hỏi?\"}],\"options\":[{\"id\":\"a\",\"text\":\"Đúng\",\"correct\":true},{\"id\":\"b\",\"text\":\"Sai\",\"correct\":false}],\"multiple\":false,\"explanation\":\"x\"}"));
        doReturn(same).when(gateway).generateActivity(any(), any());
        UUID job = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/exam", examRequest()).andExpect(status().isAccepted())).get("id").asText());
        processor.runOnce();
        JsonNode done = body(getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job).andExpect(jsonPath("$.status").value("DONE")).andExpect(jsonPath("$.done").value(1)).andExpect(jsonPath("$.failed").value(9)));
        assertThat(done.at("/items/1/errorCode").asText()).isEqualTo("DUPLICATE");
        // Một câu thôi: ngân hàng không lớn hơn số câu mỗi lần thi nên không có luật bốc, và đề vẫn tạo được.
        JsonNode applied = body(postAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job + "/apply", null).andExpect(status().isCreated()).andExpect(jsonPath("$.activities").value(1)));
        getAs(ownerA, "a", "/api/admin/courses/" + course + "/lessons/" + applied.get("lessonId").asText() + "/exam-config").andExpect(jsonPath("$.draw").doesNotExist());
    }

    @Test
    void aJobWithNoQuestionAtAllCannotMakeAnEmptyExam() throws Exception {
        doAnswer(invocation -> {
            throw new AiGatewayException("UPSTREAM_ERROR", "hỏng");
        }).when(gateway).generateActivity(any(), any());
        UUID job = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/exam", examRequest()).andExpect(status().isAccepted())).get("id").asText());
        for (int i = 0; i < StudioJobStore.MAX_ATTEMPTS; i++) {
            jdbc.update("UPDATE ai_studio_jobs SET next_attempt_at = now() WHERE id = ?", job);
            processor.runOnce();
        }
        getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job).andExpect(jsonPath("$.status").value("FAILED")).andExpect(jsonPath("$.errorCode").value("UPSTREAM_ERROR"));
        postAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job + "/apply", null).andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM lessons WHERE kind = 'EXAM'", Long.class)).isZero();
    }


    @Test
    void aTinyExamNeverDrawsMoreThanItsPlannedSizeAndNeverKeepsAGroupWithoutADrawRule() throws Exception {
        // 2 câu mỗi lần thi, ngân hàng 4 câu: kế hoạch dễ 1, vừa 1, khó 0. Câu khó của ngân hàng không được vào đề (không có luật thì lần thi nào cũng lấy hết nhóm).
        Map<String, Object> request = examRequest();
        request.put("perAttempt", 2);
        UUID job = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/exam", request).andExpect(status().isAccepted()).andExpect(jsonPath("$.total").value(4))).get("id").asText());
        processor.runOnce();
        JsonNode applied = body(postAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job + "/apply", null).andExpect(status().isCreated()).andExpect(jsonPath("$.activities").value(3))
                .andExpect(jsonPath("$.skipped").value(1)));
        JsonNode config = body(getAs(ownerA, "a", "/api/admin/courses/" + course + "/lessons/" + applied.get("lessonId").asText() + "/exam-config").andExpect(status().isOk()));
        Map<String, Integer> rules = new LinkedHashMap<>();
        config.at("/draw/rules").forEach(rule -> rules.put(rule.get("tag").asText(), rule.get("count").asInt()));
        assertThat(rules.values().stream().mapToInt(Integer::intValue).sum()).as("mỗi lần thi bốc đúng 2 câu").isEqualTo(2);
        config.at("/draw/tags").forEach(tag -> assertThat(rules).as("mọi nhóm có câu đều có luật bốc").containsKey(tag.asText()));
        postAs(ownerA, "a", "/api/admin/courses/" + course + "/publish", Map.of()).andExpect(status().isOk());
    }

    @Test
    void aOneQuestionExamHasNoDrawAtAll() throws Exception {
        Map<String, Object> request = examRequest();
        request.put("perAttempt", 1);
        request.put("bankFactor", 1);
        UUID job = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/exam", request).andExpect(status().isAccepted())).get("id").asText());
        processor.runOnce();
        JsonNode applied = body(postAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job + "/apply", null).andExpect(status().isCreated()).andExpect(jsonPath("$.activities").value(1)));
        getAs(ownerA, "a", "/api/admin/courses/" + course + "/lessons/" + applied.get("lessonId").asText() + "/exam-config").andExpect(jsonPath("$.draw").doesNotExist());
    }

    @Test
    void thePassCountShrinksToWhatTheBankCanActuallyDrawSoTheExamStillPublishes() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        doAnswer(invocation -> {
            if (calls.incrementAndGet() % 2 == 0) {
                throw new AiGatewayException("INVALID_OUTPUT", "câu không hợp lệ");
            }
            return invocation.callRealMethod();
        }).when(gateway).generateActivity(any(), any());
        Map<String, Object> request = examRequest();
        request.put("perAttempt", 4);
        request.put("bankFactor", 1);
        request.put("rules", rules("\"CORRECT_COUNT\"", 4, "AFTER_SUBMIT", 2));
        UUID job = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/exam", request).andExpect(status().isAccepted())).get("id").asText());
        processor.runOnce();
        JsonNode applied = body(postAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job + "/apply", null).andExpect(status().isCreated()).andExpect(jsonPath("$.activities").value(2)));
        getAs(ownerA, "a", "/api/admin/courses/" + course + "/lessons/" + applied.get("lessonId").asText() + "/exam-config").andExpect(jsonPath("$.rules.passCount").value(2));
        postAs(ownerA, "a", "/api/admin/courses/" + course + "/publish", Map.of()).andExpect(status().isOk());
    }

    @Test
    void aBankBiggerThanOneLessonCanHoldIsRefusedBeforeAnyAiCost() throws Exception {
        Map<String, Object> request = examRequest();
        request.put("perAttempt", 30);
        request.put("bankFactor", 2);
        postAs(ownerA, "a", "/api/admin/ai/exam", request).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("EXAM_TOO_LARGE"))
                .andExpect(jsonPath("$.details.max").value(50));
        // Màn tạo đề phải biết cùng trần này để chặn trước khi gửi.
        getAs(ownerA, "a", "/api/admin/ai/status").andExpect(jsonPath("$.examMaxQuestions").value(50));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_studio_jobs", Long.class)).isZero();
    }

    @Test
    void anArchivedCourseAndAFullModuleAreRefusedBeforeAnyAiCost() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '1' WHERE key = 'content.max_lessons_per_module'");
        try {
            postAs(ownerA, "a", "/api/admin/ai/exam", examRequest()).andExpect(status().isAccepted());
            jdbc.update("DELETE FROM ai_studio_jobs");
            postAs(ownerA, "a", "/api/admin/courses/" + course + "/modules/" + module + "/lessons", Map.of("title", "Bài 1", "kind", "STANDARD")).andExpect(status().isCreated());
            postAs(ownerA, "a", "/api/admin/ai/exam", examRequest()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("LESSON_LIMIT"));
        } finally {
            jdbc.update("UPDATE platform_settings SET value = '50' WHERE key = 'content.max_lessons_per_module'");
        }
        jdbc.update("UPDATE courses SET archived_at = now() WHERE id = ?", course);
        postAs(ownerA, "a", "/api/admin/ai/exam", examRequest()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COURSE_ARCHIVED"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_studio_jobs", Long.class)).isZero();
    }

    @Test
    void aTransientAiErrorRetriesTheJobAndKeepsTheQuestionsAlreadyWritten() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        doAnswer(invocation -> {
            if (calls.incrementAndGet() == 3) {
                throw new AiGatewayException("UPSTREAM_ERROR", "tạm lỗi");
            }
            return invocation.callRealMethod();
        }).when(gateway).generateActivity(any(), any());
        UUID job = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/exam", examRequest()).andExpect(status().isAccepted())).get("id").asText());
        processor.runOnce();
        assertThat(jdbc.queryForObject("SELECT status FROM ai_studio_jobs WHERE id = ?", String.class, job)).as("còn câu lỗi tạm nên chờ thử lại").isEqualTo("PENDING");
        jdbc.update("UPDATE ai_studio_jobs SET next_attempt_at = now() WHERE id = ?", job);
        processor.runOnce();
        getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job).andExpect(jsonPath("$.status").value("DONE")).andExpect(jsonPath("$.done").value(10)).andExpect(jsonPath("$.failed").value(0));
        assertThat(calls.get()).as("lượt hai chỉ gọi lại đúng câu lỗi").isEqualTo(11);
    }

    @Test
    void twoDifferentQuestionsWithTheSameTitleAreBothKept() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        doAnswer(invocation -> new AiGateway.GeneratedActivity("MCQ", "Grammar question", null, null, json.readTree(
                "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Câu số " + calls.incrementAndGet() + "?\"}],\"options\":[{\"id\":\"a\",\"text\":\"Đúng\",\"correct\":true},{\"id\":\"b\",\"text\":\"Sai\",\"correct\":false}],\"multiple\":false,\"explanation\":\"x\"}")))
                .when(gateway).generateActivity(any(), any());
        UUID job = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/exam", examRequest()).andExpect(status().isAccepted())).get("id").asText());
        processor.runOnce();
        getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job).andExpect(jsonPath("$.done").value(10)).andExpect(jsonPath("$.failed").value(0));
    }

    @Test
    void theDrawCountsFollowThePlanThenTopUpFromTheGroupsThatHaveQuestionsLeft() {
        ObjectMapper m = new ObjectMapper();
        JsonNode planned = m.valueToTree(Map.of("easy", 2, "medium", 2, "hard", 1));
        assertThat(StudioCourseService.drawCounts(5, Map.of("easy", 3, "medium", 5, "hard", 2), planned)).containsEntry("easy", 2).containsEntry("medium", 2).containsEntry("hard", 1);
        // Nhóm khó không sinh được câu nào: phần thiếu bù cho nhóm vừa rồi dễ, tổng vẫn là 5.
        Map<String, Integer> topped = StudioCourseService.drawCounts(5, Map.of("easy", 3, "medium", 5), planned);
        assertThat(topped.values().stream().mapToInt(Integer::intValue).sum()).isEqualTo(5);
        assertThat(topped).doesNotContainKey("hard");
        // Ít câu hơn số câu mỗi lần thi: lấy hết.
        assertThat(StudioCourseService.drawCounts(5, Map.of("medium", 2), planned)).containsExactlyEntriesOf(Map.of("medium", 2));
        // Nhóm có kế hoạch 0 câu bốc nhưng vẫn có câu: không có mặt (không có luật nên câu bị loại khỏi đề).
        assertThat(StudioCourseService.drawCounts(2, Map.of("easy", 1, "medium", 2, "hard", 1), m.valueToTree(Map.of("easy", 1, "medium", 1, "hard", 0)))).doesNotContainKey("hard");
    }


    @Test
    void aCourseWithChapterTestsGetsACheckpointExamAtTheEndOfEveryChapterBuiltFromTheChapter() throws Exception {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("topic", "Animals");
        request.put("modules", 2);
        request.put("lessonsPerModule", 2);
        request.put("activitiesPerLesson", 1);
        request.put("activityTypes", List.of("MCQ", "FLASHCARD"));
        request.put("sourceText", "Cats like milk. Dogs like bones. Birds can fly. Fish can swim. Horses run. Cows eat grass. ".repeat(60));
        UUID outlineJob = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/course/outline", request).andExpect(status().isAccepted())).get("id").asText());
        processor.runOnce();
        JsonNode outline = body(getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + outlineJob).andExpect(jsonPath("$.status").value("DONE"))).get("outline");
        postAs(ownerA, "a", "/api/admin/ai/course/" + outlineJob + "/generate", Map.of("outline", outline, "chapterExamQuestions", 0)).andExpect(status().isBadRequest());
        JsonNode generating = body(postAs(ownerA, "a", "/api/admin/ai/course/" + outlineJob + "/generate", Map.of("outline", outline, "chapterExamQuestions", 3)).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.total").value(10)));
        UUID job = UUID.fromString(generating.get("id").asText());
        processor.runOnce();
        JsonNode done = body(getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job).andExpect(jsonPath("$.status").value("DONE")).andExpect(jsonPath("$.done").value(10)));
        assertThat(done.at("/structure/modules/0/lessons")).as("bài kiểm tra cuối chương nằm ở cuối chương trong cấu trúc hiển thị").hasSize(3);
        verify(gateway, atLeastOnce()).generateActivity(any(), argThat((AiGateway.ActivityDraftInput input) -> "EXAM".equals(input.lessonKind()) && input.sourceText() != null && input.instructions().contains("Difficulty")));
        UUID created = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job + "/apply", null).andExpect(status().isCreated()).andExpect(jsonPath("$.activities").value(10))).get("courseId").asText());
        JsonNode tree = body(getAs(ownerA, "a", "/api/admin/courses/" + created).andExpect(status().isOk()));
        for (int m = 0; m < 2; m++) {
            JsonNode lessons = tree.at("/modules/" + m + "/lessons");
            assertThat(lessons).hasSize(3);
            assertThat(lessons.get(0).get("kind").asText()).isEqualTo("STANDARD");
            JsonNode exam = lessons.get(2);
            assertThat(exam.get("kind").asText()).isEqualTo("EXAM");
            assertThat(exam.get("title").asText()).startsWith("Chapter check: ");
            assertThat(exam.get("activities")).hasSize(3);
            getAs(ownerA, "a", "/api/admin/courses/" + created + "/lessons/" + exam.get("id").asText() + "/exam-config").andExpect(status().isOk()).andExpect(jsonPath("$.role").value("CHECKPOINT"));
        }
        postAs(ownerA, "a", "/api/admin/courses/" + created + "/publish", Map.of()).andExpect(status().isOk());
    }

    @Test
    void theDifficultyNoteTheMixAndTheSplitAreStable() {
        assertThat(StudioCourseService.mix(null, null, null)).containsExactly(30, 50, 20);
        assertThat(StudioCourseService.split(10, new int[]{30, 50, 20})).containsExactly(3, 5, 2);
        assertThat(StudioCourseService.split(5, new int[]{30, 50, 20})).containsExactly(2, 2, 1);
        assertThat(StudioCourseService.split(1, new int[]{30, 50, 20})).containsExactly(0, 1, 0);
        assertThat(StudioCourseService.split(4, new int[]{0, 0, 100})).containsExactly(0, 0, 4);
        List<String> order = StudioCourseService.interleave(new int[]{3, 5, 2});
        assertThat(order).hasSize(10).containsOnly("easy", "medium", "hard");
        assertThat(order.stream().filter("easy"::equals).count()).isEqualTo(3);
        // Xen kẽ: mười câu đầu không dồn hết một nhóm lên trước.
        assertThat(order.subList(0, 5).stream().distinct().count()).isGreaterThan(1);
        assertThat(CourseJobRunner.difficultyNote("easy")).contains("EASY").contains("self-contained");
        assertThat(CourseJobRunner.difficultyNote("hard")).contains("HARD");
        assertThat(CourseJobRunner.difficultyNote("medium")).contains("MEDIUM");
    }

    // ── Trợ giúp ──────────────────────────────────────────────────────────────

    @Test
    void anExamOfAnEnglishCourseIsInEnglishUnlessTheTeacherChooses() throws Exception {
        for (String[] row : new String[][] {{"LANGUAGE", "auto", "en"}, {"LANGUAGE", "vi", "vi"}, {"SCIENCE", "auto", "vi"}}) {
            jdbc.update("DELETE FROM ai_studio_jobs");
            jdbc.update("UPDATE courses SET subject = ?, teaching_language = 'vi' WHERE id = ?", row[0], course);
            Map<String, Object> request = examRequest();
            request.put("contentLanguage", row[1]);
            postAs(ownerA, "a", "/api/admin/ai/exam", request).andExpect(status().isAccepted());
            assertThat(jdbc.queryForObject("SELECT params->>'contentLanguage' FROM ai_studio_jobs", String.class)).as(String.join(" ", row)).isEqualTo(row[2]);
        }
    }

    @Test
    void aFailedExamQuestionCanBeRetriedAloneWithoutRedoingTheOthers() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        doAnswer(invocation -> {
            if (calls.incrementAndGet() == 1) {
                throw new AiGatewayException("INVALID_OUTPUT", "hỏng");
            }
            return invocation.callRealMethod();
        }).when(gateway).generateActivity(any(), any());
        UUID job = UUID.fromString(body(postAs(ownerA, "a", "/api/admin/ai/exam", examRequest()).andExpect(status().isAccepted())).get("id").asText());
        processor.runOnce();
        getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job).andExpect(jsonPath("$.done").value(9)).andExpect(jsonPath("$.failed").value(1)).andExpect(jsonPath("$.items[0].retryable").value(true));

        postAs(ownerA, "a", "/api/admin/ai/jobs/" + job + "/retry", Map.of()).andExpect(status().isAccepted());
        processor.runOnce();
        getAs(ownerA, "a", "/api/admin/ai/course-jobs/" + job).andExpect(jsonPath("$.status").value("DONE")).andExpect(jsonPath("$.done").value(10)).andExpect(jsonPath("$.failed").value(0));
        assertThat(calls.get()).as("chỉ soạn lại câu lỗi").isEqualTo(11);
    }

    private Map<String, Object> examRequest() {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("courseId", course.toString());
        request.put("moduleId", module.toString());
        request.put("title", "Kiểm tra giữa kỳ");
        request.put("topic", "Animals");
        request.put("perAttempt", 5);
        request.put("bankFactor", 2);
        request.put("activityTypes", List.of("MCQ"));
        request.put("minutes", 20);
        return request;
    }

    private static Map<String, Object> rules(String passMode, Integer passCount, String showAnswers, Integer maxAttempts) {
        Map<String, Object> rules = new LinkedHashMap<>();
        rules.put("passScore", 70);
        rules.put("waitHours", 0);
        rules.put("passMode", passMode.replace("\"", ""));
        if (passCount != null) {
            rules.put("passCount", passCount);
        }
        if (maxAttempts != null) {
            rules.put("maxAttempts", maxAttempts);
        }
        rules.put("shuffleQuestions", true);
        rules.put("shuffleOptions", false);
        rules.put("showAnswers", showAnswers);
        rules.put("scoreCounts", "BEST");
        return rules;
    }

    private ResultActions postAs(Cookie by, String suffix, String path, Object body) throws Exception {
        return send(post(path), by, suffix, body);
    }

    private ResultActions getAs(Cookie by, String suffix, String path) throws Exception {
        return send(get(path), by, suffix, null);
    }

    private ResultActions send(MockHttpServletRequestBuilder request, Cookie by, String suffix, Object body) throws Exception {
        MockHttpServletRequestBuilder withHeaders = request.header("X-Forwarded-Host", "center-" + suffix + ".app.moovpark.com").header("Origin", ORIGIN).cookie(by);
        return mvc.perform(body == null ? withHeaders : withHeaders.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private Cookie member(StaffFixtures fixtures, UUID centerId, String email) throws Exception {
        UUID id = fixtures.createStaff(email, "NONE");
        fixtures.addMember(centerId, id, "OWNER", "ACTIVE");
        return fixtures.login(email);
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private void resetSettings() {
        jdbc.update("UPDATE platform_settings SET value = 'true' WHERE key = 'ai.enabled'");
        jdbc.update("UPDATE platform_settings SET value = '20' WHERE key = 'ai.studio_jobs_per_day'");
        jdbc.update("UPDATE platform_settings SET value = '3' WHERE key = 'ai.studio_course_jobs_per_day'");
        jdbc.update("UPDATE platform_settings SET value = '20' WHERE key = 'ai.studio_source_refunds_per_day'");
        jdbc.update("UPDATE platform_settings SET value = '100' WHERE key = 'ai.studio_course_max_activities'");
        jdbc.update("DELETE FROM ai_studio_jobs");
        jdbc.update("DELETE FROM rate_limits");
    }
}
