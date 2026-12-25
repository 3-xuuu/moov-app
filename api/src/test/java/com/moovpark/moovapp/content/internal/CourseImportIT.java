package com.moovpark.moovapp.content.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Endpoint nhập khoá do AI dựng (lát I5): quyền, dryRun gom mọi lỗi, nhập thật tạo khoá NHÁP MỚI, idempotent theo draftId (kể cả gọi song song), media chưa có thì 409,
 * trung tâm A không đụng được trung tâm B, hạn mức, audit không chứa nội dung.
 */
@SpringBootTest
@AutoConfigureMockMvc
class CourseImportIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    static final ObjectMapper JSON = new ObjectMapper();

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @org.springframework.test.context.bean.override.mockito.MockitoBean
    AiMediaSource ai;

    UUID centerA;
    UUID centerB;
    Cookie teacherA;
    Cookie teacherB;
    UUID staffA;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        staffA = fixtures.createStaff("teacher-a@example.com", "NONE");
        fixtures.addMember(centerA, staffA, "TEACHER", "ACTIVE");
        teacherA = fixtures.login("teacher-a@example.com");
        UUID b = fixtures.createStaff("teacher-b@example.com", "NONE");
        fixtures.addMember(centerB, b, "TEACHER", "ACTIVE");
        teacherB = fixtures.login("teacher-b@example.com");
        jdbc.update("DELETE FROM rate_limits");
        // Hai media của bản nháp mẫu đã được kéo về thư viện của trung tâm A (lát I3 làm việc này).
        media(centerA, ImportValidatorIT.SHA_A, "vi", "IMAGE", "image/png");
        media(centerA, ImportValidatorIT.SHA_B, null, "PROJECT", "application/x.scratch.sb3");
    }

    /** render_spec của hai media mẫu: dòng có sẵn phải KHỚP bản nháp (khác là xung đột), nên test khai đúng như {@link ImportValidatorIT#VALID}. */
    private static String specOf(String sha) {
        return sha.equals(ImportValidatorIT.SHA_A) ? "{\"type\":\"blocks_dsl\"}" : "{\"type\":\"stage_spec\"}";
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM rate_limits");
        jdbc.update("UPDATE platform_settings SET value = '20' WHERE key = 'content.imports_per_hour'");
        TestDb.resetStaffAndCenters(jdbc);
    }

    @Test
    void fromAiPullsTheDraftByIdImportsItAndReplaysWithoutPullingAgain() throws Exception {
        org.mockito.Mockito.when(ai.available()).thenReturn(true);
        org.mockito.Mockito.when(ai.fetchDraft(org.mockito.ArgumentMatchers.eq("cb_1"), org.mockito.ArgumentMatchers.eq(1), org.mockito.ArgumentMatchers.anyLong()))
                .thenReturn(withTarget(centerA).getBytes(java.nio.charset.StandardCharsets.UTF_8));

        call("/api/admin/course-imports/from-ai?dryRun=true", teacherA, "a", "{\"draftId\":\"cb_1:v1\"}").andExpect(status().isOk()).andExpect(jsonPath("$.ok").value(true));
        assertThat(count("courses", centerA)).isZero();
        call("/api/admin/course-imports/from-ai", teacherA, "a", "{\"draftId\":\"cb_1:v1\"}").andExpect(status().isCreated()).andExpect(jsonPath("$.counts.activities").value(10));
        call("/api/admin/course-imports/from-ai", teacherA, "a", "{\"draftId\":\"cb_1:v1\"}").andExpect(status().isOk()).andExpect(jsonPath("$.created").value(false));
        // 2 lần kéo: dryRun và nhập thật; lần gọi lại không kéo.
        org.mockito.Mockito.verify(ai, org.mockito.Mockito.times(2)).fetchDraft(org.mockito.ArgumentMatchers.eq("cb_1"), org.mockito.ArgumentMatchers.eq(1), org.mockito.ArgumentMatchers.anyLong());
        call("/api/admin/course-imports/from-ai", teacherA, "a", "{}").andExpect(status().isBadRequest());
        call("/api/admin/course-imports/from-ai", teacherA, "a", "{\"draftId\":\"..\"}").andExpect(status().isBadRequest());
        call("/api/admin/course-imports/from-ai", teacherB, "a", "{\"draftId\":\"cb_1:v1\"}").andExpect(status().isForbidden());
    }

    @Test
    void fromAiRefusesADraftBuiltForAnotherCenterAsIfItDidNotExist() throws Exception {
        org.mockito.Mockito.when(ai.available()).thenReturn(true);
        org.mockito.Mockito.when(ai.fetchDraft(org.mockito.ArgumentMatchers.eq("cb_1"), org.mockito.ArgumentMatchers.eq(1), org.mockito.ArgumentMatchers.anyLong()))
                .thenReturn(withTarget(centerB).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        call("/api/admin/course-imports/from-ai", teacherA, "a", "{\"draftId\":\"cb_1:v1\"}").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("DRAFT_NOT_FOUND"));

        // Không ghi trung tâm đích: cũng không nhận (bản kéo bằng mã bắt buộc phải có).
        org.mockito.Mockito.when(ai.fetchDraft(org.mockito.ArgumentMatchers.eq("cb_1"), org.mockito.ArgumentMatchers.eq(1), org.mockito.ArgumentMatchers.anyLong()))
                .thenReturn(ImportValidatorIT.VALID.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        call("/api/admin/course-imports/from-ai", teacherA, "a", "{\"draftId\":\"cb_1:v1\"}").andExpect(status().isNotFound());
        assertThat(count("courses", centerA)).isZero();

        // Thân gửi thẳng mà mang trung tâm đích khác thì là lỗi bản nháp.
        call("/api/admin/course-imports?dryRun=true", teacherA, "a", withTarget(centerB)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.details.errors[0].code").value("TARGET_CENTER_MISMATCH"));
        call("/api/admin/course-imports?dryRun=true", teacherA, "a", withTarget(centerA)).andExpect(status().isOk());
    }

    @Test
    void retriesOfTheSameDraftIdSpendOnlyOneImportOfTheHourlyLimit() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '1' WHERE key = 'content.imports_per_hour'");
        // Hai lần thất bại (bản lỗi) CÙNG draftId chỉ tính một lượt; draftId khác là lượt thứ hai và bị chặn.
        ObjectNode bad = (ObjectNode) JSON.readTree(ImportValidatorIT.VALID);
        bad.put("subject", "NOPE");
        call("/api/admin/course-imports", teacherA, "a", bad.toString()).andExpect(status().isBadRequest());
        call("/api/admin/course-imports", teacherA, "a", bad.toString()).andExpect(status().isBadRequest());
        call("/api/admin/course-imports", teacherA, "a", bad.toString()).andExpect(status().isBadRequest());
        bad.put("draftId", "cb_2:v1");
        call("/api/admin/course-imports", teacherA, "a", bad.toString()).andExpect(status().isTooManyRequests());
    }

    @Test
    void onlyAMemberOfTheCenterCanImport() throws Exception {
        mvc.perform(post("/api/admin/course-imports").header("X-Forwarded-Host", "center-a.app.moovpark.com").header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON)
                .content(ImportValidatorIT.VALID)).andExpect(status().isUnauthorized());
        // Giáo viên của B gọi bằng host của A: không phải thành viên.
        call("/api/admin/course-imports", teacherB, "a", ImportValidatorIT.VALID).andExpect(status().isForbidden());
        assertThat(count("courses", centerA)).isZero();
    }

    @Test
    void importingCreatesANewDraftCourseAndReplayingReturnsTheSameOne() throws Exception {
        MvcResult first = call("/api/admin/course-imports", teacherA, "a", ImportValidatorIT.VALID).andExpect(status().isCreated())
                .andExpect(jsonPath("$.created").value(true)).andExpect(jsonPath("$.counts.modules").value(2)).andExpect(jsonPath("$.counts.lessons").value(5))
                .andExpect(jsonPath("$.counts.activities").value(10)).andReturn();
        UUID courseId = UUID.fromString(JSON.readTree(first.getResponse().getContentAsString()).get("courseId").asText());

        assertThat(jdbc.queryForObject("SELECT published_at IS NULL FROM courses WHERE id = ?", Boolean.class, courseId)).as("luôn là bản nháp").isTrue();
        assertThat(jdbc.queryForObject("SELECT center_id FROM courses WHERE id = ?", UUID.class, courseId)).isEqualTo(centerA);
        assertThat(jdbc.queryForObject("SELECT created_by FROM courses WHERE id = ?", UUID.class, courseId)).isEqualTo(staffA);
        assertThat(jdbc.queryForObject("SELECT sale_countries::text FROM courses WHERE id = ?", String.class, courseId)).as("nước mặc định").isEqualTo("{VN}");

        // Gọi lại cùng draftId (kể cả khi thân đã khác): đúng khoá cũ, không tạo thêm.
        ObjectNode changed = (ObjectNode) JSON.readTree(ImportValidatorIT.VALID);
        changed.put("title", "Tên khác hẳn");
        call("/api/admin/course-imports", teacherA, "a", changed.toString()).andExpect(status().isOk())
                .andExpect(jsonPath("$.created").value(false)).andExpect(jsonPath("$.courseId").value(courseId.toString()))
                .andExpect(jsonPath("$.counts.modules").value(2)).andExpect(jsonPath("$.counts.lessons").value(5)).andExpect(jsonPath("$.counts.activities").value(10))
                .andExpect(jsonPath("$.counts.media").value(2));
        assertThat(count("courses", centerA)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT title FROM courses WHERE id = ?", String.class, courseId)).isEqualTo("Scratch 3.0");

        // Audit: chỉ draftId và số đếm, không có nội dung bài.
        String payload = jdbc.queryForObject("SELECT payload::text FROM audit_log WHERE action = 'content.course_import' AND target_id = ?", String.class, courseId.toString());
        assertThat(payload).contains("cb_1:v1").doesNotContain("Scratch").doesNotContain("Hi");

        // draftId mới (":v2") là một khoá nháp MỚI, không ghi đè khoá cũ.
        ObjectNode v2 = (ObjectNode) JSON.readTree(ImportValidatorIT.VALID);
        v2.put("draftId", "cb_1:v2");
        call("/api/admin/course-imports", teacherA, "a", v2.toString()).andExpect(status().isCreated()).andExpect(jsonPath("$.courseId").value(org.hamcrest.Matchers.not(courseId.toString())));
        assertThat(count("courses", centerA)).isEqualTo(2);
    }

    @Test
    void theSameDraftIdAtAnotherCenterIsAnIndependentImport() throws Exception {
        call("/api/admin/course-imports", teacherA, "a", ImportValidatorIT.VALID).andExpect(status().isCreated());
        // Trung tâm B chưa có media (thư viện của A không dùng chung): bị từ chối, và KHÔNG thấy khoá của A.
        call("/api/admin/course-imports", teacherB, "b", ImportValidatorIT.VALID).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("MEDIA_NOT_READY"))
                .andExpect(jsonPath("$.details.media.length()").value(2));
        assertThat(count("courses", centerB)).isZero();

        media(centerB, ImportValidatorIT.SHA_A, "vi", "IMAGE", "image/png");
        media(centerB, ImportValidatorIT.SHA_B, null, "PROJECT", "application/x.scratch.sb3");
        call("/api/admin/course-imports", teacherB, "b", ImportValidatorIT.VALID).andExpect(status().isCreated()).andExpect(jsonPath("$.created").value(true));
        assertThat(count("courses", centerB)).isEqualTo(1);
        assertThat(count("courses", centerA)).isEqualTo(1);
        // Ảnh của khoá B trỏ tới media của B, không phải của A.
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM activity_media am JOIN activities a ON a.id = am.activity_id JOIN media_assets m ON m.id = am.media_id
                 WHERE a.center_id = ? AND m.center_id <> a.center_id""", Integer.class, centerB)).isZero();
    }

    @Test
    void dryRunGathersEveryErrorByPathAndWritesNothing() throws Exception {
        ObjectNode bad = (ObjectNode) JSON.readTree(ImportValidatorIT.VALID);
        bad.put("subject", "NOPE");
        ((ObjectNode) bad.at("/modules/0/lessons/0")).put("title", "");
        ((ObjectNode) bad.at("/modules/0/lessons/0/activities/0")).put("type", "UNKNOWN_TYPE");
        MvcResult res = call("/api/admin/course-imports?dryRun=true", teacherA, "a", bad.toString()).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("DRAFT_INVALID")).andReturn();
        JsonNode errors = JSON.readTree(res.getResponse().getContentAsString()).at("/details/errors");
        assertThat(errors.size()).isGreaterThanOrEqualTo(3);
        assertThat(errors.findValuesAsText("path")).anyMatch(p -> p.equals("subject")).anyMatch(p -> p.startsWith("modules[0].lessons[0]"));
        assertThat(count("courses", centerA)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM course_imports", Integer.class)).isZero();

        // Bản đủ: ok, đếm, và báo media thiếu thay vì từ chối.
        call("/api/admin/course-imports?dryRun=true", teacherA, "a", ImportValidatorIT.VALID).andExpect(status().isOk()).andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.counts.activities").value(10)).andExpect(jsonPath("$.mediaMissing.length()").value(0));
        call("/api/admin/course-imports?dryRun=true", teacherB, "b", ImportValidatorIT.VALID).andExpect(status().isOk()).andExpect(jsonPath("$.mediaMissing.length()").value(2));
        assertThat(count("courses", centerA)).isZero();
    }

    @Test
    void aBodyThatIsNotAnObjectGetsADraftErrorNotAServerError() throws Exception {
        call("/api/admin/course-imports", teacherA, "a", "[1,2]").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("DRAFT_INVALID"));
        call("/api/admin/course-imports?dryRun=true", teacherA, "a", "\"x\"").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("DRAFT_INVALID"));
    }

    @Test
    void aBuildFailureLeavesNoCourseAndNoImportRowSoTheSameDraftIdCanBeRetried() throws Exception {
        jdbc.update("UPDATE centers SET status = 'SUSPENDED' WHERE id = ?", centerA);
        call("/api/admin/course-imports", teacherA, "a", ImportValidatorIT.VALID).andExpect(status().is4xxClientError());
        assertThat(count("courses", centerA)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM course_imports", Integer.class)).isZero();
        jdbc.update("UPDATE centers SET status = 'ACTIVE' WHERE id = ?", centerA);
        call("/api/admin/course-imports", teacherA, "a", ImportValidatorIT.VALID).andExpect(status().isCreated());
    }

    @Test
    void twoParallelCallsWithTheSameDraftIdCreateOneCourse() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Integer> call = () -> call("/api/admin/course-imports", teacherA, "a", ImportValidatorIT.VALID).andReturn().getResponse().getStatus();
            Future<Integer> a = pool.submit(call);
            Future<Integer> b = pool.submit(call);
            assertThat(java.util.List.of(a.get(), b.get())).containsExactlyInAnyOrder(201, 200);
        } finally {
            pool.shutdownNow();
        }
        assertThat(count("courses", centerA)).isEqualTo(1);
    }

    @Test
    void replayingADraftIdDoesNotSpendAnImportFromTheHourlyLimit() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '1' WHERE key = 'content.imports_per_hour'");
        call("/api/admin/course-imports", teacherA, "a", ImportValidatorIT.VALID).andExpect(status().isCreated());
        for (int i = 0; i < 5; i++) {
            call("/api/admin/course-imports", teacherA, "a", ImportValidatorIT.VALID).andExpect(status().isOk()).andExpect(jsonPath("$.created").value(false));
        }
        // Lượt thật duy nhất của giờ này đã dùng: draftId MỚI mới bị chặn.
        ObjectNode v2 = (ObjectNode) JSON.readTree(ImportValidatorIT.VALID);
        v2.put("draftId", "cb_1:v2");
        call("/api/admin/course-imports", teacherA, "a", v2.toString()).andExpect(status().isTooManyRequests());
    }

    @Test
    void dryRunRefusesASuspendedCenterLikeTheRealImport() throws Exception {
        jdbc.update("UPDATE centers SET status = 'SUSPENDED' WHERE id = ?", centerA);
        call("/api/admin/course-imports?dryRun=true", teacherA, "a", ImportValidatorIT.VALID).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CENTER_NOT_EDITABLE"));
    }

    @Test
    void importsAndDryRunsAreRateLimitedPerCenter() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'content.imports_per_hour'");
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'content.import_checks_per_hour'");
        try {
            call("/api/admin/course-imports?dryRun=true", teacherA, "a", ImportValidatorIT.VALID).andExpect(status().isOk());
            call("/api/admin/course-imports?dryRun=true", teacherA, "a", ImportValidatorIT.VALID).andExpect(status().isOk());
            call("/api/admin/course-imports?dryRun=true", teacherA, "a", ImportValidatorIT.VALID).andExpect(status().isTooManyRequests());
            // Bản nháp LỖI vẫn tốn lượt (bộ đếm không bị rollback theo): gửi bản xấu liên tục cũng bị chặn.
            call("/api/admin/course-imports", teacherA, "a", "[]").andExpect(status().isBadRequest());
            call("/api/admin/course-imports", teacherA, "a", "[]").andExpect(status().isBadRequest());
            call("/api/admin/course-imports", teacherA, "a", "[]").andExpect(status().isTooManyRequests());
            jdbc.update("DELETE FROM rate_limits WHERE limit_key LIKE 'course-import:%'");
            // Hai bộ đếm riêng: kiểm thử hết lượt không chặn nhập thật.
            call("/api/admin/course-imports", teacherA, "a", ImportValidatorIT.VALID).andExpect(status().isCreated());
        } finally {
            jdbc.update("UPDATE platform_settings SET value = '120' WHERE key = 'content.import_checks_per_hour'");
        }
    }

    @Test
    void theOptionalPracticeSetOfALessonIsImportedAndABadOneIsReportedByPath() throws Exception {
        ObjectNode draft = (ObjectNode) JSON.readTree(ImportValidatorIT.VALID);
        ObjectNode lesson = (ObjectNode) draft.at("/modules/0/lessons/0");
        lesson.putObject("practiceSet").put("skill", "WRITING").put("system", "IELTS");
        call("/api/admin/course-imports?dryRun=true", teacherA, "a", draft.toString()).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("DRAFT_INVALID"))
                .andExpect(jsonPath("$.details.errors[0].code").value("PRACTICE_SET_INVALID")).andExpect(jsonPath("$.details.errors[0].path").value("modules[0].lessons[0].practiceSet"));
        lesson.putObject("practiceSet").put("skill", "WRITING").put("system", "KET");
        call("/api/admin/course-imports", teacherA, "a", draft.toString()).andExpect(status().isCreated());
        assertThat(jdbc.queryForList("SELECT practice_set ->> 'system' FROM lessons WHERE center_id = ? AND practice_set IS NOT NULL", String.class, centerA)).containsExactly("KET");
    }

    // ── Dựng dữ liệu ─────────────────────────────────────────────────────────

    private org.springframework.test.web.servlet.ResultActions call(String url, Cookie by, String suffix, String body) throws Exception {
        return mvc.perform(post(url).header("X-Forwarded-Host", "center-" + suffix + ".app.moovpark.com").header("Origin", ORIGIN).cookie(by)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    /** Bản nháp mẫu mang {@code targetCenterId} (ai-service ghi lúc dựng). */
    private static String withTarget(UUID center) throws Exception {
        ObjectNode d = (ObjectNode) JSON.readTree(ImportValidatorIT.VALID);
        d.put("targetCenterId", center.toString());
        return d.toString();
    }

    private int count(String table, UUID center) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table + " WHERE center_id = ?", Integer.class, center);
    }

    private void media(UUID center, String sha, String locale, String kind, String contentType) {
        jdbc.update("""
                INSERT INTO media_assets (id, center_id, kind, content_type, size_bytes, original_name, storage_key, source, source_ref, locale, render_spec, created_by)
                VALUES (gen_random_uuid(), ?, ?, ?, 10, 'x', ?, 'AI', ?, ?, CAST(? AS jsonb), ?)""", center, kind, contentType, "k-" + UUID.randomUUID(), sha, locale, specOf(sha), staffA);
    }
}
