package com.moovpark.moovapp.content.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.testsupport.Sb3Fixtures;
import com.moovpark.moovapp.testsupport.StaffFixtures;
import com.moovpark.moovapp.testsupport.TestDb;
import com.moovpark.moovapp.testsupport.TestImages;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Kéo media từ ai-service khi nhập khoá (lát I3), với ai-service giả: kéo đúng file theo job id và sha256, kiểm sha256 và độ dài, loại file, xung đột locale hay render_spec, lỗi vĩnh viễn và lỗi tạm,
 * gọi lại tiếp tục từ chỗ dừng (không kéo lại file đã có), và không để lại khoá khi có lỗi.
 */
@SpringBootTest
class CourseImportMediaIT {

    static final ObjectMapper JSON = new ObjectMapper();

    @Autowired
    CourseImportService service;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @MockitoBean
    AiMediaSource ai;

    UUID staff;
    UUID centerA;
    byte[] png;
    byte[] sb3;

    @BeforeEach
    void setUp() {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("DELETE FROM rate_limits");
        StaffFixtures fixtures = new StaffFixtures(null, jdbc, encoder);
        staff = fixtures.createStaff("import-media@example.com", "NONE");
        centerA = fixtures.createCenter("media-a");
        png = TestImages.png(8, 8);
        sb3 = Sb3Fixtures.project(List.of("Sprite1"), Map.of("motion_movesteps", 1));
        reset(ai);
        when(ai.available()).thenReturn(true);
        when(ai.fetch(anyString(), eq(sha(png)), anyLong())).thenReturn(png);
        when(ai.fetch(anyString(), eq(sha(sb3)), anyLong())).thenReturn(sb3);
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
    }

