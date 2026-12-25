package com.moovpark.moovapp.learning.internal;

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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * App học của học sinh (plan mục 4.9, tuần 4): chỉ thấy bản đã xuất bản, không bao giờ nhận đáp án trước khi nộp, chấm điểm
 * phía server, nộp lại không tính hai lần, lần nộp đầu mới tính điểm, quyền học theo mã đã kích hoạt, tách trung tâm, máy
 * đang học.
 */
@SpringBootTest
@AutoConfigureMockMvc
class LearningIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    // PNG hợp lệ tối thiểu (có khối kích thước 8×8): api đọc kích thước ảnh từ phần đầu file khi upload.
    private static final byte[] PNG_HEAD = com.moovpark.moovapp.testsupport.TestImages.png(8, 8);
    private static final String EMAIL = "student1@example.com";
    private static final String EMAIL_2 = "student2@example.com";
    private static final String TEXT = "{\"type\":\"TEXT\",\"markdown\":\"Đề bài\"}";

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
    StudentFixtures students;
    StudentFixtures.Browser anna;
    UUID courseA;
    UUID lessonA;
    UUID mediaA;
    final Map<String, UUID> activity = new LinkedHashMap<>();

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        resetSettings();
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        ownerA = member(fixtures, centerA, "owner-a@example.com");
        ownerB = member(fixtures, centerB, "owner-b@example.com");
        students = new StudentFixtures(mvc, jdbc, outbox);
        anna = students.login(EMAIL, null);

        courseA = createCourse("a", ownerA, "Cambridge Starters");
        UUID module = addModule("a", ownerA, courseA, "Unit 1");
        lessonA = addLesson("a", ownerA, courseA, module, "Animals");
        mediaA = uploadImage("a", ownerA);
        buildActivities();
        publish("a", ownerA, courseA);
        enroll(anna, courseA, "now() + interval '30 days'");
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        resetSettings();
    }

    private void buildActivities() throws Exception {
        add("CONTENT", "Đọc", "{\"blocks\":[" + TEXT + ",{\"type\":\"IMAGE\",\"mediaId\":\"" + mediaA + "\",\"alt\":\"mèo\"}]}");
        add("FLASHCARD", "Thẻ", "{\"cards\":[{\"front\":\"cat\",\"back\":\"mèo\"}]}");
        add("MCQ", "Chọn", "{\"prompt\":[" + TEXT + "],\"options\":[{\"id\":\"a\",\"text\":\"Một\",\"correct\":true},{\"id\":\"b\",\"text\":\"Hai\"},{\"id\":\"c\",\"text\":\"Ba\"}],\"explanation\":\"EXPL-MCQ-secret\"}");
        add("FILL_BLANK", "Điền", "{\"text\":\"I {{1}} to {{2}}.\",\"blanks\":[{\"answers\":[\"go-secret\"]},{\"answers\":[\"school-secret\"]}],\"explanation\":\"EXPL-FILL-secret\"}");
        add("MATCH", "Nối", "{\"pairs\":[{\"id\":\"p1\",\"left\":\"cat\",\"right\":\"mèo\"},{\"id\":\"p2\",\"left\":\"dog\",\"right\":\"chó\"},{\"id\":\"p3\",\"left\":\"cow\",\"right\":\"bò\"}]}");
        add("ORDER", "Xếp", "{\"items\":[{\"id\":\"i1\",\"text\":\"one\"},{\"id\":\"i2\",\"text\":\"two\"},{\"id\":\"i3\",\"text\":\"three\"},{\"id\":\"i4\",\"text\":\"four\"}]}");
        add("NUMERIC", "Số", "{\"prompt\":[" + TEXT + "],\"answer\":42.5,\"tolerance\":0.5,\"unit\":\"kg\",\"explanation\":\"EXPL-NUM-secret\"}");
    }

    // ── DIALOGUE (B3) ─────────────────────────────────────────────────────────

    @Test
    void aDialogueIsDeliveredWithoutTheRightOptionsAndScoredByTurn() throws Exception {
        UUID module = UUID.fromString(body(sendStaff(get("/api/admin/courses/" + courseA), "a", ownerA).andExpect(status().isOk())).at("/modules/0/id").asText());
        UUID lesson = addLesson("a", ownerA, courseA, module, "At the bakery");
        JsonNode tree = body(sendStaff(post("/api/admin/courses/" + courseA + "/lessons/" + lesson + "/activities"), "a", ownerA,
                Map.of("type", "DIALOGUE", "title", "Tiệm bánh", "content", json.readTree("{\"partnerName\":\"Cô Lily\",\"turns\":[{\"id\":\"t1\",\"speaker\":\"PARTNER\",\"text\":\"Good morning! What would you like?\"},{\"id\":\"t2\",\"speaker\":\"STUDENT\",\"options\":[{\"id\":\"a\",\"text\":\"I would like two cupcakes, please.\",\"correct\":true},{\"id\":\"b\",\"text\":\"Yes, I am.\"}]},{\"id\":\"t3\",\"speaker\":\"PARTNER\",\"text\":\"Sure! Chocolate or strawberry?\"},{\"id\":\"t4\",\"speaker\":\"STUDENT\",\"options\":[{\"id\":\"a\",\"text\":\"I am nine.\"},{\"id\":\"b\",\"text\":\"Strawberry, please.\",\"correct\":true},{\"id\":\"c\",\"text\":\"Goodbye.\"}]}],\"explanation\":\"EXPL-DLG-secret\"}"))).andExpect(status().isCreated()));
        UUID dialogue = UUID.fromString(tree.at("/modules/0/lessons/1/activities/0/id").asText());
        publish("a", ownerA, courseA);

        String delivered = mvc.perform(getS("/api/student/courses/" + courseA + "/lessons/" + lesson, anna, "a")).andExpect(status().isOk())
                .andExpect(jsonPath("$.activities[0].type").value("DIALOGUE"))
                .andExpect(jsonPath("$.activities[0].content.partnerName").value("Cô Lily"))
                .andExpect(jsonPath("$.activities[0].content.turns.length()").value(4))
                .andReturn().getResponse().getContentAsString();
        // Không lộ đáp án: không có cờ correct, lời giải, và lượt học sinh không có text. Lời nhân vật thì công khai.
        for (String leaked : List.of("secret", "\"correct\"", "explanation")) {
            assertThat(delivered).as("không được lộ %s", leaked).doesNotContain(leaked);
        }
        JsonNode turns = json.readTree(delivered).at("/activities/0/content/turns");
        assertThat(turns.get(0).get("text").asText()).isEqualTo("Good morning! What would you like?");
        assertThat(turns.get(1).has("text")).isFalse();
        assertThat(turns.get(1).get("options").get(0).fieldNames()).toIterable().containsExactlyInAnyOrder("id", "text");
        // Câu chọn xáo mỗi lần phát (không để câu đúng luôn ở đầu); lượt học sinh t4 có 3 câu nên 40 lần tải gần như chắc chắn khác nhau.
        Set<String> optionOrders = new HashSet<>();
        for (int i = 0; i < 40; i++) {
            JsonNode again = body(mvc.perform(getS("/api/student/courses/" + courseA + "/lessons/" + lesson, anna, "a")).andExpect(status().isOk()));
            List<String> ids = new ArrayList<>();
            again.at("/activities/0/content/turns/3/options").forEach(o -> ids.add(o.get("id").asText()));
            optionOrders.add(String.join(",", ids));
            assertThat(ids).containsExactlyInAnyOrder("a", "b", "c");
        }
        assertThat(optionOrders.size()).isGreaterThan(1);

        // Sai một lượt: được nửa điểm, lời giải và đáp án đúng chỉ lộ SAU khi nộp.
        submit(anna, "a", courseA, dialogue.toString(), UUID.randomUUID(), "{\"choices\":{\"t2\":\"a\",\"t4\":\"a\"}}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fraction").value(0.5)).andExpect(jsonPath("$.correct").value(false))
                .andExpect(jsonPath("$.feedback.results.t2").value(true)).andExpect(jsonPath("$.feedback.results.t4").value(false))
                .andExpect(jsonPath("$.feedback.correct.choices.t4").value("b"))
                .andExpect(jsonPath("$.feedback.explanation").value("EXPL-DLG-secret"));
        // Thiếu lượt: 400 và không ghi lần nộp nào.
        long before = count("activity_attempts");
        submit(anna, "a", courseA, dialogue.toString(), UUID.randomUUID(), "{\"choices\":{\"t2\":\"a\"}}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ANSWER_INVALID"));
        assertThat(count("activity_attempts")).isEqualTo(before);
    }

    // ── CODE_GRID (B24) ───────────────────────────────────────────────────────

    @Test
    void aCodeGridActivityIsDeliveredWithoutTheSampleSolutionScoredOnTheServerAndKeepsACenterRecord() throws Exception {
        UUID module = UUID.fromString(body(sendStaff(get("/api/admin/courses/" + courseA), "a", ownerA).andExpect(status().isOk())).at("/modules/0/id").asText());
        UUID lesson = addLesson("a", ownerA, courseA, module, "Robot");
        String content = "{\"prompt\":[" + TEXT + "],\"rows\":[\">o*\"],\"allowedBlocks\":[\"FORWARD\",\"PICK\",\"REPEAT\"],\"maxBlocks\":6,\"starBlocks\":3,"
                + "\"sampleSolution\":[{\"id\":\"sampleA\",\"type\":\"FORWARD\"},{\"id\":\"sampleB\",\"type\":\"PICK\"},{\"id\":\"sampleC\",\"type\":\"FORWARD\"}],\"explanation\":\"EXPL-GRID-secret\"}";
        JsonNode tree = body(sendStaff(post("/api/admin/courses/" + courseA + "/lessons/" + lesson + "/activities"), "a", ownerA,
                Map.of("type", "CODE_GRID", "title", "Robot nhặt xu", "content", json.readTree(content))).andExpect(status().isCreated()));
        UUID grid = UUID.fromString(tree.at("/modules/0/lessons/1/activities/0/id").asText());
        publish("a", ownerA, courseA);

        String delivered = mvc.perform(getS("/api/student/courses/" + courseA + "/lessons/" + lesson, anna, "a")).andExpect(status().isOk())
                .andExpect(jsonPath("$.activities[0].type").value("CODE_GRID"))
                .andExpect(jsonPath("$.activities[0].content.rows[0]").value(">o*"))
                .andExpect(jsonPath("$.activities[0].content.maxBlocks").value(6))
                .andExpect(jsonPath("$.activities[0].content.starBlocks").value(3))
                .andReturn().getResponse().getContentAsString();
        // Lời giải mẫu và lời giải thích là đáp án: không bao giờ đi cùng bài.
        for (String leaked : List.of("sampleA", "sampleSolution", "EXPL-GRID", "explanation")) {
            assertThat(delivered).as("không được lộ %s", leaked).doesNotContain(leaked);
        }

        // Anna giải trọn bằng 3 khối: 1 điểm, 3 sao, kỷ lục của trung tâm là 3 khối.
        String solve = "{\"program\":[{\"id\":\"b1\",\"type\":\"FORWARD\"},{\"id\":\"b2\",\"type\":\"PICK\"},{\"id\":\"b3\",\"type\":\"FORWARD\"}]}";
        submit(anna, "a", courseA, grid.toString(), UUID.randomUUID(), solve).andExpect(status().isOk())
                .andExpect(jsonPath("$.fraction").value(1.0)).andExpect(jsonPath("$.correct").value(true))
                .andExpect(jsonPath("$.feedback.result.stars").value(3)).andExpect(jsonPath("$.feedback.centerRecord").value(3))
                .andExpect(jsonPath("$.feedback.explanation").value("EXPL-GRID-secret"));
        assertThat(jdbc.queryForObject("SELECT best_blocks FROM activity_records WHERE activity_id = ?", Integer.class, grid)).isEqualTo(3);
        // Giải trọn lần đầu: huy hiệu cấp lập trình của chặng Robot, một lần (L2).
        assertThat(codingBadges(anna)).containsExactly("CODE_ROBOT");

        // Một lần giải dài hơn (5 khối) không nâng kỷ lục; về đích thiếu xu cũng không ghi kỷ lục.
        String longer = "{\"program\":[{\"id\":\"b1\",\"type\":\"FORWARD\"},{\"id\":\"b2\",\"type\":\"PICK\"},{\"id\":\"b3\",\"type\":\"PICK\"},{\"id\":\"b4\",\"type\":\"FORWARD\"},{\"id\":\"b5\",\"type\":\"FORWARD\"}]}";
        submit(anna, "a", courseA, grid.toString(), UUID.randomUUID(), longer).andExpect(status().isOk()).andExpect(jsonPath("$.feedback.centerRecord").value(3));
        submit(anna, "a", courseA, grid.toString(), UUID.randomUUID(), "{\"program\":[{\"id\":\"b1\",\"type\":\"REPEAT\",\"times\":2,\"body\":[{\"id\":\"b2\",\"type\":\"FORWARD\"}]}]}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.fraction").value(0.5)).andExpect(jsonPath("$.feedback.centerRecord").value(3));
        assertThat(jdbc.queryForObject("SELECT best_blocks FROM activity_records WHERE activity_id = ?", Integer.class, grid)).isEqualTo(3);

        // Chương trình sai luật (khối không cho phép) là 400, không ghi lần nộp.
        long before = count("activity_attempts");
        submit(anna, "a", courseA, grid.toString(), UUID.randomUUID(), "{\"program\":[{\"id\":\"b1\",\"type\":\"JUMP\"}]}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ANSWER_INVALID"));
        assertThat(count("activity_attempts")).isEqualTo(before);

        // Gửi lại cùng id trả kết quả đã lưu (không có kỷ lục: bản lưu không chứa nó) và không đổi kỷ lục.
        UUID again = UUID.randomUUID();
        submit(anna, "a", courseA, grid.toString(), again, solve).andExpect(status().isOk());
        submit(anna, "a", courseA, grid.toString(), again, solve).andExpect(status().isOk()).andExpect(jsonPath("$.replay").value(true)).andExpect(jsonPath("$.feedback.result.stars").value(3));
    }

    // ── CODE_TEXT (B27) ───────────────────────────────────────────────────────

    @Test
    void aCodeTextActivityHidesTheSampleSolutionAndHiddenOutputsAndIsScoredFromTheOutputsTheBrowserSends() throws Exception {
        UUID module = UUID.fromString(body(sendStaff(get("/api/admin/courses/" + courseA), "a", ownerA).andExpect(status().isOk())).at("/modules/0/id").asText());
        UUID lesson = addLesson("a", ownerA, courseA, module, "Python");
        String content = "{\"prompt\":[" + TEXT + "],\"language\":\"PYTHON\",\"starterCode\":\"# viết mã ở đây\\n\",\"timeLimitSeconds\":3,"
                + "\"tests\":[{\"id\":\"t1\",\"input\":\"2 3\",\"expected\":\"5\"},{\"id\":\"t2\",\"input\":\"10 20\",\"expected\":\"HIDDEN-OUT-30\",\"hidden\":true}],"
                + "\"sampleSolution\":\"SAMPLE-SOLUTION-CODE\",\"explanation\":\"EXPL-CODE-secret\"}";
        JsonNode tree = body(sendStaff(post("/api/admin/courses/" + courseA + "/lessons/" + lesson + "/activities"), "a", ownerA,
                Map.of("type", "CODE_TEXT", "title", "Cộng hai số", "content", json.readTree(content))).andExpect(status().isCreated()));
        UUID code = UUID.fromString(tree.at("/modules/0/lessons/1/activities/0/id").asText());
        publish("a", ownerA, courseA);

        String delivered = mvc.perform(getS("/api/student/courses/" + courseA + "/lessons/" + lesson, anna, "a")).andExpect(status().isOk())
                .andExpect(jsonPath("$.activities[0].type").value("CODE_TEXT"))
                .andExpect(jsonPath("$.activities[0].content.language").value("PYTHON"))
                .andExpect(jsonPath("$.activities[0].content.timeLimitSeconds").value(3))
                .andExpect(jsonPath("$.activities[0].content.tests[0].expected").value("5"))
                .andExpect(jsonPath("$.activities[0].content.tests[1].input").value("10 20"))
                .andExpect(jsonPath("$.activities[0].content.tests[1].expected").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        for (String leaked : List.of("SAMPLE-SOLUTION", "sampleSolution", "HIDDEN-OUT", "EXPL-CODE", "explanation")) {
            assertThat(delivered).as("không được lộ %s", leaked).doesNotContain(leaked);
        }

        // Một test đúng, một test ẩn sai: 0,5 điểm; phản hồi chỉ cho thấy đầu ra mong đợi của test không ẩn.
        String half = submit(anna, "a", courseA, code.toString(), UUID.randomUUID(), "{\"code\":\"print(1)\",\"outputs\":[\"5\\n\",\"31\"]}").andExpect(status().isOk())
                .andExpect(jsonPath("$.fraction").value(0.5)).andExpect(jsonPath("$.feedback.passed").value(1)).andExpect(jsonPath("$.feedback.total").value(2))
                .andExpect(jsonPath("$.feedback.tests[0].passed").value(true)).andExpect(jsonPath("$.feedback.tests[0].expected").value("5"))
                .andExpect(jsonPath("$.feedback.tests[1].passed").value(false)).andExpect(jsonPath("$.feedback.tests[1].expected").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        assertThat(half).doesNotContain("HIDDEN-OUT");
        assertThat(codingBadges(anna)).as("chưa đủ điểm tối đa thì chưa có huy hiệu").doesNotContain("CODE_TEXT");
        submit(anna, "a", courseA, code.toString(), UUID.randomUUID(), "{\"code\":\"x\",\"outputs\":[\"5\",\"HIDDEN-OUT-30\"]}").andExpect(status().isOk())
                .andExpect(jsonPath("$.fraction").value(1.0)).andExpect(jsonPath("$.correct").value(true));
        assertThat(codingBadges(anna)).contains("CODE_TEXT");
        // Mã lỗi hay quá giờ ở trình duyệt gửi null.
        submit(anna, "a", courseA, code.toString(), UUID.randomUUID(), "{\"code\":\"x\",\"outputs\":[null,null]}").andExpect(status().isOk()).andExpect(jsonPath("$.fraction").value(0.0));

        // Mã dài hơn giới hạn chung 8 000 ký tự của các loại bài khác vẫn nộp được (tối đa 20 000), và bài tập có mã khởi đầu lớn vẫn lưu được.
        submit(anna, "a", courseA, code.toString(), UUID.randomUUID(), "{\"code\":\"" + "#".repeat(19_000) + "\",\"outputs\":[\"5\",\"HIDDEN-OUT-30\"]}").andExpect(status().isOk());
        String bigContent = content.replace("# viết mã ở đây\\n", "#".repeat(20_000)).replace("SAMPLE-SOLUTION-CODE", "#".repeat(19_000));
        sendStaff(post("/api/admin/courses/" + courseA + "/lessons/" + lesson + "/activities"), "a", ownerA, Map.of("type", "CODE_TEXT", "title", "Bài lớn", "content", json.readTree(bigContent))).andExpect(status().isCreated());

        // Sai hình dạng: thiếu mã, sai số đầu ra, đầu ra quá dài là 400 và không ghi lần nộp.
        long before = count("activity_attempts");
        for (String bad : List.of("{\"outputs\":[\"5\",\"6\"]}", "{\"code\":\"x\",\"outputs\":[\"5\"]}", "{\"code\":\"x\",\"outputs\":[\"5\",\"" + "a".repeat(5001) + "\"]}")) {
            submit(anna, "a", courseA, code.toString(), UUID.randomUUID(), bad).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ANSWER_INVALID"));
        }
        assertThat(count("activity_attempts")).isEqualTo(before);
    }

    // ── Chỉ thấy bản đã xuất bản, không có đáp án ─────────────────────────────

    @Test
    void theLessonIsDeliveredWithoutAnyAnswerOrExplanationAndWithSignedMediaUrls() throws Exception {
        String lesson = mvc.perform(getS("/api/student/courses/" + courseA + "/lessons/" + lessonA, anna, "a")).andExpect(status().isOk())
                .andExpect(jsonPath("$.activities.length()").value(7)).andReturn().getResponse().getContentAsString();

        for (String leaked : List.of("secret", "\"correct\"", "\"answers\"", "\"answer\"", "tolerance", "explanation", "mediaId", "42.5", "go-", "school-",
                "\"p1\"", "\"p2\"", "\"p3\"", "\"i1\"", "\"i2\"", "\"i3\"", "\"i4\"")) {
            assertThat(lesson).as("không được lộ %s", leaked).doesNotContain(leaked);
        }
        JsonNode tree = json.readTree(lesson);
        JsonNode content = tree.get("activities").get(0).get("content");
        String imageUrl = content.at("/blocks/1/url").asText();
        assertThat(imageUrl).startsWith("/api/public/media/centers/" + centerA + "/media/");
        mvc.perform(get(imageUrl)).andExpect(status().isOk());
        // Câu hỏi vẫn có đủ phần để làm bài.
        JsonNode mcq = tree.get("activities").get(2).get("content");
        assertThat(mcq.get("options")).hasSize(3);
        assertThat(mcq.get("options").get(0).fieldNames()).toIterable().containsExactlyInAnyOrder("id", "text");
        assertThat(tree.get("activities").get(3).get("content").get("blankCount").asInt()).isEqualTo(2);
        assertThat(tree.get("activities").get(6).get("content").get("unit").asText()).isEqualTo("kg");
        assertThat(tree.get("activities").get(0).get("done").asBoolean()).isFalse();
    }

    @Test
    void matchAndOrderUseOpaqueIdsThatDoNotRevealTheAnswerAndTheOrderIsShuffled() throws Exception {
        Set<String> orders = new HashSet<>();
        Set<String> rightOrders = new HashSet<>();
        Map<String, String> leftIdOfText = new LinkedHashMap<>();
        Map<String, String> rightIdOfText = new LinkedHashMap<>();
        Map<String, String> itemIdOfText = new LinkedHashMap<>();
        for (int i = 0; i < 40; i++) {
            JsonNode lesson = body(mvc.perform(getS("/api/student/courses/" + courseA + "/lessons/" + lessonA, anna, "a")).andExpect(status().isOk()));
            JsonNode match = lesson.at("/activities/4/content");
            JsonNode order = lesson.at("/activities/5/content");
            List<String> rights = new ArrayList<>();
            match.get("rights").forEach(n -> rights.add(n.get("text").asText()));
            rightOrders.add(String.join(",", rights));
            List<String> items = new ArrayList<>();
            order.get("items").forEach(n -> items.add(n.get("text").asText()));
            orders.add(String.join(",", items));
            // Id vế trái, vế phải và mục ORDER đều là token mờ: ổn định giữa các lần tải (không cho biết gì thêm qua việc tải lại).
            match.get("lefts").forEach(n -> assertThat(leftIdOfText.merge(n.get("text").asText(), n.get("id").asText(), (x, y) -> x.equals(y) ? x : "UNSTABLE")).isNotEqualTo("UNSTABLE"));
            match.get("rights").forEach(n -> assertThat(rightIdOfText.merge(n.get("text").asText(), n.get("id").asText(), (x, y) -> x.equals(y) ? x : "UNSTABLE")).isNotEqualTo("UNSTABLE"));
            order.get("items").forEach(n -> assertThat(itemIdOfText.merge(n.get("text").asText(), n.get("id").asText(), (x, y) -> x.equals(y) ? x : "UNSTABLE")).isNotEqualTo("UNSTABLE"));
        }
        // Không id nào trùng id do giáo viên đặt, và id vế phải không bằng id vế trái của chính cặp đó (cũng không bằng cái nào).
        Set<String> authored = Set.of("p1", "p2", "p3", "i1", "i2", "i3", "i4");
        for (Map<String, String> ids : List.of(leftIdOfText, rightIdOfText, itemIdOfText)) {
            assertThat(ids.values()).doesNotContainAnyElementsOf(authored);
        }
        assertThat(rightIdOfText.values()).doesNotContainAnyElementsOf(leftIdOfText.values());
        assertThat(new HashSet<>(itemIdOfText.values())).hasSize(4);
        // Thứ tự thay đổi giữa các lần tải. Có thể ra đúng thứ tự (xác suất 1/n!): loại trừ nó sẽ lộ đáp án qua việc tải lại.
        assertThat(orders.size()).isGreaterThan(1);
        assertThat(rightOrders.size()).isGreaterThan(1);
    }

    @Test
    void studentsOnlySeeThePublishedVersionNeverTheDraft() throws Exception {
        String mcq = activity.get("MCQ").toString();
        // Sửa bản nháp: đổi đáp án đúng sang b, đổi tên bài. Chưa xuất bản.
        updateDraft("MCQ", "Bản nháp", "{\"prompt\":[" + TEXT + "],\"options\":[{\"id\":\"a\",\"text\":\"Một\"},{\"id\":\"b\",\"text\":\"Hai\",\"correct\":true},{\"id\":\"c\",\"text\":\"Ba\"}]}");

        JsonNode lesson = body(mvc.perform(getS("/api/student/courses/" + courseA + "/lessons/" + lessonA, anna, "a")).andExpect(status().isOk()));
        assertThat(lesson.at("/activities/2/title").asText()).isEqualTo("Chọn");
        // Chấm theo bản đã xuất bản: "a" vẫn đúng.
        submit(anna, "a", courseA, mcq, UUID.randomUUID(), "{\"optionIds\":[\"a\"]}").andExpect(status().isOk()).andExpect(jsonPath("$.correct").value(true));

        // Xuất bản lại: giờ "b" mới đúng, và học sinh thấy tên mới.
        publish("a", ownerA, courseA);
        submit(anna, "a", courseA, mcq, UUID.randomUUID(), "{\"optionIds\":[\"b\"]}").andExpect(status().isOk()).andExpect(jsonPath("$.correct").value(true));
        mvc.perform(getS("/api/student/courses/" + courseA + "/lessons/" + lessonA, anna, "a")).andExpect(jsonPath("$.activities[2].title").value("Bản nháp"));
    }

    @Test
    void anActivityDeletedAndRepublishedDisappearsAndNoLongerCountsTowardsProgress() throws Exception {
        submit(anna, "a", courseA, activity.get("CONTENT").toString(), UUID.randomUUID(), "{}").andExpect(status().isOk());
        mvc.perform(getS("/api/student/courses/" + courseA, anna, "a")).andExpect(jsonPath("$.activitiesTotal").value(7)).andExpect(jsonPath("$.activitiesDone").value(1));

        sendStaff(delete("/api/admin/courses/" + courseA + "/activities/" + activity.get("CONTENT")), "a", ownerA).andExpect(status().isOk());
        // Chưa xuất bản lại: học sinh vẫn làm được bài đó (nó còn trong bản đã xuất bản).
        submit(anna, "a", courseA, activity.get("CONTENT").toString(), UUID.randomUUID(), "{}").andExpect(status().isOk());
        publish("a", ownerA, courseA);

        mvc.perform(getS("/api/student/courses/" + courseA, anna, "a")).andExpect(jsonPath("$.activitiesTotal").value(6)).andExpect(jsonPath("$.activitiesDone").value(0));
        submit(anna, "a", courseA, activity.get("CONTENT").toString(), UUID.randomUUID(), "{}").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("ACTIVITY_NOT_FOUND"));
        // Tiến độ của bài đã xoá vẫn nằm trong DB (không bị xoá theo), chỉ không được tính.
        assertThat(count("activity_progress")).isEqualTo(1);
    }

    // ── Chấm điểm ─────────────────────────────────────────────────────────────

    @Test
    void everyTypeIsScoredOnTheServerAndTheAnswerIsRevealedAfterSubmitting() throws Exception {
        submit(anna, "a", courseA, activity.get("CONTENT").toString(), UUID.randomUUID(), "{}").andExpect(status().isOk())
                .andExpect(jsonPath("$.fraction").value(1.0)).andExpect(jsonPath("$.pointsPossible").value(0)).andExpect(jsonPath("$.pointsEarned").value(0)).andExpect(jsonPath("$.counted").value(true));
        submit(anna, "a", courseA, activity.get("FLASHCARD").toString(), UUID.randomUUID(), "{}").andExpect(status().isOk()).andExpect(jsonPath("$.correct").value(true));

        submit(anna, "a", courseA, activity.get("MCQ").toString(), UUID.randomUUID(), "{\"optionIds\":[\"c\"]}").andExpect(status().isOk())
                .andExpect(jsonPath("$.correct").value(false)).andExpect(jsonPath("$.pointsEarned").value(0)).andExpect(jsonPath("$.pointsPossible").value(10))
                .andExpect(jsonPath("$.feedback.correct.optionIds[0]").value("a")).andExpect(jsonPath("$.feedback.explanation").value("EXPL-MCQ-secret"));
        submit(anna, "a", courseA, activity.get("FILL_BLANK").toString(), UUID.randomUUID(), "{\"answers\":[\"GO-secret\",\"nope\"]}").andExpect(status().isOk())
                .andExpect(jsonPath("$.fraction").value(0.5)).andExpect(jsonPath("$.pointsEarned").value(5)).andExpect(jsonPath("$.correct").value(false))
                .andExpect(jsonPath("$.feedback.results[0]").value(true)).andExpect(jsonPath("$.feedback.results[1]").value(false)).andExpect(jsonPath("$.feedback.correct.answers[1]").value("school-secret"));
        // MATCH và ORDER dùng token mờ lấy từ bài đã phát, ghép theo chữ hiển thị (học sinh chỉ có chữ để nối).
        JsonNode delivered = body(mvc.perform(getS("/api/student/courses/" + courseA + "/lessons/" + lessonA, anna, "a")).andExpect(status().isOk()));
        Map<String, String> left = idsByText(delivered.at("/activities/4/content/lefts"));
        Map<String, String> right = idsByText(delivered.at("/activities/4/content/rights"));
        Map<String, String> item = idsByText(delivered.at("/activities/5/content/items"));
        // cat → mèo đúng; dog → bò sai; cow → chó sai.
        submit(anna, "a", courseA, activity.get("MATCH").toString(), UUID.randomUUID(),
                "{\"pairs\":{\"" + left.get("cat") + "\":\"" + right.get("mèo") + "\",\"" + left.get("dog") + "\":\"" + right.get("bò") + "\",\"" + left.get("cow") + "\":\"" + right.get("chó") + "\"}}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.fraction").value(0.3333)).andExpect(jsonPath("$.pointsEarned").value(3))
                .andExpect(jsonPath("$.feedback.correct.pairs." + left.get("dog")).value(right.get("chó")));
        submit(anna, "a", courseA, activity.get("ORDER").toString(), UUID.randomUUID(),
                "{\"itemIds\":[\"" + item.get("one") + "\",\"" + item.get("two") + "\",\"" + item.get("three") + "\",\"" + item.get("four") + "\"]}").andExpect(status().isOk())
                .andExpect(jsonPath("$.correct").value(true)).andExpect(jsonPath("$.pointsEarned").value(10));
        submit(anna, "a", courseA, activity.get("NUMERIC").toString(), UUID.randomUUID(), "{\"value\":42.9}").andExpect(status().isOk())
                .andExpect(jsonPath("$.correct").value(true)).andExpect(jsonPath("$.feedback.correct.value").value(42.5));

        assertThat(count("activity_attempts")).isEqualTo(7);
        assertThat(count("activity_progress")).isEqualTo(7);
        mvc.perform(getS("/api/student/courses/" + courseA, anna, "a")).andExpect(jsonPath("$.activitiesDone").value(7)).andExpect(jsonPath("$.lessonsDone").value(1));
        // Điểm lưu trong DB đúng bằng điểm trả về cho client.
        assertThat(jdbc.queryForList("SELECT activity_type || ':' || points_earned || '/' || points_possible FROM activity_attempts ORDER BY activity_type", String.class))
                .contains("MCQ:0/10", "FILL_BLANK:5/10", "MATCH:3/10", "ORDER:10/10", "NUMERIC:10/10", "CONTENT:0/0", "FLASHCARD:0/0");
    }

    @Test
    void everyAttemptIsScoredAndTheBestOneCountsWithXpOnlyForTheImprovement() throws Exception {
        String mcq = activity.get("MCQ").toString();

        // Lần 1 sai: tính (lần đầu), 0 điểm.
        submit(anna, "a", courseA, mcq, UUID.randomUUID(), "{\"optionIds\":[\"b\"]}").andExpect(jsonPath("$.counted").value(true)).andExpect(jsonPath("$.pointsEarned").value(0))
                .andExpect(jsonPath("$.bestPoints").value(0)).andExpect(jsonPath("$.xpGained").value(0));
        // Lần 2 đúng: điểm cao hơn điểm cao nhất nên điểm bài tăng (improved), XP là phần chênh (10).
        submit(anna, "a", courseA, mcq, UUID.randomUUID(), "{\"optionIds\":[\"a\"]}").andExpect(jsonPath("$.counted").value(false)).andExpect(jsonPath("$.improved").value(true)).andExpect(jsonPath("$.correct").value(true))
                .andExpect(jsonPath("$.pointsEarned").value(10)).andExpect(jsonPath("$.bestPoints").value(10)).andExpect(jsonPath("$.xpGained").value(10));
        // Lần 3 đúng nữa: không cao hơn nên không tính, không thêm XP, điểm cao nhất giữ nguyên.
        submit(anna, "a", courseA, mcq, UUID.randomUUID(), "{\"optionIds\":[\"a\"]}").andExpect(jsonPath("$.improved").value(false)).andExpect(jsonPath("$.bestPoints").value(10)).andExpect(jsonPath("$.xpGained").value(0));
        // Lần 4 sai: thấp hơn, không làm điểm cao nhất tụt.
        submit(anna, "a", courseA, mcq, UUID.randomUUID(), "{\"optionIds\":[\"b\"]}").andExpect(jsonPath("$.improved").value(false)).andExpect(jsonPath("$.bestPoints").value(10)).andExpect(jsonPath("$.xpGained").value(0));

        assertThat(jdbc.queryForMap("SELECT first_points, best_points, attempts, best_fraction FROM activity_progress"))
                .containsEntry("first_points", 0).containsEntry("best_points", 10).containsEntry("attempts", 4).containsEntry("best_fraction", new java.math.BigDecimal("1.0000"));
        assertThat(jdbc.queryForList("SELECT counted FROM activity_attempts ORDER BY created_at", Boolean.class)).containsExactly(true, false, false, false);
        // XP tổng chỉ có phần chênh của lần 2, không phải 10 mỗi lần đúng.
        assertThat(jdbc.queryForObject("SELECT xp_total FROM student_stats", Integer.class)).isEqualTo(10);
    }

    @Test
    void sendingTheSameAttemptIdAgainReturnsTheStoredResultAndChangesNothing() throws Exception {
        String mcq = activity.get("MCQ").toString();
        UUID attemptId = UUID.randomUUID();

        JsonNode first = body(submit(anna, "a", courseA, mcq, attemptId, "{\"optionIds\":[\"b\"]}").andExpect(status().isOk()).andExpect(jsonPath("$.replay").value(false)));
        // Mạng lỗi, app gửi lại đúng id (kể cả khi đáp án trong body khác đi: id mới là khoá).
        JsonNode again = body(submit(anna, "a", courseA, mcq, attemptId, "{\"optionIds\":[\"a\"]}").andExpect(status().isOk()).andExpect(jsonPath("$.replay").value(true)));

        assertThat(again.get("fraction")).isEqualTo(first.get("fraction"));
        assertThat(again.get("pointsEarned")).isEqualTo(first.get("pointsEarned"));
        assertThat(again.get("counted")).isEqualTo(first.get("counted"));
        assertThat(again.get("feedback")).isEqualTo(first.get("feedback"));
        assertThat(count("activity_attempts")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT attempts FROM activity_progress", Integer.class)).isEqualTo(1);
    }

    @Test
    void aRetryOfAStoredAttemptStillReturnsTheStoredResultAfterTheActivityWasDeletedAndRepublished() throws Exception {
        String mcq = activity.get("MCQ").toString();
        UUID attemptId = UUID.randomUUID();
        JsonNode first = body(submit(anna, "a", courseA, mcq, attemptId, "{\"optionIds\":[\"b\"]}").andExpect(status().isOk()));

        // Phản hồi đầu bị mất; trong lúc chờ giáo viên xoá bài và xuất bản lại. Chấm lại sẽ ra 404, nhưng lần nộp đầu đã được ghi.
        sendStaff(delete("/api/admin/courses/" + courseA + "/activities/" + activity.get("MCQ")), "a", ownerA).andExpect(status().isOk());
        publish("a", ownerA, courseA);

        JsonNode retry = body(submit(anna, "a", courseA, mcq, attemptId, "{\"optionIds\":[\"b\"]}").andExpect(status().isOk()).andExpect(jsonPath("$.replay").value(true)));
        assertThat(retry.get("feedback")).isEqualTo(first.get("feedback"));
        submit(anna, "a", courseA, mcq, UUID.randomUUID(), "{\"optionIds\":[\"b\"]}").andExpect(status().isNotFound());
        assertThat(count("activity_attempts")).isEqualTo(1);
    }

    @Test
    void anAttemptIdCannotBeBorrowedByAnotherStudentOrAnotherActivity() throws Exception {
        StudentFixtures.Browser bob = students.login(EMAIL_2, null);
        enroll(bob, courseA, "now() + interval '30 days'");
        UUID attemptId = UUID.randomUUID();
        submit(anna, "a", courseA, activity.get("MCQ").toString(), attemptId, "{\"optionIds\":[\"a\"]}").andExpect(status().isOk());

        submit(bob, "a", courseA, activity.get("MCQ").toString(), attemptId, "{\"optionIds\":[\"a\"]}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ATTEMPT_ID_REUSED"));
        submit(anna, "a", courseA, activity.get("NUMERIC").toString(), attemptId, "{\"value\":1}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ATTEMPT_ID_REUSED"));

        assertThat(count("activity_attempts")).isEqualTo(1);
    }

    @Test
    void malformedAnswersAreRefusedAndStoreNothing() throws Exception {
        String mcq = activity.get("MCQ").toString();

        submit(anna, "a", courseA, mcq, UUID.randomUUID(), "{\"optionIds\":[\"zzz\"]}").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ANSWER_INVALID"));
        submit(anna, "a", courseA, mcq, UUID.randomUUID(), "{\"optionIds\":[\"a\",\"b\"]}").andExpect(status().isBadRequest());
        submit(anna, "a", courseA, mcq, UUID.randomUUID(), "{\"hack\":1}").andExpect(status().isBadRequest());
        submit(anna, "a", courseA, activity.get("FILL_BLANK").toString(), UUID.randomUUID(), "{\"answers\":[\"x\"]}").andExpect(status().isBadRequest());
        submit(anna, "a", courseA, activity.get("ORDER").toString(), UUID.randomUUID(), "{\"itemIds\":[\"i1\"]}").andExpect(status().isBadRequest());
        submit(anna, "a", courseA, activity.get("NUMERIC").toString(), UUID.randomUUID(), "{\"value\":\"abc\"}").andExpect(status().isBadRequest());
        mvc.perform(postS("/api/student/courses/" + courseA + "/activities/" + mcq + "/attempts", anna, "a", "{\"answer\":{\"optionIds\":[\"a\"]}}")).andExpect(status().isBadRequest());
        // Bài không chấm điểm chỉ nhận {}: không để lưu JSON tuỳ ý (tới 8.000 ký tự) mỗi lần nộp.
        submit(anna, "a", courseA, activity.get("CONTENT").toString(), UUID.randomUUID(), "{\"junk\":\"" + "x".repeat(5000) + "\"}").andExpect(status().isBadRequest());
        submit(anna, "a", courseA, activity.get("FLASHCARD").toString(), UUID.randomUUID(), "[]").andExpect(status().isBadRequest());
        // NUL làm Postgres từ chối lưu JSON: phải là 400 có kiểm soát, không phải 500.
        submit(anna, "a", courseA, activity.get("FILL_BLANK").toString(), UUID.randomUUID(), "{\"answers\":[\"\\u0000\",\"x\"]}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ANSWER_INVALID"));

        assertThat(count("activity_attempts")).isZero();
        assertThat(count("activity_progress")).isZero();
    }

    @Test
    void parallelFirstAttemptsOfOneActivityHaveExactlyOneCountedAndParallelReplaysStoreOnce() throws Exception {
        String mcq = activity.get("MCQ").toString();

        inParallel(6, () -> submit(anna, "a", courseA, mcq, UUID.randomUUID(), "{\"optionIds\":[\"b\"]}").andReturn().getResponse().getStatus());

        assertThat(count("activity_attempts")).isEqualTo(6);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activity_attempts WHERE counted", Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT attempts FROM activity_progress", Integer.class)).isEqualTo(6);

        UUID same = UUID.randomUUID();
        String numeric = activity.get("NUMERIC").toString();
        List<Integer> statuses = inParallel(6, () -> submit(anna, "a", courseA, numeric, same, "{\"value\":42.5}").andReturn().getResponse().getStatus());
        assertThat(statuses).containsOnly(200);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activity_attempts WHERE client_attempt_id = ?", Long.class, same)).isEqualTo(1);
    }

    @Test
    void theAttemptRateLimitComesFromSettings() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'learning.attempts_per_hour'");
        String mcq = activity.get("MCQ").toString();

        submit(anna, "a", courseA, mcq, UUID.randomUUID(), "{\"optionIds\":[\"a\"]}").andExpect(status().isOk());
        submit(anna, "a", courseA, mcq, UUID.randomUUID(), "{\"optionIds\":[\"a\"]}").andExpect(status().isOk());
        submit(anna, "a", courseA, mcq, UUID.randomUUID(), "{\"optionIds\":[\"a\"]}").andExpect(status().isTooManyRequests());
        assertThat(count("activity_attempts")).isEqualTo(2);
    }

    // ── Quyền học, tách trung tâm, máy đang học ───────────────────────────────

    @Test
    void aStudentWhoNeverActivatedTheCourseGetsNotFoundEverywhere() throws Exception {
        StudentFixtures.Browser stranger = students.login(EMAIL_2, null);

        mvc.perform(getS("/api/student/courses", stranger, "a")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(getS("/api/student/courses/" + courseA, stranger, "a")).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("COURSE_NOT_FOUND"));
        mvc.perform(getS("/api/student/courses/" + courseA + "/overview", stranger, "a")).andExpect(status().isNotFound());
        mvc.perform(getS("/api/student/courses/" + courseA + "/lessons/" + lessonA, stranger, "a")).andExpect(status().isNotFound());
        submit(stranger, "a", courseA, activity.get("MCQ").toString(), UUID.randomUUID(), "{\"optionIds\":[\"a\"]}").andExpect(status().isNotFound());
        assertThat(count("activity_attempts")).isZero();
    }

    @Test
    void theCourseOfOneCenterIsInvisibleOnAnotherCentersHostEvenToAnEnrolledStudent() throws Exception {
        mvc.perform(getS("/api/student/courses", anna, "b")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(getS("/api/student/courses/" + courseA, anna, "b")).andExpect(status().isNotFound());
        mvc.perform(getS("/api/student/courses/" + courseA + "/lessons/" + lessonA, anna, "b")).andExpect(status().isNotFound());
        submit(anna, "b", courseA, activity.get("MCQ").toString(), UUID.randomUUID(), "{\"optionIds\":[\"a\"]}").andExpect(status().isNotFound());
    }

    @Test
    void anExpiredEnrollmentCannotLearnButKeepsItsProgressAndCanRenew() throws Exception {
        submit(anna, "a", courseA, activity.get("CONTENT").toString(), UUID.randomUUID(), "{}").andExpect(status().isOk());
        jdbc.update("UPDATE enrollments SET access_end = now() - interval '1 minute', access_start = now() - interval '2 days'");

        mvc.perform(getS("/api/student/courses/" + courseA, anna, "a")).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ENROLLMENT_EXPIRED"));
        mvc.perform(getS("/api/student/courses/" + courseA + "/lessons/" + lessonA, anna, "a")).andExpect(status().isForbidden());
        submit(anna, "a", courseA, activity.get("MCQ").toString(), UUID.randomUUID(), "{\"optionIds\":[\"a\"]}").andExpect(status().isForbidden());
        mvc.perform(getS("/api/student/courses", anna, "a")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].expired").value(true)).andExpect(jsonPath("$[0].activitiesDone").value(1));

        // Gia hạn: cùng dòng enrollments, tiến độ còn nguyên.
        jdbc.update("UPDATE enrollments SET access_end = now() + interval '30 days'");
        mvc.perform(getS("/api/student/courses/" + courseA, anna, "a")).andExpect(status().isOk()).andExpect(jsonPath("$.activitiesDone").value(1));
    }

    @Test
    void aStrayEnrollmentRowOfAnotherCenterNeverExposesTheCoursesPublishedVersion() throws Exception {
        // Dòng enrollments ở trung tâm B trỏ vào khoá của trung tâm A (không thể có qua kích hoạt, nhưng bộ lọc center_id của
        // PublishedCourses.latest phải đứng vững một mình, không dựa vào việc dữ liệu luôn sạch).
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')",
                anna.studentId(), centerB, courseA);

        mvc.perform(getS("/api/student/courses", anna, "b")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(getS("/api/student/courses/" + courseA, anna, "b")).andExpect(status().isNotFound());
        mvc.perform(getS("/api/student/courses/" + courseA + "/lessons/" + lessonA, anna, "b")).andExpect(status().isNotFound());
        submit(anna, "b", courseA, activity.get("MCQ").toString(), UUID.randomUUID(), "{\"optionIds\":[\"a\"]}").andExpect(status().isNotFound());
        assertThat(count("activity_attempts")).isZero();
    }

    @Test
    void aClosedCenterStillLetsItsStudentsLearnUntilTheCodesExpire() throws Exception {
        jdbc.update("UPDATE centers SET status = 'CLOSED' WHERE id = ?", centerA);

        mvc.perform(getS("/api/student/home", anna, "a")).andExpect(status().isOk());
        mvc.perform(getS("/api/student/courses", anna, "a")).andExpect(status().isOk());
        mvc.perform(getS("/api/student/courses/" + courseA, anna, "a")).andExpect(status().isOk());
        mvc.perform(getS("/api/student/courses/" + courseA + "/lessons/" + lessonA, anna, "a")).andExpect(status().isOk());
        submit(anna, "a", courseA, activity.get("CONTENT").toString(), UUID.randomUUID(), "{}").andExpect(status().isOk());
    }

    @Test
    void theCourseListShowsPublishedCoursesWithProgressAndSkipsUnpublishedOnes() throws Exception {
        UUID draft = createCourse("a", ownerA, "Chưa xuất bản");
        enroll(anna, draft, "now() + interval '30 days'");
        submit(anna, "a", courseA, activity.get("CONTENT").toString(), UUID.randomUUID(), "{}").andExpect(status().isOk());

        mvc.perform(getS("/api/student/courses", anna, "a")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].courseId").value(courseA.toString())).andExpect(jsonPath("$[0].title").value("Cambridge Starters"))
                .andExpect(jsonPath("$[0].expired").value(false)).andExpect(jsonPath("$[0].lessonsTotal").value(1))
                .andExpect(jsonPath("$[0].lessonsDone").value(0)).andExpect(jsonPath("$[0].activitiesTotal").value(7)).andExpect(jsonPath("$[0].activitiesDone").value(1));
        mvc.perform(getS("/api/student/courses/" + draft, anna, "a")).andExpect(status().isNotFound());
    }

    @Test
    void theOutlineShowsPerActivityDoneFlags() throws Exception {
        submit(anna, "a", courseA, activity.get("MCQ").toString(), UUID.randomUUID(), "{\"optionIds\":[\"b\"]}").andExpect(status().isOk());

        JsonNode course = body(mvc.perform(getS("/api/student/courses/" + courseA, anna, "a")).andExpect(status().isOk()));
        JsonNode lesson = course.at("/modules/0/lessons/0");
        assertThat(lesson.get("activitiesTotal").asInt()).isEqualTo(7);
        assertThat(lesson.get("activitiesDone").asInt()).isEqualTo(1);
        assertThat(lesson.at("/activities/2/done").asBoolean()).isTrue();
        assertThat(lesson.at("/activities/0/done").asBoolean()).isFalse();
        assertThat(course.toString()).doesNotContain("secret").doesNotContain("correct");
    }

    @Test
    void onlyTheDeviceThatIsLearningCanLearn() throws Exception {
        StudentFixtures.Browser laptop = students.login(EMAIL, null);

        mvc.perform(getS("/api/student/courses", anna, "a")).andExpect(status().isOk());
        mvc.perform(getS("/api/student/courses/" + courseA + "/overview", laptop, "a"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.modules[0].lessons[0].id").value(lessonA.toString()));
        mvc.perform(getS("/api/student/courses", laptop, "a")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("OTHER_DEVICE_ACTIVE"));
        submit(laptop, "a", courseA, activity.get("MCQ").toString(), UUID.randomUUID(), "{\"optionIds\":[\"a\"]}").andExpect(status().isConflict());
        assertThat(count("activity_attempts")).isZero();
    }

    @Test
    void anonymousRequestsAreUnauthorized() throws Exception {
        mvc.perform(get("/api/student/courses").header("X-Forwarded-Host", host("a"))).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/student/courses/" + courseA + "/activities/" + activity.get("MCQ") + "/attempts").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN)
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());
    }

    // ── Hành trình của bé (Nhóm 13) ───────────────────────────────────────────

    @Test
    void reviewShowsFeedbackOnlyForSubmittedActivitiesAndFromTheLatestAttempt() throws Exception {
        String url = "/api/student/courses/" + courseA + "/lessons/" + lessonA + "/review";
        // Chưa nộp gì: mọi bài tập có mặt nhưng KHÔNG có phản hồi, đáp án hay lời giải nào (quy tắc 6).
        String before = mvc.perform(getS(url, anna, "a")).andExpect(status().isOk())
                .andExpect(jsonPath("$.activities.length()").value(7))
                .andExpect(jsonPath("$.activities[2].type").value("MCQ")).andExpect(jsonPath("$.activities[2].attempted").value(false))
                .andExpect(jsonPath("$.activities[2].fraction").doesNotExist()).andExpect(jsonPath("$.activities[2].feedback").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        for (String leaked : List.of("secret", "\"correct\"", "explanation")) {
            assertThat(before).as("không được lộ %s trước khi nộp", leaked).doesNotContain(leaked);
        }

        // Sai rồi đúng: xem lại lấy lần nộp GẦN NHẤT (đúng, kèm lời giải); bài khác vẫn chưa có gì.
        submit(anna, "a", courseA, activity.get("MCQ").toString(), UUID.randomUUID(), "{\"optionIds\":[\"b\"]}").andExpect(status().isOk());
        submit(anna, "a", courseA, activity.get("MCQ").toString(), UUID.randomUUID(), "{\"optionIds\":[\"a\"]}").andExpect(status().isOk());
        String after = mvc.perform(getS(url, anna, "a")).andExpect(status().isOk())
                .andExpect(jsonPath("$.lessonId").value(lessonA.toString()))
                .andExpect(jsonPath("$.activities[2].attempted").value(true)).andExpect(jsonPath("$.activities[2].fraction").value(1.0))
                .andExpect(jsonPath("$.activities[2].answer.optionIds[0]").value("a"))
                .andExpect(jsonPath("$.activities[2].feedback.explanation").value("EXPL-MCQ-secret"))
                .andExpect(jsonPath("$.activities[3].attempted").value(false)).andExpect(jsonPath("$.activities[3].feedback").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        assertThat(after).doesNotContain("go-secret").doesNotContain("school-secret").doesNotContain("EXPL-FILL").doesNotContain("EXPL-NUM");

        // Em khác cùng trung tâm có quyền học nhưng chưa nộp gì: không thấy lần nộp của Anna.
        StudentFixtures.Browser bob = students.login(EMAIL_2, null);
        enroll(bob, courseA, "now() + interval '30 days'");
        mvc.perform(getS(url, bob, "a")).andExpect(status().isOk())
                .andExpect(jsonPath("$.activities[2].attempted").value(false)).andExpect(jsonPath("$.activities[2].feedback").doesNotExist());
    }

    @Test
    void reviewIsNotAvailableForExamLessonsNorForStrangersNorForOtherCenters() throws Exception {
        UUID module = UUID.fromString(body(sendStaff(get("/api/admin/courses/" + courseA), "a", ownerA).andExpect(status().isOk())).at("/modules/0/id").asText());
        JsonNode lessons = body(sendStaff(post("/api/admin/courses/" + courseA + "/modules/" + module + "/lessons"), "a", ownerA, Map.of("title", "Mock", "kind", "EXAM")).andExpect(status().isCreated())).at("/modules/0/lessons");
        UUID exam = UUID.fromString(lessons.get(lessons.size() - 1).get("id").asText());
        sendStaff(post("/api/admin/courses/" + courseA + "/lessons/" + exam + "/activities"), "a", ownerA,
                Map.of("type", "MCQ", "title", "Q", "content", json.readTree("{\"prompt\":[" + TEXT + "],\"options\":[{\"id\":\"a\",\"text\":\"Một\",\"correct\":true},{\"id\":\"b\",\"text\":\"Hai\"}]}"))).andExpect(status().isCreated());
        publish("a", ownerA, courseA);

        // Đề thi có luật showAnswers riêng ở phòng thi: không xem lại từng bài.
        mvc.perform(getS("/api/student/courses/" + courseA + "/lessons/" + exam + "/review", anna, "a")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("REVIEW_NOT_AVAILABLE"));
        // Bài học không có trong khoá: 404.
        mvc.perform(getS("/api/student/courses/" + courseA + "/lessons/" + UUID.randomUUID() + "/review", anna, "a")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("LESSON_NOT_FOUND"));
        // Học sinh chưa có quyền học khoá, và học sinh có quyền ở trung tâm khác: 404 như khoá không tồn tại.
        StudentFixtures.Browser stranger = students.login(EMAIL_2, null);
        mvc.perform(getS("/api/student/courses/" + courseA + "/lessons/" + lessonA + "/review", stranger, "a")).andExpect(status().isNotFound());
        mvc.perform(getS("/api/student/courses/" + courseA + "/lessons/" + lessonA + "/review", anna, "b")).andExpect(status().isNotFound());
        // Chưa đăng nhập: 401.
        mvc.perform(get("/api/student/courses/" + courseA + "/lessons/" + lessonA + "/review").header("X-Forwarded-Host", host("a"))).andExpect(status().isUnauthorized());
    }

    @Test
    void courseStateCarriesTheJourneyFieldsAndAGradedScoreOnlyOnceTheStudentHasDoneAGradedActivity() throws Exception {
        // Khoá chưa ghi tuổi, thời lượng, lời mở đầu: trường vắng là null (app không hiện số liệu bịa).
        mvc.perform(getS("/api/student/courses/" + courseA, anna, "a")).andExpect(status().isOk())
                .andExpect(jsonPath("$.modulesTotal").value(1)).andExpect(jsonPath("$.ageMin").value((Object) null)).andExpect(jsonPath("$.durationWeeks").value((Object) null))
                .andExpect(jsonPath("$.intro").value((Object) null))
                .andExpect(jsonPath("$.modules[0].lessons[0].examRole").value((Object) null)).andExpect(jsonPath("$.modules[0].lessons[0].capstone").value(false))
                .andExpect(jsonPath("$.modules[0].lessons[0].score").value((Object) null));
        mvc.perform(getS("/api/student/courses", anna, "a")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].modulesTotal").value(1)).andExpect(jsonPath("$[0].ageMin").value((Object) null));
        // Làm đúng 1 trong 5 bài chấm được (CONTENT, FLASHCARD không chấm): điểm bài học là 1/5, bài chưa làm tính 0.
        submit(anna, "a", courseA, activity.get("MCQ").toString(), UUID.randomUUID(), "{\"optionIds\":[\"a\"]}").andExpect(status().isOk());
        submit(anna, "a", courseA, activity.get("CONTENT").toString(), UUID.randomUUID(), "{}").andExpect(status().isOk());
        mvc.perform(getS("/api/student/courses/" + courseA, anna, "a")).andExpect(status().isOk())
                .andExpect(jsonPath("$.modules[0].lessons[0].score").value(org.hamcrest.Matchers.closeTo(0.2, 0.0001)));
    }

    @Test
    void courseJourneyDetailsAreValidatedPublishedInSnapshot17AndTranslatedForTheStudent() throws Exception {
        String course = "/api/admin/courses/" + courseA;
        // Luật: tuổi phải đủ cặp, 3 đến 18, không ngược; thời lượng 1 đến 104; tối đa 4 khung; lời có đường dẫn bị từ chối; ảnh phải là ảnh của trung tâm.
        sendStaff(patch(course), "a", ownerA, Map.of("title", "Cambridge Starters", "ageMin", 5)).andExpect(status().isBadRequest());
        sendStaff(patch(course), "a", ownerA, Map.of("title", "Cambridge Starters", "ageMin", 9, "ageMax", 5)).andExpect(status().isBadRequest());
        sendStaff(patch(course), "a", ownerA, Map.of("title", "Cambridge Starters", "ageMin", 2, "ageMax", 5)).andExpect(status().isBadRequest());
        sendStaff(patch(course), "a", ownerA, Map.of("title", "Cambridge Starters", "durationWeeks", 105)).andExpect(status().isBadRequest());
        sendStaff(patch(course), "a", ownerA, Map.of("title", "Cambridge Starters", "intro", List.of(Map.of("say", "Xem www.example.com nhé")))).andExpect(status().isBadRequest());
        sendStaff(patch(course), "a", ownerA, Map.of("title", "Cambridge Starters", "intro", List.of(Map.of("say", "x".repeat(161))))).andExpect(status().isBadRequest());
        sendStaff(patch(course), "a", ownerA, Map.of("title", "Cambridge Starters", "intro", java.util.Collections.nCopies(5, Map.of("say", "Chào")))).andExpect(status().isBadRequest());
        sendStaff(patch(course), "a", ownerA, Map.of("title", "Cambridge Starters", "intro", List.of(Map.of("say", "Chào", "imageMediaId", UUID.randomUUID().toString())))).andExpect(status().isBadRequest());
        sendStaff(patch(course), "a", ownerA, Map.of("title", "Cambridge Starters", "intro", List.of(Map.of("say", "Chào", "mood", "ANGRY")))).andExpect(status().isBadRequest());

        // Đúng luật: ghi, đọc lại ở cây nháp.
        sendStaff(patch(course), "a", ownerA, Map.of("title", "Cambridge Starters", "ageMin", 5, "ageMax", 8, "durationWeeks", 24,
                "intro", List.of(Map.of("say", "Chào cậu, tớ là Moo!", "mood", "WAVE", "imageMediaId", mediaA.toString()), Map.of("say", "Cùng tớ đi phiêu lưu nào."))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.ageMin").value(5)).andExpect(jsonPath("$.ageMax").value(8)).andExpect(jsonPath("$.durationWeeks").value(24))
                .andExpect(jsonPath("$.intro.length()").value(2)).andExpect(jsonPath("$.intro[1].mood").value("HAPPY")).andExpect(jsonPath("$.hasUnpublishedChanges").value(true));
        // Ảnh của lời mở đầu đang dùng: không xoá được.
        sendStaff(delete("/api/admin/media/" + mediaA), "a", ownerA).andExpect(status().isConflict());
        // Gửi lại đúng giá trị cũ, hay PATCH không nhắc tới hành trình: giữ nguyên.
        sendStaff(patch(course), "a", ownerA, Map.of("title", "Cambridge Starters")).andExpect(status().isOk()).andExpect(jsonPath("$.ageMin").value(5)).andExpect(jsonPath("$.intro.length()").value(2));

        // Thêm tiếng Việt, dịch tên và lời mở đầu (đúng số khung).
        sendStaff(post(course + "/languages"), "a", ownerA, Map.of("language", "vi")).andExpect(status().isCreated());
        sendStaff(put(course + "/texts/vi"), "a", ownerA, Map.of("title", "Khởi động", "intro", List.of("Chào cậu!"))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INTRO_TRANSLATION_INVALID"));
        sendStaff(put(course + "/texts/vi"), "a", ownerA, Map.of("title", "Khởi động", "intro", List.of("Chào cậu, tớ là Moo!", "Cùng tớ đi phiêu lưu nào.")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.baseIntro.length()").value(2)).andExpect(jsonPath("$.intro[0]").value("Chào cậu, tớ là Moo!"));
        publish("a", ownerA, courseA);

        // Snapshot 17: tuổi, thời lượng, lời mở đầu ở gốc; bản dịch lời mở đầu ở texts.vi.intro; ảnh nằm trong media của bản xuất bản.
        JsonNode snapshot = json.readTree(jdbc.queryForObject("SELECT snapshot::text FROM course_versions WHERE course_id = ? ORDER BY version DESC LIMIT 1", String.class, courseA));
        assertThat(snapshot.get("schema").asInt()).isEqualTo(18);
        assertThat(snapshot.get("ageMin").asInt()).isEqualTo(5);
        assertThat(snapshot.get("ageMax").asInt()).isEqualTo(8);
        assertThat(snapshot.get("durationWeeks").asInt()).isEqualTo(24);
        assertThat(snapshot.at("/intro/0/mood").asText()).isEqualTo("WAVE");
        assertThat(snapshot.at("/texts/vi/intro/1/say").asText()).isEqualTo("Cùng tớ đi phiêu lưu nào.");
        assertThat(snapshot.get("readAloud").asBoolean()).as("khoá có lời mở đầu thì đọc to").isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM course_version_media vm JOIN course_versions v ON v.id = vm.version_id WHERE v.course_id = ? AND vm.media_id = ?", Long.class, courseA, mediaA)).isPositive();

        // Học sinh: chữ gốc khi chưa chọn tiếng Việt, kèm ảnh có URL ký và cờ đọc to.
        String firstUrl = "/api/student/courses/" + courseA;
        mvc.perform(getS(firstUrl, anna, "a")).andExpect(status().isOk())
                .andExpect(jsonPath("$.ageMin").value(5)).andExpect(jsonPath("$.ageMax").value(8)).andExpect(jsonPath("$.durationWeeks").value(24))
                .andExpect(jsonPath("$.intro.length()").value(2)).andExpect(jsonPath("$.intro[0].say").value("Chào cậu, tớ là Moo!")).andExpect(jsonPath("$.intro[0].mood").value("WAVE"))
                .andExpect(jsonPath("$.intro[0].imageUrl").isNotEmpty()).andExpect(jsonPath("$.intro[0].speak").value(true)).andExpect(jsonPath("$.intro[1].imageUrl").doesNotExist());
        // Chọn tiếng Việt: lời mở đầu theo bản dịch, ngôn ngữ của cờ đọc to là vi; ảnh và cảm xúc vẫn của bản gốc.
        mvc.perform(put(firstUrl + "/language").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies()).contentType(MediaType.APPLICATION_JSON).content("{\"language\":\"vi\"}"))
                .andExpect(status().isOk());
        mvc.perform(getS(firstUrl, anna, "a")).andExpect(status().isOk())
                .andExpect(jsonPath("$.intro[1].say").value("Cùng tớ đi phiêu lưu nào.")).andExpect(jsonPath("$.intro[1].lang").value("vi")).andExpect(jsonPath("$.intro[0].mood").value("WAVE"));

        // Bỏ lời mở đầu, tuổi, thời lượng: xoá sạch (không còn bản dịch phát ra).
        sendStaff(patch(course), "a", ownerA, Map.of("title", "Cambridge Starters", "clearAge", true, "clearDuration", true, "intro", List.of()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.ageMin").value((Object) null)).andExpect(jsonPath("$.durationWeeks").value((Object) null)).andExpect(jsonPath("$.intro").value((Object) null));
    }

    @Test
    void anOlderSnapshotWithoutTheJourneyFieldsReadsAsEmptyValuesAndStillPlays() throws Exception {
        // Bản xuất bản trước schema 17 (không có tuổi, thời lượng, lời mở đầu, readAloud): đọc ra giá trị rỗng, bài vẫn phát và xem lại được.
        jdbc.update("UPDATE course_versions SET snapshot = (snapshot - 'ageMin' - 'ageMax' - 'durationWeeks' - 'intro') || '{\"schema\":16}'::jsonb WHERE course_id = ?", courseA);
        mvc.perform(getS("/api/student/courses/" + courseA, anna, "a")).andExpect(status().isOk())
                .andExpect(jsonPath("$.ageMin").value((Object) null)).andExpect(jsonPath("$.ageMax").value((Object) null)).andExpect(jsonPath("$.durationWeeks").value((Object) null))
                .andExpect(jsonPath("$.intro").value((Object) null)).andExpect(jsonPath("$.modulesTotal").value(1));
        mvc.perform(getS("/api/student/courses/" + courseA + "/lessons/" + lessonA, anna, "a")).andExpect(status().isOk());
        mvc.perform(getS("/api/student/courses/" + courseA + "/lessons/" + lessonA + "/review", anna, "a")).andExpect(status().isOk());
    }

    // ── Hỗ trợ ────────────────────────────────────────────────────────────────

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private MockHttpServletRequestBuilder getS(String path, StudentFixtures.Browser by, String suffix) {
        return get(path).header("X-Forwarded-Host", host(suffix)).cookie(by.cookies());
    }

    private MockHttpServletRequestBuilder postS(String path, StudentFixtures.Browser by, String suffix, String body) {
        return post(path).header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by.cookies()).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private ResultActions submit(StudentFixtures.Browser by, String suffix, UUID course, String activityId, UUID attemptId, String answerJson) throws Exception {
        return mvc.perform(postS("/api/student/courses/" + course + "/activities/" + activityId + "/attempts", by, suffix,
                "{\"clientAttemptId\":\"" + attemptId + "\",\"answer\":" + answerJson + "}"));
    }

    /** Chữ hiển thị → id trong một danh sách {id, text} đã phát cho học sinh. */
    private static Map<String, String> idsByText(JsonNode list) {
        Map<String, String> ids = new LinkedHashMap<>();
        list.forEach(n -> ids.put(n.get("text").asText(), n.get("id").asText()));
        return ids;
    }

    private void enroll(StudentFixtures.Browser student, UUID course, String endExpression) {
        UUID center = jdbc.queryForObject("SELECT center_id FROM courses WHERE id = ?", UUID.class, course);
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', " + endExpression + ")",
                student.studentId(), center, course);
    }

    private ResultActions sendStaff(MockHttpServletRequestBuilder request, String suffix, Cookie by) throws Exception {
        return mvc.perform(request.header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by));
    }

    private ResultActions sendStaff(MockHttpServletRequestBuilder request, String suffix, Cookie by, Object body) throws Exception {
        return mvc.perform(request.header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private void add(String type, String title, String contentJson) throws Exception {
        JsonNode tree = body(sendStaff(post("/api/admin/courses/" + courseA + "/lessons/" + lessonA + "/activities"), "a", ownerA,
                Map.of("type", type, "title", title, "content", json.readTree(contentJson))).andExpect(status().isCreated()));
        JsonNode activities = tree.at("/modules/0/lessons/0/activities");
        activity.put(type, UUID.fromString(activities.get(activities.size() - 1).get("id").asText()));
    }

    private void updateDraft(String type, String title, String contentJson) throws Exception {
        sendStaff(put("/api/admin/courses/" + courseA + "/activities/" + activity.get(type)), "a", ownerA,
                Map.of("type", type, "title", title, "content", json.readTree(contentJson))).andExpect(status().isOk());
    }

    private void publish(String suffix, Cookie by, UUID course) throws Exception {
        sendStaff(post("/api/admin/courses/" + course + "/publish"), suffix, by, Map.of()).andExpect(status().isOk());
    }

    private UUID createCourse(String suffix, Cookie by, String title) throws Exception {
        return UUID.fromString(body(sendStaff(post("/api/admin/courses"), suffix, by, Map.of("title", title)).andExpect(status().isCreated())).get("id").asText());
    }

    private UUID addModule(String suffix, Cookie by, UUID course, String title) throws Exception {
        JsonNode modules = body(sendStaff(post("/api/admin/courses/" + course + "/modules"), suffix, by, Map.of("title", title)).andExpect(status().isCreated())).get("modules");
        return UUID.fromString(modules.get(modules.size() - 1).get("id").asText());
    }

    private UUID addLesson(String suffix, Cookie by, UUID course, UUID module, String title) throws Exception {
        JsonNode tree = body(sendStaff(post("/api/admin/courses/" + course + "/modules/" + module + "/lessons"), suffix, by, Map.of("title", title, "kind", "STANDARD")).andExpect(status().isCreated()));
        JsonNode lessons = tree.at("/modules/0/lessons");
        return UUID.fromString(lessons.get(lessons.size() - 1).get("id").asText());
    }

    private UUID uploadImage(String suffix, Cookie by) throws Exception {
        byte[] content = new byte[64];
        Arrays.fill(content, (byte) 7);
        System.arraycopy(PNG_HEAD, 0, content, 0, PNG_HEAD.length);
        return UUID.fromString(body(mvc.perform(multipart("/api/admin/media").file(new MockMultipartFile("file", "cat.png", "image/png", content))
                .header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by)).andExpect(status().isCreated())).get("id").asText());
    }

    private Cookie member(StaffFixtures fixtures, UUID centerId, String email) throws Exception {
        UUID id = fixtures.createStaff(email, "NONE");
        fixtures.addMember(centerId, id, "OWNER", "ACTIVE");
        return fixtures.login(email);
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    /** Huy hiệu cấp lập trình (L2) em đã có ở trung tâm A. */
    private List<String> codingBadges(StudentFixtures.Browser student) {
        return jdbc.queryForList("SELECT badge FROM student_badges WHERE student_id = ? AND center_id = ? AND badge LIKE 'CODE\\_%' ORDER BY badge", String.class,
                student.studentId(), centerA);
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }

    private void resetSettings() {
        jdbc.update("UPDATE platform_settings SET value = '600' WHERE key = 'learning.attempts_per_hour'");
    }

    private <T> List<T> inParallel(int threads, Callable<T> task) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get());
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }
}
