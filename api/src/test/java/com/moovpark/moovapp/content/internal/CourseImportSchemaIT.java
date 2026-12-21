package com.moovpark.moovapp.content.internal;

import com.moovpark.moovapp.testsupport.StaffFixtures;
import com.moovpark.moovapp.testsupport.TestDb;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Schema nền của nhập khoá do AI sinh (V142, lát I1): ràng buộc DB là hàng rào cuối, nên kiểm trực tiếp bằng SQL (chưa có code nào ghi vào các cột này).
 * Phần cô lập trung tâm: {@code course_imports} khoá theo (trung tâm, draft_id), nên hai trung tâm dùng cùng draft_id không đụng nhau.
 */
@SpringBootTest
class CourseImportSchemaIT {

    static final String SHA_A = "a".repeat(64);
    static final String SHA_B = "b".repeat(64);

    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;

    UUID staff;
    UUID centerA;
    UUID centerB;

    @BeforeEach
    void setUp() {
        TestDb.resetStaffAndCenters(jdbc);
        StaffFixtures fixtures = new StaffFixtures(null, jdbc, encoder);
        staff = fixtures.createStaff("import-schema@example.com", "NONE");
        centerA = fixtures.createCenter("import-a");
        centerB = fixtures.createCenter("import-b");
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
    }

    // ── course_imports ────────────────────────────────────────────────────────

    @Test
    void aDraftIdIsUniquePerCenterAndAnImportedCourseHasOneImport() {
        UUID courseA = course(centerA);
        UUID courseA2 = course(centerA);
        UUID courseB = course(centerB);
        jdbc.update("INSERT INTO course_imports (center_id, draft_id, course_id) VALUES (?, 'cb_7f3e:v1', ?)", centerA, courseA);
        // Cùng draft_id ở trung tâm khác là một lần nhập khác.
        jdbc.update("INSERT INTO course_imports (center_id, draft_id, course_id) VALUES (?, 'cb_7f3e:v1', ?)", centerB, courseB);
        // Cùng trung tâm, cùng draft_id: bị chặn (đây là chỗ chốt khi hai lần nhập chạy song song).
        assertThatThrownBy(() -> jdbc.update("INSERT INTO course_imports (center_id, draft_id, course_id) VALUES (?, 'cb_7f3e:v1', ?)", centerA, courseA2))
                .isInstanceOf(DataIntegrityViolationException.class);
        // Một khoá chỉ đến từ một lần nhập.
        assertThatThrownBy(() -> jdbc.update("INSERT INTO course_imports (center_id, draft_id, course_id) VALUES (?, 'cb_7f3e:v2', ?)", centerA, courseA))
                .isInstanceOf(DataIntegrityViolationException.class);
        // draft_id đúng mẫu: không rỗng, không khoảng trắng, tối đa 64 ký tự.
        // (Quá 64 ký tự do kiểu varchar(64) chặn trước, không phải CHECK nên không liệt kê ở đây.)
        for (String bad : new String[] {"", "có dấu", "a b", "a/b"}) {
            assertThatThrownBy(() -> jdbc.update("INSERT INTO course_imports (center_id, draft_id, course_id) VALUES (?, ?, ?)", centerA, bad, courseA2))
                    .as("draft_id %s", bad).isInstanceOf(DataIntegrityViolationException.class);
        }
    }

    @Test
    void deletingTheDraftCourseFreesTheDraftId() {
        UUID course = course(centerA);
        jdbc.update("INSERT INTO course_imports (center_id, draft_id, course_id) VALUES (?, 'cb_1:v1', ?)", centerA, course);
        // Đúng như CourseService.delete: xoá hẳn khoá nháp, dòng nhập biến mất theo (ON DELETE CASCADE) mà không phải sửa code xoá.
        jdbc.update("DELETE FROM courses WHERE id = ?", course);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM course_imports WHERE center_id = ?", Long.class, centerA)).isZero();
        jdbc.update("INSERT INTO course_imports (center_id, draft_id, course_id) VALUES (?, 'cb_1:v1', ?)", centerA, course(centerA));
    }

    // ── media_assets ──────────────────────────────────────────────────────────

    @Test
    void aiMediaIsKeyedBySha256PerCenterAndKeepsItsSpecAndLocale() {
        jdbc.update("""
                INSERT INTO media_assets (id, center_id, kind, content_type, size_bytes, original_name, storage_key, created_by, source, source_ref, render_spec, locale)
                VALUES (gen_random_uuid(), ?, 'IMAGE', 'image/png', 100, 'b01-1.1.png', ?, ?, 'AI', ?, CAST(? AS jsonb), 'vi')""",
                centerA, key(), staff, SHA_A, "{\"type\":\"blocks_dsl\",\"tool\":\"scratch3\",\"dsl\":{}}");
        // Nhập lại cùng file vào cùng trung tâm: ux_media_assets_source chặn bản trùng. Trung tâm khác thì được.
        assertThatThrownBy(() -> aiImage(centerA, SHA_A, null, null)).isInstanceOf(DataIntegrityViolationException.class);
        aiImage(centerB, SHA_A, null, null);
        aiImage(centerA, SHA_B, "{\"type\":\"stage_spec\"}", null);
        assertThat(jdbc.queryForObject("SELECT locale FROM media_assets WHERE center_id = ? AND source_ref = ?", String.class, centerA, SHA_A)).isEqualTo("vi");
    }

