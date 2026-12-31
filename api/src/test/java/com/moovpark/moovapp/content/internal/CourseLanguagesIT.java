package com.moovpark.moovapp.content.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.content.PublishedCourses;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Khoá nhiều ngôn ngữ (V83): một khoá, cùng cấu trúc, chữ có thêm bản theo ngôn ngữ. Bản dịch phải cùng khung với bài gốc, sửa bài gốc làm lệch khung thì đánh stale, bản xuất bản
 * (snapshot 11) mang các bản chữ và {@code PublishedCourses} phát đúng ngôn ngữ, thiếu bản thì phát chữ gốc, và trung tâm khác không đụng được.
 */
@SpringBootTest
@AutoConfigureMockMvc
class CourseLanguagesIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String MCQ_EN = "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Which is a cat?\"}],\"options\":[{\"id\":\"a\",\"text\":\"Cat\",\"correct\":true},{\"id\":\"b\",\"text\":\"Dog\",\"correct\":false}],\"multiple\":false,\"explanation\":\"A cat meows.\"}";
    private static final String MCQ_VI = "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Con nào là mèo?\"}],\"options\":[{\"id\":\"a\",\"text\":\"Mèo\",\"correct\":true},{\"id\":\"b\",\"text\":\"Chó\",\"correct\":false}],\"multiple\":false}";
    private static final String FILL_EN = "{\"text\":\"The {{1}} sat.\",\"blanks\":[{\"answers\":[\"cat\"],\"caseSensitive\":false}]}";
    private static final String FILL_VI = "{\"text\":\"Con {{1}} ngồi.\",\"blanks\":[{\"answers\":[\"mèo\",\"con mèo\"],\"caseSensitive\":false}]}";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    PublishedCourses published;
    @Autowired
    CourseTextService courseTexts;
    final ObjectMapper json = new ObjectMapper();

    UUID centerA;
    Cookie ownerA;
    Cookie ownerB;
    UUID course;
    UUID module;
    UUID lesson;
    UUID mcq;
    UUID fill;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        UUID centerB = fixtures.createCenter("center-b");
        ownerA = member(fixtures, centerA, "owner-a@example.com");
        ownerB = member(fixtures, centerB, "owner-b@example.com");
        course = UUID.fromString(body(call(post("/api/admin/courses"), ownerA, "a", Map.of("title", "English A1", "subject", "LANGUAGE", "teachingLanguage", "en")).andExpect(status().isCreated())).get("id").asText());
        JsonNode tree = body(call(post(base() + "/modules"), ownerA, "a", Map.of("title", "Unit 1")).andExpect(status().isCreated()));
        module = UUID.fromString(tree.at("/modules/0/id").asText());
        tree = body(call(post(base() + "/modules/" + module + "/lessons"), ownerA, "a", Map.of("title", "Animals", "kind", "STANDARD")).andExpect(status().isCreated()));
        lesson = UUID.fromString(tree.at("/modules/0/lessons/0/id").asText());
        mcq = addActivity("MCQ", "Animals quiz", MCQ_EN);
        fill = addActivity("FILL_BLANK", "The cat", FILL_EN);
    }

    /** Bài Sân khấu Khối lưu trước khi rubric có {@code minSprites} vẫn dịch được: bài gốc cũ thiếu trường đó, bản dịch (qua bộ kiểm) thì có. */
    @Test
    void aStageProjectSavedBeforeMinSpritesStillTranslates() throws Exception {
        UUID stage = addActivity("BLOCK_STAGE", "Phim", "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Làm phim.\"}],\"rubric\":{\"minBlocks\":3,\"requiredEvents\":[\"event_whenflagclicked\"]}}");
        jdbc.update("UPDATE activities SET content = content #- '{rubric,minSprites}' WHERE id = ?", stage);
        call(post(base() + "/languages"), ownerA, "a", Map.of("language", "vi")).andExpect(status().isCreated());
        call(put(base() + "/activities/" + stage + "/texts/vi"), ownerA, "a",
                Map.of("title", "Film", "content", json.readTree("{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Make a movie.\"}]}"))).andExpect(status().isOk());
    }

    /** Ảnh có chữ theo ngôn ngữ: bản dịch dùng ảnh khác của chính trung tâm, được ghi vào activity_media (xuất bản và chặn xoá), ảnh lạ hay của trung tâm khác bị từ chối. */
    @Test
    void aTranslationMayUseItsOwnImageOfTheSameCenterOnly() throws Exception {
        UUID staff = jdbc.queryForObject("SELECT id FROM staff_users LIMIT 1", UUID.class);
        UUID viImage = media(centerA, staff, "vi.png");
        UUID enImage = media(centerA, staff, "en.png");
        UUID otherCenter = jdbc.queryForObject("SELECT id FROM centers WHERE id <> ? LIMIT 1", UUID.class, centerA);
        UUID foreign = media(otherCenter, staff, "foreign.png");
        String base = "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Nhìn ảnh.\"},{\"type\":\"IMAGE\",\"mediaId\":\"" + viImage + "\",\"alt\":\"ảnh\"}],\"options\":[{\"id\":\"a\",\"text\":\"Mèo\",\"correct\":true},{\"id\":\"b\",\"text\":\"Chó\",\"correct\":false}],\"multiple\":false}";
        UUID quiz = addActivity("MCQ", "Ảnh", base);
        call(post(base() + "/languages"), ownerA, "a", Map.of("language", "vi")).andExpect(status().isCreated());
        String en = base.replace("Nhìn ảnh.", "Look at the picture.").replace("Mèo", "Cat").replace("Chó", "Dog").replace("\"alt\":\"ảnh\"", "\"alt\":\"picture\"");
        call(put(base() + "/activities/" + quiz + "/texts/vi"), ownerA, "a", Map.of("title", "Picture", "content", json.readTree(en.replace(viImage.toString(), enImage.toString())))).andExpect(status().isOk())
                .andExpect(jsonPath("$.content.prompt[1].mediaId").value(enImage.toString()));
        Integer linked = jdbc.queryForObject("SELECT count(*) FROM activity_media WHERE activity_id = ? AND media_id IN (?, ?)", Integer.class, quiz, viImage, enImage);
        org.assertj.core.api.Assertions.assertThat(linked).isEqualTo(2);
        // Lưu lại bài gốc không làm mất liên kết ảnh của bản dịch.
        call(put(base() + "/activities/" + quiz), ownerA, "a", activityBody("MCQ", "Ảnh", json.readTree(base))).andExpect(status().isOk());
        org.assertj.core.api.Assertions.assertThat(jdbc.queryForObject("SELECT count(*) FROM activity_media WHERE activity_id = ? AND media_id = ?", Integer.class, quiz, enImage)).isEqualTo(1);
        // Ảnh của trung tâm khác hay id lạ: 400 ACTIVITY_INVALID. Đổi số ảnh hay thêm lựa chọn vẫn lệch khung.
        call(put(base() + "/activities/" + quiz + "/texts/vi"), ownerA, "a", Map.of("title", "x", "content", json.readTree(en.replace(viImage.toString(), foreign.toString())))).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ACTIVITY_INVALID"));
        call(put(base() + "/activities/" + quiz + "/texts/vi"), ownerA, "a", Map.of("title", "x", "content", json.readTree(en.replace(viImage.toString(), UUID.randomUUID().toString())))).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ACTIVITY_INVALID"));
        call(put(base() + "/activities/" + quiz + "/texts/vi"), ownerA, "a", Map.of("title", "x", "content", json.readTree(en.replace("{\"type\":\"IMAGE\",\"mediaId\":\"" + viImage + "\",\"alt\":\"picture\"}", "{\"type\":\"TEXT\",\"markdown\":\"x\"}")))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("TRANSLATION_SKELETON_MISMATCH"));
    }

    private UUID media(UUID center, UUID staff, String name) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO media_assets (id, center_id, kind, content_type, size_bytes, original_name, storage_key, created_by) VALUES (?, ?, 'IMAGE', 'image/png', 10, ?, ?, ?)", id, center, name, "test/" + id + ".png", staff);
        return id;
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
    }

    @Test
    void aTeacherAddsALanguageTranslatesAnActivityAndBadStructureIsRefused() throws Exception {
        call(post(base() + "/languages"), ownerA, "a", Map.of("language", "en")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("LANGUAGE_IS_BASE"));
        call(post(base() + "/languages"), ownerA, "a", Map.of("language", "de")).andExpect(status().isBadRequest());
        call(post(base() + "/languages"), ownerA, "a", Map.of("language", "vi")).andExpect(status().isCreated()).andExpect(jsonPath("$.languages.length()").value(2)).andExpect(jsonPath("$.languages[1]").value("vi"));
        call(post(base() + "/languages"), ownerA, "a", Map.of("language", "vi")).andExpect(status().isCreated()).andExpect(jsonPath("$.languages.length()").value(2));

        // Chưa dịch: bài hiện bản sao của bài gốc, trạng thái MISSING.
        call(get(base() + "/activities/" + mcq + "/texts/vi"), ownerA, "a", null).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("MISSING")).andExpect(jsonPath("$.title").value("Animals quiz"));
        call(put(base() + "/activities/" + mcq + "/texts/vi"), ownerA, "a", Map.of("title", "Câu hỏi con vật", "content", json.readTree(MCQ_VI))).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("TRANSLATED"));
        call(get(base() + "/texts/vi"), ownerA, "a", null).andExpect(status().isOk()).andExpect(jsonPath("$.activities[0].status").value("TRANSLATED")).andExpect(jsonPath("$.activities[1].status").value("MISSING"));

        // Đổi đáp án đúng, thêm lựa chọn, hay đổi id đều là đổi khung: bị từ chối.
        JsonNode swapped = json.readTree(MCQ_VI.replace("\"text\":\"Mèo\",\"correct\":true", "\"text\":\"Mèo\",\"correct\":false").replace("\"text\":\"Chó\",\"correct\":false", "\"text\":\"Chó\",\"correct\":true"));
        call(put(base() + "/activities/" + mcq + "/texts/vi"), ownerA, "a", Map.of("title", "x", "content", swapped)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("TRANSLATION_SKELETON_MISMATCH"));
        JsonNode extra = json.readTree(MCQ_VI.replace("{\"id\":\"b\"", "{\"id\":\"c\",\"text\":\"Gà\",\"correct\":false},{\"id\":\"b\""));
        call(put(base() + "/activities/" + mcq + "/texts/vi"), ownerA, "a", Map.of("title", "x", "content", extra)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("TRANSLATION_SKELETON_MISMATCH"));
        // Số đáp án chấp nhận được của chỗ trống được khác nhau giữa các ngôn ngữ; số chỗ trống thì không.
        call(put(base() + "/activities/" + fill + "/texts/vi"), ownerA, "a", Map.of("title", "Con mèo", "content", json.readTree(FILL_VI))).andExpect(status().isOk());
        call(put(base() + "/activities/" + fill + "/texts/vi"), ownerA, "a", Map.of("title", "x", "content", json.readTree("{\"text\":\"Con {{1}} ngồi {{2}}.\",\"blanks\":[{\"answers\":[\"mèo\"],\"caseSensitive\":false},{\"answers\":[\"đây\"],\"caseSensitive\":false}]}")))
                .andExpect(status().isBadRequest());
        // Ngôn ngữ gốc không có bản dịch riêng; ngôn ngữ chưa thêm thì 404.
        call(get(base() + "/activities/" + mcq + "/texts/en"), ownerA, "a", null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("LANGUAGE_IS_BASE"));
    }

    @Test
    void changingTheStructureOfTheBaseActivityMarksTheTranslationStaleAndSavingItBackClearsIt() throws Exception {
        call(post(base() + "/languages"), ownerA, "a", Map.of("language", "vi")).andExpect(status().isCreated());
        call(put(base() + "/activities/" + mcq + "/texts/vi"), ownerA, "a", Map.of("title", "Câu hỏi", "content", json.readTree(MCQ_VI))).andExpect(status().isOk());
        // Sửa CHỮ của bài gốc: bản dịch vẫn khớp khung.
        JsonNode reworded = json.readTree(MCQ_EN.replace("Which is a cat?", "Pick the cat"));
        call(put(base() + "/activities/" + mcq), ownerA, "a", activityBody("MCQ", "Animals quiz", reworded)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT stale FROM activity_texts WHERE activity_id = ?", Boolean.class, mcq)).isFalse();
        // Đổi đáp án đúng ở bài gốc: bản dịch lệch khung.
        JsonNode flipped = json.readTree(MCQ_EN.replace("\"text\":\"Cat\",\"correct\":true", "\"text\":\"Cat\",\"correct\":false").replace("\"text\":\"Dog\",\"correct\":false", "\"text\":\"Dog\",\"correct\":true"));
        call(put(base() + "/activities/" + mcq), ownerA, "a", activityBody("MCQ", "Animals quiz", flipped)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT stale FROM activity_texts WHERE activity_id = ?", Boolean.class, mcq)).isTrue();
        call(get(base() + "/texts/vi"), ownerA, "a", null).andExpect(jsonPath("$.activities[0].status").value("STALE"));
        // Hoàn tác ở bài gốc thì bản dịch khớp lại.
        call(put(base() + "/activities/" + mcq), ownerA, "a", activityBody("MCQ", "Animals quiz", json.readTree(MCQ_EN))).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT stale FROM activity_texts WHERE activity_id = ?", Boolean.class, mcq)).isFalse();
    }

    @Test
    void thePublishedSnapshotCarriesTheTextsAndTheCourseIsServedInTheRequestedLanguageWithFallbackToTheOriginal() throws Exception {
        call(post(base() + "/languages"), ownerA, "a", Map.of("language", "vi")).andExpect(status().isCreated());
        call(put(base() + "/texts/vi"), ownerA, "a", Map.of("title", "Tiếng Anh A1", "description", "Khoá mở đầu", "modules", List.of(Map.of("id", module, "title", "Bài 1")), "lessons", List.of(Map.of("id", lesson, "title", "Con vật"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.title").value("Tiếng Anh A1"));
        call(put(base() + "/activities/" + mcq + "/texts/vi"), ownerA, "a", Map.of("title", "Câu hỏi con vật", "content", json.readTree(MCQ_VI))).andExpect(status().isOk());
        // fill chưa dịch: phát chữ gốc.
        call(post(base() + "/publish"), ownerA, "a", null).andExpect(status().isOk());
        JsonNode snapshot = json.readTree(jdbc.queryForObject("SELECT snapshot::text FROM course_versions WHERE course_id = ?", String.class, course));
        assertThat(snapshot.get("schema").asInt()).isEqualTo(19);
        assertThat(snapshot.at("/languages").toString()).isEqualTo("[\"en\",\"vi\"]");
        assertThat(snapshot.at("/texts/vi/title").asText()).isEqualTo("Tiếng Anh A1");
        assertThat(snapshot.at("/modules/0/lessons/0/activities/1").has("texts")).as("bài chưa dịch không có texts").isFalse();

        PublishedCourses.Outline base = published.outline(centerA, course).orElseThrow();
        assertThat(base.title()).isEqualTo("English A1");
        assertThat(base.languages()).containsExactly("en", "vi");
        PublishedCourses.Outline vi = published.outline(centerA, course, "vi").orElseThrow();
        assertThat(vi.title()).isEqualTo("Tiếng Anh A1");
        assertThat(vi.description()).isEqualTo("Khoá mở đầu");
        assertThat(vi.modules().get(0).title()).isEqualTo("Bài 1");
        assertThat(vi.modules().get(0).lessons().get(0).title()).isEqualTo("Con vật");
        assertThat(vi.modules().get(0).lessons().get(0).activities().stream().map(PublishedCourses.ActivityOutline::title).toList()).containsExactly("Câu hỏi con vật", "The cat");
        // Ngôn ngữ khoá không có: chữ gốc.
        assertThat(published.outline(centerA, course, "en").orElseThrow().title()).isEqualTo("English A1");

        PublishedCourses.DeliveredLesson delivered = published.deliver(centerA, course, lesson, "vi").orElseThrow();
        assertThat(delivered.activities().get(0).content().toString()).contains("Con nào là mèo?").doesNotContain("Which is a cat?");
        assertThat(published.deliver(centerA, course, lesson).orElseThrow().activities().get(0).content().toString()).contains("Which is a cat?");
        // Đáp án đúng giữ nguyên khung: chấm theo bản ngôn ngữ, điểm như nhau.
        PublishedCourses.Scored right = published.score(centerA, course, mcq, json.readTree("{\"optionIds\":[\"a\"]}"), "vi").orElseThrow();
        assertThat(right.fraction()).isEqualTo(1.0);
        assertThat(published.score(centerA, course, mcq, json.readTree("{\"optionIds\":[\"b\"]}"), "vi").orElseThrow().fraction()).isZero();
    }

    @Test
    void removingALanguageDeletesItsTextsAndTheBaseLanguageCannotChangeWhileThereAreTranslations() throws Exception {
        call(post(base() + "/languages"), ownerA, "a", Map.of("language", "vi")).andExpect(status().isCreated());
        call(put(base() + "/activities/" + mcq + "/texts/vi"), ownerA, "a", Map.of("title", "Câu hỏi", "content", json.readTree(MCQ_VI))).andExpect(status().isOk());
        call(patch(base()), ownerA, "a", Map.of("title", "English A1", "teachingLanguage", "vi")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COURSE_HAS_TRANSLATIONS"));
        call(patch(base()), ownerA, "a", Map.of("title", "English A1", "teachingLanguage", "en")).andExpect(status().isOk());
        call(delete(base() + "/languages/en"), ownerA, "a", null).andExpect(status().isBadRequest());
        call(delete(base() + "/languages/vi"), ownerA, "a", null).andExpect(status().isOk()).andExpect(jsonPath("$.languages.length()").value(1));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activity_texts", Long.class)).isZero();
        call(patch(base()), ownerA, "a", Map.of("title", "English A1", "teachingLanguage", "vi")).andExpect(status().isOk());
    }

    @Test
    void otherCentersCannotReadOrWriteTheTextsOfACourse() throws Exception {
        call(post(base() + "/languages"), ownerA, "a", Map.of("language", "vi")).andExpect(status().isCreated());
        call(post(base() + "/languages"), ownerB, "b", Map.of("language", "vi")).andExpect(status().isNotFound());
        call(get(base() + "/texts/vi"), ownerB, "b", null).andExpect(status().isNotFound());
        call(put(base() + "/activities/" + mcq + "/texts/vi"), ownerB, "b", Map.of("title", "x", "content", json.readTree(MCQ_VI))).andExpect(status().isNotFound());
        call(delete(base() + "/languages/vi"), ownerB, "b", null).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activity_texts", Long.class)).isZero();
    }

    /** Lỗi cũ: lưu giới thiệu hay mô tả ở ngôn ngữ thêm chép tên gốc vào ô tên bản dịch, nên AI tưởng tên đã dịch và bỏ qua. */
    @Test
    void savingTheOverviewDescriptionOrStageThemeLeavesTheTranslatedTitlesEmpty() throws Exception {
        call(post(base() + "/languages"), ownerA, "a", Map.of("language", "vi")).andExpect(status().isCreated());
        saveOverview("vi", List.of(Map.of("id", module, "theme", "Con vật quanh em")), List.of(Map.of("title", "Gọi tên con vật", "body", "")), null);
        saveOverview("vi", List.of(), List.of(), "Khoá mở đầu");

        assertThat(jdbc.queryForObject("SELECT title FROM course_texts WHERE course_id = ?", String.class, course)).isNull();
        assertThat(jdbc.queryForObject("SELECT title FROM module_texts WHERE module_id = ?", String.class, module)).isNull();
        CourseTextService.TitleGap gap = courseTexts.titleGaps(centerA, course, "vi");
        assertThat(gap.courseTitle()).isEqualTo("English A1");
        assertThat(gap.modules()).extracting(CourseTextService.NodeText::id).containsExactly(module);
    }

    @Test
    void clearingATranslatedTitleKeepsTheOtherTextsAndNoEmptyRowIsLeft() throws Exception {
        call(patch(base()), ownerA, "a", Map.of("title", "English A1", "intro", List.of(Map.of("say", "Hello")))).andExpect(status().isOk());
        call(post(base() + "/languages"), ownerA, "a", Map.of("language", "vi")).andExpect(status().isCreated());
        // Mô tả không cần có tên đi trước.
        call(put(base() + "/texts/vi"), ownerA, "a", Map.of("title", "", "description", "Chỉ có mô tả")).andExpect(status().isOk())
                .andExpect(jsonPath("$.title").doesNotExist()).andExpect(jsonPath("$.description").value("Chỉ có mô tả"));
        saveOverview("vi", List.of(Map.of("id", module, "theme", "Chủ đề", "outcome", "Biết gọi tên")), List.of(Map.of("title", "Kỹ năng", "body", "")), null);
        call(put(base() + "/texts/vi"), ownerA, "a", Map.of("title", "Tiếng Anh A1", "description", "Mô tả dịch", "intro", List.of("Xin chào"),
                "modules", List.of(Map.of("id", module, "title", "Bài 1")), "lessons", List.of(Map.of("id", lesson, "title", "Con vật")))).andExpect(status().isOk());

        // Không gửi description và intro là giữ nguyên.
        call(put(base() + "/texts/vi"), ownerA, "a", Map.of("title", "", "modules", List.of(Map.of("id", module, "title", "")), "lessons", List.of(Map.of("id", lesson, "title", ""))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.title").doesNotExist()).andExpect(jsonPath("$.description").value("Mô tả dịch"))
                .andExpect(jsonPath("$.intro[0]").value("Xin chào")).andExpect(jsonPath("$.modules[0].title").doesNotExist());
        call(get(base() + "/overview?language=vi"), ownerA, "a", null).andExpect(jsonPath("$.lists.skills[0].title").value("Kỹ năng"))
                .andExpect(jsonPath("$.stages[0].theme").value("Chủ đề")).andExpect(jsonPath("$.stages[0].outcome").value("Biết gọi tên"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM lesson_texts", Long.class)).isZero();

        // Xoá nốt chữ cuối cùng ở cả hai màn thì không còn hàng nào.
        call(put(base() + "/texts/vi"), ownerA, "a", Map.of("title", "", "description", "", "intro", List.of())).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM course_texts", Long.class)).as("còn giới thiệu nên còn hàng").isEqualTo(1);
        saveOverview("vi", List.of(Map.of("id", module)), List.of(), null);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM course_texts", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM module_texts", Long.class)).isZero();

        // Lưu form trống khi chưa dịch gì cũng không tạo hàng.
        saveOverview("vi", List.of(Map.of("id", module)), List.of(), "");
        call(put(base() + "/texts/vi"), ownerA, "a", Map.of("title", "", "description", "", "modules", List.of(Map.of("id", module, "title", "")))).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM course_texts", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM module_texts", Long.class)).isZero();

        // Tên chương trống mà chưa có chủ đề: xoá hàng. Mô tả là chữ cuối cùng: xoá mô tả ở màn giới thiệu cũng xoá hàng.
        call(put(base() + "/texts/vi"), ownerA, "a", Map.of("title", "", "modules", List.of(Map.of("id", module, "title", "Bài 1")))).andExpect(status().isOk());
        call(put(base() + "/texts/vi"), ownerA, "a", Map.of("title", "", "modules", List.of(Map.of("id", module, "title", "")))).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM module_texts", Long.class)).isZero();
        saveOverview("vi", List.of(), List.of(), "Mô tả");
        saveOverview("vi", List.of(), List.of(), "");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM course_texts", Long.class)).isZero();
    }

    @Test
    void aCourseWithoutTranslatedTitlesIsPublishedWithTheBaseTitlesAndTheOtherTranslatedTexts() throws Exception {
        call(post(base() + "/languages"), ownerA, "a", Map.of("language", "vi")).andExpect(status().isCreated());
        saveOverview("vi", List.of(Map.of("id", module, "theme", "Chủ đề")), List.of(), "Mô tả dịch");
        call(post(base() + "/publish"), ownerA, "a", null).andExpect(status().isOk());

        JsonNode snapshot = json.readTree(jdbc.queryForObject("SELECT snapshot::text FROM course_versions WHERE course_id = ?", String.class, course));
        assertThat(snapshot.at("/modules/0").has("texts")).as("chương chỉ có chủ đề, không có chữ nào cho bản xuất bản").isFalse();
        PublishedCourses.Outline vi = published.outline(centerA, course, "vi").orElseThrow();
        assertThat(vi.title()).isEqualTo("English A1");
        assertThat(vi.description()).isEqualTo("Mô tả dịch");
        assertThat(vi.modules().get(0).title()).isEqualTo("Unit 1");
    }

    @Test
    void theAiFillsTheDescriptionEvenWhenTheCourseTitleIsStillMissing() throws Exception {
        call(post(base() + "/languages"), ownerA, "a", Map.of("language", "vi")).andExpect(status().isCreated());

        assertThat(courseTexts.fillTitles(centerA, course, "vi", Map.of("description", "[vi] mô tả"), Map.of())).isEqualTo(1);
        CourseTextService.TextsView view = courseTexts.texts(centerA, course, "vi");
        assertThat(view.title()).isNull();
        assertThat(view.description()).isEqualTo("[vi] mô tả");
        // Ô đã có chữ thì không bị ghi đè.
        assertThat(courseTexts.fillTitles(centerA, course, "vi", Map.of("course", "Tên", "description", "khác"), Map.of())).isEqualTo(1);
        assertThat(courseTexts.texts(centerA, course, "vi").description()).isEqualTo("[vi] mô tả");
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    /** Lưu phần giới thiệu ở một ngôn ngữ; bản gốc có cùng số phần tử vì api đòi vậy. */
    private void saveOverview(String language, List<?> stages, List<?> skills, String description) throws Exception {
        if (!skills.isEmpty()) {
            call(put(base() + "/overview?language=en"), ownerA, "a", lists(skills)).andExpect(status().isOk());
        }
        Map<String, Object> body = new java.util.HashMap<>(lists(skills));
        body.put("stages", stages);
        body.put("description", description);
        call(put(base() + "/overview?language=" + language), ownerA, "a", body).andExpect(status().isOk());
    }

    private static Map<String, Object> lists(List<?> skills) {
        return Map.of("badges", List.of(), "skills", skills, "certificate", List.of(), "parentTools", List.of());
    }

    private UUID addActivity(String type, String title, String content) throws Exception {
        JsonNode tree = body(call(post(base() + "/lessons/" + lesson + "/activities"), ownerA, "a", activityBody(type, title, json.readTree(content))).andExpect(status().isCreated()));
        JsonNode activities = tree.at("/modules/0/lessons/0/activities");
        return UUID.fromString(activities.get(activities.size() - 1).get("id").asText());
    }

    private static Map<String, Object> activityBody(String type, String title, JsonNode content) {
        return Map.of("type", type, "title", title, "content", content);
    }

    private String base() {
        return "/api/admin/courses" + (course == null ? "" : "/" + course);
    }

    private ResultActions call(MockHttpServletRequestBuilder request, Cookie by, String suffix, Object body) throws Exception {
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
}
