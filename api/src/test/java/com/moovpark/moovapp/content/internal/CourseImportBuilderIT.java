package com.moovpark.moovapp.content.internal;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.content.CourseImports;
import com.moovpark.moovapp.content.StudioDrafts;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.testsupport.StaffFixtures;
import com.moovpark.moovapp.testsupport.TestDb;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Đường dựng khoá nhập (lát I4): bản nháp hợp lệ của {@link ImportValidatorIT#VALID} dựng ra đúng cây, đề, luật, thẻ bốc, dự án tốt nghiệp, ghi chú giáo viên và meta; id media tạm thành UUID
 * thật theo ngôn ngữ khoá; lỗi ở bất kỳ bước nào (kể cả bước kiểm luật xuất bản ở cuối) không để lại khoá nào.
 */
@SpringBootTest
class CourseImportBuilderIT {

    static final ObjectMapper JSON = new ObjectMapper();

    @Autowired
    ImportValidator validator;
    @Autowired
    CourseImportBuilder builder;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;

    UUID staff;
    UUID centerA;
    UUID centerB;
    UUID imageVi;
    UUID imageEn;
    UUID project;

    @BeforeEach
    void setUp() {
        TestDb.resetStaffAndCenters(jdbc);
        StaffFixtures fixtures = new StaffFixtures(null, jdbc, encoder);
        staff = fixtures.createStaff("import-builder@example.com", "NONE");
        centerA = fixtures.createCenter("builder-a");
        centerB = fixtures.createCenter("builder-b");
        imageVi = media(centerA, "IMAGE", "image/png");
        imageEn = media(centerA, "IMAGE", "image/png");
        project = media(centerA, "PROJECT", "application/x.scratch.sb3");
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
    }

    @Test
    void aValidDraftBuildsTheWholeCourseInOneTransaction() throws Exception {
        UUID courseId = builder.build(centerA, staff, draft(ImportValidatorIT.VALID), rows());

        assertThat(count("course_modules", courseId)).isEqualTo(2);
        assertThat(count("lessons", courseId)).isEqualTo(5);
        assertThat(count("activities", courseId)).isEqualTo(10);
        assertThat(jdbc.queryForObject("SELECT subject || '/' || teaching_language || '/' || title FROM courses WHERE id = ?", String.class, courseId)).isEqualTo("CODING/vi/Scratch 3.0");

        // Ghi chú giáo viên và meta được lưu; meta KHÔNG nằm trong nội dung bài.
        assertThat(jdbc.queryForObject("SELECT teacher_note FROM lessons WHERE course_id = ? AND title = 'B01'", String.class, courseId)).startsWith("Lỗi hay gặp");
        assertThat(jdbc.queryForObject("SELECT meta->>'code' FROM activities WHERE course_id = ? AND title = 'Phần 1'", String.class, courseId)).isEqualTo("B01");
        assertThat(jdbc.queryForObject("SELECT content::text FROM activities WHERE course_id = ? AND title = 'Phần 1'", String.class, courseId)).doesNotContain("code").doesNotContain("frame:");

        // Id media tạm thành UUID thật, chọn bản cùng ngôn ngữ của khoá (vi), không phải bản en.
        assertThat(jdbc.queryForObject("SELECT content::text FROM activities WHERE course_id = ? AND title = 'Phần 1'", String.class, courseId)).contains(imageVi.toString()).doesNotContain(imageEn.toString());
        assertThat(jdbc.queryForObject("SELECT content::text FROM activities WHERE course_id = ? AND title = 'Dự án' ", String.class, courseId)).contains(project.toString());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activity_media am JOIN activities a ON a.id = am.activity_id WHERE a.course_id = ?", Integer.class, courseId)).isEqualTo(2);

        // CHECKPOINT: vai trò, luật, luật bốc theo thẻ (thẻ gắn với id bài tập thật).
        assertThat(jdbc.queryForObject("SELECT exam_role FROM lessons WHERE course_id = ? AND title = 'Thử thách chặng 1'", String.class, courseId)).isEqualTo("CHECKPOINT");
        assertThat(jdbc.queryForObject("SELECT exam_draw->'rules'->0->>'tag' FROM lessons WHERE course_id = ? AND title = 'Thử thách chặng 1'", String.class, courseId)).isEqualTo("cp1");
        assertThat(jdbc.queryForObject("SELECT (SELECT count(*) FROM jsonb_object_keys(exam_draw->'tags')) FROM lessons WHERE course_id = ? AND title = 'Thử thách chặng 1'", Integer.class, courseId)).isEqualTo(2);

        // CERT: hai phần có giờ (giờ cả đề là tổng), luật đầy đủ kể cả requiresMock và minLessonsDone, bài dự án đã vào được đề.
        Map<String, Object> cert = jdbc.queryForMap("SELECT exam_role, time_limit_minutes, exam_rules->>'requiresMock' AS mock, exam_rules->>'minLessonsDone' AS min, section_minutes->0->>'name' AS first FROM lessons WHERE course_id = ? AND title = 'Thi chứng chỉ'", courseId);
        assertThat(cert).containsEntry("exam_role", "CERT").containsEntry("time_limit_minutes", 75).containsEntry("mock", "true").containsEntry("min", "2").containsEntry("first", "Phần A");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activities WHERE course_id = ? AND type = 'BLOCK_STAGE' AND section = 'Phần B'", Integer.class, courseId)).isEqualTo(2);

        // Dự án tốt nghiệp và vai trò thi thử.
        assertThat(jdbc.queryForObject("SELECT capstone FROM lessons WHERE course_id = ? AND title = 'Dự án tốt nghiệp'", Boolean.class, courseId)).isTrue();
        assertThat(jdbc.queryForObject("SELECT exam_role FROM lessons WHERE course_id = ? AND title = 'Thi thử'", String.class, courseId)).isEqualTo("MOCK");
        // Thứ tự hiển thị theo bản nháp.
        assertThat(jdbc.queryForList("SELECT title FROM lessons WHERE course_id = ? ORDER BY (SELECT position FROM course_modules m WHERE m.id = module_id), position", String.class, courseId))
                .containsExactly("B01", "Thử thách chặng 1", "Thi thử", "Thi chứng chỉ", "Dự án tốt nghiệp");
    }

    @Test
    void anImageWithoutALocaleServesEveryLanguage() throws Exception {
        UUID shared = media(centerA, "IMAGE", "image/png");
        UUID courseId = builder.build(centerA, staff, draft(ImportValidatorIT.VALID), Map.of("img1", Map.of("", shared), "start1", Map.of("", project)));

        assertThat(jdbc.queryForObject("SELECT content::text FROM activities WHERE course_id = ? AND title = 'Phần 1'", String.class, courseId)).contains(shared.toString());
    }

    @Test
    void aMissingMediaRowFailsAndLeavesNoCourse() throws Exception {
        assertThatThrownBy(() -> builder.build(centerA, staff, draft(ImportValidatorIT.VALID), Map.of("img1", Map.of("en", imageEn), "start1", Map.of("", project))))
                .isInstanceOf(ApiException.class).extracting(e -> ((ApiException) e).code()).isEqualTo("MEDIA_NOT_IMPORTED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM courses WHERE center_id = ?", Integer.class, centerA)).isZero();
    }

    @Test
    void mediaOfAnotherCenterCannotBeUsed() throws Exception {
        UUID foreign = media(centerB, "IMAGE", "image/png");
        assertThatThrownBy(() -> builder.build(centerA, staff, draft(ImportValidatorIT.VALID), Map.of("img1", Map.of("vi", foreign), "start1", Map.of("", project))))
                .isInstanceOf(ApiException.class).extracting(e -> ((ApiException) e).code()).isEqualTo("ACTIVITY_INVALID");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM courses WHERE center_id = ?", Integer.class, centerA)).isZero();
    }

    @Test
    void thePublishRulesRunAtTheEndSoAMismatchShowsAtImportTime() throws Exception {
        // Qua được từng bước tạo, nhưng đề CERT có giờ theo phần mà một câu không thuộc phần nào: chỉ luật xuất bản bắt được.
        CourseImports.Draft broken = withLesson(1, 1, l -> {
            List<CourseImports.ActivityImport> acts = new java.util.ArrayList<>(l.activities());
            StudioDrafts.ActivityDraft first = acts.get(0).activity();
            acts.set(0, new CourseImports.ActivityImport(new StudioDrafts.ActivityDraft(first.type(), first.title(), first.points(), null, first.hintEnabled(), first.content()), acts.get(0).tag(), null));
            return new CourseImports.LessonImport(l.title(), l.kind(), l.timeLimitMinutes(), l.plan(), l.examRole(), l.capstone(), l.teacherNote(), l.exam(), acts);
        });

        assertThatThrownBy(() -> builder.build(centerA, staff, broken, rows())).isInstanceOf(ApiException.class).extracting(e -> ((ApiException) e).code()).isEqualTo("EXAM_CONFIG_MISMATCH");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM courses WHERE center_id = ?", Integer.class, centerA)).isZero();
    }

    @Test
    void aProjectActivityInANonCertExamIsRejectedByTheStudioRulesAndLeavesNothing() throws Exception {
        CourseImports.Draft broken = withLesson(1, 1, l -> new CourseImports.LessonImport(l.title(), l.kind(), l.timeLimitMinutes(), l.plan(), "MOCK", l.capstone(), l.teacherNote(), l.exam(), l.activities()));

        assertThatThrownBy(() -> builder.build(centerA, staff, broken, rows())).isInstanceOf(ApiException.class).extracting(e -> ((ApiException) e).code()).isEqualTo("ACTIVITY_INVALID");
        assertThatThrownBy(() -> builder.build(centerA, staff, broken, rows())).hasMessageContaining("Chương \"Chặng 5\"").hasMessageContaining("bài học \"Thi chứng chỉ\"");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM courses WHERE center_id = ?", Integer.class, centerA)).isZero();
    }

    // ── Dựng dữ liệu ─────────────────────────────────────────────────────────

    private CourseImports.Draft draft(String json) throws Exception {
        CourseImports.Validation v = validator.validate(centerA, JSON.readTree(json), true);
        assertThat(v.errors()).isEmpty();
        return v.draft();
    }

    /** Bản nháp hợp lệ với MỘT bài học bị sửa (để dựng các ca hỏng mà bộ kiểm bản nháp đã chặn từ trước). */
    private CourseImports.Draft withLesson(int module, int lesson, java.util.function.UnaryOperator<CourseImports.LessonImport> change) throws Exception {
        CourseImports.Draft d = draft(ImportValidatorIT.VALID);
        List<CourseImports.ModuleImport> modules = new java.util.ArrayList<>(d.modules());
        List<CourseImports.LessonImport> lessons = new java.util.ArrayList<>(modules.get(module).lessons());
        lessons.set(lesson, change.apply(lessons.get(lesson)));
        modules.set(module, new CourseImports.ModuleImport(modules.get(module).title(), lessons));
        return new CourseImports.Draft(d.draftId(), d.title(), d.description(), d.teachingLanguage(), d.subject(), d.levels(), d.world(), modules, d.media(), d.strings());
    }

    private Map<String, Map<String, UUID>> rows() {
        return Map.of("img1", Map.of("vi", imageVi, "en", imageEn), "start1", Map.of("", project));
    }

    private int count(String table, UUID courseId) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table + " WHERE course_id = ?", Integer.class, courseId);
    }

    private UUID media(UUID center, String kind, String contentType) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO media_assets (id, center_id, kind, content_type, size_bytes, original_name, storage_key, created_by)
                VALUES (?, ?, ?, ?, 10, 'x', ?, ?)""", id, center, kind, contentType, "k-" + id, staff);
        return id;
    }
}