    @Test
    void theAiColumnsAreRejectedWhenTheyDoNotMakeSense() {
        // source_ref của nguồn AI phải là sha256 hex thường 64 ký tự.
        for (String ref : new String[] {"abc", SHA_A.toUpperCase(), "g".repeat(64), "a".repeat(65)}) {
            assertThatThrownBy(() -> aiImage(centerA, ref, null, null)).as("source_ref %s", ref).isInstanceOf(DataIntegrityViolationException.class);
        }
        // locale chỉ vi, en (khoá chỉ có hai ngôn ngữ), render_spec phải là object và không quá 64 KB.
        assertThatThrownBy(() -> aiImage(centerA, SHA_B, null, "th")).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> aiImage(centerA, SHA_B, "[1]", null)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> aiImage(centerA, SHA_B, "{\"x\":\"" + "y".repeat(70_000) + "\"}", null)).isInstanceOf(DataIntegrityViolationException.class);
        // Ảnh tự tải lên không có render_spec hay locale.
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO media_assets (id, center_id, kind, content_type, size_bytes, original_name, storage_key, created_by, render_spec)
                VALUES (gen_random_uuid(), ?, 'IMAGE', 'image/png', 100, 'x.png', ?, ?, '{}'::jsonb)""", centerA, key(), staff)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO media_assets (id, center_id, kind, content_type, size_bytes, original_name, storage_key, created_by, locale)
                VALUES (gen_random_uuid(), ?, 'IMAGE', 'image/png', 100, 'x.png', ?, ?, 'vi')""", centerA, key(), staff)).isInstanceOf(DataIntegrityViolationException.class);
        // Các nguồn cũ vẫn như trước (TTS vẫn nhận): chỉ 'AI' bị đòi sha256.
        jdbc.update("""
                INSERT INTO media_assets (id, center_id, kind, content_type, size_bytes, original_name, storage_key, created_by, source, source_ref)
                VALUES (gen_random_uuid(), ?, 'AUDIO', 'audio/mpeg', 100, 'tts.mp3', ?, ?, 'TTS', 'vi:abc')""", centerA, key(), staff);
    }

    // ── lessons.teacher_note, activities.meta ─────────────────────────────────

    @Test
    void teacherNoteAndMetaAreBoundedAndOptional() {
        UUID course = course(centerA);
        UUID module = UUID.randomUUID();
        jdbc.update("INSERT INTO course_modules (id, center_id, course_id, title, position) VALUES (?, ?, ?, 'Chặng 1', 1)", module, centerA, course);
        UUID lesson = UUID.randomUUID();
        jdbc.update("INSERT INTO lessons (id, center_id, course_id, module_id, title, position, teacher_note) VALUES (?, ?, ?, ?, 'B01', 1, ?)",
                lesson, centerA, course, module, "Lỗi hay gặp: khối thả gần nhưng không dính.");
        assertThat(jdbc.queryForObject("SELECT teacher_note FROM lessons WHERE id = ?", String.class, lesson)).startsWith("Lỗi hay gặp");
        // Ghi chú rỗng hay toàn khoảng trắng không có nghĩa (dùng NULL); quá 8000 ký tự bị chặn.
        for (String bad : new String[] {"", "   ", "\n", " \t\r\n ", "x".repeat(8001)}) {
            assertThatThrownBy(() -> jdbc.update("UPDATE lessons SET teacher_note = ? WHERE id = ?", bad, lesson)).isInstanceOf(DataIntegrityViolationException.class);
        }
        jdbc.update("UPDATE lessons SET teacher_note = ? WHERE id = ?", "x".repeat(8000), lesson);

        jdbc.update("INSERT INTO activities (center_id, course_id, lesson_id, type, title, points, position, content, meta) VALUES (?, ?, ?, 'CONTENT', 'Bài', 0, 1, '{}'::jsonb, CAST(? AS jsonb))",
                centerA, course, lesson, "{\"code\":\"B01-1\",\"teachesAt\":\"B03\",\"spare\":true}");
        UUID activity = jdbc.queryForObject("SELECT id FROM activities WHERE lesson_id = ?", UUID.class, lesson);
        for (String bad : new String[] {"[]", "\"s\"", "{\"x\":\"" + "y".repeat(9000) + "\"}"}) {
            assertThatThrownBy(() -> jdbc.update("UPDATE activities SET meta = CAST(? AS jsonb) WHERE id = ?", bad, activity)).isInstanceOf(DataIntegrityViolationException.class);
        }
        // Cột mới không bắt buộc: bài và bài học cũ (và code Studio hiện tại) vẫn tạo được không có chúng.
        jdbc.update("INSERT INTO lessons (center_id, course_id, module_id, title, position) VALUES (?, ?, ?, 'B02', 2)", centerA, course, module);
    }

    private UUID course(UUID center) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO courses (id, center_id, title, created_by) VALUES (?, ?, 'Khoá AI', ?)", id, center, staff);
        return id;
    }

    private void aiImage(UUID center, String ref, String spec, String locale) {
        jdbc.update("""
                INSERT INTO media_assets (id, center_id, kind, content_type, size_bytes, original_name, storage_key, created_by, source, source_ref, render_spec, locale)
                VALUES (gen_random_uuid(), ?, 'IMAGE', 'image/png', 100, 'x.png', ?, ?, 'AI', ?, CAST(? AS jsonb), ?)""", center, key(), staff, ref, spec, locale);
    }

    private static String key() {
        return "test/" + UUID.randomUUID();
    }
}
