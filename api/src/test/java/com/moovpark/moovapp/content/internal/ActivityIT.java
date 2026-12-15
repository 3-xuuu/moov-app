package com.moovpark.moovapp.content.internal;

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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Bài tập trong Studio (plan mục 4.8, tuần 4): tạo, sửa, xoá, đổi thứ tự cho 7 loại; media đi kèm (đúng loại, đúng trung tâm,
 * chặn xoá khi đang dùng); xuất bản có bài tập; trung tâm A không đụng được B; quyền và trạng thái trung tâm.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ActivityIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    // PNG hợp lệ tối thiểu (có khối kích thước 8×8): api đọc kích thước ảnh từ phần đầu file khi upload.
    private static final byte[] PNG_HEAD = com.moovpark.moovapp.testsupport.TestImages.png(8, 8);
    private static final byte[] MP3_HEAD = {'I', 'D', '3', 4, 0, 0, 0, 0, 0, 0};
    private static final String TEXT = "{\"type\":\"TEXT\",\"markdown\":\"Đề bài\"}";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    final ObjectMapper json = new ObjectMapper();

    UUID centerA;
    UUID centerB;
    Cookie ownerA;
    Cookie teacherA;
    Cookie ownerB;
    UUID courseA;
    UUID courseB;
    UUID moduleA;
    UUID lessonA;
    UUID lessonB;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        resetSettings();
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        ownerA = member(fixtures, centerA, "owner-a@example.com", "OWNER");
        teacherA = member(fixtures, centerA, "teacher-a@example.com", "TEACHER");
        ownerB = member(fixtures, centerB, "owner-b@example.com", "OWNER");
        courseA = createCourse("a", ownerA, "Cambridge Starters");
        courseB = createCourse("b", ownerB, "STEAM 1");
        moduleA = addModule("a", ownerA, courseA, "Unit 1");
        lessonA = addLesson("a", ownerA, courseA, moduleA, "Colours");
        lessonB = addLesson("b", ownerB, courseB, addModule("b", ownerB, courseB, "Of B"), "Lesson B");
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        resetSettings();
    }

    // ── Bảy loại bài ──────────────────────────────────────────────────────────

    @Test
    void everyTypeCanBeCreatedReadBackWithItsAnswersAndShowsInTheTree() throws Exception {
        Map<String, String> contents = Map.of(
                "CONTENT", "{\"blocks\":[" + TEXT + "]}",
                "FLASHCARD", "{\"cards\":[{\"front\":\"cat\",\"back\":\"mèo\"}]}",
                "MCQ", "{\"prompt\":[" + TEXT + "],\"options\":[{\"id\":\"a\",\"text\":\"1\",\"correct\":true},{\"id\":\"b\",\"text\":\"2\"}]}",
                "FILL_BLANK", "{\"text\":\"I {{1}} home.\",\"blanks\":[{\"answers\":[\"go\"]}]}",
                "MATCH", "{\"pairs\":[{\"id\":\"p1\",\"left\":\"cat\",\"right\":\"mèo\"},{\"id\":\"p2\",\"left\":\"dog\",\"right\":\"chó\"}]}",
                "ORDER", "{\"items\":[{\"id\":\"i1\",\"text\":\"I\"},{\"id\":\"i2\",\"text\":\"run\"}]}",
                "NUMERIC", "{\"prompt\":[" + TEXT + "],\"answer\":4,\"tolerance\":0.5}");

        for (Map.Entry<String, String> entry : contents.entrySet()) {
            create("a", teacherA, courseA, lessonA, entry.getKey(), "Bài " + entry.getKey(), null, entry.getValue()).andExpect(status().isCreated());
        }

        JsonNode tree = body(mvc.perform(withA(get(base(courseA)), teacherA)).andExpect(status().isOk()));
        JsonNode activities = tree.at("/modules/0/lessons/0/activities");
        assertThat(activities).hasSize(7);
        for (JsonNode node : activities) {
            String type = node.get("type").asText();
            boolean scored = !type.equals("CONTENT") && !type.equals("FLASHCARD");
            assertThat(node.get("points").asInt()).as(type).isEqualTo(scored ? 10 : 0);
            // Sườn khoá chỉ có tóm tắt, không có nội dung (và đáp án).
            assertThat(node.has("content")).isFalse();
            JsonNode full = body(mvc.perform(withA(get(base(courseA) + "/activities/" + node.get("id").asText()), teacherA)).andExpect(status().isOk()));
            assertThat(full.get("type").asText()).isEqualTo(type);
            // Nội dung đọc lại đúng thứ đã gửi (chọn một trường đặc trưng của từng loại).
            JsonNode content = full.get("content");
            switch (type) {
                case "CONTENT" -> assertThat(content.at("/blocks/0/markdown").asText()).isEqualTo("Đề bài");
                case "FLASHCARD" -> assertThat(content.at("/cards/0/back").asText()).isEqualTo("mèo");
                case "MCQ" -> assertThat(content.get("options")).hasSize(2);
                case "FILL_BLANK" -> assertThat(content.at("/blanks/0/answers/0").asText()).isEqualTo("go");
                case "MATCH" -> assertThat(content.at("/pairs/1/right").asText()).isEqualTo("chó");
                case "ORDER" -> assertThat(content.at("/items/1/text").asText()).isEqualTo("run");
                case "NUMERIC" -> assertThat(content.get("answer").asDouble()).isEqualTo(4.0);
                default -> throw new AssertionError(type);
            }
        }
        // Đáp án có trong bản đầy đủ dành cho giáo viên.
        String mcqId = findId(activities, "MCQ");
        mvc.perform(withA(get(base(courseA) + "/activities/" + mcqId), teacherA)).andExpect(status().isOk())
                .andExpect(jsonPath("$.content.options[0].correct").value(true));
        assertThat(positions(activities)).containsExactly(1, 2, 3, 4, 5, 6, 7);
    }

    @Test
    void thePreviewShowsADraftActivityLikeAStudentWouldSeeIt() throws Exception {
        create("a", ownerA, courseA, lessonA, "MCQ", "Câu hỏi", null, "{\"prompt\":[" + TEXT + "],\"options\":[{\"id\":\"a\",\"text\":\"1\",\"correct\":true},{\"id\":\"b\",\"text\":\"2\"}],\"explanation\":\"BI-MAT-LOI-GIAI\"}").andExpect(status().isCreated());
        JsonNode activities = body(mvc.perform(withA(get(base(courseA)), teacherA)).andExpect(status().isOk())).at("/modules/0/lessons/0/activities");
        String mcqId = findId(activities, "MCQ");
        String preview = mvc.perform(withA(get(base(courseA) + "/activities/" + mcqId + "/preview"), teacherA)).andExpect(status().isOk())
                .andExpect(jsonPath("$.type").value("MCQ")).andExpect(jsonPath("$.content.options.length()").value(2))
                // Không lộ đáp án và lời giải: xem trước đi cùng đường phát của học sinh.
                .andExpect(jsonPath("$.content.options[0].correct").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        assertThat(preview).doesNotContain("BI-MAT");
        // Trung tâm khác không xem được bài của trung tâm này.
        mvc.perform(withB(get(base(courseA) + "/activities/" + mcqId + "/preview"), ownerB)).andExpect(status().isNotFound());
    }

    @Test
    void pointsDefaultByTypeAreSettableForScoredTypesAndForcedToZeroOtherwise() throws Exception {
        create("a", ownerA, courseA, lessonA, "NUMERIC", "N", 25, "{\"prompt\":[" + TEXT + "],\"answer\":1,\"tolerance\":0}").andExpect(status().isCreated());
        create("a", ownerA, courseA, lessonA, "CONTENT", "C", 99, "{\"blocks\":[" + TEXT + "]}").andExpect(status().isCreated());
        create("a", ownerA, courseA, lessonA, "NUMERIC", "Too many", 1001, "{\"prompt\":[" + TEXT + "],\"answer\":1,\"tolerance\":0}").andExpect(status().isBadRequest());

        assertThat(jdbc.queryForList("SELECT type || ':' || points FROM activities ORDER BY position", String.class)).containsExactly("NUMERIC:25", "CONTENT:0");
    }

    @Test
    void updatingReplacesTheContentButNeverChangesTheType() throws Exception {
        String id = firstActivityId(create("a", ownerA, courseA, lessonA, "NUMERIC", "Cũ", 10, "{\"prompt\":[" + TEXT + "],\"answer\":1,\"tolerance\":0}"));

        update("a", ownerA, courseA, id, "NUMERIC", "Mới", 20, "{\"prompt\":[" + TEXT + "],\"answer\":2,\"tolerance\":0.1,\"unit\":\"m\"}").andExpect(status().isOk());
        mvc.perform(withA(get(base(courseA) + "/activities/" + id), ownerA)).andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Mới")).andExpect(jsonPath("$.points").value(20))
                .andExpect(jsonPath("$.content.answer").value(2.0)).andExpect(jsonPath("$.content.unit").value("m"));

        update("a", ownerA, courseA, id, "MCQ", "Đổi loại", 10, "{\"prompt\":[" + TEXT + "],\"options\":[{\"id\":\"a\",\"text\":\"1\",\"correct\":true},{\"id\":\"b\",\"text\":\"2\"}]}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ACTIVITY_INVALID"));
        assertThat(jdbc.queryForObject("SELECT type FROM activities WHERE id = ?", String.class, UUID.fromString(id))).isEqualTo("NUMERIC");
    }

    @Test
    void invalidContentIsRefusedWithAClearMessageAndStoresNothing() throws Exception {
        create("a", ownerA, courseA, lessonA, "MCQ", "Sai", null, "{\"prompt\":[" + TEXT + "],\"options\":[{\"id\":\"a\",\"text\":\"1\"},{\"id\":\"b\",\"text\":\"2\"}]}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ACTIVITY_INVALID"))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("ít nhất một đáp án đúng")));
        create("a", ownerA, courseA, lessonA, "NUMERIC", "Sai", null, "{\"prompt\":[" + TEXT + "],\"anwser\":1,\"tolerance\":0}").andExpect(status().isBadRequest());
        create("a", ownerA, courseA, lessonA, "POEM", "Sai", null, "{}").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ACTIVITY_INVALID"));
        create("a", ownerA, courseA, lessonA, "CONTENT", "  ", null, "{\"blocks\":[" + TEXT + "]}").andExpect(status().isBadRequest());
        create("a", ownerA, courseA, lessonA, "CONTENT", "Video lạ", null, "{\"blocks\":[{\"type\":\"VIDEO\",\"url\":\"https://evil.com/x\"}]}").andExpect(status().isBadRequest());

        assertThat(count("activities")).isZero();
    }

    @Test
    void aVideoLinkIsStoredInItsCanonicalForm() throws Exception {
        String id = firstActivityId(create("a", ownerA, courseA, lessonA, "CONTENT", "Video", null,
                "{\"blocks\":[{\"type\":\"VIDEO\",\"url\":\"https://youtu.be/dQw4w9WgXcQ?si=zzz\"},{\"type\":\"VIDEO\",\"url\":\"https://player.vimeo.com/video/76979871?h=x\"}]}"));

        mvc.perform(withA(get(base(courseA) + "/activities/" + id), ownerA)).andExpect(status().isOk())
                .andExpect(jsonPath("$.content.blocks[0].url").value("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
                .andExpect(jsonPath("$.content.blocks[1].url").value("https://vimeo.com/76979871"));
    }

    @Test
    void activitiesPerLessonAreLimitedBySettings() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'content.max_activities_per_lesson'");
        create("a", ownerA, courseA, lessonA, "CONTENT", "1", null, "{\"blocks\":[" + TEXT + "]}").andExpect(status().isCreated());
        create("a", ownerA, courseA, lessonA, "CONTENT", "2", null, "{\"blocks\":[" + TEXT + "]}").andExpect(status().isCreated());
        create("a", ownerA, courseA, lessonA, "CONTENT", "3", null, "{\"blocks\":[" + TEXT + "]}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ACTIVITY_LIMIT"));
    }

    @Test
    void theDefaultPointsAndTheSizeLimitsComeFromSettings() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '7' WHERE key = 'content.default_activity_points'");
        create("a", ownerA, courseA, lessonA, "NUMERIC", "N", null, "{\"prompt\":[" + TEXT + "],\"answer\":1,\"tolerance\":0}").andExpect(status().isCreated());
        assertThat(jdbc.queryForObject("SELECT points FROM activities", Integer.class)).isEqualTo(7);

        // Mỗi khoá tối đa N bài tập (ngoài trần theo bài học).
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'content.max_activities_per_course'");
        UUID lesson2 = addLesson("a", ownerA, courseA, moduleA, "Animals");
        create("a", ownerA, courseA, lesson2, "CONTENT", "2", null, "{\"blocks\":[" + TEXT + "]}").andExpect(status().isCreated());
        create("a", ownerA, courseA, lesson2, "CONTENT", "3", null, "{\"blocks\":[" + TEXT + "]}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ACTIVITY_LIMIT"));

        // Cỡ JSON của một bài (khi tạo và khi sửa).
        jdbc.update("UPDATE platform_settings SET value = '1000' WHERE key = 'content.max_activity_bytes'");
        jdbc.update("UPDATE platform_settings SET value = '50' WHERE key = 'content.max_activities_per_course'");
        String big = "{\"blocks\":[{\"type\":\"TEXT\",\"markdown\":\"" + "x".repeat(1200) + "\"}]}";
        create("a", ownerA, courseA, lesson2, "CONTENT", "Dài", null, big).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ACTIVITY_INVALID"));
        String id = firstActivityId(createContent("nhỏ"));
        update("a", ownerA, courseA, id, "CONTENT", "Dài", null, big).andExpect(status().isBadRequest());
        assertThat(count("activities")).isEqualTo(3);
    }

    @Test
    void parallelCreatesInOneLessonNeverCollideOnPosition() throws Exception {
        List<Integer> statuses = inParallel(8, () -> createContent("song song").andReturn().getResponse().getStatus());

        assertThat(statuses).containsOnly(201);
        assertThat(jdbc.queryForList("SELECT position FROM activities WHERE lesson_id = ? ORDER BY position", Integer.class, lessonA))
                .containsExactly(1, 2, 3, 4, 5, 6, 7, 8);
    }

    @Test
    void savingAnActivityRacingWithDeletingItsMediaNeverEndsInAServerErrorOrADanglingReference() throws Exception {
        for (int round = 0; round < 8; round++) {
            UUID image = uploadMedia("a", ownerA, "r" + round + ".png", PNG_HEAD);
            String title = "vòng " + round;
            List<Integer> statuses = runTogether(
                    () -> create("a", ownerA, courseA, lessonA, "CONTENT", title, null, "{\"blocks\":[{\"type\":\"IMAGE\",\"mediaId\":\"" + image + "\"}]}").andReturn().getResponse().getStatus(),
                    () -> deleteMedia("a", ownerA, image).andReturn().getResponse().getStatus());

            // Lưu bài: 201, hoặc 400 nếu media đã bị xoá trước. Xoá media: 204, hoặc 409 nếu bài đã nhận nó. Không bao giờ 500
            // (trước khi sửa, xoá chen giữa lúc lưu chưa commit sẽ dội lên thành lỗi khoá ngoại).
            assertThat(statuses.get(0)).as("lưu bài, vòng %d", round).isIn(201, 400);
            assertThat(statuses.get(1)).as("xoá media, vòng %d", round).isIn(204, 409);
            assertThat(statuses.get(0) == 201 && statuses.get(1) == 204).as("không được vừa có bài trỏ vào media vừa xoá media").isFalse();
            boolean mediaExists = jdbc.queryForObject("SELECT count(*) FROM media_assets WHERE id = ?", Long.class, image) == 1;
            assertThat(jdbc.queryForObject("SELECT count(*) FROM activity_media WHERE media_id = ?", Long.class, image) == 1).isEqualTo(statuses.get(0) == 201);
            assertThat(mediaExists).isEqualTo(statuses.get(1) != 204);
        }
    }

    // ── Thứ tự và xoá ─────────────────────────────────────────────────────────

    @Test
    void reorderingRenumbersAndAStaleListIsRefused() throws Exception {
        String a1 = firstActivityId(createContent("1"));
        String a2 = lastActivityId(createContent("2"));
        String a3 = lastActivityId(createContent("3"));

        send(put(base(courseA) + "/lessons/" + lessonA + "/activities/order"), "a", ownerA, Map.of("ids", List.of(a3, a1, a2))).andExpect(status().isOk())
                .andExpect(jsonPath("$.modules[0].lessons[0].activities[0].id").value(a3))
                .andExpect(jsonPath("$.modules[0].lessons[0].activities[2].position").value(3));
        send(put(base(courseA) + "/lessons/" + lessonA + "/activities/order"), "a", ownerA, Map.of("ids", List.of(a3, a1))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ORDER_STALE"));
        send(put(base(courseA) + "/lessons/" + lessonA + "/activities/order"), "a", ownerA, Map.of("ids", List.of(a3, a1, a1))).andExpect(status().isConflict());
    }

    @Test
    void deletingAnActivityDeletesItsMediaLinksAndDeletingALessonOrModuleTakesItsActivities() throws Exception {
        UUID image = uploadMedia("a", ownerA, "i.png", PNG_HEAD);
        String keep = firstActivityId(createContent("keep"));
        String withImage = lastActivityId(create("a", ownerA, courseA, lessonA, "CONTENT", "Có ảnh", null, "{\"blocks\":[{\"type\":\"IMAGE\",\"mediaId\":\"" + image + "\"}]}"));
        assertThat(count("activity_media")).isEqualTo(1);

        mvc.perform(withA(delete(base(courseA) + "/activities/" + withImage), ownerA)).andExpect(status().isOk())
                .andExpect(jsonPath("$.modules[0].lessons[0].activities.length()").value(1));
        assertThat(count("activity_media")).isZero();
        assertThat(jdbc.queryForObject("SELECT payload->>'courseId' FROM audit_log WHERE action = 'content.activity_delete'", String.class)).isEqualTo(courseA.toString());
        mvc.perform(withA(delete(base(courseA) + "/activities/" + withImage), ownerA)).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("ACTIVITY_NOT_FOUND"));

        mvc.perform(withA(delete(base(courseA) + "/lessons/" + lessonA), ownerA)).andExpect(status().isOk());
        assertThat(count("activities")).isZero();
        UUID lesson2 = addLesson("a", ownerA, courseA, moduleA, "Animals");
        send(post(base(courseA) + "/lessons/" + lesson2 + "/activities"), "a", ownerA, Map.of("type", "CONTENT", "title", "x", "content", Map.of("blocks", List.of(json.readTree(TEXT))))).andExpect(status().isCreated());
        mvc.perform(withA(delete(base(courseA) + "/modules/" + moduleA), ownerA)).andExpect(status().isOk());
        assertThat(count("activities")).isZero();
        assertThat(keep).isNotBlank();
    }

    // ── Media ─────────────────────────────────────────────────────────────────

    @Test
    void mediaMustExistBelongToThisCenterAndBeTheRightKind() throws Exception {
        UUID image = uploadMedia("a", ownerA, "i.png", PNG_HEAD);
        UUID audio = uploadMedia("a", ownerA, "a.mp3", MP3_HEAD);
        UUID imageOfB = uploadMedia("b", ownerB, "b.png", PNG_HEAD);

        create("a", ownerA, courseA, lessonA, "CONTENT", "ok", null, "{\"blocks\":[{\"type\":\"IMAGE\",\"mediaId\":\"" + image + "\"},{\"type\":\"AUDIO\",\"mediaId\":\"" + audio + "\"}]}").andExpect(status().isCreated());
        // Audio ở chỗ ảnh, ảnh ở chỗ audio, media của trung tâm khác, media không tồn tại: cùng một lỗi, không lộ id của B.
        for (String block : List.of(
                "{\"type\":\"IMAGE\",\"mediaId\":\"" + audio + "\"}",
                "{\"type\":\"AUDIO\",\"mediaId\":\"" + image + "\"}",
                "{\"type\":\"IMAGE\",\"mediaId\":\"" + imageOfB + "\"}",
                "{\"type\":\"IMAGE\",\"mediaId\":\"" + UUID.randomUUID() + "\"}")) {
            create("a", ownerA, courseA, lessonA, "CONTENT", "bad", null, "{\"blocks\":[" + block + "]}").andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("ACTIVITY_INVALID"));
        }
        create("a", ownerA, courseA, lessonA, "FLASHCARD", "thẻ", null, "{\"cards\":[{\"front\":\"a\",\"back\":\"b\",\"imageMediaId\":\"" + image + "\",\"audioMediaId\":\"" + audio + "\"}]}").andExpect(status().isCreated());
        assertThat(count("activities")).isEqualTo(2);
        assertThat(count("activity_media")).isEqualTo(4);
    }

    /** Nhóm 13: ảnh của bước STEP và ví dụ động (demoMediaId) của Bí kíp là media của bài: đúng trung tâm, đúng loại, và chặn xoá. */
    @Test
    void storyStepImagesAndGuideDemosFollowTheSameMediaRules() throws Exception {
        UUID image = uploadMedia("a", ownerA, "i.png", PNG_HEAD);
        UUID audio = uploadMedia("a", ownerA, "a.mp3", MP3_HEAD);
        UUID imageOfB = uploadMedia("b", ownerB, "b.png", PNG_HEAD);
        String rubric = "\"rubric\":{\"minSprites\":1,\"minPages\":1,\"requiredOpcodes\":[\"onflag\"],\"minBlocks\":1}";

        create("a", ownerA, courseA, lessonA, "CONTENT", "Kể", null, "{\"blocks\":[{\"type\":\"SAY\",\"text\":\"Chào\"},{\"type\":\"STEP\",\"text\":\"Bấm\",\"imageMediaId\":\"" + image + "\"}]}").andExpect(status().isCreated());
        create("a", ownerA, courseA, lessonA, "BLOCK_JR", "Làm", null, "{\"prompt\":[" + TEXT + "]," + rubric + ",\"guide\":{\"say\":\"Cờ nhé\",\"demoMediaId\":\"" + image + "\"}}").andExpect(status().isCreated());
        for (UUID bad : List.of(audio, imageOfB, UUID.randomUUID())) {
            create("a", ownerA, courseA, lessonA, "CONTENT", "bad", null, "{\"blocks\":[{\"type\":\"SAY\",\"text\":\"Chào\"},{\"type\":\"STEP\",\"text\":\"Bấm\",\"imageMediaId\":\"" + bad + "\"}]}")
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ACTIVITY_INVALID"));
            create("a", ownerA, courseA, lessonA, "BLOCK_JR", "bad", null, "{\"prompt\":[" + TEXT + "]," + rubric + ",\"guide\":{\"say\":\"Cờ nhé\",\"demoMediaId\":\"" + bad + "\"}}")
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ACTIVITY_INVALID"));
        }
        deleteMedia("a", ownerA, image).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("MEDIA_IN_USE"));
    }

    @Test
    void mediaInUseCannotBeDeletedUntilItIsRemovedFromEveryDraftAndTheLatestPublishedVersion() throws Exception {
        UUID image = uploadMedia("a", ownerA, "i.png", PNG_HEAD);
        String activity = firstActivityId(create("a", ownerA, courseA, lessonA, "CONTENT", "Có ảnh", null, "{\"blocks\":[{\"type\":\"IMAGE\",\"mediaId\":\"" + image + "\"}]}"));

        // 1. Đang nằm trong bản nháp.
        deleteMedia("a", ownerA, image).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("MEDIA_IN_USE"));
        // Danh sách media cho biết ảnh đang dùng ở 1 bài học (bản nháp).
        mvc.perform(get("/api/admin/media").header("X-Forwarded-Host", host("a")).cookie(ownerA)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].usedInLessons").value(1)).andExpect(jsonPath("$.items[0].inUse").value(true));
        // 2. Xuất bản v1 rồi gỡ ảnh khỏi bản nháp: học sinh vẫn đọc v1 nên vẫn đang dùng.
        send(post(base(courseA) + "/publish"), "a", ownerA, Map.of()).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
        update("a", ownerA, courseA, activity, "CONTENT", "Có ảnh", null, "{\"blocks\":[" + TEXT + "]}").andExpect(status().isOk());
        assertThat(count("activity_media")).isZero();
        // Bản nháp không còn dùng nhưng bản xuất bản v1 còn: danh sách nói "không dùng ở bài nào" mà vẫn "đang dùng" (không xoá được).
        mvc.perform(get("/api/admin/media").header("X-Forwarded-Host", host("a")).cookie(ownerA)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].usedInLessons").value(0)).andExpect(jsonPath("$.items[0].inUse").value(true));
        deleteMedia("a", ownerA, image).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("MEDIA_IN_USE"));
        // 3. Xuất bản v2 (không còn ảnh): chỉ bản mới nhất tính là đang dùng, nên xoá được.
        send(post(base(courseA) + "/publish"), "a", ownerA, Map.of()).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(2));
        deleteMedia("a", ownerA, image).andExpect(status().isNoContent());
        assertThat(count("media_assets")).isZero();
    }

    @Test
    void publishingRecordsTheMediaOfThatVersionAndTheSnapshotCarriesTheActivitiesWithAnswers() throws Exception {
        UUID image = uploadMedia("a", ownerA, "i.png", PNG_HEAD);
        create("a", ownerA, courseA, lessonA, "CONTENT", "Ảnh", null, "{\"blocks\":[{\"type\":\"IMAGE\",\"mediaId\":\"" + image + "\"}]}").andExpect(status().isCreated());
        create("a", ownerA, courseA, lessonA, "MCQ", "Câu hỏi", null, "{\"prompt\":[" + TEXT + "],\"options\":[{\"id\":\"a\",\"text\":\"1\",\"correct\":true},{\"id\":\"b\",\"text\":\"2\"}]}").andExpect(status().isCreated());

        send(post(base(courseA) + "/publish"), "a", ownerA, Map.of()).andExpect(status().isOk());

        JsonNode snapshot = json.readTree(jdbc.queryForObject("SELECT snapshot::text FROM course_versions WHERE course_id = ?", String.class, courseA));
        JsonNode activities = snapshot.at("/modules/0/lessons/0/activities");
        assertThat(activities).hasSize(2);
        assertThat(activities.get(0).get("type").asText()).isEqualTo("CONTENT");
        assertThat(activities.get(1).at("/content/options/0/correct").asBoolean()).isTrue();
        assertThat(jdbc.queryForList("SELECT media_id FROM course_version_media", UUID.class)).containsExactly(image);
        assertThat(jdbc.queryForObject("SELECT payload->>'activities' FROM audit_log WHERE action = 'content.course_publish'", String.class)).isEqualTo("2");
    }

    @Test
    void eachPublishedVersionRecordsOnlyItsOwnMediaAndDeletingTheLessonDoesNotFreeMediaOfTheLatestVersion() throws Exception {
        UUID first = uploadMedia("a", ownerA, "1.png", PNG_HEAD);
        UUID second = uploadMedia("a", ownerA, "2.png", PNG_HEAD);
        String activity = firstActivityId(create("a", ownerA, courseA, lessonA, "CONTENT", "Ảnh", null, "{\"blocks\":[{\"type\":\"IMAGE\",\"mediaId\":\"" + first + "\"}]}"));
        send(post(base(courseA) + "/publish"), "a", ownerA, Map.of()).andExpect(status().isOk());
        update("a", ownerA, courseA, activity, "CONTENT", "Ảnh", null, "{\"blocks\":[{\"type\":\"IMAGE\",\"mediaId\":\"" + second + "\"}]}").andExpect(status().isOk());
        send(post(base(courseA) + "/publish"), "a", ownerA, Map.of()).andExpect(status().isOk());

        assertThat(jdbc.queryForList("SELECT v.version || ':' || vm.media_id FROM course_version_media vm JOIN course_versions v ON v.id = vm.version_id ORDER BY v.version", String.class))
                .containsExactly("1:" + first, "2:" + second);

        // Xoá cả bài học khỏi bản nháp: bản xuất bản mới nhất vẫn dùng ảnh thứ hai, nên chưa xoá được; ảnh thứ nhất chỉ còn ở bản cũ.
        mvc.perform(withA(delete(base(courseA) + "/lessons/" + lessonA), ownerA)).andExpect(status().isOk());
        deleteMedia("a", ownerA, second).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("MEDIA_IN_USE"));
        deleteMedia("a", ownerA, first).andExpect(status().isNoContent());
        // Id của trung tâm khác hay không tồn tại: cùng một 404.
        deleteMedia("b", ownerB, second).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("MEDIA_NOT_FOUND"));
    }

    // ── Quyền, tách trung tâm, trạng thái ─────────────────────────────────────

    @Test
    void centerBCannotReadEditOrDeleteCenterAsActivities() throws Exception {
        String id = firstActivityId(createContent("của A"));
        String mine = firstActivityId(create("b", ownerB, courseB, lessonB, "CONTENT", "của B", null, "{\"blocks\":[" + TEXT + "]}"));

        // Người của B, host của B, trỏ vào khoá hoặc bài tập của A.
        mvc.perform(withB(get(base(courseA) + "/activities/" + id), ownerB)).andExpect(status().isNotFound());
        mvc.perform(withB(get(base(courseB) + "/activities/" + id), ownerB)).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("ACTIVITY_NOT_FOUND"));
        update("b", ownerB, courseB, id, "CONTENT", "hack", null, "{\"blocks\":[" + TEXT + "]}").andExpect(status().isNotFound());
        update("b", ownerB, courseA, id, "CONTENT", "hack", null, "{\"blocks\":[" + TEXT + "]}").andExpect(status().isNotFound());
        mvc.perform(withB(delete(base(courseB) + "/activities/" + id), ownerB)).andExpect(status().isNotFound());
        create("b", ownerB, courseA, lessonA, "CONTENT", "hack", null, "{\"blocks\":[" + TEXT + "]}").andExpect(status().isNotFound());
        create("b", ownerB, courseB, lessonA, "CONTENT", "hack", null, "{\"blocks\":[" + TEXT + "]}").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("LESSON_NOT_FOUND"));
        send(put(base(courseB) + "/lessons/" + lessonA + "/activities/order"), "b", ownerB, Map.of("ids", List.of(UUID.fromString(id)))).andExpect(status().isNotFound());
        // Bài của B không bị kéo vào khoá của A.
        send(put(base(courseB) + "/lessons/" + lessonB + "/activities/order"), "b", ownerB, Map.of("ids", List.of(UUID.fromString(id), UUID.fromString(mine)))).andExpect(status().isConflict());

        assertThat(jdbc.queryForObject("SELECT title FROM activities WHERE id = ?", String.class, UUID.fromString(id))).isEqualTo("của A");
        assertThat(count("activities")).isEqualTo(2);
    }

    @Test
    void teachersCanEditAnonymousAndOutsidersCannot() throws Exception {
        create("a", teacherA, courseA, lessonA, "CONTENT", "GV", null, "{\"blocks\":[" + TEXT + "]}").andExpect(status().isCreated());

        mvc.perform(get(base(courseA) + "/activities/" + UUID.randomUUID()).header("X-Forwarded-Host", host("a"))).andExpect(status().isUnauthorized());
        mvc.perform(withA(get(base(courseA) + "/activities/" + UUID.randomUUID()), ownerB)).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_A_MEMBER"));
        assertThat(count("activities")).isEqualTo(1);
    }

    @Test
    void aSuspendedCenterCannotEditActivities() throws Exception {
        String id = firstActivityId(createContent("1"));
        jdbc.update("UPDATE centers SET status = 'SUSPENDED' WHERE id = ?", centerA);

        createContent("2").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CENTER_NOT_EDITABLE"));
        update("a", ownerA, courseA, id, "CONTENT", "x", null, "{\"blocks\":[" + TEXT + "]}").andExpect(status().isConflict());
        mvc.perform(withA(delete(base(courseA) + "/activities/" + id), ownerA)).andExpect(status().isConflict());
        mvc.perform(withA(get(base(courseA) + "/activities/" + id), ownerA)).andExpect(status().isOk());
        assertThat(count("activities")).isEqualTo(1);
    }

    // ── Hỗ trợ ────────────────────────────────────────────────────────────────

    private static String base(UUID courseId) {
        return "/api/admin/courses/" + courseId;
    }

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private MockHttpServletRequestBuilder withA(MockHttpServletRequestBuilder request, Cookie by) {
        return request.header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(by);
    }

    private MockHttpServletRequestBuilder withB(MockHttpServletRequestBuilder request, Cookie by) {
        return request.header("X-Forwarded-Host", host("b")).header("Origin", ORIGIN).cookie(by);
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String suffix, Cookie by, Object body) throws Exception {
        return mvc.perform(request.header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private ResultActions create(String suffix, Cookie by, UUID courseId, UUID lessonId, String type, String title, Integer points, String contentJson) throws Exception {
        return send(post(base(courseId) + "/lessons/" + lessonId + "/activities"), suffix, by, request(type, title, points, contentJson));
    }

    private ResultActions update(String suffix, Cookie by, UUID courseId, String activityId, String type, String title, Integer points, String contentJson) throws Exception {
        return send(put(base(courseId) + "/activities/" + activityId), suffix, by, request(type, title, points, contentJson));
    }

    private Map<String, Object> request(String type, String title, Integer points, String contentJson) throws Exception {
        Map<String, Object> request = new java.util.HashMap<>();
        request.put("type", type);
        request.put("title", title);
        request.put("points", points);
        request.put("content", json.readTree(contentJson));
        return request;
    }

    private ResultActions createContent(String title) throws Exception {
        return create("a", ownerA, courseA, lessonA, "CONTENT", title, null, "{\"blocks\":[" + TEXT + "]}");
    }

    private String firstActivityId(ResultActions created) throws Exception {
        return body(created.andExpect(status().isCreated())).at("/modules/0/lessons/0/activities/0/id").asText();
    }

    private String lastActivityId(ResultActions created) throws Exception {
        JsonNode activities = body(created.andExpect(status().isCreated())).at("/modules/0/lessons/0/activities");
        return activities.get(activities.size() - 1).get("id").asText();
    }

    private static String findId(JsonNode activities, String type) {
        for (JsonNode node : activities) {
            if (node.get("type").asText().equals(type)) {
                return node.get("id").asText();
            }
        }
        throw new AssertionError("không có bài " + type);
    }

    private static List<Integer> positions(JsonNode activities) {
        return java.util.stream.StreamSupport.stream(activities.spliterator(), false).map(n -> n.get("position").asInt()).toList();
    }

    private UUID createCourse(String suffix, Cookie by, String title) throws Exception {
        return UUID.fromString(body(send(post("/api/admin/courses"), suffix, by, Map.of("title", title)).andExpect(status().isCreated())).get("id").asText());
    }

    private UUID addModule(String suffix, Cookie by, UUID courseId, String title) throws Exception {
        JsonNode modules = body(send(post(base(courseId) + "/modules"), suffix, by, Map.of("title", title)).andExpect(status().isCreated())).get("modules");
        return UUID.fromString(modules.get(modules.size() - 1).get("id").asText());
    }

    private UUID addLesson(String suffix, Cookie by, UUID courseId, UUID moduleId, String title) throws Exception {
        JsonNode tree = body(send(post(base(courseId) + "/modules/" + moduleId + "/lessons"), suffix, by, Map.of("title", title, "kind", "STANDARD")).andExpect(status().isCreated()));
        for (JsonNode module : tree.get("modules")) {
            if (module.get("id").asText().equals(moduleId.toString())) {
                JsonNode lessons = module.get("lessons");
                return UUID.fromString(lessons.get(lessons.size() - 1).get("id").asText());
            }
        }
        throw new AssertionError("không có module");
    }

    private UUID uploadMedia(String suffix, Cookie by, String name, byte[] head) throws Exception {
        byte[] content = new byte[64];
        Arrays.fill(content, (byte) 7);
        System.arraycopy(head, 0, content, 0, head.length);
        ResultActions upload = mvc.perform(multipart("/api/admin/media").file(new MockMultipartFile("file", name, "application/octet-stream", content))
                .header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by));
        return UUID.fromString(body(upload.andExpect(status().isCreated())).get("id").asText());
    }

    private ResultActions deleteMedia(String suffix, Cookie by, UUID mediaId) throws Exception {
        return mvc.perform(delete("/api/admin/media/" + mediaId).header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by));
    }

    /** Chạy các việc cùng lúc ở thread thật, thả cùng một lúc, trả trạng thái HTTP theo đúng thứ tự khai báo. */
    @SafeVarargs
    private List<Integer> runTogether(java.util.concurrent.Callable<Integer>... tasks) throws Exception {
        java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(tasks.length);
        try {
            List<java.util.concurrent.Future<Integer>> futures = new java.util.ArrayList<>();
            for (java.util.concurrent.Callable<Integer> task : tasks) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            List<Integer> results = new java.util.ArrayList<>();
            for (java.util.concurrent.Future<Integer> future : futures) {
                results.add(future.get());
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    private List<Integer> inParallel(int threads, java.util.concurrent.Callable<Integer> task) throws Exception {
        @SuppressWarnings("unchecked")
        java.util.concurrent.Callable<Integer>[] tasks = new java.util.concurrent.Callable[threads];
        java.util.Arrays.fill(tasks, task);
        return runTogether(tasks);
    }

    private Cookie member(StaffFixtures fixtures, UUID centerId, String email, String role) throws Exception {
        UUID id = fixtures.createStaff(email, "NONE");
        fixtures.addMember(centerId, id, role, "ACTIVE");
        return fixtures.login(email);
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }

    private void resetSettings() {
        jdbc.update("UPDATE platform_settings SET value = '50' WHERE key = 'content.max_activities_per_lesson'");
        jdbc.update("UPDATE platform_settings SET value = '500' WHERE key = 'content.max_activities_per_course'");
        jdbc.update("UPDATE platform_settings SET value = '32000' WHERE key = 'content.max_activity_bytes'");
        jdbc.update("UPDATE platform_settings SET value = '10' WHERE key = 'content.default_activity_points'");
    }
}
