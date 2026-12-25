package com.moovpark.moovapp.arena.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** A10: Moov admin quản lý mùa, chủ đề, bộ câu hỏi và nhập CSV. */
@SpringBootTest
@AutoConfigureMockMvc
class ArenaAdminIT {

    private static final String BASE = "/api/moov-admin/arena";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder encoder;
    @Autowired ObjectMapper json;
    @Autowired ArenaStore store;
    StaffFixtures.Admin admin;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        admin = new StaffFixtures(mvc, jdbc, encoder).newAdmin();
    }

    @AfterEach
    void cleanUp() {
        // Chỉ dọn thứ test này tạo (mùa và chủ đề của seed V62 và dữ liệu của các test Đấu trường khác giữ nguyên).
        jdbc.update("DELETE FROM arena_matches WHERE topic_id IN (SELECT id FROM arena_topics WHERE key LIKE 'adm-%')");
        jdbc.update("DELETE FROM arena_matches WHERE season_id IN (SELECT id FROM arena_seasons WHERE name LIKE 'ADM %')");
        jdbc.update("DELETE FROM arena_questions WHERE topic_id IN (SELECT id FROM arena_topics WHERE key LIKE 'adm-%')");
        jdbc.update("DELETE FROM arena_topics WHERE key LIKE 'adm-%'");
        jdbc.update("DELETE FROM arena_seasons WHERE name LIKE 'ADM %'");
        TestDb.resetStaffAndCenters(jdbc);
    }

    @Test
    void onlyAMoovAdminCanManageTheArena() throws Exception {
        mvc.perform(get(BASE + "/seasons")).andExpect(status().isUnauthorized());
        mvc.perform(get(BASE + "/topics")).andExpect(status().isUnauthorized());
        mvc.perform(post(BASE + "/topics").header("Origin", StaffFixtures.ORIGIN).contentType(MediaType.APPLICATION_JSON).content("{\"key\":\"adm-x\",\"name\":\"X\"}")).andExpect(status().isUnauthorized());
        mvc.perform(get(BASE + "/seasons").cookie(admin.cookie())).andExpect(status().isOk()).andExpect(jsonPath("$[?(@.name == 'Mùa 1')].current").value(true));
    }

    @Test
    void seasonsMustNotOverlapAndAStartedSeasonKeepsItsStartDate() throws Exception {
        Instant from = Instant.now().plus(400, ChronoUnit.DAYS);
        String created = season("ADM Mùa tương lai", from, from.plus(30, ChronoUnit.DAYS));
        JsonNode season = json.readTree(send(post(BASE + "/seasons"), created).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        String id = season.get("id").asText();
        assertThat(season.get("current").asBoolean()).isFalse();

        // Chồng lên chính nó và chồng lên Mùa 1 (đang chạy): 409. Ngày sai thứ tự: 400.
        send(post(BASE + "/seasons"), season("ADM Trùng", from.plus(10, ChronoUnit.DAYS), from.plus(40, ChronoUnit.DAYS))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SEASON_OVERLAP"));
        send(post(BASE + "/seasons"), season("ADM Trùng Mùa 1", Instant.now().minus(1, ChronoUnit.DAYS), Instant.now().plus(1, ChronoUnit.DAYS))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SEASON_OVERLAP"));
        send(post(BASE + "/seasons"), season("ADM Sai", from.plus(100, ChronoUnit.DAYS), from.plus(100, ChronoUnit.DAYS))).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("SEASON_RANGE_INVALID"));
        // Mùa liền kề (bắt đầu đúng lúc mùa kia kết thúc) không chồng.
        send(post(BASE + "/seasons"), season("ADM Liền kề", from.plus(30, ChronoUnit.DAYS), from.plus(60, ChronoUnit.DAYS))).andExpect(status().isCreated());

        // Sửa tên và ngày kết thúc của mùa chưa bắt đầu: được, kể cả đổi ngày bắt đầu; kéo dài chạm mùa liền kề thì 409.
        send(put(BASE + "/seasons/" + id), season("ADM Mùa tương lai 2", from.plus(1, ChronoUnit.DAYS), from.plus(20, ChronoUnit.DAYS))).andExpect(status().isOk()).andExpect(jsonPath("$.name").value("ADM Mùa tương lai 2"));
        send(put(BASE + "/seasons/" + id), season("ADM Mùa tương lai 2", from.plus(1, ChronoUnit.DAYS), from.plus(45, ChronoUnit.DAYS))).andExpect(status().isConflict());

        // Mùa đã bắt đầu: không đổi ngày bắt đầu; vẫn đổi được ngày kết thúc.
        JsonNode first = json.readTree(mvc.perform(get(BASE + "/seasons").cookie(admin.cookie())).andReturn().getResponse().getContentAsString());
        JsonNode current = null;
        for (JsonNode item : first) {
            if (item.get("current").asBoolean()) {
                current = item;
            }
        }
        assertThat(current).isNotNull();
        Instant startsAt = Instant.parse(current.get("startsAt").asText());
        Instant endsAt = Instant.parse(current.get("endsAt").asText());
        send(put(BASE + "/seasons/" + current.get("id").asText()), season(current.get("name").asText(), startsAt.plus(1, ChronoUnit.HOURS), endsAt)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SEASON_STARTED"));
        send(put(BASE + "/seasons/" + current.get("id").asText()), season(current.get("name").asText(), startsAt, endsAt.minus(1, ChronoUnit.HOURS))).andExpect(status().isOk());
        send(put(BASE + "/seasons/" + current.get("id").asText()), season(current.get("name").asText(), startsAt, endsAt)).andExpect(status().isOk());

        send(put(BASE + "/seasons/" + UUID.randomUUID()), season("ADM x", from, from.plus(1, ChronoUnit.DAYS))).andExpect(status().isNotFound());
    }

    @Test
    void aSeasonWithMatchesCannotBeDeletedButAnUnusedOneCan() throws Exception {
        Instant from = Instant.now().plus(800, ChronoUnit.DAYS);
        UUID unused = idOf(send(post(BASE + "/seasons"), season("ADM Chưa dùng", from, from.plus(10, ChronoUnit.DAYS))));
        UUID used = idOf(send(post(BASE + "/seasons"), season("ADM Đã dùng", from.plus(20, ChronoUnit.DAYS), from.plus(30, ChronoUnit.DAYS))));
        UUID topic = jdbc.queryForObject("SELECT id FROM arena_topics WHERE key = 'quick-math'", UUID.class);
        jdbc.update("INSERT INTO arena_matches (center_id, season_id, topic_id, mode, status, question_count, questions, finished_at) VALUES (?, ?, ?, 'DUEL', 'ABANDONED', 3, '[]'::jsonb, now())",
                new StaffFixtures(mvc, jdbc, encoder).createCenter("adm-center"), used, topic);

        mvc.perform(delete(BASE + "/seasons/" + used).header("Origin", StaffFixtures.ORIGIN).cookie(admin.cookie())).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SEASON_IN_USE"));
        mvc.perform(delete(BASE + "/seasons/" + unused).header("Origin", StaffFixtures.ORIGIN).cookie(admin.cookie())).andExpect(status().isNoContent());
        mvc.perform(delete(BASE + "/seasons/" + unused).header("Origin", StaffFixtures.ORIGIN).cookie(admin.cookie())).andExpect(status().isNotFound());
        assertThat(count("audit_log WHERE action = 'arena.season_delete'")).isEqualTo(1);
    }

    @Test
    void topicsAreCreatedAsBankTopicsHiddenAndOnlyBankTopicsTakeQuestions() throws Exception {
        UUID topic = idOf(send(post(BASE + "/topics"), "{\"key\":\"adm-vocab\",\"name\":\"Từ vựng Movers\"}", HttpStatusMatcher.CREATED));
        send(post(BASE + "/topics"), "{\"key\":\"adm-vocab\",\"name\":\"Trùng\"}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TOPIC_KEY_TAKEN"));
        send(post(BASE + "/topics"), "{\"key\":\"Bad Key\",\"name\":\"X\"}").andExpect(status().isBadRequest());

        send(patch(BASE + "/topics/" + topic), "{\"name\":\"Từ vựng Flyers\",\"enabled\":false,\"sortOrder\":5}").andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Từ vựng Flyers"))
                .andExpect(jsonPath("$.enabled").value(false)).andExpect(jsonPath("$.sortOrder").value(5)).andExpect(jsonPath("$.kind").value("BANK"));
        // Trường null là giữ nguyên.
        send(patch(BASE + "/topics/" + topic), "{\"enabled\":true}").andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Từ vựng Flyers")).andExpect(jsonPath("$.sortOrder").value(5));
        send(patch(BASE + "/topics/" + UUID.randomUUID()), "{\"enabled\":true}").andExpect(status().isNotFound());
        // Tên toàn khoảng trắng không được lưu.
        send(patch(BASE + "/topics/" + topic), "{\"name\":\"   \"}").andExpect(status().isBadRequest());

        UUID generated = jdbc.queryForObject("SELECT id FROM arena_topics WHERE key = 'quick-math'", UUID.class);
        send(post(BASE + "/topics/" + generated + "/questions"), question("Q", "a", "b", "c", "d", 0)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TOPIC_NOT_BANK"));
        send(post(BASE + "/topics/" + generated + "/questions/import"), "{\"csv\":\"q,a,b,c,d,A\"}").andExpect(status().isConflict());
        mvc.perform(get(BASE + "/topics").cookie(admin.cookie())).andExpect(status().isOk()).andExpect(jsonPath("$[?(@.key == 'adm-vocab')].questions").value(0));
    }

    @Test
    void questionsCanBeCreatedValidatedEditedSearchedAndDeletedAndAdminsSeeTheAnswer() throws Exception {
        UUID topic = idOf(send(post(BASE + "/topics"), "{\"key\":\"adm-q\",\"name\":\"Bộ câu\"}", HttpStatusMatcher.CREATED));
        String body = send(post(BASE + "/topics/" + topic + "/questions"), question("  Capital   of France? ", "Paris", "Rome", "Madrid", "Berlin", 0)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.prompt").value("Capital of France?")).andExpect(jsonPath("$.correctIndex").value(0)).andExpect(jsonPath("$.enabled").value(true))
                .andReturn().getResponse().getContentAsString();
        UUID id = UUID.fromString(json.readTree(body).get("id").asText());

        send(post(BASE + "/topics/" + topic + "/questions"), question("Dup options", "a", "A", "c", "d", 0)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("QUESTION_OPTIONS_DUPLICATE"));
        send(post(BASE + "/topics/" + topic + "/questions"), question("   ", "a", "b", "c", "d", 0)).andExpect(status().isBadRequest());
        send(post(BASE + "/topics/" + topic + "/questions"), question("Blank option", "a", " ", "c", "d", 0)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("QUESTION_OPTION"));
        send(post(BASE + "/topics/" + topic + "/questions"), "{\"prompt\":\"Three\",\"options\":[\"a\",\"b\",\"c\"],\"correctIndex\":0}").andExpect(status().isBadRequest());
        send(post(BASE + "/topics/" + topic + "/questions"), question("Bad index", "a", "b", "c", "d", 4)).andExpect(status().isBadRequest());
        send(post(BASE + "/topics/" + topic + "/questions"), question("x".repeat(301), "a", "b", "c", "d", 0)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("QUESTION_PROMPT"));

        mvc.perform(get(BASE + "/topics/" + topic + "/questions?q=FRANCE").cookie(admin.cookie())).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].options[1]").value("Rome"));
        mvc.perform(get(BASE + "/topics/" + topic + "/questions?q=%25").cookie(admin.cookie())).andExpect(jsonPath("$.total").value(0));

        send(put(BASE + "/questions/" + id), "{\"prompt\":\"Capital of Italy?\",\"options\":[\"Paris\",\"Rome\",\"Madrid\",\"Berlin\"],\"correctIndex\":1,\"enabled\":false}").andExpect(status().isOk())
                .andExpect(jsonPath("$.correctIndex").value(1)).andExpect(jsonPath("$.enabled").value(false));
        mvc.perform(get(BASE + "/topics").cookie(admin.cookie())).andExpect(jsonPath("$[?(@.key == 'adm-q')].questions").value(1)).andExpect(jsonPath("$[?(@.key == 'adm-q')].enabledQuestions").value(0));

        mvc.perform(delete(BASE + "/questions/" + id).header("Origin", StaffFixtures.ORIGIN).cookie(admin.cookie())).andExpect(status().isNoContent());
        mvc.perform(delete(BASE + "/questions/" + id).header("Origin", StaffFixtures.ORIGIN).cookie(admin.cookie())).andExpect(status().isNotFound());
        send(put(BASE + "/questions/" + id), "{\"prompt\":\"x\",\"options\":[\"a\",\"b\",\"c\",\"d\"],\"correctIndex\":0,\"enabled\":true}").andExpect(status().isNotFound());
        assertThat(count("audit_log WHERE action LIKE 'arena.question_%'")).isEqualTo(3);
    }

    @Test
    void orderMatchAndFillQuestionsAreCheckedByTheirOwnRulesAndAnythingElseIsRefused() throws Exception {
        UUID topic = idOf(send(post(BASE + "/topics"), "{\"key\":\"adm-k\",\"name\":\"Loại câu\"}", HttpStatusMatcher.CREATED));
        String url = BASE + "/topics/" + topic + "/questions";
        send(post(url), "{\"kind\":\"ORDER\",\"prompt\":\"Xếp các bước\",\"options\":[\"Mở\",\"Viết\",\"Chạy\"],\"correctIndex\":0}").andExpect(status().isCreated())
                .andExpect(jsonPath("$.kind").value("ORDER")).andExpect(jsonPath("$.options[0]").value("Mở"));
        send(post(url), "{\"kind\":\"MATCH\",\"prompt\":\"Nối khối với nhóm\",\"options\":[\"Xanh\",\"Vàng\",\"Tím\"],\"lefts\":[\"Chuyển động\",\"Sự kiện\",\"Hiển thị\"],\"correctIndex\":0}")
                .andExpect(status().isCreated()).andExpect(jsonPath("$.kind").value("MATCH")).andExpect(jsonPath("$.lefts[1]").value("Sự kiện"));
        send(post(url), "{\"kind\":\"FILL\",\"prompt\":\"Khối ___ chạy khi bấm ___\",\"options\":[\"cờ xanh\",\"lá cờ\",\"nhảy\",\"nói\"],\"slots\":2,\"correctIndex\":0}")
                .andExpect(status().isCreated()).andExpect(jsonPath("$.slots").value(2));
        // Sai luật từng loại.
        send(post(url), "{\"kind\":\"ORDER\",\"prompt\":\"Hai mục\",\"options\":[\"a\",\"b\"],\"correctIndex\":0}").andExpect(status().isBadRequest());
        send(post(url), "{\"kind\":\"MATCH\",\"prompt\":\"Lệch\",\"options\":[\"a\",\"b\",\"c\"],\"lefts\":[\"x\",\"y\"],\"correctIndex\":0}").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("QUESTION_OPTION"));
        send(post(url), "{\"kind\":\"FILL\",\"prompt\":\"Một chỗ ___ nhưng khai hai\",\"options\":[\"a\",\"b\",\"c\"],\"slots\":2,\"correctIndex\":0}").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("QUESTION_BLANKS"));
        send(post(url), "{\"kind\":\"FILL\",\"prompt\":\"Hết ___\",\"options\":[\"a\",\"b\",\"c\"],\"slots\":3,\"correctIndex\":0}").andExpect(status().isBadRequest());
        send(post(url), "{\"kind\":\"ORDER\",\"prompt\":\"Trùng\",\"options\":[\"a\",\"A\",\"c\"],\"correctIndex\":0}").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("QUESTION_OPTIONS_DUPLICATE"));
        send(post(url), "{\"kind\":\"DRAW\",\"prompt\":\"Lạ\",\"options\":[\"a\",\"b\",\"c\"],\"correctIndex\":0}").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("QUESTION_KIND"));
        // Trắc nghiệm vẫn đòi đúng 4 lựa chọn.
        send(post(url), "{\"prompt\":\"Ba lựa chọn\",\"options\":[\"a\",\"b\",\"c\"],\"correctIndex\":0}").andExpect(status().isBadRequest());
        assertThat(count("arena_questions WHERE topic_id = '" + topic + "'")).isEqualTo(3);
    }

    @Test
    void importingACsvIsAllOrNothingAndReportsEveryBadLine() throws Exception {
        UUID topic = idOf(send(post(BASE + "/topics"), "{\"key\":\"adm-csv\",\"name\":\"CSV\"}", HttpStatusMatcher.CREATED));
        send(post(BASE + "/topics/" + topic + "/questions"), question("Existing question", "a", "b", "c", "d", 0)).andExpect(status().isCreated());

        String good = "prompt,a,b,c,d,correct\n\"Color of the sky, usually?\",Blue,Red,Green,Pink,A\n2+2,3,4,5,6,2\nThree,x,y,z,w,d\n";
        send(post(BASE + "/topics/" + topic + "/questions/import"), csv(good)).andExpect(status().isOk()).andExpect(jsonPath("$.imported").value(3)).andExpect(jsonPath("$.errors.length()").value(0));
        assertThat(count("arena_questions WHERE topic_id = '" + topic + "'")).isEqualTo(4);
        // Đáp án đọc đúng, theo thứ tự chữ của câu hỏi: "2+2" (đáp án 2 = chỉ số 1), "Color..." (A = 0), "Three" (d = 3).
        assertThat(jdbc.queryForList("SELECT correct_index FROM arena_questions WHERE topic_id = ? AND prompt IN ('Color of the sky, usually?', '2+2', 'Three') ORDER BY prompt", Integer.class, topic))
                .containsExactly(1, 0, 3);

        // Excel hay thêm dấu phân cách cuối dòng: ô trống thừa ở cuối được bỏ.
        send(post(BASE + "/topics/" + topic + "/questions/import"), csv("Trailing separator,a,b,c,d,A,\n")).andExpect(status().isOk()).andExpect(jsonPath("$.imported").value(1));
        // Có dòng sai: không thêm gì, báo đúng dòng và lý do.
        String bad = "prompt,a,b,c,d,correct\nFine one,a,b,c,d,A\nToo few,a,b,A\nBad answer,a,b,c,d,E\nSame options,a,A,c,d,B\nexisting QUESTION,a,b,c,d,A\nNew dup,a,b,c,d,A\nnew dup,a,b,c,d,A\n,a,b,c,d,A\n";
        send(post(BASE + "/topics/" + topic + "/questions/import"), csv(bad)).andExpect(status().isOk()).andExpect(jsonPath("$.imported").value(0))
                .andExpect(jsonPath("$.errors[0].line").value(3)).andExpect(jsonPath("$.errors[0].reason").value("COLUMNS"))
                .andExpect(jsonPath("$.errors[1].line").value(4)).andExpect(jsonPath("$.errors[1].reason").value("CORRECT"))
                .andExpect(jsonPath("$.errors[2].line").value(5)).andExpect(jsonPath("$.errors[2].reason").value("OPTIONS_DUPLICATE"))
                .andExpect(jsonPath("$.errors[3].line").value(6)).andExpect(jsonPath("$.errors[3].reason").value("DUPLICATE"))
                .andExpect(jsonPath("$.errors[4].line").value(8)).andExpect(jsonPath("$.errors[4].reason").value("DUPLICATE"))
                .andExpect(jsonPath("$.errors[5].line").value(9)).andExpect(jsonPath("$.errors[5].reason").value("PROMPT"));
        assertThat(count("arena_questions WHERE topic_id = '" + topic + "'")).isEqualTo(5);

        send(post(BASE + "/topics/" + topic + "/questions/import"), csv("")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("CSV_EMPTY"));
        StringBuilder many = new StringBuilder();
        for (int i = 0; i <= 20; i++) {
            many.append("Question ").append(i).append(",a,b,c,d,A\n");
        }
        // Trần là setting: hạ xuống là lần nhập kế tiếp theo số mới.
        try {
            jdbc.update("UPDATE platform_settings SET value = '20' WHERE key = 'arena.import_max_rows'");
            send(post(BASE + "/topics/" + topic + "/questions/import"), csv(many.toString())).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("CSV_TOO_MANY_ROWS"));
        } finally {
            jdbc.update("UPDATE platform_settings SET value = '500' WHERE key = 'arena.import_max_rows'");
        }
        send(post(BASE + "/topics/" + UUID.randomUUID() + "/questions/import"), csv(good)).andExpect(status().isNotFound());
        assertThat(count("audit_log WHERE action = 'arena.question_import'")).isEqualTo(2);
    }

    @Test
    void theStudentLobbyOnlySeesEnabledTopicsAndCountsEnabledQuestions() throws Exception {
        UUID topic = idOf(send(post(BASE + "/topics"), "{\"key\":\"adm-lobby\",\"name\":\"Lobby\"}", HttpStatusMatcher.CREATED));
        for (int i = 0; i < 3; i++) {
            send(post(BASE + "/topics/" + topic + "/questions"), question("Lobby question " + i, "a", "b", "c", "d", 0)).andExpect(status().isCreated());
        }
        // Tắt một câu: sảnh chỉ đếm câu đang bật. Ẩn chủ đề: sảnh không còn thấy nó (trận cũ vẫn giữ chủ đề).
        UUID first = jdbc.queryForObject("SELECT id FROM arena_questions WHERE topic_id = ? ORDER BY prompt LIMIT 1", UUID.class, topic);
        send(put(BASE + "/questions/" + first), "{\"prompt\":\"Lobby question 0\",\"options\":[\"a\",\"b\",\"c\",\"d\"],\"correctIndex\":0,\"enabled\":false}").andExpect(status().isOk());
        assertThat(store.topic("adm-lobby")).get().extracting(ArenaStore.Topic::questions).isEqualTo(2);
        send(patch(BASE + "/topics/" + topic), "{\"enabled\":false}").andExpect(status().isOk());
        assertThat(store.topic("adm-lobby")).isEmpty();
        assertThat(store.topics()).extracting(ArenaStore.Topic::key).doesNotContain("adm-lobby").contains("quick-math");
    }

    // ── helpers ──────────────────────────────────────────────────────────────

    private enum HttpStatusMatcher { CREATED }

    private ResultActions send(MockHttpServletRequestBuilder request, String body) throws Exception {
        return mvc.perform(request.header("Origin", StaffFixtures.ORIGIN).cookie(admin.cookie()).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String body, HttpStatusMatcher expected) throws Exception {
        assertThat(expected).isEqualTo(HttpStatusMatcher.CREATED);
        return send(request, body).andExpect(status().isCreated());
    }

    private UUID idOf(ResultActions result) throws Exception {
        return UUID.fromString(json.readTree(result.andReturn().getResponse().getContentAsString()).get("id").asText());
    }

    private String season(String name, Instant startsAt, Instant endsAt) throws Exception {
        return json.writeValueAsString(java.util.Map.of("name", name, "startsAt", startsAt.toString(), "endsAt", endsAt.toString()));
    }

    private String question(String prompt, String a, String b, String c, String d, int correct) throws Exception {
        return json.writeValueAsString(java.util.Map.of("prompt", prompt, "options", java.util.List.of(a, b, c, d), "correctIndex", correct));
    }

    private String csv(String text) throws Exception {
        return json.writeValueAsString(java.util.Map.of("csv", text));
    }

    private long count(String fromWhere) {
        return jdbc.queryForObject("SELECT count(*) FROM " + fromWhere, Long.class);
    }
}
