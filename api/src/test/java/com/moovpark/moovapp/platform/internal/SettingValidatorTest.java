package com.moovpark.moovapp.platform.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.content.internal.world.WorldScenes;
import com.moovpark.moovapp.shared.error.ApiException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SettingValidatorTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private static JsonNode json(String text) {
        try {
            return JSON.readTree(text);
        } catch (Exception e) {
            throw new IllegalArgumentException(e);
        }
    }

    private static void assertRejected(String key, String value) {
        assertThatThrownBy(() -> SettingValidator.validate(key, json(value)))
                .as("%s = %s", key, value)
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("SETTING_INVALID"));
    }

    @Test
    void diamondPacksMayCarryAUsdPriceForForeignCentersButNothingElse() {
        assertThatCode(() -> SettingValidator.validate("ai.packs", json("[{\"credits\": 50, \"vnd\": 40000, \"usd_cents\": 199}]"))).doesNotThrowAnyException();
        assertThatCode(() -> SettingValidator.validate("ai.packs", json("[{\"credits\": 50, \"vnd\": 40000}]"))).doesNotThrowAnyException();
        assertRejected("ai.packs", "[{\"credits\": 50, \"vnd\": 40000, \"usd_cents\": 0}]");
        assertRejected("ai.packs", "[{\"credits\": 50, \"vnd\": 40000, \"usd_cents\": 1.5}]");
        assertRejected("ai.packs", "[{\"credits\": 50, \"vnd\": 40000, \"usd\": 199}]");
    }

    @Test
    void arenaSettingsAreBoundedSoACarelessEditCannotBreakAMatchOrOverloadTheInstance() {
        for (String[] rule : new String[][]{{"arena.questions_per_match", "3", "20"}, {"arena.question_seconds", "1", "60"}, {"arena.countdown_seconds", "0", "10"}, {"arena.queue_idle_seconds", "5", "86400"},
                {"arena.reveal_seconds", "0", "10"}, {"arena.points_correct", "1", "1000"}, {"arena.points_speed_max", "0", "1000"}, {"arena.combo_bonus", "0", "1000"},
                {"arena.combo_streak", "2", "10"}, {"arena.tier_points", "10", "10000"}, {"arena.band_points", "0", "100000"}, {"arena.widen_after_seconds", "1", "600"},
                {"arena.group_wait_seconds", "1", "600"}, {"arena.energy_win", "0", "1000"}, {"arena.energy_draw", "0", "1000"}, {"arena.energy_loss", "0", "1000"},
                {"arena.energy_daily_cap", "0", "10000"}, {"arena.max_live_players", "2", "5000"}, {"arena.queue_per_minute", "1", "600"}, {"arena.answers_per_minute", "1", "600"},
                {"arena.result_keep_seconds", "10", "3600"}, {"arena.recent_matches", "1", "50"}, {"arena.board_size", "1", "100"},
                {"arena.badge_wins", "1", "1000"}, {"arena.challenge_minutes", "1", "60"}, {"arena.challenge_creates_per_hour", "1", "600"}, {"arena.challenge_joins_per_minute", "1", "120"}, {"arena.challenge_keep_days", "1", "90"},
                {"arena.practice_minutes_stage", "1", "240"}, {"arena.practice_minutes_jr", "1", "240"}, {"arena.practice_minutes_app", "1", "240"}, {"arena.practice_wait_minutes", "1", "120"}, {"arena.practice_energy_win", "0", "1000"}, {"arena.practice_energy_draw", "0", "1000"},
                {"arena.practice_creates_per_hour", "1", "600"}, {"arena.practice_result_minutes", "1", "120"},
                {"referral.energy", "0", "1000"}, {"referral.max_per_month", "1", "1000"}, {"referral.claims_per_hour", "1", "600"}}) {
            assertThatCode(() -> SettingValidator.validate(rule[0], json(rule[1]))).doesNotThrowAnyException();
            assertThatCode(() -> SettingValidator.validate(rule[0], json(rule[2]))).doesNotThrowAnyException();
            assertRejected(rule[0], String.valueOf(Long.parseLong(rule[2]) + 1));
            assertRejected(rule[0], String.valueOf(Long.parseLong(rule[1]) - 1));
            assertRejected(rule[0], "1.5");
            assertRejected(rule[0], "\"5\"");
        }
    }

    @Test
    void arenaRatingDeltasNeedOneRowPerMatchSizeWithTheRightLengthAndNeverRewardAWorsePlacement() {
        String ok = "{\"2\": [25, -15], \"3\": [25, 5, -15], \"4\": [25, 10, -5, -15]}";
        assertThatCode(() -> SettingValidator.validate("arena.rating_deltas", json(ok))).doesNotThrowAnyException();
        // Bằng nhau giữa hai hạng thì được (hạng sau không nhiều hơn hạng trước).
        assertThatCode(() -> SettingValidator.validate("arena.rating_deltas", json("{\"2\": [10, 10], \"3\": [10, 10, 10], \"4\": [0, 0, 0, 0]}"))).doesNotThrowAnyException();
        assertRejected("arena.rating_deltas", "{\"2\": [25, -15], \"3\": [25, 5, -15]}");
        assertRejected("arena.rating_deltas", "{\"2\": [25], \"3\": [25, 5, -15], \"4\": [25, 10, -5, -15]}");
        assertRejected("arena.rating_deltas", "{\"2\": [25, -15, 0], \"3\": [25, 5, -15], \"4\": [25, 10, -5, -15]}");
        // Hạng nhì nhiều điểm hơn hạng nhất: thua mà lên hạng.
        assertRejected("arena.rating_deltas", "{\"2\": [-15, 25], \"3\": [25, 5, -15], \"4\": [25, 10, -5, -15]}");
        assertRejected("arena.rating_deltas", "{\"2\": [25, -1001], \"3\": [25, 5, -15], \"4\": [25, 10, -5, -15]}");
        assertRejected("arena.rating_deltas", "{\"2\": [1001, -15], \"3\": [25, 5, -15], \"4\": [25, 10, -5, -15]}");
        assertRejected("arena.rating_deltas", "{\"2\": [25.5, -15], \"3\": [25, 5, -15], \"4\": [25, 10, -5, -15]}");
        assertRejected("arena.rating_deltas", "[25, -15]");
        assertRejected("arena.rating_deltas", "null");
    }

    @Test
    void aiGatewaySettingsAreBoundedSoACarelessEditCannotBreakOrOpenTheGate() {
        for (String ok : List.of("true", "false")) {
            assertThatCode(() -> SettingValidator.validate("ai.enabled", json(ok))).doesNotThrowAnyException();
        }
        assertRejected("ai.enabled", "1");
        assertRejected("ai.enabled", "\"true\"");
        assertRejected("ai.enabled", "null");
        // Giữ study_days: không dưới 730 (quyền học 12 tháng cộng một lần gia hạn; độ đúng theo bài học cộng mọi dòng của khoá).
        assertThatCode(() -> SettingValidator.validate("learning.study_days_keep_days", json("730"))).doesNotThrowAnyException();
        assertThatCode(() -> SettingValidator.validate("learning.study_days_keep_days", json("3650"))).doesNotThrowAnyException();
        assertRejected("learning.study_days_keep_days", "729");
        assertRejected("learning.study_days_keep_days", "366");
        assertRejected("learning.study_days_keep_days", "3651");
        // Công tắc riêng của từng tính năng (V60) cùng luật với công tắc tổng: chỉ true hoặc false, không chuỗi hay số.
        for (String key : List.of("ai.hint_enabled", "ai.pronunciation_enabled", "ai.code_debug_enabled", "ai.lookup_enabled", "ai.free_turns_enabled")) {
            assertThatCode(() -> SettingValidator.validate(key, json("true"))).doesNotThrowAnyException();
            assertThatCode(() -> SettingValidator.validate(key, json("false"))).doesNotThrowAnyException();
            assertRejected(key, "1");
            assertRejected(key, "\"false\"");
            assertRejected(key, "null");
        }
        for (String[] rule : new String[][]{{"ai.cooldown_seconds", "0", "3600"}, {"ai.daily_cap", "1", "10000"}, {"ai.cost_hint", "1", "1000"}, {"ai.cost_pronunciation", "0", "1000"}, {"ai.cost_code_debug", "1", "1000"}, {"ai.cost_buddy", "1", "1000"}, {"ai.cost_lookup", "1", "1000"}, {"ai.free_daily", "0", "200"}, {"ai.free_turns_per_code", "0", "5000"}, {"ai.free_writing_per_code", "0", "100"}, {"ai.cost_writing_toeic", "0", "1000"}, {"ai.cost_writing_cambridge", "0", "1000"}, {"ai.cost_writing_ielts", "0", "1000"}, {"ai.lookup_free_daily", "0", "1000"}, {"ai.lookup_daily_cap", "1", "1000"}, {"ai.lookup_speech_daily_cap", "1", "1000"},
                {"ai.hint_max_steps", "1", "3"}, {"ai.studio_course_jobs_per_day", "1", "100"}, {"quota.ai_pack_credits", "1", "1000"}, {"quota.storage_pack_credits", "1", "1000"}, {"quota.ai_pack_course_runs", "1", "10000"}, {"quota.ai_pack_lesson_runs", "1", "10000"}, {"quota.writing_pack_credits", "1", "1000"}, {"quota.writing_pack_runs", "1", "10000"}, {"ai.writing_grade_runs_ielts", "1", "100"}, {"ai.writing_grade_runs_cambridge", "1", "100"}, {"ai.writing_grade_runs_toeic", "1", "100"}, {"quota.storage_pack_bytes", "1048576", "1099511627776"}, {"quota.storage_pack_months", "1", "60"}, {"quota.storage_reminder_first_days", "1", "90"}, {"quota.storage_reminder_last_days", "1", "90"}, {"quota.max_packs_per_purchase", "1", "100"}, {"ai.studio_source_max_files", "1", "8"}, {"ai.studio_source_refunds_per_day", "0", "200"}, {"ai.studio_item_retries", "0", "10"}, {"ai.studio_course_max_activities", "1", "5000"}, {"ai.blocked_log_per_hour", "1", "1000"}, {"ai.ip_max_per_minute", "1", "10000"}, {"ai.ip_block_minutes", "1", "10080"},
                {"ai.audio_max_bytes", "10000", "1048576"}, {"ai.audio_max_seconds", "1", "15"}, {"ai.log_keep_days", "7", "3650"}, {"ai.pending_timeout_minutes", "1", "1440"}}) {
            assertThatCode(() -> SettingValidator.validate(rule[0], json(rule[1]))).doesNotThrowAnyException();
            assertThatCode(() -> SettingValidator.validate(rule[0], json(rule[2]))).doesNotThrowAnyException();
            assertRejected(rule[0], String.valueOf(Long.parseLong(rule[2]) + 1));
            assertRejected(rule[0], String.valueOf(Long.parseLong(rule[1]) - 1));
            assertRejected(rule[0], "1.5");
            assertRejected(rule[0], "\"5\"");
        }
    }

    /** Hạn mức chuyển từ hằng số trong code sang setting (V165). */
    @Test
    void limitsMovedFromCodeAreBounded() {
        for (String[] rule : new String[][]{{"student.otp_minutes", "1", "30"}, {"student.otp_max_attempts", "3", "10"}, {"student.otp_resend_seconds", "30", "600"}, {"student.otp_per_email_per_day", "1", "50"},
                {"student.otp_per_ip_per_day", "5", "100"}, {"student.otp_verify_per_ip_per_quarter_hour", "5", "100"}, {"auth.reset_link_hours", "1", "72"}, {"auth.invite_link_days", "1", "30"},
                {"notification.push_browsers_per_student", "1", "50"}, {"parent.strong_percent", "1", "100"}, {"parent.insight_min_scored", "1", "50"}, {"workshop.preview_code_minutes", "1", "60"},
                {"workshop.preview_active_codes", "1", "20"}, {"ai.lookup_ip_max_per_minute", "1", "100000"}, {"ai.pay_link_keep_days", "1", "365"}, {"arena.max_questions_per_topic", "1", "20000"},
                {"arena.import_max_rows", "1", "2000"}, {"leaderboard.top_size", "3", "100"}, {"payment.checkout_minutes", "10", "60"}, {"payment.ipn_log_keep_days", "30", "3650"}, {"image.logo_max_bytes", "102400", "10485760"}, {"image.world_tile_max_bytes", "102400", "10485760"}}) {
            assertThatCode(() -> SettingValidator.validate(rule[0], json(rule[1]))).doesNotThrowAnyException();
            assertThatCode(() -> SettingValidator.validate(rule[0], json(rule[2]))).doesNotThrowAnyException();
            assertRejected(rule[0], String.valueOf(Long.parseLong(rule[1]) - 1));
            assertRejected(rule[0], String.valueOf(Long.parseLong(rule[2]) + 1));
            assertRejected(rule[0], "\"5\"");
        }
    }

    @Test
    void readAloudSettingsAreBoundedSoACarelessEditCannotBlowUpTheTtsBillOrTheStorage() {
        for (String key : new String[]{"read_aloud.enabled", "read_aloud.autoplay_enabled"}) {
            assertThatCode(() -> SettingValidator.validate(key, json("true"))).doesNotThrowAnyException();
            assertThatCode(() -> SettingValidator.validate(key, json("false"))).doesNotThrowAnyException();
            assertRejected(key, "1");
            assertRejected(key, "\"true\"");
        }
        for (String[] rule : new String[][]{{"read_aloud.max_chars_per_text", "20", "1000"}, {"read_aloud.max_texts_per_course", "1", "10000"}, {"read_aloud.max_chars_per_course", "100", "500000"},
                {"read_aloud.max_audio_bytes", "10000", "5242880"}, {"read_aloud.jobs_per_day", "1", "1000"}, {"read_aloud.speed_percent", "50", "150"}, {"read_aloud.reads_per_minute", "1", "100000"},
                {"read_aloud.max_chars_per_job", "100", "1000000"}, {"read_aloud.chars_per_credit", "100", "1000000"}, {"read_aloud.texts_per_run", "1", "100"}}) {
            assertThatCode(() -> SettingValidator.validate(rule[0], json(rule[1]))).doesNotThrowAnyException();
            assertThatCode(() -> SettingValidator.validate(rule[0], json(rule[2]))).doesNotThrowAnyException();
            assertRejected(rule[0], String.valueOf(Long.parseLong(rule[2]) + 1));
            assertRejected(rule[0], String.valueOf(Long.parseLong(rule[1]) - 1));
            assertRejected(rule[0], "1.5");
            assertRejected(rule[0], "\"5\"");
        }
    }

    @Test
    void aiPacksMustBeAShortListOfDistinctPacksWithAPriceTheGatewayAccepts() {
        assertThatCode(() -> SettingValidator.validate("ai.packs", json("[{\"credits\":100,\"vnd\":79000},{\"credits\":300,\"vnd\":219000}]"))).doesNotThrowAnyException();
        assertRejected("ai.packs", "[]");
        assertRejected("ai.packs", "{}");
        assertRejected("ai.packs", "[{\"credits\":100}]");
        assertRejected("ai.packs", "[{\"credits\":100,\"vnd\":79000,\"extra\":1}]");
        assertRejected("ai.packs", "[{\"credits\":100,\"vnd\":4999}]"); // dưới mức cổng nhận
        assertRejected("ai.packs", "[{\"credits\":100,\"vnd\":500000001}]");
        assertRejected("ai.packs", "[{\"credits\":0,\"vnd\":79000}]");
        assertRejected("ai.packs", "[{\"credits\":100,\"vnd\":79000},{\"credits\":100,\"vnd\":99000}]"); // trùng số credit
        assertRejected("ai.packs", "[{\"credits\":\"100\",\"vnd\":79000}]");
        String eleven = "[" + "{\"credits\":%d,\"vnd\":10000},".repeat(10).formatted(1, 2, 3, 4, 5, 6, 7, 8, 9, 10) + "{\"credits\":11,\"vnd\":10000}]";
        assertRejected("ai.packs", eleven);
        assertRejected("ai.pay_link_hours", "0");
        assertRejected("ai.pay_link_hours", "721");
        for (String key : List.of("ai.orders_per_hour", "ai.checkouts_per_hour", "ai.public_requests_per_hour")) {
            assertRejected(key, "0");
            assertRejected(key, "1001");
        }
    }

    @Test
    void worldSettingsAreBoundedAndTheRoomCapNeverExceedsTheSceneRules() {
        for (String key : List.of("world.max_per_center", "world.max_rooms", "world.uploads_per_hour", "world.max_assets_per_center")) {
            assertThatCode(() -> SettingValidator.validate(key, json("5"))).doesNotThrowAnyException();
            assertRejected(key, "0");
            assertRejected(key, "-1");
            assertRejected(key, "\"5\"");
        }
        // Số phòng tối đa của setting không được vượt trần cứng của luật cảnh (cùng số 12).
        assertThatCode(() -> SettingValidator.validate("world.max_rooms", json(String.valueOf(WorldScenes.MAX_ROOMS)))).doesNotThrowAnyException();
        assertRejected("world.max_rooms", String.valueOf(WorldScenes.MAX_ROOMS + 1));
        assertThatCode(() -> SettingValidator.validate("world.max_per_center", json("100"))).doesNotThrowAnyException();
        assertRejected("world.max_per_center", "101");
    }

    @Test
    void parentModeSettingsHaveSensibleBounds() {
        for (String key : List.of("parent.pin_lock_failures", "parent.pin_lock_minutes", "parent.pin_max_failures", "parent.session_minutes", "parent.curfew_until_hour", "parent.weekly_report_hour")) {
            assertThatCode(() -> SettingValidator.validate(key, json("5"))).doesNotThrowAnyException();
            assertRejected(key, "-1");
            assertRejected(key, "\"5\"");
        }
        assertRejected("parent.pin_lock_failures", "0");
        assertRejected("parent.session_minutes", "241");
        assertRejected("parent.curfew_until_hour", "13");
        assertRejected("parent.weekly_report_hour", "24");
        assertThatCode(() -> SettingValidator.validate("parent.weekly_report_hour", json("0"))).doesNotThrowAnyException();
    }

    @Test
    void expiryReminderDaysMustBeAShortStrictlyDecreasingListOfDays() {
        assertThatCode(() -> SettingValidator.validate("enrollment.expiry_reminder_days", json("[7, 1]"))).doesNotThrowAnyException();
        assertThatCode(() -> SettingValidator.validate("enrollment.expiry_reminder_days", json("[30]"))).doesNotThrowAnyException();
        assertRejected("enrollment.expiry_reminder_days", "[]");
        assertRejected("enrollment.expiry_reminder_days", "[1, 7]");
        assertRejected("enrollment.expiry_reminder_days", "[7, 7]");
        assertRejected("enrollment.expiry_reminder_days", "[0]");
        assertRejected("enrollment.expiry_reminder_days", "[91]");
        assertRejected("enrollment.expiry_reminder_days", "[30, 14, 7, 3, 1]");
        assertRejected("enrollment.expiry_reminder_days", "7");
        assertRejected("enrollment.expiry_reminder_days", "[\"7\"]");
        assertRejected("notification.keep_days", "6");
        assertRejected("notification.new_content_days", "0");
        assertRejected("leaderboard.rank_up_min", "0");
    }

    @ParameterizedTest
    @CsvSource({
            "code.max_per_batch, 1", "code.max_per_batch, 1000", "code.max_per_batch, 10000",
            "device.max_active, 1", "device.max_active, 10",
            "device.self_remove_per_year, 0", "device.self_remove_per_year, 100",
            "storage.quota_bytes, 0", "storage.quota_bytes, 524288000", "storage.quota_bytes, 1099511627776",
    })
    void validIntegersPass(String key, String value) {
        assertThatCode(() -> SettingValidator.validate(key, json(value))).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @CsvSource({
            "code.max_per_batch, 0", "code.max_per_batch, -1", "code.max_per_batch, 10001",
            "device.max_active, 0", "device.max_active, 11",
            "device.self_remove_per_year, -1", "device.self_remove_per_year, 101",
            "storage.quota_bytes, -1", "storage.quota_bytes, 1099511627777",
    })
    void integersOutOfRangeAreRejected(String key, String value) {
        assertRejected(key, value);
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"3\"", "2.5", "null", "true", "[]", "{}", "99999999999999999999"})
    void nonIntegersAreRejected(String value) {
        assertRejected("device.max_active", value);
    }

    @Test
    void minTopupAcceptsTheSeededShapeAndRejectsEverythingElse() {
        assertThatCode(() -> SettingValidator.validate("min_topup", json("{\"period\":\"MONTH\",\"credits\":0,\"grace_days\":30}"))).doesNotThrowAnyException();
        assertThatCode(() -> SettingValidator.validate("min_topup", json("{\"period\":\"YEAR\",\"credits\":500,\"grace_days\":0}"))).doesNotThrowAnyException();

        assertRejected("min_topup", "{\"period\":\"WEEK\",\"credits\":0,\"grace_days\":30}");
        assertRejected("min_topup", "{\"period\":\"MONTH\",\"credits\":-1,\"grace_days\":30}");
        assertRejected("min_topup", "{\"period\":\"MONTH\",\"credits\":0,\"grace_days\":366}");
        assertRejected("min_topup", "{\"period\":\"MONTH\",\"credits\":0}");
        assertRejected("min_topup", "{\"period\":\"MONTH\",\"credits\":0,\"grace_days\":30,\"extra\":1}");
        assertRejected("min_topup", "{\"period\":\"MONTH\",\"credits\":\"0\",\"grace_days\":30}");
        assertRejected("min_topup", "5");
    }

    @Test
    void creditCostNeedsBothSourcesAndExactlyTheFiveDurations() {
        String full = "\"1\":1,\"3\":1,\"6\":1,\"9\":1,\"12\":1";
        String ok = "{\"OWN\":{\"1\":1,\"3\":1,\"6\":2,\"9\":2,\"12\":3},\"LIBRARY\":{\"1\":0,\"3\":0,\"6\":1,\"9\":1,\"12\":1}}";
        assertThatCode(() -> SettingValidator.validate("code.credit_cost", json(ok))).doesNotThrowAnyException();

        assertRejected("code.credit_cost", "{\"OWN\":{" + full + "}}");
        assertRejected("code.credit_cost", "{\"OWN\":{" + full + "},\"LIBRARY\":{" + full + "},\"X\":{}}");
        // Thiếu 1 hoặc 9 tháng (cấu hình cũ chỉ có 3, 6, 12).
        assertRejected("code.credit_cost", "{\"OWN\":{\"3\":1,\"6\":1,\"12\":1},\"LIBRARY\":{" + full + "}}");
        assertRejected("code.credit_cost", "{\"OWN\":{\"1\":1,\"3\":1,\"6\":1,\"12\":1},\"LIBRARY\":{" + full + "}}");
        assertRejected("code.credit_cost", "{\"OWN\":{" + full + ",\"24\":1},\"LIBRARY\":{" + full + "}}");
        assertRejected("code.credit_cost", "{\"OWN\":{\"1\":1,\"3\":-1,\"6\":1,\"9\":1,\"12\":1},\"LIBRARY\":{" + full + "}}");
        assertRejected("code.credit_cost", "{\"OWN\":{\"1\":1,\"3\":1001,\"6\":1,\"9\":1,\"12\":1},\"LIBRARY\":{" + full + "}}");
        assertRejected("code.credit_cost", "{\"OWN\":5,\"LIBRARY\":{" + full + "}}");
    }

    @Test
    void showcaseSettingsAreBoundedAndTheKillSwitchIsABoolean() {
        for (String[] rule : new String[][]{{"showcase.max_items_per_student", "1", "100"}, {"showcase.submits_per_hour", "1", "1000"}, {"showcase.reactions_per_minute", "1", "10000"},
                {"showcase.reports_per_hour", "1", "1000"}, {"showcase.report_hide_threshold", "1", "20"}, {"showcase.page_size_max", "1", "100"},
                {"showcase.free_projects_max", "1", "100"}, {"showcase.remixes_per_hour", "1", "1000"}}) {
            assertThatCode(() -> SettingValidator.validate(rule[0], json(rule[1]))).doesNotThrowAnyException();
            assertThatCode(() -> SettingValidator.validate(rule[0], json(rule[2]))).doesNotThrowAnyException();
            assertRejected(rule[0], String.valueOf(Long.parseLong(rule[2]) + 1));
            assertRejected(rule[0], "0");
            assertRejected(rule[0], "1.5");
            assertRejected(rule[0], "\"5\"");
        }
        assertThatCode(() -> SettingValidator.validate("showcase.enabled", json("true"))).doesNotThrowAnyException();
        assertThatCode(() -> SettingValidator.validate("showcase.enabled", json("false"))).doesNotThrowAnyException();
        assertRejected("showcase.enabled", "\"true\"");
        assertRejected("showcase.enabled", "1");
    }

    @Test
    void aSettingWithoutARuleCannotBeEdited() {
        assertRejected("some.new_setting", "1");
    }
}
