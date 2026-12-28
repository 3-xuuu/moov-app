package com.moovpark.moovapp.ai.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.testsupport.StaffFixtures;
import com.moovpark.moovapp.testsupport.TestDb;
import com.moovpark.moovapp.testsupport.TestImages;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Gói nâng hạn mức mua bằng credit (V148): lượt soạn bài bằng AI và dung lượng thư viện. Nằm ở module {@code ai} vì cần chạy worker job thật. */
@SpringBootTest
@AutoConfigureMockMvc
class QuotaPackIT {

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    StudioJobProcessor processor;
    @MockitoSpyBean
    AiGateway gateway;
    final ObjectMapper json = new ObjectMapper();

    UUID centerA;
    UUID centerB;
    Cookie owner;
    Cookie teacher;
    Cookie ownerB;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        resetSettings();
        reset(gateway);
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        fixtures.addMember(centerA, fixtures.createStaff("owner-a@example.com", "NONE"), "OWNER", "ACTIVE");
        fixtures.addMember(centerA, fixtures.createStaff("teacher-a@example.com", "NONE"), "TEACHER", "ACTIVE");
        fixtures.addMember(centerB, fixtures.createStaff("owner-b@example.com", "NONE"), "OWNER", "ACTIVE");
        owner = fixtures.login("owner-a@example.com");
        teacher = fixtures.login("teacher-a@example.com");
        ownerB = fixtures.login("owner-b@example.com");
        jdbc.update("UPDATE centers SET credit_balance = 100");
        String course = body(staff(post("/api/admin/courses"), "a", owner, Map.of("title", "English A1")).andExpect(status().isCreated())).get("id").asText();
        String module = body(staff(post("/api/admin/courses/" + course + "/modules"), "a", owner, Map.of("title", "Unit 1")).andExpect(status().isCreated())).at("/modules/0/id").asText();
        String lesson = body(staff(post("/api/admin/courses/" + course + "/modules/" + module + "/lessons"), "a", owner, Map.of("title", "Animals", "kind", "STANDARD")).andExpect(status().isCreated()))
                .at("/modules/0/lessons/0/id").asText();
        generateBody = new HashMap<>(Map.of("courseId", course, "lessonId", lesson, "types", List.of("MCQ"), "sourceText", "Cats like milk."));
    }

    Map<String, Object> generateBody;

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        resetSettings();
    }

    @Test
    void buyingAnAiPackChargesTheShownPriceOnceAndAddsRunsThatOnlyCountAfterTheFreeOnes() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '1' WHERE key = 'ai.studio_jobs_per_day'");
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'quota.ai_pack_lesson_runs'");
        UUID request = UUID.randomUUID();
        JsonNode bought = body(buy("a", owner, request, "AI", 1, 10).andExpect(status().isOk()));
        assertThat(bought.at("/lessonRuns/extra").asInt()).isEqualTo(2);
        assertThat(bought.at("/courseRuns/extra").asInt()).isEqualTo(10);
        buy("a", owner, request, "AI", 1, 10).andExpect(status().isOk()).andExpect(jsonPath("$.lessonRuns.extra").value(2));
        buy("a", owner, request, "AI", 2, 20).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
        assertThat(balance(centerA)).as("gửi lại không trừ lần hai").isEqualTo(90);

        run();
        assertThat(extraLesson()).as("lượt đầu là lượt miễn phí").isEqualTo(2);
        run();
        assertThat(extraLesson()).isEqualTo(1);
        run();
        assertThat(extraLesson()).isZero();
        generate().andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("AI_QUOTA_EXCEEDED"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_studio_jobs", Integer.class)).isEqualTo(3);
        // Bộ đếm miễn phí không bị lượt mua thêm đẩy vượt trần.
        staff(get("/api/admin/quotas"), "a", owner, null).andExpect(jsonPath("$.lessonRuns.usedToday").value(1)).andExpect(jsonPath("$.lessonRuns.freePerDay").value(1));
        assertThat(jdbc.queryForObject("SELECT max(hits) FROM rate_limits WHERE limit_key LIKE 'ai-studio-month:%'", Integer.class)).isEqualTo(1);

        staff(get("/api/admin/wallet/ledger?type=AI_PACK"), "a", owner, null).andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].delta").value(-10)).andExpect(jsonPath("$.items[0].quantity").value(1)).andExpect(jsonPath("$.items[0].actorName").isNotEmpty());
    }

    @Test
    void anExtraRunComesBackWhenTheJobFailsButNotWhenTheCenterStopsIt() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '1' WHERE key = 'ai.studio_jobs_per_day'");
        buy("a", owner, UUID.randomUUID(), "AI", 1, 10).andExpect(status().isOk());
        run();
        doThrow(new AiGatewayException("INVALID_REQUEST", "hỏng")).when(gateway).generateActivity(any(), any());
        run();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_studio_jobs WHERE status = 'FAILED'", Integer.class)).isEqualTo(1);
        assertThat(extraLesson()).isEqualTo(99);
        processor.runOnce();
        processor.runOnce();
        assertThat(extraLesson()).as("trả đúng một lần").isEqualTo(100);

        String job = body(generate().andExpect(status().isAccepted())).get("id").asText();
        jdbc.update("UPDATE ai_studio_jobs SET status = 'FAILED', error_code = 'CANCELLED', attempts = 1, source_text = NULL, finished_at = now() WHERE id = ?", UUID.fromString(job));
        processor.runOnce();
        assertThat(extraLesson()).as("tự bấm Dừng khi đang chạy thì không trả").isEqualTo(99);
        String waiting = body(generate().andExpect(status().isAccepted())).get("id").asText();
        assertThat(extraLesson()).isEqualTo(98);
        staff(post("/api/admin/ai/jobs/" + waiting + "/cancel"), "a", owner, null).andExpect(status().is2xxSuccessful());
        processor.runOnce();
        assertThat(extraLesson()).as("dừng lúc AI chưa chạy thì trả").isEqualTo(99);
    }

    @Test
    void aRequestThatNeverBecomesAJobDoesNotUseAnExtraRun() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '1' WHERE key = 'ai.studio_jobs_per_day'");
        jdbc.update("UPDATE platform_settings SET value = '1' WHERE key = 'ai.studio_source_refunds_per_day'");
        buy("a", owner, UUID.randomUUID(), "AI", 1, 10).andExpect(status().isOk());
        run();
        generateBody.remove("sourceText");
        generateBody.put("sourceUrl", "http://127.0.0.1/x");
        generate().andExpect(status().is4xxClientError());
        assertThat(extraLesson()).as("nguồn hỏng: chưa có job nên chưa trừ").isEqualTo(100);
        generate().andExpect(status().is4xxClientError());
        assertThat(extraLesson()).as("quá trần trả lại: nguồn hỏng vẫn tính một lượt").isEqualTo(99);
    }

    @Test
    void storagePacksAddUpUntilTheyExpireAndTheFilesStay() throws Exception {
        byte[] png = Arrays.copyOf(TestImages.png(8, 8), 600);
        jdbc.update("UPDATE platform_settings SET value = '1000' WHERE key = 'storage.quota_bytes'");
        jdbc.update("UPDATE platform_settings SET value = '1000' WHERE key = 'quota.storage_pack_bytes'");
        upload("a", owner, png).andExpect(status().isCreated());
        upload("a", owner, png).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QUOTA_EXCEEDED"));

        JsonNode view = body(buy("a", owner, UUID.randomUUID(), "STORAGE", 2, 40).andExpect(status().isOk()));
        assertThat(view.at("/storage/extraBytes").asLong()).isEqualTo(2000);
        assertThat(view.at("/storage/active").size()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT expires_at BETWEEN now() + interval '364 days' AND now() + interval '367 days' FROM quota_purchases", Boolean.class)).isTrue();
        upload("a", owner, png).andExpect(status().isCreated());
        staff(get("/api/admin/media/usage"), "a", teacher, null).andExpect(status().isOk()).andExpect(jsonPath("$.quotaBytes").value(3000)).andExpect(jsonPath("$.usedBytes").value(1200));
        assertThat(balance(centerA)).isEqualTo(60);

        jdbc.update("UPDATE quota_purchases SET expires_at = now() - interval '1 second'");
        upload("a", owner, png).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QUOTA_EXCEEDED"));
        staff(get("/api/admin/media/usage"), "a", owner, null).andExpect(jsonPath("$.quotaBytes").value(1000)).andExpect(jsonPath("$.usedBytes").value(1200));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM media_assets", Integer.class)).as("hết hạn không mất file").isEqualTo(2);
        staff(get("/api/admin/quotas"), "a", owner, null).andExpect(jsonPath("$.storage.active.length()").value(0));
    }

    @Test
    void onlyTheOwnerOfAnActiveCenterCanBuyAndNothingIsSoldAtAnotherPriceOrWithoutCredit() throws Exception {
        staff(get("/api/admin/quotas"), "a", teacher, null).andExpect(status().isForbidden());
        buy("a", teacher, UUID.randomUUID(), "AI", 1, 10).andExpect(status().isForbidden());
        buy("a", ownerB, UUID.randomUUID(), "AI", 1, 10).andExpect(status().is4xxClientError());
        buy("a", owner, UUID.randomUUID(), "AI", 1, 8).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QUOTA_PRICE_CHANGED"));
        buy("a", owner, UUID.randomUUID(), "AI", 21, 210).andExpect(status().isBadRequest());
        buy("a", owner, UUID.randomUUID(), "AI", 0, 10).andExpect(status().isBadRequest());
        buy("a", owner, UUID.randomUUID(), "GOLD", 1, 5).andExpect(status().isBadRequest());
        jdbc.update("UPDATE centers SET credit_balance = 4 WHERE id = ?", centerA);
        buy("a", owner, UUID.randomUUID(), "AI", 1, 10).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INSUFFICIENT_CREDIT"));
        jdbc.update("UPDATE centers SET credit_balance = 50, status = 'SUSPENDED' WHERE id = ?", centerA);
        buy("a", owner, UUID.randomUUID(), "STORAGE", 1, 20).andExpect(status().is4xxClientError());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM quota_purchases", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM credit_ledger", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM quota_ai_balances", Integer.class)).isZero();
        assertThat(balance(centerB)).isEqualTo(100);
    }

    @Test
    void theSameRequestSentTwiceAtOnceIsChargedOnce() throws Exception {
        UUID request = UUID.randomUUID();
        try (var pool = Executors.newFixedThreadPool(2)) {
            Callable<Integer> call = () -> buy("a", owner, request, "STORAGE", 3, 60).andReturn().getResponse().getStatus();
            for (var result : pool.invokeAll(List.of(call, call))) {
                assertThat(result.get()).isEqualTo(200);
            }
        }
        assertThat(balance(centerA)).isEqualTo(40);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM quota_purchases", Integer.class)).isEqualTo(1);
    }

    @Test
    void aWritingPackCostsOneCodeAddsItsRunsOnceAndOnlyTheOwnerCanBuyIt() throws Exception {
        staff(get("/api/admin/quotas"), "a", owner, null).andExpect(jsonPath("$.writingRuns").value(0)).andExpect(jsonPath("$.writingPack.credits").value(1))
                .andExpect(jsonPath("$.writingPack.runs").value(45)).andExpect(jsonPath("$.writingPack.gradeRuns.ielts").value(3))
                .andExpect(jsonPath("$.writingPack.gradeRuns.cambridge").value(2)).andExpect(jsonPath("$.writingPack.gradeRuns.toeic").value(1));
        buy("a", teacher, UUID.randomUUID(), "WRITING", 1, 1).andExpect(status().isForbidden());
        buy("a", owner, UUID.randomUUID(), "WRITING", 2, 1).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QUOTA_PRICE_CHANGED"));

        UUID request = UUID.randomUUID();
        buy("a", owner, request, "WRITING", 2, 2).andExpect(status().isOk()).andExpect(jsonPath("$.writingRuns").value(90));
        buy("a", owner, request, "WRITING", 2, 2).andExpect(status().isOk()).andExpect(jsonPath("$.writingRuns").value(90));
        buy("a", owner, request, "AI", 2, 20).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
        assertThat(balance(centerA)).isEqualTo(98);
        assertThat(jdbc.queryForObject("SELECT writing_runs FROM quota_purchases", Integer.class)).isEqualTo(90);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'quota.buy_pack'", Integer.class)).isEqualTo(1);
        staff(get("/api/admin/quotas"), "b", ownerB, null).andExpect(jsonPath("$.writingRuns").value(0));
        // Gói chấm viết không đụng tới lượt soạn bài, và đi chung loại dòng sổ với gói lượt AI.
        staff(get("/api/admin/quotas"), "a", owner, null).andExpect(jsonPath("$.lessonRuns.extra").value(0)).andExpect(jsonPath("$.courseRuns.extra").value(0));
        staff(get("/api/admin/wallet/ledger?type=AI_PACK"), "a", owner, null).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].delta").value(-2)).andExpect(jsonPath("$.items[0].quantity").value(2));
    }

    /** Chủ dự án chốt: tiền AI dưới 10% tiền thu. Đổi giá gói hay số lượt mặc định mà phá mốc này thì test đỏ. */
    @Test
    void withTheDefaultsTheAiCostOfOneGradeStaysUnderTenPercentOfWhatItsRunsSoldFor() {
        double vndPerRun = (double) setting("topup.vnd_per_credit") * setting("quota.writing_pack_credits") / setting("quota.writing_pack_runs");
        // Vốn tối đa một lần chấm (đồng), đo ở ai-service.
        Map.of("ielts", 150, "cambridge", 87, "toeic", 50).forEach((system, cost) ->
                assertThat((double) cost).as(system).isLessThanOrEqualTo(0.1 * vndPerRun * setting("ai.writing_grade_runs_" + system)));
    }

    private int setting(String key) {
        return jdbc.queryForObject("SELECT value::text::int FROM platform_settings WHERE key = ?", Integer.class, key);
    }

    private void run() throws Exception {
        generate().andExpect(status().isAccepted());
        assertThat(processor.runOnce()).isTrue();
    }

    private ResultActions generate() throws Exception {
        return staff(post("/api/admin/ai/generate"), "a", owner, generateBody);
    }

    private ResultActions buy(String suffix, Cookie by, UUID request, String kind, int quantity, int credits) throws Exception {
        return staff(post("/api/admin/quotas/purchases"), suffix, by, Map.of("requestId", request, "kind", kind, "quantity", quantity, "credits", credits));
    }

    private ResultActions upload(String suffix, Cookie by, byte[] content) throws Exception {
        return mvc.perform(multipart("/api/admin/media").file(new MockMultipartFile("file", "a.png", "image/png", content)).header("X-Forwarded-Host", host(suffix))
                .header("Origin", StaffFixtures.ORIGIN).cookie(by));
    }

    private int extraLesson() {
        return jdbc.queryForObject("SELECT lesson_runs FROM quota_ai_balances WHERE center_id = ?", Integer.class, centerA);
    }

    private int balance(UUID center) {
        return jdbc.queryForObject("SELECT credit_balance FROM centers WHERE id = ?", Integer.class, center);
    }

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private ResultActions staff(MockHttpServletRequestBuilder request, String suffix, Cookie by, Object body) throws Exception {
        MockHttpServletRequestBuilder built = request.header("X-Forwarded-Host", host(suffix)).header("Origin", StaffFixtures.ORIGIN).cookie(by);
        return mvc.perform(body == null ? built : built.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private void resetSettings() {
        jdbc.update("UPDATE platform_settings SET value = 'true' WHERE key = 'ai.enabled'");
        jdbc.update("UPDATE platform_settings SET value = '20' WHERE key IN ('ai.studio_jobs_per_day', 'ai.studio_source_refunds_per_day')");
        jdbc.update("UPDATE platform_settings SET value = '524288000' WHERE key = 'storage.quota_bytes'");
        jdbc.update("UPDATE platform_settings SET value = '1073741824' WHERE key = 'quota.storage_pack_bytes'");
        jdbc.update("UPDATE platform_settings SET value = '100' WHERE key = 'quota.ai_pack_lesson_runs'");
        jdbc.update("DELETE FROM rate_limits");
    }
}
