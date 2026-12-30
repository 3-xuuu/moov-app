package com.moovpark.moovapp.platform.internal;

import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.testsupport.StaffFixtures;
import com.moovpark.moovapp.testsupport.TestDb;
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

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class SettingsAndAuditIT {

    /** Giá trị seed của V1, V7 đến V11, V18, V19: khôi phục sau mỗi test vì cả context dùng chung một DB. */
    private static final Map<String, String> SEED = Map.ofEntries(
            Map.entry("code.credit_cost", "{\"OWN\": {\"1\": 1, \"3\": 1, \"6\": 1, \"9\": 1, \"12\": 1}, \"LIBRARY\": {\"1\": 1, \"3\": 1, \"6\": 1, \"9\": 1, \"12\": 1}}"),
            Map.entry("code.max_per_batch", "1000"),
            Map.entry("min_topup", "{\"period\": \"MONTH\", \"credits\": 0, \"grace_days\": 30}"),
            Map.entry("storage.quota_bytes", "524288000"),
            Map.entry("media.max_image_bytes", "5242880"),
            Map.entry("media.max_audio_bytes", "20971520"),
            Map.entry("media.uploads_per_hour", "60"),
            Map.entry("media.max_image_pixels", "16000000"),
            Map.entry("device.center_reset_hours", "24"),
            Map.entry("learning.attempts_per_hour", "600"),
            Map.entry("learning.max_active_ms", "600000"),
            Map.entry("learning.max_active_ms_per_day", "28800000"),
            Map.entry("learning.history_max_days", "92"),
            Map.entry("listening.audio_requests_per_hour", "30"),
            Map.entry("gamification.level_base_xp", "100"),
            Map.entry("gamification.level_step_xp", "50"),
            Map.entry("chest.week_days", "7"),
            Map.entry("chest.week_energy", "100"),
            Map.entry("chest.module_energy", "50"),
            Map.entry("quest.keep_days", "35"),
            Map.entry("leaderboard.week_top_count", "3"),
            Map.entry("vocab.mastery_streak", "3"),
            Map.entry("vocab.own_max", "200"),
            Map.entry("vocab.own_writes_per_hour", "60"),
            Map.entry("auth.login_per_email", "10"),
            Map.entry("code.activation_failure_window_minutes", "15"),
            Map.entry("ai.packs", "[{\"credits\": 2000, \"vnd\": 299000, \"usd_cents\": 1199}, {\"credits\": 5000, \"vnd\": 599000, \"usd_cents\": 2399}, {\"credits\": 10000, \"vnd\": 999000, \"usd_cents\": 3999}]"),
            Map.entry("ai.pay_link_hours", "24"),
            Map.entry("ai.orders_per_hour", "10"),
            Map.entry("ai.checkouts_per_hour", "20"),
            Map.entry("ai.public_requests_per_hour", "100"),
            Map.entry("parent.pin_lock_failures", "5"),
            Map.entry("parent.pin_lock_minutes", "15"),
            Map.entry("parent.pin_max_failures", "15"),
            Map.entry("parent.session_minutes", "15"),
            Map.entry("parent.curfew_until_hour", "5"),
            Map.entry("parent.weekly_report_hour", "19"),
            Map.entry("notification.keep_days", "60"),
            Map.entry("notification.new_content_days", "3"),
            Map.entry("leaderboard.rank_up_min", "3"),
            Map.entry("enrollment.expiry_reminder_days", "[7, 1]"),
            Map.entry("content.max_activities_per_course", "600"),
            Map.entry("content.max_activity_bytes", "32000"),
            Map.entry("content.default_activity_points", "10"),
            Map.entry("content.max_modules_per_course", "50"),
            Map.entry("content.max_lessons_per_module", "100"),
            Map.entry("content.max_lessons_per_course", "2000"),
            Map.entry("content.max_activities_per_lesson", "50"),
            Map.entry("code.send_max_per_request", "100"),
            Map.entry("code.sends_per_hour", "300"),
            Map.entry("code.sends_per_recipient_per_day", "5"),
            Map.entry("code.send_cooldown_seconds", "60"),
            Map.entry("code.lookups_per_minute", "10"),
            Map.entry("media.stock_searches_per_hour", "120"),
            Map.entry("branding.uploads_per_hour", "10"),
            Map.entry("domain.checks_per_hour", "20"),
            Map.entry("domain.changes_per_day", "10"),
            Map.entry("topup.vnd_per_credit", "25000"),
            Map.entry("topup.usd_cents_per_credit", "100"),
            Map.entry("topup.packages", "[50, 100, 200, 500, 1000]"),
            Map.entry("topup.orders_per_hour", "10"),
            Map.entry("device.max_active", "2"),
            Map.entry("device.self_remove_per_year", "3"),
            Map.entry("parent.pulse_ai_enabled", "true"));

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    PlatformSettings settings;

    StaffFixtures.Admin admin;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        admin = new StaffFixtures(mvc, jdbc, encoder).newAdmin();
    }

    @AfterEach
    void restoreSeed() {
        TestDb.resetStaffAndCenters(jdbc);
        SEED.forEach((key, value) -> jdbc.update("UPDATE platform_settings SET value = CAST(? AS jsonb), updated_by = NULL WHERE key = ?", value, key));
    }

    // ── Settings ──────────────────────────────────────────────────────────────

    @org.springframework.beans.factory.annotation.Value("${spring.servlet.multipart.max-file-size}")
    org.springframework.util.unit.DataSize multipartMaxFile;

    @Test
    void theUploadSizeCapInTheValidatorMatchesTheMultipartLimit() {
        // SettingValidator.MAX_UPLOAD_BYTES chép tay giới hạn multipart của api: lệch thì Moov admin đặt được một trần mà
        // Spring chặn trước, hoặc bị từ chối một trần vẫn dùng được.
        // Trần multipart chung lớn hơn hẳn (400MB cho file giáo án); ảnh và audio đi qua Caddy 32MB nên trần của setting vẫn là 30MB.
        long limit = 30L * 1024 * 1024;
        org.assertj.core.api.Assertions.assertThat(multipartMaxFile.toBytes()).isGreaterThanOrEqualTo(limit);
        SettingValidator.validate("media.max_audio_bytes", new com.fasterxml.jackson.databind.node.LongNode(limit));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> SettingValidator.validate("media.max_audio_bytes", new com.fasterxml.jackson.databind.node.LongNode(limit + 1)))
                .isInstanceOf(com.moovpark.moovapp.shared.error.ApiException.class);
    }

    @Test
    void listReturnsEverySeededSettingSortedByKey() throws Exception {
        mvc.perform(get("/api/moov-admin/settings").cookie(admin.cookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(352))
                // ai.* (B17 8 khoá, B18 13 khoá) đứng đầu theo thứ tự khoá. Tìm theo khoá, không theo chỉ số: thêm khoá không làm lệch.
                .andExpect(jsonPath("$[0].key").value("ai.audio_max_bytes"))
                .andExpect(jsonPath("$[0].value").value(1048576));
        com.fasterxml.jackson.databind.JsonNode all = new com.fasterxml.jackson.databind.ObjectMapper()
                .readTree(mvc.perform(get("/api/moov-admin/settings").cookie(admin.cookie())).andReturn().getResponse().getContentAsString());
        java.util.Map<String, com.fasterxml.jackson.databind.JsonNode> byKey = new java.util.LinkedHashMap<>();
        all.forEach(n -> byKey.put(n.get("key").asText(), n.get("value")));
        assertThat(byKey.get("ai.enabled").asBoolean()).isFalse();
        // V60: gợi ý bật sẵn (ai-service có endpoint), chấm phát âm và tìm lỗi mã tắt cho tới khi có endpoint.
        assertThat(byKey.get("ai.hint_enabled").asBoolean()).isTrue();
        assertThat(byKey.get("ai.pronunciation_enabled").asBoolean()).isFalse();
        assertThat(byKey.get("ai.code_debug_enabled").asBoolean()).isFalse();
        assertThat(byKey.get("ai.packs").get(1).get("vnd").asInt()).isEqualTo(599000);
        assertThat(byKey.get("chest.module_energy").asInt()).isEqualTo(50);
        assertThat(byKey.get("code.credit_cost").at("/OWN/12").asInt()).isEqualTo(1);
        assertThat(byKey.get("code.lookups_per_minute").asInt()).isEqualTo(10);
        assertThat(byKey.get("code.max_per_batch").asInt()).isEqualTo(1000);
        assertThat(byKey.get("parent.pulse_ai_enabled").asBoolean()).isTrue();
        assertThat(byKey).doesNotContainKey("parent.pulse_ai_center_ids");
    }

    @Test
    void updatingASettingChangesItEverywhereAndLeavesBeforeAndAfterInTheAudit() throws Exception {
        put("device.max_active", "3")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.key").value("device.max_active"))
                .andExpect(jsonPath("$.value").value(3))
                .andExpect(jsonPath("$.updatedBy").value(admin.id().toString()));

        assertThat(settings.getInt("device.max_active")).as("code khác đọc qua PlatformSettings thấy giá trị mới").isEqualTo(3);
        assertThat(jdbc.queryForMap("SELECT actor_id, action, target_type, target_id, payload->>'before' AS b, payload->>'after' AS a FROM audit_log"))
                .containsEntry("actor_id", admin.id()).containsEntry("action", "setting.update")
                .containsEntry("target_type", "setting").containsEntry("target_id", "device.max_active")
                .containsEntry("b", "2").containsEntry("a", "3");
    }

    @Test
    void structuredSettingsCanBeUpdatedToo() throws Exception {
        put("min_topup", "{\"period\":\"YEAR\",\"credits\":120,\"grace_days\":45}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.value.period").value("YEAR")).andExpect(jsonPath("$.value.credits").value(120));
        put("code.credit_cost", "{\"OWN\":{\"1\":1,\"3\":1,\"6\":2,\"9\":2,\"12\":3},\"LIBRARY\":{\"1\":2,\"3\":2,\"6\":3,\"9\":3,\"12\":4}}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.value.LIBRARY['12']").value(4));

        assertThat(settings.get("min_topup").get("grace_days").asInt()).isEqualTo(45);
    }

    @Test
    void invalidValuesAreRefusedAndChangeNothing() throws Exception {
        put("device.max_active", "0").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("SETTING_INVALID"));
        put("device.max_active", "\"3\"").andExpect(status().isBadRequest());
        put("min_topup", "{\"period\":\"WEEK\",\"credits\":0,\"grace_days\":30}").andExpect(status().isBadRequest());
        put("code.max_per_batch", "null").andExpect(status().isBadRequest());
        // Trần số điểm ảnh của ảnh upload: dưới 1 triệu thì ảnh minh hoạ thường cũng bị từ chối, trên 100 triệu thì vô nghĩa.
        put("media.max_image_pixels", "999999").andExpect(status().isBadRequest());
        put("media.max_image_pixels", "40000001").andExpect(status().isBadRequest());
        put("device.center_reset_hours", "0").andExpect(status().isBadRequest());
        put("device.center_reset_hours", "25").andExpect(status().isBadRequest());

        assertThat(settings.getInt("media.max_image_pixels")).isEqualTo(16_000_000);
        assertThat(settings.getInt("device.max_active")).isEqualTo(2);
        assertThat(settings.getInt("code.max_per_batch")).isEqualTo(1000);
        assertThat(count("audit_log")).isZero();
    }

    @Test
    void unknownSettingsAreNotFoundAndCannotBeCreated() throws Exception {
        put("made.up_key", "1").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("SETTING_NOT_FOUND"));

        assertThat(jdbc.queryForObject("SELECT count(*) FROM platform_settings", Integer.class)).isEqualTo(352);
    }

    /**
     * Khoá lời hứa với chủ dự án (26/12): vốn AI dưới 10% tiền thu kể cả khi em dùng hết mức. Đổi giá trị mặc định mà test này đỏ thì tính lại vốn trước.
     * Một mã thu 25.000đ (trần vốn 2.500đ); một lượt chữ miễn phí tốn tối đa 8đ, một bài viết 150đ, một câu nói miễn phí 120đ; 1 Kim cương bán thấp nhất 100đ.
     * Câu nói (26/12, số đo của ai-service): câu ngắn 35 đến 60đ, lâu nhất đo được 119đ. Câu nói Cambridge là câu ngắn nên giá tính theo 60đ; IELTS, TOEIC tính theo 120đ.
     */
    @Test
    void theDefaultsKeepTheAiCostUnderTenPercentOfTheRevenue() {
        assertThat(settings.getInt("ai.free_turns_per_code") * 8 + settings.getInt("ai.free_writing_per_code") * 150 + settings.getInt("ai.free_speaking_per_code") * 120).isLessThanOrEqualTo(2_500);
        Map.of("ai.cost_hint", 8, "ai.cost_code_debug", 6, "ai.cost_buddy", 9, "ai.cost_lookup", 7, "ai.cost_writing_toeic", 50, "ai.cost_writing_cambridge", 87, "ai.cost_writing_ielts", 150,
                "ai.cost_speaking_cambridge", 60, "ai.cost_speaking_ielts", 120, "ai.cost_speaking_toeic", 120)
                .forEach((key, worstCost) -> assertThat(settings.getInt(key) * 100 / 10).as(key).isGreaterThanOrEqualTo(worstCost));
    }

    @Test
    void theNewLimitSettingsAreEditableAndRangeChecked() throws Exception {
        put("auth.login_per_email", "0").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("SETTING_INVALID"));
        put("auth.login_per_email", "\"ten\"").andExpect(status().isBadRequest());
        put("auth.login_per_email", "20").andExpect(status().isOk()).andExpect(jsonPath("$.value").value(20));
        put("code.activation_failure_window_minutes", "5000").andExpect(status().isBadRequest());
        put("code.activation_failure_window_minutes", "30").andExpect(status().isOk());
    }

    @Test
    void aBodyWithoutAValueIsRefused() throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/moov-admin/settings/device.max_active")
                        .cookie(admin.cookie()).header("Origin", StaffFixtures.ORIGIN).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    // ── Nhật ký ───────────────────────────────────────────────────────────────

    @Test
    void auditLogListsNewestFirstAndFiltersByCenterAndAction() throws Exception {
        UUID centerA = newCenter("audit-a");
        UUID centerB = newCenter("audit-b");
        audit(centerA, "credit.manual_adjust");
        audit(centerA, "center.status_change");
        audit(centerB, "credit.manual_adjust");
        audit(null, "setting.update");

        mvc.perform(get("/api/moov-admin/audit-log").cookie(admin.cookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(4))
                .andExpect(jsonPath("$.items[0].action").value("setting.update"))
                .andExpect(jsonPath("$.items[3].centerId").value(centerA.toString()));
        mvc.perform(get("/api/moov-admin/audit-log?centerId=" + centerA).cookie(admin.cookie()))
                .andExpect(jsonPath("$.total").value(2));
        mvc.perform(get("/api/moov-admin/audit-log?action=credit.manual_adjust").cookie(admin.cookie()))
                .andExpect(jsonPath("$.total").value(2));
        mvc.perform(get("/api/moov-admin/audit-log?centerId=" + centerA + "&action=credit.manual_adjust").cookie(admin.cookie()))
                .andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].action").value("credit.manual_adjust"));
        mvc.perform(get("/api/moov-admin/audit-log?centerId=" + UUID.randomUUID()).cookie(admin.cookie()))
                .andExpect(jsonPath("$.total").value(0)).andExpect(jsonPath("$.items.length()").value(0));
    }

    @Test
    void auditLogPagesAndCapsTheSize() throws Exception {
        for (int i = 0; i < 5; i++) {
            audit(null, "setting.update");
        }

        mvc.perform(get("/api/moov-admin/audit-log?size=2&page=2").cookie(admin.cookie()))
                .andExpect(jsonPath("$.total").value(5)).andExpect(jsonPath("$.items.length()").value(1));
        mvc.perform(get("/api/moov-admin/audit-log?size=999").cookie(admin.cookie())).andExpect(jsonPath("$.size").value(100));
    }

    @Test
    void auditLogDoesNotOpenAnSqlInjectionThroughTheFilters() throws Exception {
        audit(null, "setting.update");

        mvc.perform(get("/api/moov-admin/audit-log?action=' OR '1'='1").cookie(admin.cookie()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
        assertThat(count("audit_log")).isEqualTo(1);
    }

    // ── helpers ───────────────────────────────────────────────────────────────

    private ResultActions put(String key, String jsonValue) throws Exception {
        return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/moov-admin/settings/" + key)
                .cookie(admin.cookie()).header("Origin", StaffFixtures.ORIGIN).contentType(MediaType.APPLICATION_JSON)
                .content("{\"value\":" + jsonValue + "}"));
    }

    private void audit(UUID centerId, String action) {
        jdbc.update("INSERT INTO audit_log (actor_type, center_id, action) VALUES ('SYSTEM', ?, ?)", centerId, action);
    }

    private UUID newCenter(String slug) {
        return jdbc.queryForObject("INSERT INTO centers (slug, name) VALUES (?, ?) RETURNING id", UUID.class, slug, "Center " + slug);
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
    }
}