    @Test
    void importPullsMissingMediaByJobIdAndSha256ThenBuildsTheCourse() throws Exception {
        CourseImportService.Imported done = service.importCourse(centerA, staff, draft("cb_9:v3"));

        assertThat(done.created()).isTrue();
        ArgumentCaptor<String> job = ArgumentCaptor.forClass(String.class);
        verify(ai).fetch(job.capture(), eq(sha(png)), anyLong());
        assertThat(job.getValue()).as("job id là phần trước :v<n> của draftId").isEqualTo("cb_9");
        Map<String, Object> image = jdbc.queryForMap("SELECT source, source_ref, locale, render_spec->>'type' AS spec, kind FROM media_assets WHERE center_id = ? AND source_ref = ?", centerA, sha(png));
        assertThat(image).containsEntry("source", "AI").containsEntry("locale", "vi").containsEntry("spec", "blocks_dsl").containsEntry("kind", "IMAGE");
        Map<String, Object> project = jdbc.queryForMap("SELECT locale, render_spec->>'type' AS spec, kind FROM media_assets WHERE center_id = ? AND source_ref = ?", centerA, sha(sb3));
        assertThat(project.get("locale")).isNull();
        assertThat(project).containsEntry("spec", "stage_spec").containsEntry("kind", "PROJECT");
        // Khoá dùng đúng các dòng vừa kéo.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activity_media am JOIN activities a ON a.id = am.activity_id JOIN media_assets m ON m.id = am.media_id WHERE a.course_id = ? AND m.source = 'AI'",
                Integer.class, done.courseId())).isEqualTo(2);
    }

    @Test
    void importingAnotherDraftWithTheSameFilesDoesNotPullThemAgain() throws Exception {
        service.importCourse(centerA, staff, draft("cb_9:v1"));
        service.importCourse(centerA, staff, draft("cb_9:v2"));

        verify(ai, times(1)).fetch(anyString(), eq(sha(png)), anyLong());
        verify(ai, times(1)).fetch(anyString(), eq(sha(sb3)), anyLong());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM media_assets WHERE center_id = ? AND source = 'AI'", Integer.class, centerA)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM courses WHERE center_id = ?", Integer.class, centerA)).isEqualTo(2);
    }

    @Test
    void aFileWhoseShaOrLengthDoesNotMatchIsReportedAtItsMediaIndexAndNothingIsCreated() throws Exception {
        when(ai.fetch(anyString(), eq(sha(png)), anyLong())).thenReturn(TestImages.png(9, 9));

        assertThat(errorsOf(() -> service.importCourse(centerA, staff, draft("cb_9:v1")))).anyMatch(e -> e.equals("media[0] MEDIA_SHA_MISMATCH"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM courses WHERE center_id = ?", Integer.class, centerA)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM media_assets WHERE center_id = ? AND source_ref = ?", Integer.class, centerA, sha(png))).isZero();

        ObjectNode wrongLength = draft("cb_9:v1");
        ((ObjectNode) wrongLength.at("/media/0")).put("bytes", png.length + 5);
        assertThat(errorsOf(() -> service.importCourse(centerA, staff, wrongLength))).anyMatch(e -> e.equals("media[0] MEDIA_BYTES_MISMATCH"));
    }

    @Test
    void aFileThatIsNotTheDeclaredKindIsRejected() throws Exception {
        // Khai là ảnh nhưng file là dự án .sb3 (sha256 đúng): loại nhận từ nội dung không phải ảnh. Hai mục đổi chỗ file cho nhau để sha256 không trùng.
        ObjectNode d = draft("cb_9:v1");
        ((ObjectNode) d.at("/media/0")).put("sha256", sha(sb3)).put("bytes", sb3.length);
        ((ObjectNode) d.at("/media/1")).put("sha256", sha(png)).put("bytes", png.length);
        assertThat(errorsOf(() -> service.importCourse(centerA, staff, d))).anyMatch(e -> e.startsWith("media[0] MEDIA_UNSUPPORTED"));
    }

    @Test
    void aFileAiServiceNoLongerHasIsAPermanentErrorAtItsMediaIndex() throws Exception {
        when(ai.fetch(anyString(), eq(sha(png)), anyLong())).thenThrow(new AiMediaSource.Gone("hết hạn"));

        assertThat(errorsOf(() -> service.importCourse(centerA, staff, draft("cb_9:v1")))).anyMatch(e -> e.equals("media[0] MEDIA_GONE"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM courses WHERE center_id = ?", Integer.class, centerA)).isZero();
    }

    @Test
    void aTransientFailureAsksToRetryAndTheRetryOnlyPullsWhatIsLeft() throws Exception {
        when(ai.fetch(anyString(), eq(sha(png)), anyLong())).thenThrow(new AiMediaSource.Transient("mạng", null)).thenReturn(png);

        assertThatThrownBy(() -> service.importCourse(centerA, staff, draft("cb_9:v1"))).isInstanceOf(ApiException.class)
                .satisfies(e -> {
                    assertThat(((ApiException) e).code()).isEqualTo("MEDIA_PULL_INCOMPLETE");
                    assertThat(((ApiException) e).status().value()).isEqualTo(503);
                });
        assertThat(jdbc.queryForObject("SELECT count(*) FROM courses WHERE center_id = ?", Integer.class, centerA)).isZero();
        // Dự án đã kéo được lần đầu và được giữ lại.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM media_assets WHERE center_id = ? AND source_ref = ?", Integer.class, centerA, sha(sb3))).isEqualTo(1);

        CourseImportService.Imported done = service.importCourse(centerA, staff, draft("cb_9:v1"));
        assertThat(done.created()).isTrue();
        verify(ai, times(1)).fetch(anyString(), eq(sha(sb3)), anyLong());
    }

    @Test
    void aRowWithTheSameShaButAnotherLocaleOrSpecIsAConflictAtItsMediaIndex() throws Exception {
        UUID other = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO media_assets (id, center_id, kind, content_type, size_bytes, original_name, storage_key, source, source_ref, locale, render_spec, created_by)
                VALUES (?, ?, 'IMAGE', 'image/png', 10, 'x', ?, 'AI', ?, 'en', '{"type":"blocks_dsl"}', ?)""", other, centerA, "k-" + other, sha(png), staff);

        assertThat(errorsOf(() -> service.importCourse(centerA, staff, draft("cb_9:v1")))).anyMatch(e -> e.equals("media[0] MEDIA_CONFLICT"));
        assertThatThrownBy(() -> service.dryRun(centerA, draft("cb_9:v1"))).isInstanceOf(ApiException.class);
        verify(ai, never()).fetch(anyString(), eq(sha(png)), anyLong());

        // Cùng locale nhưng render_spec khác.
        jdbc.update("UPDATE media_assets SET locale = 'vi', render_spec = '{\"type\":\"other\"}' WHERE id = ?", other);
        assertThat(errorsOf(() -> service.importCourse(centerA, staff, draft("cb_9:v1")))).anyMatch(e -> e.equals("media[0] MEDIA_CONFLICT"));

        // Khớp hẳn (spec so theo giá trị jsonb, không theo chuỗi): nhập được và không kéo lại.
        jdbc.update("UPDATE media_assets SET render_spec = '{ \"type\" : \"blocks_dsl\" }' WHERE id = ?", other);
        assertThat(service.importCourse(centerA, staff, draft("cb_9:v1")).created()).isTrue();
        verify(ai, never()).fetch(anyString(), eq(sha(png)), anyLong());
    }

    @Test
    void withoutAConfiguredAiServiceMissingMediaStillStopsTheImportWithTheList() throws Exception {
        when(ai.available()).thenReturn(false);

        assertThatThrownBy(() -> service.importCourse(centerA, staff, draft("cb_9:v1"))).isInstanceOf(ApiException.class)
                .satisfies(e -> assertThat(((ApiException) e).code()).isEqualTo("MEDIA_NOT_READY"));
        CourseImportService.DryRun dry = service.dryRun(centerA, draft("cb_9:v1"));
        assertThat(dry.mediaMissing()).hasSize(2);
        assertThat(dry.canPull()).isFalse();
        verify(ai, never()).fetch(anyString(), anyString(), anyLong());
    }

    @Test
    void fetchDraftAsksAiServiceForTheJobAndVersionAndChecksTheDraftId() throws Exception {
        when(ai.fetchDraft(eq("cb_9"), eq(2), anyLong())).thenReturn(forCenter(draft("cb_9:v2")).toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));

        JsonNode body = service.fetchDraft(centerA, "cb_9:v2");

        assertThat(body.get("draftId").asText()).isEqualTo("cb_9:v2");
        assertThat(service.importCourse(centerA, staff, body).created()).isTrue();
    }

    @Test
    void fetchDraftRejectsADraftThatCarriesAnotherId_OrIsMissing_OrAiServiceIsDown() throws Exception {
        when(ai.fetchDraft(eq("cb_9"), eq(1), anyLong())).thenReturn(forCenter(draft("cb_9:v7")).toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertThatThrownBy(() -> service.fetchDraft(centerA, "cb_9:v1")).isInstanceOf(ApiException.class).satisfies(e -> assertThat(((ApiException) e).code()).isEqualTo("DRAFT_INVALID"));

        when(ai.fetchDraft(eq("cb_8"), eq(1), anyLong())).thenThrow(new AiMediaSource.Gone("không có"));
        assertThatThrownBy(() -> service.fetchDraft(centerA, "cb_8:v1")).isInstanceOf(ApiException.class).satisfies(e -> assertThat(((ApiException) e).code()).isEqualTo("DRAFT_NOT_FOUND"));

        when(ai.fetchDraft(eq("cb_7"), eq(1), anyLong())).thenThrow(new AiMediaSource.Transient("mạng", null));
        assertThatThrownBy(() -> service.fetchDraft(centerA, "cb_7:v1")).isInstanceOf(ApiException.class).satisfies(e -> assertThat(((ApiException) e).code()).isEqualTo("AI_UNAVAILABLE"));

        assertThatThrownBy(() -> service.fetchDraft(centerA, "bad id!")).isInstanceOf(ApiException.class).satisfies(e -> assertThat(((ApiException) e).code()).isEqualTo("DRAFT_INVALID"));
        // "." và ".." sẽ đổi địa chỉ khi đi vào đường dẫn tới ai-service: bị chặn trước khi gọi.
        assertThatThrownBy(() -> service.fetchDraft(centerA, "..")).isInstanceOf(ApiException.class).satisfies(e -> assertThat(((ApiException) e).code()).isEqualTo("DRAFT_INVALID"));
        assertThatThrownBy(() -> service.fetchDraft(centerA, "a.b:v1")).isInstanceOf(ApiException.class);
        verify(ai, never()).fetchDraft(eq(".."), org.mockito.ArgumentMatchers.any(), anyLong());
        when(ai.available()).thenReturn(false);
        assertThatThrownBy(() -> service.fetchDraft(centerA, "cb_9:v1")).isInstanceOf(ApiException.class).satisfies(e -> assertThat(((ApiException) e).code()).isEqualTo("AI_NOT_CONFIGURED"));
    }

    // ── Dựng dữ liệu ─────────────────────────────────────────────────────────

    /** Bản nháp mẫu với media thật (sha256 và độ dài khớp file giả). */
    private ObjectNode draft(String draftId) throws Exception {
        ObjectNode d = (ObjectNode) JSON.readTree(ImportValidatorIT.VALID);
        d.put("draftId", draftId);
        ((ObjectNode) d.at("/media/0")).put("sha256", sha(png)).put("bytes", png.length);
        ((ObjectNode) d.at("/media/1")).put("sha256", sha(sb3)).put("bytes", sb3.length);
        return d;
    }

    private ObjectNode forCenter(ObjectNode d) {
        return d.put("targetCenterId", centerA.toString());
    }

    /** Chạy, mong lỗi {@code DRAFT_INVALID}, trả "<path> <code>" của từng lỗi. */
    private List<String> errorsOf(org.junit.jupiter.api.function.Executable run) {
        ApiException e = (ApiException) assertThatThrownBy(run::execute).isInstanceOf(ApiException.class).actual();
        assertThat(e.code()).isEqualTo("DRAFT_INVALID");
        JsonNode errors = JSON.valueToTree(e.details()).get("errors");
        List<String> out = new java.util.ArrayList<>();
        errors.forEach(x -> out.add(x.get("path").asText() + " " + x.get("code").asText()));
        return out;
    }

    private static String sha(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
