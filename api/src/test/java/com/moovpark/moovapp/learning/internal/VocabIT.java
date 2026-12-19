package com.moovpark.moovapp.learning.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.testsupport.QueryCounter;
import com.moovpark.moovapp.testsupport.StaffFixtures;
import com.moovpark.moovapp.testsupport.StudentFixtures;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.Arrays;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Sổ tay từ vựng (plan GĐ2 B14): nộp bài thẻ ghi sổ đúng luật (lượt gặp, "Ôn lại", đã thuộc), gửi lại không cộng hai lần, cùng từ ở nhiều bài
 * gộp một dòng, danh sách lọc và tìm theo dấu, ôn nhanh tính nhiệm vụ mỗi từ một lần mỗi ngày, dữ liệu tách theo trung tâm và theo học sinh,
 * số câu SELECT không tăng theo số dòng.
 */
@SpringBootTest
@AutoConfigureMockMvc
class VocabIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String CARDS_A = "{\"cards\":["
            + "{\"front\":\"cat\",\"back\":\"con mèo\",\"phonetic\":\"/kæt/\",\"example\":\"The cat sleeps.\"},"
            + "{\"front\":\"dog\",\"back\":\"con chó\"},"
            + "{\"front\":\"whale\",\"back\":\"cá voi\"},"
            + "{\"front\":\"giraffe\",\"back\":\"hươu cao cổ\"}]}";
    private static final String CARDS_B = "{\"cards\":[{\"front\":\"Dog\",\"back\":\"chó con\"},{\"front\":\"bird\",\"back\":\"con chim\"}]}";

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
    StudentFixtures.Browser anna;
    StudentFixtures.Browser bob;
    UUID course;
    UUID lesson;
    UUID activityA;
    UUID activityB;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        UUID ownerId = fixtures.createStaff("owner-a@example.com", "NONE");
        fixtures.addMember(centerA, ownerId, "OWNER", "ACTIVE");
        ownerA = fixtures.login("owner-a@example.com");
        StudentFixtures students = new StudentFixtures(mvc, jdbc, outbox);
        anna = students.login("student1@example.com", null);
        bob = students.login("student2@example.com", null);

        course = UUID.fromString(body(staff(post("/api/admin/courses"), Map.of("title", "Animals")).andExpect(status().isCreated())).get("id").asText());
        JsonNode tree = body(staff(post(base() + "/modules"), Map.of("title", "Unit 1")).andExpect(status().isCreated()));
        UUID module = UUID.fromString(tree.get("modules").get(0).get("id").asText());
        staff(post(base() + "/modules/" + module + "/lessons"), Map.of("title", "Từ vựng", "kind", "STANDARD")).andExpect(status().isCreated());
        lesson = jdbc.queryForObject("SELECT id FROM lessons WHERE module_id = ?", UUID.class, module);
        activityA = addCards("Thẻ A", CARDS_A);
        activityB = addCards("Thẻ B", CARDS_B);
        staff(post(base() + "/publish"), Map.of()).andExpect(status().isOk());
        enroll(anna, centerA);
        enroll(bob, centerA);
        jdbc.update("INSERT INTO student_stats (student_id, center_id) VALUES (?, ?) ON CONFLICT DO NOTHING", anna.studentId(), centerA);
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
    }

    // ── Soạn và phát ──────────────────────────────────────────────────────────

    @Test
    void theStudentSeesCardIdsPhoneticAndExampleButTheyAreNotAnswers() throws Exception {
        mvc.perform(getS("/api/student/courses/" + course + "/lessons/" + lesson, anna, "a")).andExpect(status().isOk())
                .andExpect(jsonPath("$.activities[0].content.cards[0].id").isString())
                .andExpect(jsonPath("$.activities[0].content.cards[0].front").value("cat"))
                .andExpect(jsonPath("$.activities[0].content.cards[0].phonetic").value("/kæt/"))
                .andExpect(jsonPath("$.activities[0].content.cards[0].example").value("The cat sleeps."))
                .andExpect(jsonPath("$.activities[0].content.cards[1].phonetic").doesNotExist());
    }

    // ── Ghi sổ khi nộp ────────────────────────────────────────────────────────

    @Test
    void submittingACardLessonRecordsEveryWordOnceAndAgainCountsAsWrong() throws Exception {
        submit(anna, activityA, "{}").andExpect(status().isOk()).andExpect(jsonPath("$.pointsEarned").value(0)).andExpect(jsonPath("$.correct").value(true));
        assertThat(entry(anna, "cat")).containsEntry("seen_count", 1).containsEntry("wrong_count", 0).containsEntry("streak", 1);
        assertThat(entry(anna, "cat").get("meaning")).isEqualTo("con mèo");
        assertThat(entry(anna, "cat").get("phonetic")).isEqualTo("/kæt/");
        assertThat(count(anna)).isEqualTo(4);

        submit(anna, activityA, "{\"again\":[\"" + cardId(activityA, "whale") + "\"]}").andExpect(status().isOk());
        assertThat(entry(anna, "whale")).containsEntry("seen_count", 2).containsEntry("wrong_count", 1).containsEntry("streak", 0);
        assertThat(entry(anna, "cat")).containsEntry("seen_count", 2).containsEntry("wrong_count", 0).containsEntry("streak", 2);
        // Bob không bị ảnh hưởng.
        assertThat(count(bob)).isZero();
    }

    @Test
    void aWordBecomesMasteredAfterTheConfiguredStreakAndForgottenOnAgain() throws Exception {
        String whale = cardId(activityA, "whale");
        submit(anna, activityA, "{\"again\":[\"" + whale + "\"]}").andExpect(status().isOk()); // sai lượt đầu
        submit(anna, activityA, "{}").andExpect(status().isOk());
        submit(anna, activityA, "{}").andExpect(status().isOk());
        assertThat(entry(anna, "whale").get("mastered_at")).isNull(); // mới nhớ đúng 2 lần liên tiếp
        submit(anna, activityA, "{}").andExpect(status().isOk());
        assertThat(entry(anna, "whale").get("mastered_at")).isNotNull();
        assertThat(entry(anna, "cat").get("mastered_at")).isNotNull(); // nhớ đúng từ đầu: 4 lượt liên tiếp
        submit(anna, activityA, "{\"again\":[\"" + whale + "\"]}").andExpect(status().isOk());
        assertThat(entry(anna, "whale").get("mastered_at")).isNull();
        assertThat(entry(anna, "whale")).containsEntry("streak", 0).containsEntry("wrong_count", 2);
        assertThat(entry(anna, "cat").get("mastered_at")).isNotNull(); // từ khác giữ nguyên
    }

    @Test
    void theMasteryStreakIsASetting() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '1' WHERE key = 'vocab.mastery_streak'");
        try {
            submit(anna, activityA, "{}").andExpect(status().isOk());
            assertThat(entry(anna, "cat").get("mastered_at")).isNotNull();
        } finally {
            jdbc.update("UPDATE platform_settings SET value = '3' WHERE key = 'vocab.mastery_streak'");
        }
    }

    @Test
    void resendingTheSameAttemptDoesNotCountASecondEncounter() throws Exception {
        UUID attempt = UUID.randomUUID();
        submit(anna, activityA, "{}", attempt).andExpect(status().isOk()).andExpect(jsonPath("$.replay").value(false));
        submit(anna, activityA, "{\"again\":[\"" + cardId(activityA, "cat") + "\"]}", attempt).andExpect(status().isOk()).andExpect(jsonPath("$.replay").value(true));
        assertThat(entry(anna, "cat")).containsEntry("seen_count", 1).containsEntry("wrong_count", 0);
    }

    @Test
    void theSameWordInTwoLessonsOfACourseIsOneEntryWithTheLatestMeaning() throws Exception {
        submit(anna, activityA, "{}").andExpect(status().isOk());
        submit(anna, activityB, "{}").andExpect(status().isOk()); // "Dog" khác hoa thường: cùng khoá với "dog"
        assertThat(count(anna)).isEqualTo(5); // cat, dog, whale, giraffe, bird
        assertThat(entry(anna, "dog")).containsEntry("seen_count", 2).containsEntry("meaning", "chó con").containsEntry("term", "Dog");
    }

    @Test
    void aStaleCardIdIsIgnoredButAMalformedAnswerIsRefusedAndNothingIsRecorded() throws Exception {
        // Thẻ vừa bị xoá khỏi bản xuất bản (hay của bài khác): bỏ qua, các từ còn lại vẫn được ghi.
        submit(anna, activityA, "{\"again\":[\"nope\",\"" + cardId(activityB, "bird") + "\"]}").andExpect(status().isOk());
        assertThat(count(anna)).isEqualTo(4);
        assertThat(entry(anna, "cat")).containsEntry("wrong_count", 0);
        jdbc.update("DELETE FROM vocab_entries");
        submit(anna, activityA, "{\"again\":[null]}").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ANSWER_INVALID"));
        submit(anna, activityA, "{\"again\":\"cat\"}").andExpect(status().isBadRequest());
        assertThat(count(anna)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activity_attempts WHERE student_id = ? AND answer::text LIKE '%null%'", Long.class, anna.studentId())).isZero();
    }

    // ── Đọc sổ ────────────────────────────────────────────────────────────────

    @Test
    void theBookSummarisesTheCourseAndFiltersWrongAndMasteredWords() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'vocab.mastery_streak'");
        try {
            submit(anna, activityA, "{\"again\":[\"" + cardId(activityA, "whale") + "\",\"" + cardId(activityA, "dog") + "\"]}").andExpect(status().isOk());
            submit(anna, activityA, "{\"again\":[\"" + cardId(activityA, "whale") + "\"]}").andExpect(status().isOk());
            // cat, giraffe: nhớ 2 lần liền = đã thuộc; dog: sai rồi nhớ 1 lần = còn hay sai; whale: sai 2 lần.
            mvc.perform(getS("/api/student/vocab", anna, "a")).andExpect(status().isOk())
                    .andExpect(jsonPath("$.courses.length()").value(1))
                    .andExpect(jsonPath("$.courses[0].courseId").value(course.toString())).andExpect(jsonPath("$.courses[0].title").value("Animals"))
                    .andExpect(jsonPath("$.courses[0].total").value(4)).andExpect(jsonPath("$.courses[0].wrong").value(2)).andExpect(jsonPath("$.courses[0].mastered").value(2))
                    .andExpect(jsonPath("$.entries.total").value(4)).andExpect(jsonPath("$.entries.items[0].termKey").value("cat"))
                    .andExpect(jsonPath("$.entries.items[0].mastered").value(true)).andExpect(jsonPath("$.entries.items[0].phonetic").value("/kæt/"));
            mvc.perform(getS("/api/student/vocab?filter=WRONG", anna, "a")).andExpect(status().isOk())
                    .andExpect(jsonPath("$.entries.total").value(2))
                    .andExpect(jsonPath("$.entries.items[0].termKey").value("whale")) // sai nhiều nhất trước
                    .andExpect(jsonPath("$.entries.items[1].termKey").value("dog"))
                    .andExpect(jsonPath("$.courses[0].total").value(4)); // tóm tắt không theo bộ lọc
            mvc.perform(getS("/api/student/vocab?filter=MASTERED", anna, "a")).andExpect(jsonPath("$.entries.total").value(2))
                    .andExpect(jsonPath("$.entries.items[0].termKey").value("cat")).andExpect(jsonPath("$.entries.items[1].termKey").value("giraffe"));
        } finally {
            jdbc.update("UPDATE platform_settings SET value = '3' WHERE key = 'vocab.mastery_streak'");
        }
    }

    @Test
    void searchIgnoresDiacriticsAndCaseAndTreatsPercentAsLiteralText() throws Exception {
        submit(anna, activityA, "{}").andExpect(status().isOk());
        mvc.perform(getS("/api/student/vocab?q=HUOU", anna, "a")).andExpect(jsonPath("$.entries.total").value(1)).andExpect(jsonPath("$.entries.items[0].termKey").value("giraffe"));
        search("con chó").andExpect(jsonPath("$.entries.items[0].termKey").value("dog"));
        search("%").andExpect(jsonPath("$.entries.total").value(0));
        search("_").andExpect(jsonPath("$.entries.total").value(0));
        search("\\").andExpect(jsonPath("$.entries.total").value(0));
        search("WHA").andExpect(jsonPath("$.entries.total").value(1));
    }

    @Test
    void pagingCoursesFilterAndBadParametersBehave() throws Exception {
        submit(anna, activityA, "{}").andExpect(status().isOk());
        mvc.perform(getS("/api/student/vocab?size=3&page=1", anna, "a")).andExpect(jsonPath("$.entries.items.length()").value(1))
                .andExpect(jsonPath("$.entries.total").value(4)).andExpect(jsonPath("$.entries.page").value(1));
        mvc.perform(getS("/api/student/vocab?courseId=" + UUID.randomUUID(), anna, "a")).andExpect(jsonPath("$.entries.total").value(0)).andExpect(jsonPath("$.courses.length()").value(1));
        mvc.perform(getS("/api/student/vocab?courseId=" + course, anna, "a")).andExpect(jsonPath("$.entries.total").value(4));
        mvc.perform(getS("/api/student/vocab?filter=SOMETHING", anna, "a")).andExpect(status().isBadRequest());
        mvc.perform(getS("/api/student/vocab?size=100000", anna, "a")).andExpect(jsonPath("$.entries.size").value(100));
        // Trang quá cuối vẫn biết tổng (liên kết cũ không được báo "sổ trống").
        mvc.perform(getS("/api/student/vocab?size=3&page=9", anna, "a")).andExpect(jsonPath("$.entries.items.length()").value(0)).andExpect(jsonPath("$.entries.total").value(4));
    }

    @Test
    void theBookCarriesSignedMediaUrlsForTheCardImage() throws Exception {
        UUID image = uploadImage();
        String cards = "{\"cards\":[{\"front\":\"fish\",\"back\":\"con cá\",\"imageMediaId\":\"" + image + "\"}]}";
        UUID activityC = addCards("Thẻ C", cards);
        staff(post(base() + "/publish"), Map.of()).andExpect(status().isOk());
        submit(anna, activityC, "{}").andExpect(status().isOk());
        mvc.perform(getS("/api/student/vocab?q=fish", anna, "a")).andExpect(jsonPath("$.entries.items[0].imageUrl").isString())
                .andExpect(jsonPath("$.entries.items[0].audioUrl").doesNotExist());
    }

    @Test
    void mediaOfAnExpiredEnrollmentOrARemovedCourseIsNotSignedAnymore() throws Exception {
        UUID image = uploadImage();
        UUID activityC = addCards("Thẻ C", "{\"cards\":[{\"front\":\"fish\",\"back\":\"con cá\",\"imageMediaId\":\"" + image + "\"}]}");
        staff(post(base() + "/publish"), Map.of()).andExpect(status().isOk());
        submit(anna, activityC, "{}").andExpect(status().isOk());
        jdbc.update("UPDATE enrollments SET access_start = now() - interval '10 days', access_end = now() - interval '1 day' WHERE student_id = ?", anna.studentId());
        mvc.perform(getS("/api/student/vocab?q=fish", anna, "a")).andExpect(jsonPath("$.entries.items[0].term").value("fish")) // chữ vẫn hiện
                .andExpect(jsonPath("$.entries.items[0].imageUrl").doesNotExist());
    }

    @Test
    void anExpiredCourseKeepsItsWordsButLosesItsMediaEvenWhenAnotherCourseOfTheSameCenterIsActive() throws Exception {
        UUID image = uploadImage();
        UUID activityC = addCards("Thẻ C", "{\"cards\":[{\"front\":\"fish\",\"back\":\"con cá\",\"imageMediaId\":\"" + image + "\"}]}");
        staff(post(base() + "/publish"), Map.of()).andExpect(status().isOk());
        submit(anna, activityC, "{}").andExpect(status().isOk());
        // Khoá thứ hai của cùng trung tâm, còn hạn, có từ riêng (cùng một người dùng, media của trung tâm này nằm chung).
        UUID course1 = course;
        UUID second = UUID.fromString(body(staff(post("/api/admin/courses"), Map.of("title", "Movers")).andExpect(status().isCreated())).get("id").asText());
        course = second;
        JsonNode tree = body(staff(post(base() + "/modules"), Map.of("title", "Unit 1")).andExpect(status().isCreated()));
        UUID module2 = UUID.fromString(tree.get("modules").get(0).get("id").asText());
        staff(post(base() + "/modules/" + module2 + "/lessons"), Map.of("title", "Bài", "kind", "STANDARD")).andExpect(status().isCreated());
        UUID lesson2 = jdbc.queryForObject("SELECT id FROM lessons WHERE module_id = ?", UUID.class, module2);
        JsonNode created = body(staff(post(base() + "/lessons/" + lesson2 + "/activities"), Map.of("type", "FLASHCARD", "title", "Thẻ", "content",
                json.readTree("{\"cards\":[{\"front\":\"owl\",\"back\":\"cú\",\"imageMediaId\":\"" + image + "\"}]}"))).andExpect(status().isCreated()));
        UUID activity2 = UUID.fromString(created.get("modules").get(0).get("lessons").get(0).get("activities").get(0).get("id").asText());
        staff(post(base() + "/publish"), Map.of()).andExpect(status().isOk());
        enroll(anna, centerA);
        submit(anna, activity2, "{}").andExpect(status().isOk());
        jdbc.update("UPDATE enrollments SET access_start = now() - interval '10 days', access_end = now() - interval '1 day' WHERE student_id = ? AND course_id = ?", anna.studentId(), course1);
        mvc.perform(getS("/api/student/vocab?courseId=" + second, anna, "a")).andExpect(jsonPath("$.entries.items[0].imageUrl").isString()); // khoá còn hạn: có hình
        mvc.perform(getS("/api/student/vocab?q=fish", anna, "a")).andExpect(jsonPath("$.entries.items[0].term").value("fish")).andExpect(jsonPath("$.entries.items[0].imageUrl").doesNotExist());
        // Cả hai khoá cùng một trang: hình của khoá hết hạn vẫn không lộ dù cùng id media với khoá còn hạn.
        mvc.perform(getS("/api/student/vocab", anna, "a")).andExpect(jsonPath("$.entries.items[?(@.term == 'fish')].imageUrl").value(org.hamcrest.Matchers.contains((Object) null)))
                .andExpect(jsonPath("$.entries.items[?(@.term == 'owl')].imageUrl").isNotEmpty());
        course = course1;
    }

    @Test
    void anotherStudentOrAnotherCenterSeesNoneOfIt() throws Exception {
        submit(anna, activityA, "{}").andExpect(status().isOk());
        mvc.perform(getS("/api/student/vocab", bob, "a")).andExpect(jsonPath("$.courses.length()").value(0)).andExpect(jsonPath("$.entries.total").value(0));
        mvc.perform(getS("/api/student/vocab", anna, "b")).andExpect(jsonPath("$.courses.length()").value(0)).andExpect(jsonPath("$.entries.total").value(0));
        review(bob, "a", course, "cat", "REMEMBERED").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("VOCAB_NOT_FOUND"));
        review(anna, "b", course, "cat", "REMEMBERED").andExpect(status().isNotFound());
        assertThat(entry(anna, "cat")).containsEntry("seen_count", 1);
    }

    @Test
    void theBookNeedsALogin() throws Exception {
        mvc.perform(get("/api/student/vocab").header("X-Forwarded-Host", host("a"))).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/student/vocab/review").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON)
                .content("{}")).andExpect(status().isUnauthorized());
    }

    @Test
    void theBookRunsAFixedNumberOfStatementsWhateverTheNumberOfWords() throws Exception {
        UUID image = uploadImage();
        jdbc.update("INSERT INTO vocab_entries (student_id, center_id, course_id, term_key, term, meaning, image_media_id) VALUES (?, ?, ?, 'w0', 'w0', 'n', ?)",
                anna.studentId(), centerA, course, image);
        mvc.perform(getS("/api/student/vocab", anna, "a")).andExpect(status().isOk()); // làm nóng cache bản xuất bản và setting
        int few = QueryCounter.count(() -> mvc.perform(getS("/api/student/vocab", anna, "a")).andExpect(status().isOk()));
        for (int i = 1; i <= 40; i++) {
            jdbc.update("INSERT INTO vocab_entries (student_id, center_id, course_id, term_key, term, meaning, image_media_id, audio_media_id) VALUES (?, ?, ?, ?, ?, 'n', ?, ?)",
                    anna.studentId(), centerA, course, "w" + i, "w" + i, image, UUID.randomUUID());
        }
        assertThat(QueryCounter.count(() -> mvc.perform(getS("/api/student/vocab?size=50", anna, "a")).andExpect(status().isOk()))).isEqualTo(few);
    }

    // ── Ôn nhanh ──────────────────────────────────────────────────────────────

    @Test
    void reviewingUpdatesTheWordAndSignalsMastery() throws Exception {
        submit(anna, activityA, "{\"again\":[\"" + cardId(activityA, "whale") + "\"]}").andExpect(status().isOk());
        review(anna, "a", course, "whale", "REMEMBERED").andExpect(status().isOk())
                .andExpect(jsonPath("$.streak").value(1)).andExpect(jsonPath("$.mastered").value(false)).andExpect(jsonPath("$.wrongCount").value(1));
        review(anna, "a", course, "whale", "REMEMBERED").andExpect(jsonPath("$.streak").value(2));
        review(anna, "a", course, "whale", "REMEMBERED").andExpect(jsonPath("$.mastered").value(true));
        review(anna, "a", course, "whale", "AGAIN").andExpect(jsonPath("$.streak").value(0)).andExpect(jsonPath("$.mastered").value(false)).andExpect(jsonPath("$.wrongCount").value(2));
        assertThat(entry(anna, "whale")).containsEntry("seen_count", 5);
        review(anna, "a", course, "nothing", "REMEMBERED").andExpect(status().isNotFound());
        review(anna, "a", UUID.randomUUID(), "whale", "REMEMBERED").andExpect(status().isNotFound());
        mvc.perform(post("/api/student/vocab/review").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies())
                .contentType(MediaType.APPLICATION_JSON).content("{\"courseId\":\"" + course + "\",\"termKey\":\"whale\",\"result\":\"MAYBE\"}")).andExpect(status().isBadRequest());
    }

    @Test
    void reviewingAWrongWordCountsForTheQuestOncePerWordPerDay() throws Exception {
        submit(anna, activityA, "{\"again\":[\"" + cardId(activityA, "whale") + "\",\"" + cardId(activityA, "dog") + "\"]}").andExpect(status().isOk());
        assertThat(reviewProgress(anna)).isZero();
        review(anna, "a", course, "cat", "REMEMBERED").andExpect(status().isOk()); // không phải từ hay sai
        assertThat(reviewProgress(anna)).isZero();
        review(anna, "a", course, "whale", "REMEMBERED").andExpect(status().isOk());
        assertThat(reviewProgress(anna)).isEqualTo(1);
        review(anna, "a", course, "whale", "AGAIN").andExpect(status().isOk()); // cùng từ, cùng ngày: không cộng thêm
        review(anna, "a", course, "whale", "REMEMBERED").andExpect(status().isOk());
        assertThat(reviewProgress(anna)).isEqualTo(1);
        review(anna, "a", course, "dog", "AGAIN").andExpect(status().isOk());
        assertThat(reviewProgress(anna)).isEqualTo(2);
        // Sang ngày mới thì từ còn hay sai tính lại.
        jdbc.update("UPDATE vocab_entries SET last_quest_day = last_quest_day - 1 WHERE student_id = ?", anna.studentId());
        review(anna, "a", course, "whale", "REMEMBERED").andExpect(status().isOk());
        assertThat(reviewProgress(anna)).isEqualTo(3);
    }

    @Test
    void aMasteredWordDoesNotCountForTheQuestUntilItIsForgottenAgain() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '1' WHERE key = 'vocab.mastery_streak'");
        try {
            submit(anna, activityA, "{\"again\":[\"" + cardId(activityA, "whale") + "\"]}").andExpect(status().isOk());
            review(anna, "a", course, "whale", "REMEMBERED").andExpect(jsonPath("$.mastered").value(true)); // đang hay sai: tính
            assertThat(reviewProgress(anna)).isEqualTo(1);
            jdbc.update("UPDATE vocab_entries SET last_quest_day = NULL WHERE student_id = ?", anna.studentId());
            review(anna, "a", course, "whale", "REMEMBERED").andExpect(status().isOk()); // đã thuộc: không còn "hay sai", không tính
            assertThat(reviewProgress(anna)).isEqualTo(1);
        } finally {
            jdbc.update("UPDATE platform_settings SET value = '3' WHERE key = 'vocab.mastery_streak'");
        }
    }

    @Test
    void theQuestRewardFromReviewingCanBeClaimedLikeAnyOther() throws Exception {
        jdbc.update("UPDATE daily_quests SET target = 1 WHERE key = 'review-5'");
        try {
            submit(anna, activityA, "{\"again\":[\"" + cardId(activityA, "whale") + "\"]}").andExpect(status().isOk());
            review(anna, "a", course, "whale", "REMEMBERED").andExpect(status().isOk());
            mvc.perform(postS("/api/student/quests/review-5/claim", anna, "a")).andExpect(status().isOk()).andExpect(jsonPath("$.energyGained").value(15));
        } finally {
            jdbc.update("UPDATE daily_quests SET target = 5 WHERE key = 'review-5'");
        }
    }

    // ── Giúp việc ─────────────────────────────────────────────────────────────

    private int reviewProgress(StudentFixtures.Browser student) throws Exception {
        JsonNode quests = body(mvc.perform(getS("/api/student/quests", student, "a")).andExpect(status().isOk())).get("quests");
        for (JsonNode quest : quests) {
            if (quest.get("key").asText().equals("review-5")) {
                return quest.get("progress").asInt();
            }
        }
        throw new AssertionError("không có nhiệm vụ review-5");
    }

    /** Tìm bằng tham số (MockMvc mã hoá lại URL dựng sẵn nên không viết {@code ?q=%25} được). */
    private ResultActions search(String query) throws Exception {
        return mvc.perform(getS("/api/student/vocab", anna, "a").param("q", query));
    }

    private Map<String, Object> entry(StudentFixtures.Browser student, String termKey) {
        return jdbc.queryForMap("SELECT * FROM vocab_entries WHERE student_id = ? AND center_id = ? AND term_key = ?", student.studentId(), centerA, termKey);
    }

    private long count(StudentFixtures.Browser student) {
        return jdbc.queryForObject("SELECT count(*) FROM vocab_entries WHERE student_id = ?", Long.class, student.studentId());
    }

    /** Id thẻ mà học sinh nhìn thấy, đọc từ chính bài đã lưu (id suy từ mặt trước). */
    private String cardId(UUID activity, String front) {
        return com.moovpark.moovapp.content.internal.activity.ActivityCodec.cardId(front);
    }

    private UUID addCards(String title, String content) throws Exception {
        JsonNode tree = body(staff(post(base() + "/lessons/" + lesson + "/activities"), Map.of("type", "FLASHCARD", "title", title, "content", json.readTree(content)))
                .andExpect(status().isCreated()));
        for (JsonNode module : tree.get("modules")) {
            for (JsonNode l : module.get("lessons")) {
                for (JsonNode a : l.get("activities")) {
                    if (a.get("title").asText().equals(title)) {
                        return UUID.fromString(a.get("id").asText());
                    }
                }
            }
        }
        throw new AssertionError("không thấy bài " + title);
    }

    private UUID uploadImage() throws Exception {
        byte[] content = new byte[64];
        Arrays.fill(content, (byte) 7);
        byte[] head = TestImages.png(8, 8);
        System.arraycopy(head, 0, content, 0, head.length);
        ResultActions upload = mvc.perform(multipart("/api/admin/media").file(new MockMultipartFile("file", "fish.png", "application/octet-stream", content))
                .header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA));
        return UUID.fromString(body(upload.andExpect(status().isCreated())).get("id").asText());
    }

    // ── Từ em tự thêm ─────────────────────────────────────────────────────────

    private ResultActions addOwn(StudentFixtures.Browser by, String suffix, String term, String meaning, String example) throws Exception {
        String ex = example == null ? "null" : "\"" + example + "\"";
        return mvc.perform(postS("/api/student/vocab/own", by, suffix).contentType(MediaType.APPLICATION_JSON)
                .content("{\"term\":\"" + term + "\",\"meaning\":\"" + meaning + "\",\"example\":" + ex + "}"));
    }

    @Test
    void aStudentCanAddEditAndDeleteOwnWordsAndTheyStayPrivate() throws Exception {
        addOwn(anna, "a", "Robot", "người máy", "I like my robot.").andExpect(status().isOk())
                .andExpect(jsonPath("$.termKey").value("robot")).andExpect(jsonPath("$.courseId").value("00000000-0000-0000-0000-000000000000"))
                .andExpect(jsonPath("$.term").value("Robot")).andExpect(jsonPath("$.example").value("I like my robot."));
        // Thêm lại cùng từ (khác hoa thường) là sửa, không thêm dòng.
        addOwn(anna, "a", "ROBOT", "rô-bốt", null).andExpect(status().isOk()).andExpect(jsonPath("$.meaning").value("rô-bốt"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM vocab_entries WHERE student_id = ? AND course_id = '00000000-0000-0000-0000-000000000000'", Long.class, anna.studentId())).isEqualTo(1);
        mvc.perform(getS("/api/student/vocab", anna, "a")).andExpect(status().isOk()).andExpect(jsonPath("$.entries.items[0].term").value("ROBOT"));
        mvc.perform(getS("/api/student/vocab", bob, "a")).andExpect(status().isOk()).andExpect(jsonPath("$.entries.total").value(0));

        // Xoá: chỉ từ tự thêm; từ của khoá học không xoá được.
        submit(anna, activityA, "{}").andExpect(status().isOk());
        mvc.perform(delete("/api/student/vocab/own").param("termKey", "cat").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies()))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("VOCAB_NOT_FOUND"));
        mvc.perform(delete("/api/student/vocab/own").param("termKey", "robot").header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(anna.cookies()))
                .andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM vocab_entries WHERE student_id = ? AND term_key = 'cat'", Long.class, anna.studentId())).isEqualTo(1);
    }

    @Test
    void ownWordsRejectContactInfoEmptyTextAndStudentsWithoutACourse() throws Exception {
        addOwn(anna, "a", "call", "0912345678", null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VOCAB_TEXT_INVALID"));
        addOwn(anna, "a", "mail", "a@b.com", null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VOCAB_TEXT_INVALID"));
        addOwn(anna, "a", "ok", "tốt", "see https://x.com").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VOCAB_TEXT_INVALID"));
        addOwn(anna, "a", " ", "tốt", null).andExpect(status().isBadRequest());
        // Không có khoá ở trung tâm B.
        addOwn(anna, "b", "ok", "tốt", null).andExpect(status().isNotFound());
    }

    @Test
    void ownWordsAreCappedAndDoNotCountForTheReviewQuest() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'vocab.own_max'");
        try {
            addOwn(anna, "a", "one", "một", null).andExpect(status().isOk());
            addOwn(anna, "a", "two", "hai", null).andExpect(status().isOk());
            addOwn(anna, "a", "three", "ba", null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("VOCAB_OWN_FULL"));
            // Sửa từ đã có vẫn được khi đã đầy.
            addOwn(anna, "a", "two", "số hai", null).andExpect(status().isOk());
        } finally {
            jdbc.update("UPDATE platform_settings SET value = '200' WHERE key = 'vocab.own_max'");
        }
        // Từ tự thêm cố tình trả lời sai rồi ôn: không cộng tiến độ nhiệm vụ "ôn từ hay sai" và nhiệm vụ không hiện chỉ vì có từ tự thêm.
        review(anna, "a", UUID.fromString("00000000-0000-0000-0000-000000000000"), "one", "AGAIN").andExpect(status().isOk());
        review(anna, "a", UUID.fromString("00000000-0000-0000-0000-000000000000"), "one", "AGAIN").andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM quest_progress WHERE student_id = ? AND quest_key = 'review-5' AND progress > 0", Long.class, anna.studentId())).isZero();
        mvc.perform(getS("/api/student/quests", anna, "a")).andExpect(status().isOk()).andExpect(jsonPath("$.quests[?(@.key=='review-5')]").isEmpty());
    }

    @Test
    void ownWordWritesAreRateLimitedPerStudent() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'vocab.own_writes_per_hour'");
        try {
            addOwn(anna, "a", "one", "một", null).andExpect(status().isOk());
            addOwn(anna, "a", "two", "hai", null).andExpect(status().isOk());
            addOwn(anna, "a", "three", "ba", null).andExpect(status().isTooManyRequests());
            // Em khác không bị ảnh hưởng.
            addOwn(bob, "a", "one", "một", null).andExpect(status().isOk());
        } finally {
            jdbc.update("UPDATE platform_settings SET value = '60' WHERE key = 'vocab.own_writes_per_hour'");
        }
    }

    private void enroll(StudentFixtures.Browser student, UUID center) {
        jdbc.update("INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end) VALUES (?, ?, ?, now() - interval '1 day', now() + interval '30 days')",
                student.studentId(), center, course);
    }

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    private String base() {
        return "/api/admin/courses" + (course == null ? "" : "/" + course);
    }

    private ResultActions submit(StudentFixtures.Browser by, UUID activityId, String answer) throws Exception {
        return submit(by, activityId, answer, UUID.randomUUID());
    }

    private ResultActions submit(StudentFixtures.Browser by, UUID activityId, String answer, UUID attemptId) throws Exception {
        return mvc.perform(post("/api/student/courses/" + course + "/activities/" + activityId + "/attempts")
                .header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(by.cookies()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"clientAttemptId\":\"" + attemptId + "\",\"answer\":" + answer + "}"));
    }

    private ResultActions review(StudentFixtures.Browser by, String suffix, UUID courseId, String termKey, String result) throws Exception {
        return mvc.perform(post("/api/student/vocab/review").header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by.cookies())
                .contentType(MediaType.APPLICATION_JSON).content("{\"courseId\":\"" + courseId + "\",\"termKey\":\"" + termKey + "\",\"result\":\"" + result + "\"}"));
    }

    private MockHttpServletRequestBuilder getS(String path, StudentFixtures.Browser by, String suffix) {
        return get(path).header("X-Forwarded-Host", host(suffix)).cookie(by.cookies());
    }

    private MockHttpServletRequestBuilder postS(String path, StudentFixtures.Browser by, String suffix) {
        return post(path).header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by.cookies());
    }

    private ResultActions staff(MockHttpServletRequestBuilder request, Object body) throws Exception {
        MockHttpServletRequestBuilder withHeaders = request.header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA);
        return mvc.perform(withHeaders.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
