package com.moovpark.moovapp.content.internal;

import com.moovpark.moovapp.content.CourseCatalog;
import com.moovpark.moovapp.content.PublishedCourses;
import com.moovpark.moovapp.testsupport.StaffFixtures;
import com.moovpark.moovapp.testsupport.TestDb;
import com.moovpark.moovapp.testsupport.QueryCounter;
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

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Moov admin gỡ nội dung vì khiếu nại (B10): gỡ khoá là xoá mềm và chặn phát mã/phát bài; gỡ media xoá file, dòng và
 * trả quota. Chạy qua endpoint thật với quyền MOOV_ADMIN.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ContentModerationIT {

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    CourseCatalog catalog;
    @Autowired
    PublishedCourses published;

    StaffFixtures fixtures;
    UUID ownerCenter;
    UUID customerCenter;
    UUID ownerStaff;
    UUID course;
    UUID version;
    UUID media;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        fixtures = new StaffFixtures(mvc, jdbc, encoder);
        ownerCenter = fixtures.createCenter("content-owner");
        customerCenter = fixtures.createCenter("content-customer");
        ownerStaff = fixtures.createStaff("owner-content@example.com", "NONE");
        fixtures.addMember(ownerCenter, ownerStaff, "OWNER", "ACTIVE");
        course = jdbc.queryForObject("""
                        INSERT INTO courses (center_id, title, created_by) VALUES (?, 'Khoá bị khiếu nại', ?) RETURNING id""",
                UUID.class, ownerCenter, ownerStaff);
        version = jdbc.queryForObject("""
                        INSERT INTO course_versions (center_id, course_id, version, snapshot, published_by)
                        VALUES (?, ?, 1, '{"title":"Khoá bị khiếu nại","description":null,"modules":[]}'::jsonb, ?)
                        RETURNING id""", UUID.class, ownerCenter, course, ownerStaff);
        jdbc.update("INSERT INTO center_courses (center_id, course_id, added_by) VALUES (?, ?, ?)",
                customerCenter, course, ownerStaff);
        media = insertMedia();
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
    }

    @Test
    void removingACourseStopsCodeIssuingAndStudentDeliveryButKeepsHistory() throws Exception {
        assertThat(catalog.findUsable(customerCenter, course)).isPresent();
        assertThat(published.outline(customerCenter, course)).isPresent();

        removeCourse().andExpect(status().isNoContent());

        assertThat(jdbc.queryForObject("SELECT removed_at IS NOT NULL FROM courses WHERE id = ?", Boolean.class, course)).isTrue();
        assertThat(jdbc.queryForObject("SELECT is_library FROM courses WHERE id = ?", Boolean.class, course)).isFalse();
        assertThat(jdbc.queryForObject("SELECT removed_at IS NOT NULL FROM center_courses WHERE course_id = ?", Boolean.class, course)).isTrue();
        assertThat(catalog.findUsable(customerCenter, course)).as("không phát mã mới").isEmpty();
        assertThat(published.outline(customerCenter, course)).as("học sinh không tải được nữa").isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'content.course_removal'", Long.class)).isEqualTo(1);

        // Gọi lặp vẫn 204, không ghi nhật ký lần hai và không đổi mốc gỡ.
        removeCourse().andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'content.course_removal'", Long.class)).isEqualTo(1);

        // Bản xuất bản và dòng khoá vẫn còn: báo cáo cũ, mã đã phát và lần thi đang dở không mất dữ liệu.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM course_versions WHERE id = ?", Long.class, version)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM courses WHERE id = ?", Long.class, course)).isEqualTo(1);
    }

    @Test
    void theMoovAdminListsACentersCoursesAndMediaIncludingRemovedCourses() throws Exception {
        UUID second = jdbc.queryForObject("""
                        INSERT INTO courses (center_id, title, created_by, is_library) VALUES (?, 'Khoá thứ hai', ?, true)
                        RETURNING id""", UUID.class, ownerCenter, ownerStaff);
        removeCourse().andExpect(status().isNoContent());
        StaffFixtures.Admin admin = fixtures.newAdmin();

        // Khoá đang có trước, khoá đã gỡ sau; centersUsing = số trung tâm còn dạy (bị ảnh hưởng nếu gỡ).
        mvc.perform(get("/api/moov-admin/content/courses").param("center", ownerCenter.toString()).cookie(admin.cookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.items[0].id").value(second.toString()))
                .andExpect(jsonPath("$.items[0].library").value(true))
                .andExpect(jsonPath("$.items[0].removedAt").doesNotExist())
                .andExpect(jsonPath("$.items[1].id").value(course.toString()))
                .andExpect(jsonPath("$.items[1].removedAt").isNotEmpty())
                .andExpect(jsonPath("$.items[1].centersUsing").value(0));
        mvc.perform(get("/api/moov-admin/content/courses").param("center", customerCenter.toString()).cookie(admin.cookie()))
                .andExpect(jsonPath("$.total").value(0));

        mvc.perform(get("/api/moov-admin/content/media").param("center", ownerCenter.toString()).cookie(admin.cookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].id").value(media.toString()))
                .andExpect(jsonPath("$.items[0].url").isNotEmpty());
        mvc.perform(get("/api/moov-admin/content/media").cookie(admin.cookie())).andExpect(status().isBadRequest());
    }

    @Test
    void theContentListsRunTheSameNumberOfQueriesHowEverManyItems() throws Exception {
        StaffFixtures.Admin admin = fixtures.newAdmin();
        String center = ownerCenter.toString();
        int fewCourses = QueryCounter.count(() -> mvc.perform(get("/api/moov-admin/content/courses").param("center", center)
                .cookie(admin.cookie())).andExpect(status().isOk()));
        int fewMedia = QueryCounter.count(() -> mvc.perform(get("/api/moov-admin/content/media").param("center", center)
                .cookie(admin.cookie())).andExpect(status().isOk()));

        for (int i = 0; i < 3; i++) {
            jdbc.update("INSERT INTO courses (center_id, title, created_by) VALUES (?, ?, ?)", ownerCenter, "Khoá " + i, ownerStaff);
            insertMedia();
        }
        int manyCourses = QueryCounter.count(() -> mvc.perform(get("/api/moov-admin/content/courses").param("center", center)
                .cookie(admin.cookie())).andExpect(jsonPath("$.items.length()").value(4)));
        int manyMedia = QueryCounter.count(() -> mvc.perform(get("/api/moov-admin/content/media").param("center", center)
                .cookie(admin.cookie())).andExpect(jsonPath("$.items.length()").value(4)));

        assertThat(fewCourses).as("bộ đếm câu SQL có chạy").isPositive();
        assertThat(manyCourses).isEqualTo(fewCourses);
        assertThat(manyMedia).isEqualTo(fewMedia);
    }

    @Test
    void removingAMediaDeletesItFromDraftAndPublishedReferencesAndReturnsQuota() throws Exception {
        attachMediaToDraft();

        removeMedia().andExpect(status().isNoContent());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM media_assets WHERE id = ?", Long.class, media)).isZero();
        assertThat(jdbc.queryForObject("SELECT used_bytes FROM media_usage WHERE center_id = ?", Long.class, ownerCenter)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activity_media WHERE media_id = ?", Long.class, media)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM course_version_media WHERE media_id = ?", Long.class, media)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'content.media_removal'", Long.class)).isEqualTo(1);
    }

    @Test
    void aRemovedCourseCannotSendItsAvailableCodesToParents() throws Exception {
        UUID batch = UUID.randomUUID();
        jdbc.update("""
                        INSERT INTO code_batches (id, center_id, course_id, request_id, quantity, duration_months, validity_from,
                                                  course_source, credit_per_code, created_by)
                        VALUES (?, ?, ?, ?, 1, 12, 'ACTIVATION', 'OWN', 1, ?)""",
                batch, ownerCenter, course, UUID.randomUUID(), ownerStaff);
        UUID codeId = jdbc.queryForObject("""
                        INSERT INTO activation_codes (id, center_id, batch_id, seq, code, status)
                        VALUES (gen_random_uuid(), ?, ?, 1, '23456789ABCDEFGH', 'AVAILABLE') RETURNING id""",
                UUID.class, ownerCenter, batch);
        removeCourse().andExpect(status().isNoContent());

        Cookie owner = fixtures.login("owner-content@example.com");
        mvc.perform(post("/api/admin/codes/" + codeId + "/send")
                        .header("X-Forwarded-Host", "content-owner.app.moovpark.com")
                        .header("Origin", StaffFixtures.ORIGIN)
                        .cookie(owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"parent@example.com\"}"))
                .andExpect(status().isConflict());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM email_outbox", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT sent_at FROM activation_codes WHERE id = ?", Object.class, codeId)).isNull();
    }

    @Test
    void mediaUsedOnlyByARemovedCourseCanBeDeletedByItsCenter() throws Exception {
        attachMediaToDraft();
        removeCourse().andExpect(status().isNoContent());

        Cookie owner = fixtures.login("owner-content@example.com");
        mvc.perform(delete("/api/admin/media/" + media)
                        .header("X-Forwarded-Host", "content-owner.app.moovpark.com")
                        .header("Origin", StaffFixtures.ORIGIN)
                        .cookie(owner))
                .andExpect(status().isNoContent());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM media_assets WHERE id = ?", Long.class, media)).isZero();
        assertThat(jdbc.queryForObject("SELECT used_bytes FROM media_usage WHERE center_id = ?", Long.class, ownerCenter)).isZero();
    }

    private void attachMediaToDraft() {
        UUID module = jdbc.queryForObject("""
                        INSERT INTO course_modules (center_id, course_id, title, position) VALUES (?, ?, 'Unit', 1) RETURNING id""",
                UUID.class, ownerCenter, course);
        UUID lesson = jdbc.queryForObject("""
                        INSERT INTO lessons (center_id, course_id, module_id, title, kind, position)
                        VALUES (?, ?, ?, 'Bài', 'STANDARD', 1) RETURNING id""", UUID.class, ownerCenter, course, module);
        UUID activity = jdbc.queryForObject("""
                        INSERT INTO activities (center_id, course_id, lesson_id, type, title, points, position, content)
                        VALUES (?, ?, ?, 'CONTENT', 'Ảnh', 1, 1, '{"blocks":[]}'::jsonb) RETURNING id""",
                UUID.class, ownerCenter, course, lesson);
        jdbc.update("INSERT INTO activity_media (activity_id, media_id) VALUES (?, ?)", activity, media);
        jdbc.update("INSERT INTO course_version_media (version_id, media_id) VALUES (?, ?)", version, media);
    }

    private org.springframework.test.web.servlet.ResultActions removeCourse() throws Exception {
        StaffFixtures.Admin admin = fixtures.newAdmin();
        return mvc.perform(post("/api/moov-admin/content/courses/" + course + "/remove")
                .header("Origin", StaffFixtures.ORIGIN)
                .cookie(admin.cookie())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Khiếu nại bản quyền\"}"));
    }

    private org.springframework.test.web.servlet.ResultActions removeMedia() throws Exception {
        StaffFixtures.Admin admin = fixtures.newAdmin();
        return mvc.perform(post("/api/moov-admin/content/media/" + media + "/remove")
                .header("Origin", StaffFixtures.ORIGIN)
                .cookie(admin.cookie())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Khiếu nại bản quyền\"}"));
    }

    private UUID insertMedia() {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                        INSERT INTO media_assets (id, center_id, kind, content_type, size_bytes, original_name, storage_key, created_by)
                        VALUES (?, ?, 'IMAGE', 'image/png', 1234, 'anh.png', ?, ?)""",
                id, ownerCenter, "centers/" + ownerCenter + "/media/" + id + ".png", ownerStaff);
        jdbc.update("""
                        INSERT INTO media_usage (center_id, used_bytes) VALUES (?, 1234)
                        ON CONFLICT (center_id) DO UPDATE SET used_bytes = media_usage.used_bytes + 1234""", ownerCenter);
        return id;
    }
}
