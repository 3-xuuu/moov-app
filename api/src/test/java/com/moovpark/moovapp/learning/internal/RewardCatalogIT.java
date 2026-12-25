package com.moovpark.moovapp.learning.internal;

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

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Moov admin sửa nhiệm vụ mỗi ngày và vật phẩm cửa hàng: lưu đúng, ghi nhật ký một lần, chặn số ngoài khoảng. Quyền ở {@code MoovAdminSecurityIT}. */
@SpringBootTest
@AutoConfigureMockMvc
class RewardCatalogIT {

    private static final String BASE = "/api/moov-admin/rewards";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    StaffFixtures.Admin admin;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        admin = new StaffFixtures(mvc, jdbc, encoder).newAdmin();
    }

    @AfterEach
    void cleanUp() {
        // Danh mục là seed dùng chung của mọi test: trả lại đúng giá trị seed.
        jdbc.update("UPDATE daily_quests SET target = 2, reward_energy = 20, enabled = true WHERE key = 'lessons-2'");
        jdbc.update("UPDATE daily_quests SET target = 3, reward_energy = 25, threshold_pct = 80, enabled = true WHERE key = 'speaking-3'");
        jdbc.update("UPDATE shop_items SET price_energy = 250, required_badge = NULL, required_level = 2, enabled = true WHERE key = 'outfit-dj'");
        TestDb.resetStaffAndCenters(jdbc);
    }

    @Test
    void listsTheWholeCatalogIncludingWhatIsTurnedOff() throws Exception {
        jdbc.update("UPDATE shop_items SET enabled = false WHERE key = 'outfit-dj'");
        mvc.perform(get(BASE).cookie(admin.cookie())).andExpect(status().isOk())
                .andExpect(jsonPath("$.quests.length()").value(jdbc.queryForObject("SELECT count(*)::int FROM daily_quests", Integer.class)))
                .andExpect(jsonPath("$.quests[0].key").value("lessons-2")).andExpect(jsonPath("$.quests[0].rewardEnergy").value(20))
                .andExpect(jsonPath("$.items.length()").value(jdbc.queryForObject("SELECT count(*)::int FROM shop_items", Integer.class)))
                .andExpect(jsonPath("$.items[?(@.key == 'outfit-dj')].enabled").value(false))
                .andExpect(jsonPath("$.items[?(@.key == 'frame-fire-dragon')].requiredBadge").value("WEEK_TOP3"))
                .andExpect(jsonPath("$.badges").isArray());
    }

    @Test
    void editsAQuestAndLogsItOnce() throws Exception {
        String body = "{\"target\":3,\"rewardEnergy\":30,\"enabled\":false}";
        send("/quests/lessons-2", body).andExpect(status().isOk()).andExpect(jsonPath("$.target").value(3)).andExpect(jsonPath("$.enabled").value(false));
        assertThat(jdbc.queryForObject("SELECT target || '/' || reward_energy || '/' || enabled FROM daily_quests WHERE key = 'lessons-2'", String.class)).isEqualTo("3/30/false");
        // Gửi lại y hệt: không đổi gì thì không ghi thêm nhật ký.
        send("/quests/lessons-2", body).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'reward.quest_update' AND actor_id = ?", Long.class, admin.id())).isOne();
        assertThat(jdbc.queryForObject("SELECT payload #>> '{before,target}' FROM audit_log WHERE action = 'reward.quest_update' AND actor_id = ?", String.class, admin.id())).isEqualTo("2");
    }

    @Test
    void onlyTheSpeakingQuestHasAPassScore() throws Exception {
        send("/quests/speaking-3", "{\"target\":3,\"thresholdPct\":70,\"rewardEnergy\":25,\"enabled\":true}").andExpect(status().isOk()).andExpect(jsonPath("$.thresholdPct").value(70));
        send("/quests/speaking-3", "{\"target\":3,\"rewardEnergy\":25,\"enabled\":true}").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("QUEST_THRESHOLD_INVALID"));
        send("/quests/lessons-2", "{\"target\":3,\"thresholdPct\":70,\"rewardEnergy\":25,\"enabled\":true}").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("QUEST_THRESHOLD_INVALID"));
    }

    @Test
    void editsAnItemAndCanAddOrDropTheBadge() throws Exception {
        send("/items/outfit-dj", "{\"price\":275,\"requiredBadge\":\"STREAK_7\",\"requiredLevel\":4,\"enabled\":true}").andExpect(status().isOk()).andExpect(jsonPath("$.requiredBadge").value("STREAK_7"));
        assertThat(jdbc.queryForObject("SELECT price_energy || '/' || required_badge || '/' || required_level FROM shop_items WHERE key = 'outfit-dj'", String.class)).isEqualTo("275/STREAK_7/4");
        send("/items/outfit-dj", "{\"price\":275,\"requiredBadge\":null,\"requiredLevel\":4,\"enabled\":true}").andExpect(status().isOk()).andExpect(jsonPath("$.requiredBadge").doesNotExist());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'reward.item_update' AND actor_id = ?", Long.class, admin.id())).isEqualTo(2);
    }

    @Test
    void refusesUnknownRowsAndOutOfRangeNumbers() throws Exception {
        send("/quests/nope", "{\"target\":3,\"rewardEnergy\":25,\"enabled\":true}").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("QUEST_NOT_FOUND"));
        send("/items/nope", "{\"price\":275,\"requiredLevel\":4,\"enabled\":true}").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("ITEM_NOT_FOUND"));
        send("/quests/lessons-2", "{\"target\":0,\"rewardEnergy\":25,\"enabled\":true}").andExpect(status().isBadRequest());
        send("/quests/lessons-2", "{\"target\":3,\"rewardEnergy\":1001,\"enabled\":true}").andExpect(status().isBadRequest());
        send("/items/outfit-dj", "{\"price\":0,\"requiredLevel\":4,\"enabled\":true}").andExpect(status().isBadRequest());
        send("/items/outfit-dj", "{\"price\":275,\"requiredLevel\":4}").andExpect(status().isBadRequest());
        send("/items/outfit-dj", "{\"price\":275,\"requiredBadge\":\"NOPE\",\"requiredLevel\":4,\"enabled\":true}").andExpect(status().isBadRequest());
    }

    private ResultActions send(String path, String body) throws Exception {
        return mvc.perform(put(BASE + path).cookie(admin.cookie()).header("Origin", StaffFixtures.ORIGIN).contentType(MediaType.APPLICATION_JSON).content(body));
    }
}
