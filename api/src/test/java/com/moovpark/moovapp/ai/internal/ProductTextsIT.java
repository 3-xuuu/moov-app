package com.moovpark.moovapp.ai.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.quota.AiRunKind;
import com.moovpark.moovapp.quota.CenterQuotas;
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
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Nút "Dịch bằng AI" ở form gói: dịch tên và mô tả sang các tiếng còn lại, bỏ ô hỏng hay y như gốc, tính một lượt soạn lẻ và trả lại khi không dịch được gì. Cổng AI là {@code FakeAiGateway} bọc spy để ép lỗi.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ProductTextsIT {

    private static final String NAME = "Gói Tiếng Anh A1";
    private static final String DESCRIPTION = "Học trong sáu tháng";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    CenterQuotas quotas;
    @MockitoSpyBean
    AiGateway gateway;
    final ObjectMapper json = new ObjectMapper();

    UUID centerA;
    Cookie owner;
    Cookie teacher;
    Cookie outsider;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        resetSettings();
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        UUID centerB = fixtures.createCenter("center-b");
        owner = member(fixtures, centerA, "owner-a@example.com", "OWNER");
        teacher = member(fixtures, centerA, "teacher-a@example.com", "TEACHER");
        outsider = member(fixtures, centerB, "owner-b@example.com", "OWNER");
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        resetSettings();
    }

    @Test
    void aVietnamesePackageIsTranslatedIntoTheFiveOtherLanguagesForOneLessonRun() throws Exception {
        JsonNode answer = body(translate(owner, "  " + NAME + "  ", DESCRIPTION).andExpect(status().isOk()));
        JsonNode texts = answer.get("texts");

        // Không bao giờ có bản "vi": câu AI viết lại sẽ che chữ của chính chủ trung tâm.
        verify(gateway, never()).translateTexts(any(), eq("vi"), any());
        assertThat(texts.has("vi")).isFalse();
        assertThat(texts.size()).isEqualTo(5);
        assertThat(answer.get("failed").size()).isZero();
        for (String language : List.of("en", "zh", "fr", "es", "id")) {
            assertThat(texts.at("/" + language + "/name").asText()).isEqualTo("[" + language + "] " + NAME);
            assertThat(texts.at("/" + language + "/description").asText()).isEqualTo("[" + language + "] " + DESCRIPTION);
        }
        assertThat(used()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'ai.product_texts_translate'", Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE payload::text LIKE '%Tiếng Anh%'", Long.class)).isZero();
    }

    @Test
    void aMissingDescriptionIsNotSent() throws Exception {
        JsonNode texts = body(translate(owner, NAME, null).andExpect(status().isOk())).get("texts");

        assertThat(texts.at("/fr/name").asText()).isEqualTo("[fr] " + NAME);
        assertThat(texts.at("/fr/description").asText("")).isEmpty();
    }

    @Test
    void fieldsThatComeBackUnchangedBlankOrTooLongAreDropped() throws Exception {
        answer("en", "GÓI  tiếng Anh A1.", "Six months of study");
        answer("fr", "   ", "Six mois");
        answer("es", "x".repeat(121), "y".repeat(501));
        answer("zh", "x".repeat(120), DESCRIPTION);

        JsonNode answer = body(translate(owner, NAME, DESCRIPTION).andExpect(status().isOk()));
        JsonNode texts = answer.get("texts");

        assertThat(answer.get("failed").toString()).as("còn thiếu ô; ô y như gốc không tính là thiếu").isEqualTo("[\"fr\",\"es\"]");
        assertThat(texts.at("/en/name").asText("")).as("y như gốc, chỉ khác hoa thường và dấu câu").isEmpty();
        assertThat(texts.at("/en/description").asText()).isEqualTo("Six months of study");
        assertThat(texts.at("/fr/name").asText("")).as("rỗng").isEmpty();
        assertThat(texts.at("/fr/description").asText()).isEqualTo("Six mois");
        assertThat(texts.has("es")).as("cả hai ô quá dài").isFalse();
        assertThat(texts.at("/zh/name").asText()).hasSize(120);
        assertThat(texts.at("/zh/description").asText("")).isEmpty();
        assertThat(used()).isEqualTo(1);
    }

    @Test
    void oneFailingLanguageDoesNotFailTheOthers() throws Exception {
        doThrow(new AiGatewayException("UPSTREAM_ERROR", "lỗi")).when(gateway).translateTexts(any(), eq("fr"), any());

        JsonNode answer = body(translate(owner, NAME, DESCRIPTION).andExpect(status().isOk()));

        assertThat(answer.get("texts").has("fr")).isFalse();
        assertThat(answer.get("texts").size()).isEqualTo(4);
        assertThat(answer.get("failed").toString()).isEqualTo("[\"fr\"]");
        assertThat(used()).isEqualTo(1);
    }

    @Test
    void theRunIsGivenBackWhenNothingAtAllIsTranslated() throws Exception {
        doThrow(new AiGatewayException("UPSTREAM_ERROR", "lỗi")).when(gateway).translateTexts(any(), anyString(), any());
        translate(owner, NAME, DESCRIPTION).andExpect(status().isBadGateway()).andExpect(jsonPath("$.code").value("AI_FAILED"));
        assertThat(used()).isZero();

        // Gọi được nhưng không ô nào dùng được (mọi tiếng trả y như gốc).
        doAnswer(call -> List.of(new AiGateway.TranslatedText("n", NAME))).when(gateway).translateTexts(any(), anyString(), any());
        translate(owner, NAME, null).andExpect(status().isOk()).andExpect(jsonPath("$.texts").isEmpty());
        assertThat(used()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'ai.product_texts_translate'", Long.class)).isZero();
    }

    @Test
    void aBoughtRunIsSpentOnSuccessAndReturnedOnFailure() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '0' WHERE key = 'ai.studio_jobs_per_day'");
        jdbc.update("INSERT INTO quota_ai_balances (center_id, lesson_runs, course_runs) VALUES (?, 1, 0)", centerA);

        doThrow(new AiGatewayException("UPSTREAM_ERROR", "lỗi")).when(gateway).translateTexts(any(), anyString(), any());
        translate(owner, NAME, DESCRIPTION).andExpect(status().isBadGateway());
        assertThat(extra()).isEqualTo(1);

        org.mockito.Mockito.reset(gateway);
        translate(owner, NAME, DESCRIPTION).andExpect(status().isOk());
        assertThat(extra()).isZero();
        translate(owner, NAME, DESCRIPTION).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("AI_QUOTA_EXCEEDED"));
    }

    @Test
    void anExhaustedQuotaIsRefusedBeforeAnyCall() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '0' WHERE key = 'ai.studio_jobs_per_day'");

        translate(owner, NAME, DESCRIPTION).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("AI_QUOTA_EXCEEDED"));

        verify(gateway, never()).translateTexts(any(), anyString(), any());
    }

    @Test
    void onlyTheOwnerOfTheCenterMayTranslate() throws Exception {
        translate(teacher, NAME, DESCRIPTION).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        translate(outsider, NAME, DESCRIPTION).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_A_MEMBER"));
        verify(gateway, never()).translateTexts(any(), anyString(), any());
        assertThat(used()).isZero();
    }

    @Test
    void aiOffASuspendedCenterAndBadInputAreRefusedWithoutSpendingARun() throws Exception {
        translate(owner, "   ", null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        translate(owner, "x".repeat(121), null).andExpect(status().isBadRequest());
        translate(owner, NAME, "x".repeat(501)).andExpect(status().isBadRequest());

        jdbc.update("UPDATE platform_settings SET value = 'false' WHERE key = 'ai.enabled'");
        translate(owner, NAME, DESCRIPTION).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("AI_OFF"));

        jdbc.update("UPDATE platform_settings SET value = 'true' WHERE key = 'ai.enabled'");
        jdbc.update("UPDATE centers SET status = 'SUSPENDED' WHERE id = ?", centerA);
        translate(owner, NAME, DESCRIPTION).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CENTER_NOT_ACTIVE"));

        verify(gateway, never()).translateTexts(any(), anyString(), any());
        assertThat(used()).isZero();
    }

    @Test
    void aPackageInTwoLanguagesGetsEachFieldOnlyInTheLanguagesItIsNotWrittenIn() throws Exception {
        String english = "Free Trial: Coding, Math & English";
        doAnswer(call -> call.<List<AiGateway.TextItem>>getArgument(2).stream()
                .map(item -> new AiGateway.TranslatedText(item.key(), "n".equals(item.key()) ? english : "Six months of study")).toList()).when(gateway).translateTexts(any(), eq("en"), any());

        JsonNode texts = body(translate(owner, english, DESCRIPTION).andExpect(status().isOk())).get("texts");

        assertThat(texts.at("/vi/name").asText()).isEqualTo("[vi] " + english);
        assertThat(texts.at("/vi/description").asText("")).isEmpty();
        assertThat(texts.at("/en/name").asText("")).isEmpty();
        assertThat(texts.at("/en/description").asText()).isEqualTo("Six months of study");
    }

    @Test
    void onlyTheLanguagesTheFormStillNeedsAreAskedForAndNothingToDoCostsNothing() throws Exception {
        JsonNode texts = body(translate(owner, Map.of("name", NAME, "languages", List.of("fr", "vi", "xx"))).andExpect(status().isOk())).get("texts");
        assertThat(texts.size()).isEqualTo(1);
        assertThat(texts.at("/fr/name").asText()).isEqualTo("[fr] " + NAME);
        assertThat(used()).isEqualTo(1);

        translate(owner, Map.of("name", NAME, "languages", List.of("vi"))).andExpect(status().isOk()).andExpect(jsonPath("$.texts").isEmpty()).andExpect(jsonPath("$.failed").isEmpty());
        assertThat(used()).isEqualTo(1);
    }

    /** Cổng AI thật cắt chữ ở đúng trần đã xin: bản bị cắt giữa chừng không được lọt vào form. */
    @Test
    void aTranslationClippedByTheGatewayIsDroppedInsteadOfEndingMidWord() throws Exception {
        doAnswer(call -> call.<List<AiGateway.TextItem>>getArgument(2).stream()
                .map(item -> new AiGateway.TranslatedText(item.key(), "z".repeat(600).substring(0, item.max()))).toList()).when(gateway).translateTexts(any(), eq("fr"), any());

        JsonNode answer = body(translate(owner, NAME, DESCRIPTION).andExpect(status().isOk()));

        assertThat(answer.get("texts").has("fr")).isFalse();
        assertThat(answer.get("failed").toString()).isEqualTo("[\"fr\"]");
    }

    private void answer(String language, String name, String description) {
        doAnswer(call -> {
            List<AiGateway.TranslatedText> out = new ArrayList<>();
            out.add(new AiGateway.TranslatedText("n", name));
            out.add(new AiGateway.TranslatedText("d", description));
            return out;
        }).when(gateway).translateTexts(any(), eq(language), any());
    }

    private ResultActions translate(Cookie by, String name, String description) throws Exception {
        return translate(by, description == null ? Map.of("name", name) : Map.of("name", name, "description", description));
    }

    private ResultActions translate(Cookie by, Map<String, Object> body) throws Exception {
        return mvc.perform(post("/api/admin/ai/product-texts/translate").header("X-Forwarded-Host", "center-a.app.moovpark.com").header("Origin", StaffFixtures.ORIGIN).cookie(by)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private int used() {
        return quotas.aiRuns(centerA, AiRunKind.LESSON).usedToday();
    }

    private int extra() {
        return quotas.aiRuns(centerA, AiRunKind.LESSON).extra();
    }

    private Cookie member(StaffFixtures fixtures, UUID centerId, String email, String role) throws Exception {
        UUID id = fixtures.createStaff(email, "NONE");
        fixtures.addMember(centerId, id, role, "ACTIVE");
        return fixtures.login(email);
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
    }

    private void resetSettings() {
        jdbc.update("UPDATE platform_settings SET value = 'true' WHERE key = 'ai.enabled'");
        jdbc.update("UPDATE platform_settings SET value = '20' WHERE key = 'ai.studio_jobs_per_day'");
        jdbc.update("DELETE FROM rate_limits");
    }
}
