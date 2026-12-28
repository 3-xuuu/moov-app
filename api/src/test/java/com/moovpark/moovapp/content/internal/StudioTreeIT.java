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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Studio tuần 3 (plan mục 4.8): soạn cây Course > Module > Lesson, đổi thứ tự, xuất bản bản chụp bất biến, quyền,
 * trung tâm A không đụng được B, trung tâm bị khoá không sửa được, sửa song song không làm trùng thứ tự.
 */
@SpringBootTest
@AutoConfigureMockMvc
class StudioTreeIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;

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
    Cookie outsider;
    UUID courseA;
    UUID courseB;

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
        outsider = member(fixtures, centerB, "outsider@example.com", "TEACHER");
        courseA = createCourse("a", ownerA, "Cambridge Starters");
        courseB = createCourse("b", ownerB, "STEAM 1");
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        resetSettings();
    }

    // ── Soạn cây ──────────────────────────────────────────────────────────────

    @Test
    void buildingATreeNumbersModulesAndLessonsFromOneAndReturnsTheWholeTree() throws Exception {
        UUID m1 = addModule("a", teacherA, courseA, "Unit 1");
        UUID m2 = addModule("a", teacherA, courseA, "Unit 2");
        UUID l1 = addLesson("a", teacherA, courseA, m1, "Colours", "STANDARD");
        addLesson("a", teacherA, courseA, m1, "Mock test", "EXAM");

        mvc.perform(withA(get(base(courseA)), teacherA)).andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Cambridge Starters"))
                .andExpect(jsonPath("$.publishedVersion").isEmpty())
                .andExpect(jsonPath("$.hasUnpublishedChanges").value(true))
                .andExpect(jsonPath("$.modules.length()").value(2))
                .andExpect(jsonPath("$.modules[0].id").value(m1.toString()))
                .andExpect(jsonPath("$.modules[0].position").value(1))
                .andExpect(jsonPath("$.modules[1].id").value(m2.toString()))
                .andExpect(jsonPath("$.modules[1].lessons.length()").value(0))
                .andExpect(jsonPath("$.modules[0].lessons[0].id").value(l1.toString()))
                .andExpect(jsonPath("$.modules[0].lessons[0].kind").value("STANDARD"))
                .andExpect(jsonPath("$.modules[0].lessons[1].kind").value("EXAM"))
                .andExpect(jsonPath("$.modules[0].lessons[1].position").value(2));
    }

    @Test
    void renamingEditingAndDeletingWorkAndDeletingAModuleTakesItsLessons() throws Exception {
        UUID m1 = addModule("a", ownerA, courseA, "Unit 1");
        UUID l1 = addLesson("a", ownerA, courseA, m1, "Colours", "STANDARD");

        send(patch(base(courseA)), "a", ownerA, Map.of("title", "  Starters v2  ", "description", "Mô tả")).andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Starters v2")).andExpect(jsonPath("$.description").value("Mô tả"));
        send(patch(base(courseA) + "/modules/" + m1), "a", ownerA, Map.of("title", "Unit One")).andExpect(status().isOk())
                .andExpect(jsonPath("$.modules[0].title").value("Unit One"));
        send(patch(base(courseA) + "/lessons/" + l1), "a", ownerA, Map.of("title", "Colors", "kind", "EXAM")).andExpect(status().isOk())
                .andExpect(jsonPath("$.modules[0].lessons[0].title").value("Colors"))
                .andExpect(jsonPath("$.modules[0].lessons[0].kind").value("EXAM"));

        mvc.perform(withA(delete(base(courseA) + "/modules/" + m1), ownerA)).andExpect(status().isOk())
                .andExpect(jsonPath("$.modules.length()").value(0));
        assertThat(count("lessons")).isZero();
        assertThat(jdbc.queryForMap("SELECT payload->>'lessonsDeleted' AS n FROM audit_log WHERE action = 'content.module_delete'"))
                .containsEntry("n", "1");
    }

    @Test
    void teachingLanguageAndLevelsAreStoredKeptAndValidated() throws Exception {
        // Mặc định: tiếng Anh, chưa có cấp độ.
        send(get(base(courseA)), "a", ownerA, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.teachingLanguage").value("en")).andExpect(jsonPath("$.levels.length()").value(0));
        // Cắt khoảng trắng, bỏ nhãn trùng không phân biệt hoa thường, giữ thứ tự nhập.
        send(patch(base(courseA)), "a", ownerA, Map.of("title", "K", "teachingLanguage", "vi", "levels", List.of(" A1 ", "Movers", "a1")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.teachingLanguage").value("vi"))
                .andExpect(jsonPath("$.levels[0]").value("A1")).andExpect(jsonPath("$.levels[1]").value("Movers")).andExpect(jsonPath("$.levels.length()").value(2));
        // Không gửi hai trường này (đổi tên, chọn thế giới) thì giữ nguyên.
        send(patch(base(courseA)), "a", ownerA, Map.of("title", "K2", "world", "ocean")).andExpect(status().isOk())
                .andExpect(jsonPath("$.teachingLanguage").value("vi")).andExpect(jsonPath("$.levels.length()").value(2));
        // Danh sách rỗng là bỏ hết.
        send(patch(base(courseA)), "a", ownerA, Map.of("title", "K2", "levels", List.of())).andExpect(status().isOk())
                .andExpect(jsonPath("$.levels.length()").value(0));
        send(patch(base(courseA)), "a", ownerA, Map.of("title", "K2", "teachingLanguage", "fr")).andExpect(status().isBadRequest());
        send(patch(base(courseA)), "a", ownerA, Map.of("title", "K2", "levels", List.of("a", "b", "c", "d", "e", "f", "g"))).andExpect(status().isBadRequest());
        send(patch(base(courseA)), "a", ownerA, Map.of("title", "K2", "levels", List.of("x".repeat(21)))).andExpect(status().isBadRequest());
        send(patch(base(courseA)), "a", ownerA, Map.of("title", "K2", "levels", List.of("   "))).andExpect(status().isBadRequest());
        send(patch(base(courseA)), "a", ownerA, Map.of("title", "K2", "levels", Arrays.asList("A1", null))).andExpect(status().isBadRequest());
        // Chỉ đổi ngôn ngữ dạy hay cấp độ (chưa vào bản xuất bản) thì khoá không bị coi là "có thay đổi chưa xuất bản"; đổi tên thì có.
        jdbc.update("UPDATE courses SET published_at = clock_timestamp() WHERE id = ?", courseA);
        send(patch(base(courseA)), "a", ownerA, Map.of("title", "K2", "teachingLanguage", "en", "levels", List.of("B1"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.hasUnpublishedChanges").value(false));
        send(patch(base(courseA)), "a", ownerA, Map.of("title", "K3")).andExpect(status().isOk())
                .andExpect(jsonPath("$.hasUnpublishedChanges").value(true));
        // Thông tin mô tả của khoá riêng: trung tâm khác không đọc, không sửa được.
        send(patch(base(courseA)), "b", ownerB, Map.of("title", "x", "levels", List.of("X"))).andExpect(status().isNotFound());
    }

    @Test
    void invalidInputIsRejected() throws Exception {
        UUID m1 = addModule("a", ownerA, courseA, "Unit 1");
        send(post(base(courseA) + "/modules"), "a", ownerA, Map.of("title", "   ")).andExpect(status().isBadRequest());
        send(post(base(courseA) + "/modules"), "a", ownerA, Map.of("title", "x".repeat(201))).andExpect(status().isBadRequest());
        send(post(base(courseA) + "/modules/" + m1 + "/lessons"), "a", ownerA, Map.of("title", "A", "kind", "VIDEO")).andExpect(status().isBadRequest());
        send(patch(base(courseA)), "a", ownerA, Map.of("title", "ok", "description", "x".repeat(2001))).andExpect(status().isBadRequest());
        assertThat(count("lessons")).isZero();
    }

    @Test
    void treeSizeLimitsComeFromSettings() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'content.max_modules_per_course'");
        jdbc.update("UPDATE platform_settings SET value = '1' WHERE key = 'content.max_lessons_per_module'");
        UUID m1 = addModule("a", ownerA, courseA, "1");
        addModule("a", ownerA, courseA, "2");
        send(post(base(courseA) + "/modules"), "a", ownerA, Map.of("title", "3")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MODULE_LIMIT"));
        addLesson("a", ownerA, courseA, m1, "L1", "STANDARD");
        send(post(base(courseA) + "/modules/" + m1 + "/lessons"), "a", ownerA, Map.of("title", "L2", "kind", "STANDARD"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("LESSON_LIMIT"));

        // Trần cả khoá tính mọi chương, kể cả chương còn trống.
        jdbc.update("UPDATE platform_settings SET value = '100' WHERE key = 'content.max_lessons_per_module'");
        jdbc.update("UPDATE platform_settings SET value = '1' WHERE key = 'content.max_lessons_per_course'");
        UUID m2 = jdbc.queryForObject("SELECT id FROM course_modules WHERE course_id = ? AND title = '2'", UUID.class, courseA);
        send(post(base(courseA) + "/modules/" + m2 + "/lessons"), "a", ownerA, Map.of("title", "L2", "kind", "STANDARD"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COURSE_LESSON_LIMIT"));
    }

    // ── Đổi thứ tự ────────────────────────────────────────────────────────────

    @Test
    void movingALessonToAnotherModuleRenumbersBothModules() throws Exception {
        UUID m1 = addModule("a", ownerA, courseA, "Unit 1");
        UUID m2 = addModule("a", ownerA, courseA, "Unit 2");
        UUID l1 = addLesson("a", ownerA, courseA, m1, "L1", "STANDARD");
        UUID l2 = addLesson("a", ownerA, courseA, m1, "L2", "STANDARD");
        UUID l3 = addLesson("a", ownerA, courseA, m1, "L3", "STANDARD");
        UUID l4 = addLesson("a", ownerA, courseA, m2, "L4", "STANDARD");

        // L1 sang đầu Unit 2: Unit 1 còn L2, L3 đánh số lại từ 1.
        send(put(base(courseA) + "/lessons/" + l1 + "/move"), "a", ownerA, Map.of("targetModuleId", m2, "ids", List.of(l1, l4))).andExpect(status().isOk())
                .andExpect(jsonPath("$.modules[0].lessons.length()").value(2))
                .andExpect(jsonPath("$.modules[0].lessons[0].id").value(l2.toString()))
                .andExpect(jsonPath("$.modules[0].lessons[0].position").value(1))
                .andExpect(jsonPath("$.modules[0].lessons[1].id").value(l3.toString()))
                .andExpect(jsonPath("$.modules[0].lessons[1].position").value(2))
                .andExpect(jsonPath("$.modules[1].lessons[0].id").value(l1.toString()))
                .andExpect(jsonPath("$.modules[1].lessons[0].position").value(1))
                .andExpect(jsonPath("$.modules[1].lessons[1].id").value(l4.toString()));

        // Danh sách đích cũ (thiếu bài vừa chuyển) bị từ chối, không làm mất bài.
        send(put(base(courseA) + "/lessons/" + l2 + "/move"), "a", ownerA, Map.of("targetModuleId", m2, "ids", List.of(l2, l4))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ORDER_STALE"));
        // Chuyển hết bài khỏi module nguồn được phép: module rỗng.
        send(put(base(courseA) + "/lessons/" + l2 + "/move"), "a", ownerA, Map.of("targetModuleId", m2, "ids", List.of(l1, l2, l4))).andExpect(status().isOk());
        send(put(base(courseA) + "/lessons/" + l3 + "/move"), "a", ownerA, Map.of("targetModuleId", m2, "ids", List.of(l1, l2, l3, l4))).andExpect(status().isOk())
                .andExpect(jsonPath("$.modules[0].lessons.length()").value(0));
    }

    @Test
    void movingALessonAcrossCoursesIsRejected() throws Exception {
        UUID m1 = addModule("a", ownerA, courseA, "Unit 1");
        UUID l1 = addLesson("a", ownerA, courseA, m1, "L1", "STANDARD");
        UUID mB = addModule("b", ownerB, courseB, "Unit B");
        send(put(base(courseB) + "/lessons/" + l1 + "/move"), "b", ownerB, Map.of("targetModuleId", mB, "ids", List.of(l1))).andExpect(status().isNotFound());
        send(put(base(courseA) + "/lessons/" + l1 + "/move"), "a", ownerA, Map.of("targetModuleId", mB, "ids", List.of(l1))).andExpect(status().isNotFound());
    }

    @Test
    void reorderingModulesAndLessonsRenumbersFromOne() throws Exception {
        UUID m1 = addModule("a", ownerA, courseA, "Unit 1");
        UUID m2 = addModule("a", ownerA, courseA, "Unit 2");
        UUID m3 = addModule("a", ownerA, courseA, "Unit 3");
        UUID l1 = addLesson("a", ownerA, courseA, m1, "L1", "STANDARD");
        UUID l2 = addLesson("a", ownerA, courseA, m1, "L2", "STANDARD");
        UUID l3 = addLesson("a", ownerA, courseA, m1, "L3", "STANDARD");

        send(put(base(courseA) + "/modules/order"), "a", ownerA, Map.of("ids", List.of(m3, m1, m2))).andExpect(status().isOk())
                .andExpect(jsonPath("$.modules[0].id").value(m3.toString()))
                .andExpect(jsonPath("$.modules[1].id").value(m1.toString()))
                .andExpect(jsonPath("$.modules[2].id").value(m2.toString()))
                .andExpect(jsonPath("$.modules[2].position").value(3));
        send(put(base(courseA) + "/modules/" + m1 + "/lessons/order"), "a", ownerA, Map.of("ids", List.of(l3, l1, l2))).andExpect(status().isOk())
                .andExpect(jsonPath("$.modules[1].lessons[0].id").value(l3.toString()))
                .andExpect(jsonPath("$.modules[1].lessons[2].id").value(l2.toString()))
                .andExpect(jsonPath("$.modules[1].lessons[2].position").value(3));
    }

    @Test
    void anOrderThatIsStaleDuplicatedOrForeignIsRejectedAndChangesNothing() throws Exception {
        UUID m1 = addModule("a", ownerA, courseA, "Unit 1");
        UUID m2 = addModule("a", ownerA, courseA, "Unit 2");
        UUID mB = addModule("b", ownerB, courseB, "Of B");

        // Thiếu một module (client có danh sách cũ), trùng id, hoặc có module của khoá khác: đều bị từ chối.
        for (List<UUID> ids : List.of(List.of(m1), List.of(m1, m1), List.of(m1, mB))) {
            send(put(base(courseA) + "/modules/order"), "a", ownerA, Map.of("ids", ids)).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("ORDER_STALE"));
        }
        assertThat(jdbc.queryForList("SELECT id FROM course_modules WHERE course_id = ? ORDER BY position", UUID.class, courseA))
                .containsExactly(m1, m2);
    }

    // ── Xuất bản ──────────────────────────────────────────────────────────────

    @Test
    void publishingSnapshotsTheTreeAndLaterEditsDoNotChangeIt() throws Exception {
        UUID m1 = addModule("a", teacherA, courseA, "Unit 1");
        UUID l1 = addLesson("a", teacherA, courseA, m1, "Colours", "STANDARD");
        addActivity("a", teacherA, courseA, l1);

        send(post(base(courseA) + "/publish"), "a", teacherA, Map.of()).andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(1)).andExpect(jsonPath("$.publishedAt").isNotEmpty());

        JsonNode v1 = json.readTree(jdbc.queryForObject("SELECT snapshot::text FROM course_versions WHERE course_id = ? AND version = 1", String.class, courseA));
        assertThat(v1.get("schema").asInt()).isEqualTo(19);
        assertThat(v1.at("/modules/0/lessons/0/activities/0/type").asText()).isEqualTo("CONTENT");
        assertThat(v1.get("title").asText()).isEqualTo("Cambridge Starters");
        assertThat(v1.at("/modules/0/id").asText()).isEqualTo(m1.toString());
        assertThat(v1.at("/modules/0/lessons/0/id").asText()).isEqualTo(l1.toString());
        assertThat(v1.at("/modules/0/lessons/0/kind").asText()).isEqualTo("STANDARD");

        mvc.perform(withA(get(base(courseA)), teacherA)).andExpect(status().isOk())
                .andExpect(jsonPath("$.publishedVersion").value(1)).andExpect(jsonPath("$.hasUnpublishedChanges").value(false));

        // Sửa sau khi xuất bản: cây nháp đổi, bản 1 giữ nguyên, bản 2 mới có thay đổi.
        send(patch(base(courseA) + "/lessons/" + l1), "a", teacherA, Map.of("title", "Colours v2", "kind", "STANDARD")).andExpect(status().isOk())
                .andExpect(jsonPath("$.hasUnpublishedChanges").value(true));
        send(post(base(courseA) + "/publish"), "a", teacherA, Map.of()).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(2));

        assertThat(jdbc.queryForObject("SELECT snapshot->'modules'->0->'lessons'->0->>'title' FROM course_versions WHERE course_id = ? AND version = 1", String.class, courseA))
                .isEqualTo("Colours");
        assertThat(jdbc.queryForObject("SELECT snapshot->'modules'->0->'lessons'->0->>'title' FROM course_versions WHERE course_id = ? AND version = 2", String.class, courseA))
                .isEqualTo("Colours v2");
        assertThat(jdbc.queryForMap("SELECT payload->>'version' AS v, payload->>'lessons' AS l FROM audit_log WHERE action = 'content.course_publish' ORDER BY id DESC LIMIT 1"))
                .containsEntry("v", "2").containsEntry("l", "1");
    }

    @Test
    void anEditRightAfterPublishingIsNeverMistakenForPublished() throws Exception {
        // Hồi quy cho now() so với clock_timestamp(): dù sửa sát ngay sau xuất bản, cờ "chưa xuất bản" phải bật.
        UUID m1 = addModule("a", ownerA, courseA, "Unit 1");
        addActivity("a", ownerA, courseA, addLesson("a", ownerA, courseA, m1, "L1", "STANDARD"));
        for (int i = 0; i < 5; i++) {
            send(post(base(courseA) + "/publish"), "a", ownerA, Map.of()).andExpect(status().isOk());
            send(patch(base(courseA) + "/modules/" + m1), "a", ownerA, Map.of("title", "Unit " + i)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.hasUnpublishedChanges").value(true));
        }
    }

    @Test
    void publishingNeedsAModuleWithALessonAndSomethingNew() throws Exception {
        send(post(base(courseA) + "/publish"), "a", ownerA, Map.of()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("COURSE_EMPTY"));
        UUID m1 = addModule("a", ownerA, courseA, "Unit 1");
        send(post(base(courseA) + "/publish"), "a", ownerA, Map.of()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MODULE_EMPTY"));
        UUID l1 = addLesson("a", ownerA, courseA, m1, "L1", "STANDARD");
        send(post(base(courseA) + "/publish"), "a", ownerA, Map.of()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("LESSON_EMPTY"));
        addActivity("a", ownerA, courseA, l1);
        send(post(base(courseA) + "/publish"), "a", ownerA, Map.of()).andExpect(status().isOk());
        send(post(base(courseA) + "/publish"), "a", ownerA, Map.of()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NOTHING_TO_PUBLISH"));
        assertThat(count("course_versions")).isEqualTo(1);
    }

    @Test
    void parallelPublishesProduceOneVersionAndTheOthersSeeNothingNew() throws Exception {
        UUID m1 = addModule("a", ownerA, courseA, "Unit 1");
        addActivity("a", ownerA, courseA, addLesson("a", ownerA, courseA, m1, "L1", "STANDARD"));

        List<Integer> statuses = inParallel(4, () -> mvc.perform(withA(post(base(courseA) + "/publish"), ownerA)
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andReturn().getResponse().getStatus());

        assertThat(statuses).containsExactlyInAnyOrder(200, 409, 409, 409);
        assertThat(count("course_versions")).isEqualTo(1);
    }

    // ── Song song ─────────────────────────────────────────────────────────────

    @Test
    void parallelAddsNeverProduceDuplicatePositions() throws Exception {
        List<Integer> statuses = inParallel(8, () -> mvc.perform(withA(post(base(courseA) + "/modules"), ownerA)
                .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"M\"}")).andReturn().getResponse().getStatus());

        assertThat(statuses).containsOnly(201);
        assertThat(jdbc.queryForList("SELECT position FROM course_modules WHERE course_id = ? ORDER BY position", Integer.class, courseA))
                .containsExactly(1, 2, 3, 4, 5, 6, 7, 8);
    }

    // ── Quyền và tách trung tâm ───────────────────────────────────────────────

    @Test
    void centerBCannotReadEditReorderDeleteOrPublishCenterAsCourse() throws Exception {
        UUID m1 = addModule("a", ownerA, courseA, "Unit 1");
        UUID l1 = addLesson("a", ownerA, courseA, m1, "L1", "STANDARD");
        UUID mB = addModule("b", ownerB, courseB, "Of B");

        // Cùng một người của B, đứng ở host của B, trỏ vào khoá và module của A: đều như không tồn tại.
        mvc.perform(withB(get(base(courseA)), ownerB)).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("COURSE_NOT_FOUND"));
        send(patch(base(courseA)), "b", ownerB, Map.of("title", "hack")).andExpect(status().isNotFound());
        send(post(base(courseA) + "/modules"), "b", ownerB, Map.of("title", "hack")).andExpect(status().isNotFound());
        send(put(base(courseA) + "/modules/order"), "b", ownerB, Map.of("ids", List.of(m1))).andExpect(status().isNotFound());
        send(post(base(courseA) + "/publish"), "b", ownerB, Map.of()).andExpect(status().isNotFound());
        mvc.perform(withB(delete(base(courseA) + "/modules/" + m1), ownerB)).andExpect(status().isNotFound());
        mvc.perform(withB(delete(base(courseA) + "/lessons/" + l1), ownerB)).andExpect(status().isNotFound());
        // Khoá của B nhưng module, lesson của A: cũng không đụng được.
        send(patch(base(courseB) + "/modules/" + m1), "b", ownerB, Map.of("title", "hack")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("MODULE_NOT_FOUND"));
        send(patch(base(courseB) + "/lessons/" + l1), "b", ownerB, Map.of("title", "hack", "kind", "STANDARD")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("LESSON_NOT_FOUND"));
        send(post(base(courseB) + "/modules/" + m1 + "/lessons"), "b", ownerB, Map.of("title", "hack", "kind", "STANDARD")).andExpect(status().isNotFound());
        send(put(base(courseB) + "/modules/" + m1 + "/lessons/order"), "b", ownerB, Map.of("ids", List.of(l1))).andExpect(status().isNotFound());
        // Một người của B không vào được khu của A.
        mvc.perform(withA(get(base(courseA)), outsider)).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_A_MEMBER"));

        assertThat(jdbc.queryForObject("SELECT title FROM courses WHERE id = ?", String.class, courseA)).isEqualTo("Cambridge Starters");
        assertThat(jdbc.queryForObject("SELECT title FROM course_modules WHERE id = ?", String.class, m1)).isEqualTo("Unit 1");
        assertThat(count("lessons")).isEqualTo(1);
        assertThat(count("course_versions")).isZero();
        assertThat(mB).isNotNull();
    }

    @Test
    void anonymousRequestsAreUnauthorized() throws Exception {
        mvc.perform(get(base(courseA)).header("X-Forwarded-Host", host("a"))).andExpect(status().isUnauthorized());
    }

    @Test
    void aSuspendedCenterCannotEditButCanStillRead() throws Exception {
        UUID m1 = addModule("a", ownerA, courseA, "Unit 1");
        jdbc.update("UPDATE centers SET status = 'SUSPENDED' WHERE id = ?", centerA);

        send(post(base(courseA) + "/modules"), "a", ownerA, Map.of("title", "x")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CENTER_NOT_EDITABLE"));
        send(patch(base(courseA) + "/modules/" + m1), "a", ownerA, Map.of("title", "x")).andExpect(status().isConflict());
        send(post(base(courseA) + "/publish"), "a", ownerA, Map.of()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CENTER_NOT_EDITABLE"));
        send(post("/api/admin/courses"), "a", ownerA, Map.of("title", "new")).andExpect(status().isConflict());
        mvc.perform(withA(get(base(courseA)), ownerA)).andExpect(status().isOk());
        assertThat(count("course_modules")).isEqualTo(1);
    }

    // ── Hỗ trợ ────────────────────────────────────────────────────────────────

    private static String base(UUID courseId) {
        return "/api/admin/courses/" + courseId;
    }

    private static String host(String centerSuffix) {
        return "center-" + centerSuffix + ".app.moovpark.com";
    }

    private MockHttpServletRequestBuilder withA(MockHttpServletRequestBuilder request, Cookie by) {
        return request.header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(by);
    }

    private MockHttpServletRequestBuilder withB(MockHttpServletRequestBuilder request, Cookie by) {
        return request.header("X-Forwarded-Host", host("b")).header("Origin", ORIGIN).cookie(by);
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String centerSuffix, Cookie by, Object body) throws Exception {
        return mvc.perform(request.header("X-Forwarded-Host", host(centerSuffix)).header("Origin", ORIGIN).cookie(by)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private UUID addModule(String suffix, Cookie by, UUID courseId, String title) throws Exception {
        JsonNode tree = body(send(post(base(courseId) + "/modules"), suffix, by, Map.of("title", title)).andExpect(status().isCreated()));
        JsonNode modules = tree.get("modules");
        return UUID.fromString(modules.get(modules.size() - 1).get("id").asText());
    }

    private UUID addLesson(String suffix, Cookie by, UUID courseId, UUID moduleId, String title, String kind) throws Exception {
        JsonNode tree = body(send(post(base(courseId) + "/modules/" + moduleId + "/lessons"), suffix, by, Map.of("title", title, "kind", kind))
                .andExpect(status().isCreated()));
        for (JsonNode module : tree.get("modules")) {
            if (module.get("id").asText().equals(moduleId.toString())) {
                JsonNode lessons = module.get("lessons");
                return UUID.fromString(lessons.get(lessons.size() - 1).get("id").asText());
            }
        }
        throw new AssertionError("module không có trong cây");
    }

    /** Một trang CONTENT tối thiểu: xuất bản đòi mỗi bài học có ít nhất một bài tập. */
    private void addActivity(String suffix, Cookie by, UUID courseId, UUID lessonId) throws Exception {
        send(post(base(courseId) + "/lessons/" + lessonId + "/activities"), suffix, by,
                Map.of("type", "CONTENT", "title", "Trang", "content", Map.of("blocks", List.of(Map.of("type", "TEXT", "markdown", "Xin chào")))))
                .andExpect(status().isCreated());
    }

    private UUID createCourse(String suffix, Cookie by, String title) throws Exception {
        return UUID.fromString(body(send(post("/api/admin/courses"), suffix, by, Map.of("title", title)).andExpect(status().isCreated())).get("id").asText());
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
        jdbc.update("UPDATE platform_settings SET value = '50' WHERE key = 'content.max_modules_per_course'");
        jdbc.update("UPDATE platform_settings SET value = '2000' WHERE key = 'content.max_lessons_per_course'");
        jdbc.update("UPDATE platform_settings SET value = '100' WHERE key = 'content.max_lessons_per_module'");
    }

    /** Chạy {@code task} ở {@code threads} thread thật, thả cùng lúc, để thử tranh chấp thật chứ không tuần tự. */
    private List<Integer> inParallel(int threads, java.util.concurrent.Callable<Integer> task) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<Integer>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            List<Integer> results = new ArrayList<>();
            for (Future<Integer> future : futures) {
                results.add(future.get());
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }
}
