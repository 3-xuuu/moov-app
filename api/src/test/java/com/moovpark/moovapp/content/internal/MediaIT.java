package com.moovpark.moovapp.content.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.testsupport.StaffFixtures;
import com.moovpark.moovapp.testsupport.TestImages;
import com.moovpark.moovapp.testsupport.TestDb;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import com.moovpark.moovapp.storage.FileStorage;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Thư viện media (plan mục 4.8): nhận diện loại theo nội dung chứ không theo MIME client gửi, trần từng loại, quota
 * giữ chỗ nguyên tử, URL ký, trung tâm A không đụng được B, trung tâm bị khoá không upload được.
 */
@SpringBootTest
@AutoConfigureMockMvc
class MediaIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    // PNG hợp lệ tối thiểu (có khối kích thước 8×8): api đọc kích thước ảnh từ phần đầu file khi upload.
    private static final byte[] PNG_HEAD = com.moovpark.moovapp.testsupport.TestImages.png(8, 8);
    private static final byte[] MP3_HEAD = {'I', 'D', '3', 4, 0, 0, 0, 0, 0, 0};
    // Cùng nơi LocalFileStorage ghi file riêng tư trong test: <local-dir>-private (application.properties của test).
    private static final Path PRIVATE_ROOT = Path.of(System.getProperty("java.io.tmpdir"), "moovapp-test-files-private");

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    // Bản thật của LocalFileStorage, bọc để chen việc vào GIỮA lúc ghi file và lúc ghi dòng (test race có kiểm soát).
    @MockitoSpyBean
    FileStorage storage;
    @MockitoSpyBean
    MediaStore store;
    @Autowired
    MediaFileJanitor janitor;
    final ObjectMapper json = new ObjectMapper();

    UUID centerA;
    UUID centerB;
    Cookie ownerA;
    Cookie teacherA;
    Cookie ownerB;
    Cookie stranger;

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
        stranger = member(fixtures, centerB, "stranger@example.com", "TEACHER");
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        resetSettings();
    }

    // ── Kích thước ảnh ────────────────────────────────────────────────────────

    /** Ảnh khai kích thước khổng lồ nhưng nén nhỏ làm trình duyệt của học sinh hết RAM khi hiện bài (rà soát bảo mật 16/11). */
    @Test
    void anImageWithTooManyPixelsIsRefusedBeforeAnythingIsStored() throws Exception {
        for (byte[] head : new byte[][] {TestImages.png(60_000, 60_000), TestImages.jpeg(30_000, 30_000), TestImages.webpLossless(16_000, 16_000), TestImages.webpExtended(40_000, 40_000)}) {
            upload("a", teacherA, "bomb.img", "image/png", file(head, 400)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("MEDIA_DIMENSIONS_TOO_LARGE"));
        }

        assertThat(count("media_assets")).isZero();
        assertThat(usedBytes(centerA)).isZero();
        assertThat(storedFiles(centerA)).isEmpty();
    }

    @Test
    void theLimitIsTheSettingAndExactlyAtItIsAllowed() throws Exception {
        upload("a", teacherA, "edge.png", "image/png", file(TestImages.png(4000, 4000), 400)).andExpect(status().isCreated());
        upload("a", teacherA, "over.png", "image/png", file(TestImages.png(4001, 4000), 400)).andExpect(status().isBadRequest());

        jdbc.update("UPDATE platform_settings SET value = '1000000' WHERE key = 'media.max_image_pixels'");
        upload("a", teacherA, "small.png", "image/png", file(TestImages.png(1000, 1000), 400)).andExpect(status().isCreated());
        upload("a", teacherA, "bigger.png", "image/png", file(TestImages.png(1001, 1000), 400)).andExpect(status().isBadRequest());
    }

    @Test
    void anImageWhoseSizeCannotBeReadIsRefused() throws Exception {
        upload("a", teacherA, "no-size.png", "image/png", file(new byte[] {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A}, 200))
                .andExpect(status().isUnsupportedMediaType()).andExpect(jsonPath("$.code").value("MEDIA_DIMENSIONS_UNREADABLE"));
        upload("a", teacherA, "no-sof.jpg", "image/jpeg", file(new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xDA, 0, 2}, 200))
                .andExpect(status().isUnsupportedMediaType());

        assertThat(count("media_assets")).isZero();
    }

    @Test
    void jpegAndWebpAreAcceptedWithTheirRealSize() throws Exception {
        upload("a", teacherA, "p.jpg", "image/jpeg", file(TestImages.jpeg(1920, 1080), 400)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.contentType").value("image/jpeg"));
        upload("a", teacherA, "p.webp", "image/webp", file(TestImages.webpLossy(1024, 768), 400)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.contentType").value("image/webp"));
    }

    // ── Upload và phát lại ────────────────────────────────────────────────────

    @Test
    void anImageAndAnAudioFileAreStoredCountedLoggedAndServedBySignedUrl() throws Exception {
        JsonNode image = body(upload("a", teacherA, "cat.png", "image/png", file(PNG_HEAD, 300)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.kind").value("IMAGE")).andExpect(jsonPath("$.contentType").value("image/png"))
                .andExpect(jsonPath("$.sizeBytes").value(300)).andExpect(jsonPath("$.originalName").value("cat.png")));
        JsonNode audio = body(upload("a", teacherA, "hello.mp3", "audio/mpeg", file(MP3_HEAD, 2000)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.kind").value("AUDIO")).andExpect(jsonPath("$.contentType").value("audio/mpeg")));

        assertThat(usedBytes(centerA)).isEqualTo(2300);
        mvc.perform(get("/api/admin/media/usage").header("X-Forwarded-Host", host("a")).cookie(ownerA)).andExpect(status().isOk())
                .andExpect(jsonPath("$.usedBytes").value(2300)).andExpect(jsonPath("$.quotaBytes").value(524288000L))
                .andExpect(jsonPath("$.maxImageBytes").value(5242880)).andExpect(jsonPath("$.maxAudioBytes").value(20971520));
        assertThat(jdbc.queryForList("SELECT action FROM audit_log WHERE action LIKE 'media.%' ORDER BY id", String.class)).containsExactly("media.upload", "media.upload");

        // Phát lại bằng URL ký, không cần cookie: quyền nằm trong chữ ký.
        MvcResult served = mvc.perform(get(image.get("url").asText())).andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "image/png"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(header().string("Content-Security-Policy", "sandbox; default-src 'none'")).andReturn();
        assertThat(served.getResponse().getContentAsByteArray()).hasSize(300).startsWith(PNG_HEAD);
        // iOS đòi Range mới phát được audio.
        mvc.perform(get(audio.get("url").asText()).header(HttpHeaders.RANGE, "bytes=0-9")).andExpect(status().isPartialContent())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "audio/mpeg"));
    }

    @Test
    void theKindAndTypeComeFromTheContentNotFromTheNameOrTheMimeTheClientSent() throws Exception {
        // PNG thật nhưng khai là audio/mpeg và đặt tên .mp3: server vẫn coi là ảnh, lưu và phát đúng là image/png.
        JsonNode view = body(upload("a", ownerA, "trick.mp3", "audio/mpeg", file(PNG_HEAD, 200)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.kind").value("IMAGE")).andExpect(jsonPath("$.contentType").value("image/png")));

        assertThat(jdbc.queryForObject("SELECT storage_key FROM media_assets WHERE id = ?", String.class, UUID.fromString(view.get("id").asText())))
                .matches("centers/" + centerA + "/media/" + view.get("id").asText() + "\\.png");
        mvc.perform(get(view.get("url").asText())).andExpect(header().string(HttpHeaders.CONTENT_TYPE, "image/png"));
    }

    @Test
    void filesThatAreNotSupportedPicturesOrAudioAreRefusedAndStoreNothing() throws Exception {
        upload("a", ownerA, "logo.png", "image/png", "<svg xmlns=\"http://www.w3.org/2000/svg\" onload=\"alert(1)\"/>".getBytes(StandardCharsets.UTF_8))
                .andExpect(status().isUnsupportedMediaType()).andExpect(jsonPath("$.code").value("MEDIA_UNSUPPORTED"));
        upload("a", ownerA, "page.png", "image/png", "<!DOCTYPE html><script>alert(1)</script>".getBytes(StandardCharsets.UTF_8))
                .andExpect(status().isUnsupportedMediaType());
        upload("a", ownerA, "doc.pdf", "application/pdf", "%PDF-1.7 hello world".getBytes(StandardCharsets.UTF_8)).andExpect(status().isUnsupportedMediaType());
        upload("a", ownerA, "empty.png", "image/png", new byte[0]).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("MEDIA_EMPTY"));

        assertThat(count("media_assets")).isZero();
        assertThat(usedBytes(centerA)).isZero();
        assertThat(storedFiles(centerA)).isEmpty();
        assertThat(count("media_file_intents")).as("file đã xoá thì bỏ dấu").isZero();
    }

    @Test
    void aVideoIsStoredAsItsOwnKindWithItsOwnLimit() throws Exception {
        byte[] head = "\0\0\0 ftypisom\0\0\0\0".getBytes(StandardCharsets.ISO_8859_1);
        upload("a", ownerA, "bai.mp4", "video/mp4", file(head, 300)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.kind").value("VIDEO")).andExpect(jsonPath("$.contentType").value("video/mp4"));

        jdbc.update("UPDATE platform_settings SET value = '100' WHERE key = 'media.max_video_bytes'");
        upload("a", ownerA, "to.mp4", "video/mp4", file(head, 101)).andExpect(status().isPayloadTooLarge()).andExpect(jsonPath("$.code").value("MEDIA_TOO_LARGE"));
        jdbc.update("UPDATE platform_settings SET value = '104857600' WHERE key = 'media.max_video_bytes'");
    }

    @Test
    void eachKindHasItsOwnSizeLimitFromSettings() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '100' WHERE key = 'media.max_image_bytes'");
        jdbc.update("UPDATE platform_settings SET value = '500' WHERE key = 'media.max_audio_bytes'");

        upload("a", ownerA, "big.png", "image/png", file(PNG_HEAD, 101)).andExpect(status().isPayloadTooLarge()).andExpect(jsonPath("$.code").value("MEDIA_TOO_LARGE"));
        upload("a", ownerA, "big.mp3", "audio/mpeg", file(MP3_HEAD, 501)).andExpect(status().isPayloadTooLarge());
        upload("a", ownerA, "ok.png", "image/png", file(PNG_HEAD, 100)).andExpect(status().isCreated());
        // 400 byte vượt trần ảnh nhưng đúng trần audio: trần theo loại, không theo một con số chung.
        upload("a", ownerA, "ok.mp3", "audio/mpeg", file(MP3_HEAD, 400)).andExpect(status().isCreated());

        assertThat(count("media_assets")).isEqualTo(2);
        assertThat(usedBytes(centerA)).isEqualTo(500);
    }

    @Test
    void theOriginalNameIsOnlyALabel() throws Exception {
        JsonNode view = body(upload("a", ownerA, "../../etc/pass\u0000wd\n.png", "image/png", file(PNG_HEAD, 50)).andExpect(status().isCreated()));
        // U+202E đảo chiều chữ ("gpj.exe" hiện thành "exe.jpg") và U+200B (rộng bằng 0): bị bỏ khỏi nhãn.
        JsonNode spoof = body(upload("a", ownerA, "foto\u202Egpj.exe\u200B", "image/png", file(PNG_HEAD, 50)).andExpect(status().isCreated()));

        assertThat(view.get("originalName").asText()).isEqualTo("passwd.png");
        assertThat(spoof.get("originalName").asText()).isEqualTo("fotogpj.exe");
        assertThat(jdbc.queryForList("SELECT storage_key FROM media_assets", String.class)).hasSize(2)
                .allSatisfy(key -> assertThat(key).doesNotContain("passwd").doesNotContain("foto").doesNotContain(".."));
    }

    // ── Quota ─────────────────────────────────────────────────────────────────

    @Test
    void whenTheLibraryIsFullTheUploadIsRefusedAndNoFileIsLeftBehind() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '1000' WHERE key = 'storage.quota_bytes'");
        JsonNode first = body(upload("a", ownerA, "a.png", "image/png", file(PNG_HEAD, 600)).andExpect(status().isCreated()));

        upload("a", ownerA, "b.png", "image/png", file(PNG_HEAD, 600)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QUOTA_EXCEEDED"));

        assertThat(usedBytes(centerA)).isEqualTo(600);
        assertThat(count("media_assets")).isEqualTo(1);
        assertThat(storedFiles(centerA)).hasSize(1);

        // Xoá trả lại chỗ và xoá cả file; rồi upload được.
        mvc.perform(delete("/api/admin/media/" + first.get("id").asText()).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(teacherA))
                .andExpect(status().isNoContent());
        assertThat(jdbc.queryForMap("SELECT actor_type, center_id, target_id, payload->>'sizeBytes' AS size FROM audit_log WHERE action = 'media.delete'"))
                .containsEntry("actor_type", "STAFF").containsEntry("center_id", centerA)
                .containsEntry("target_id", first.get("id").asText()).containsEntry("size", "600");
        assertThat(usedBytes(centerA)).isZero();
        assertThat(storedFiles(centerA)).isEmpty();
        upload("a", ownerA, "b.png", "image/png", file(PNG_HEAD, 600)).andExpect(status().isCreated());
        assertThat(usedBytes(centerA)).isEqualTo(600);
    }

    @Test
    void parallelUploadsNeverGoOverTheQuota() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '1000' WHERE key = 'storage.quota_bytes'");

        List<Integer> statuses = inParallel(6, () -> upload("a", ownerA, "p.png", "image/png", file(PNG_HEAD, 400)).andReturn().getResponse().getStatus());

        assertThat(statuses).containsExactlyInAnyOrder(201, 201, 409, 409, 409, 409);
        assertThat(usedBytes(centerA)).isEqualTo(800);
        assertThat(count("media_assets")).isEqualTo(2);
        // File của các lần bị từ chối đã bị xoá lại: chỉ còn đúng 2 file.
        assertThat(storedFiles(centerA)).hasSize(2);
        assertUsageMatchesRows(centerA);
    }

    @Test
    void deletingTwiceOnlyGivesTheSpaceBackOnce() throws Exception {
        JsonNode view = body(upload("a", ownerA, "a.png", "image/png", file(PNG_HEAD, 300)).andExpect(status().isCreated()));
        upload("a", ownerA, "b.png", "image/png", file(PNG_HEAD, 200)).andExpect(status().isCreated());
        String path = "/api/admin/media/" + view.get("id").asText();

        List<Integer> statuses = inParallel(4, () -> mvc.perform(delete(path).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA))
                .andReturn().getResponse().getStatus());

        assertThat(statuses).containsExactlyInAnyOrder(204, 404, 404, 404);
        assertThat(usedBytes(centerA)).isEqualTo(200);
        assertUsageMatchesRows(centerA);
    }

    // ── Tranh chấp giữa lúc ghi file và lúc ghi dòng ─────────────────────────

    /** Chạy {@code between} NGAY SAU khi file đã nằm trong storage, trước khi dòng được ghi: đúng chỗ race xảy ra. */
    private void afterTheFileIsStored(Runnable between) {
        org.mockito.Mockito.doAnswer(invocation -> {
            invocation.callRealMethod();
            between.run();
            return null;
        }).when(storage).putPrivate(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.anyLong(), org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    void ifTheCenterGetsSuspendedWhileTheFileIsBeingStoredNoRowRemainsAndTheFileIsDeleted() throws Exception {
        afterTheFileIsStored(() -> jdbc.update("UPDATE centers SET status = 'SUSPENDED' WHERE id = ?", centerA));

        upload("a", ownerA, "late.png", "image/png", file(PNG_HEAD, 100)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CENTER_NOT_EDITABLE"));

        // lockEditable trong register là chỗ bắt được: kiểm tra sớm (checkEditable) đã qua trước khi trung tâm bị khoá.
        assertThat(count("media_assets")).isZero();
        assertThat(usedBytes(centerA)).isZero();
        assertThat(storedFiles(centerA)).isEmpty();
        assertThat(count("media_file_intents")).as("file đã xoá thì bỏ dấu").isZero();
    }

    @Test
    void ifTheQuotaIsTakenWhileTheFileIsBeingStoredTheFirstRowBranchRefusesAndTheFileIsDeleted() throws Exception {
        // Chưa có dòng media_usage (nhánh INSERT của câu giữ chỗ): quota tụt xuống dưới cỡ file sau khi kiểm tra sớm đã qua.
        assertThat(count("media_usage")).isZero();
        afterTheFileIsStored(() -> jdbc.update("UPDATE platform_settings SET value = '10' WHERE key = 'storage.quota_bytes'"));

        upload("a", ownerA, "late.png", "image/png", file(PNG_HEAD, 100)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("QUOTA_EXCEEDED"));

        assertThat(count("media_assets")).isZero();
        assertThat(count("media_usage")).isZero();
        assertThat(storedFiles(centerA)).isEmpty();
    }

    @Test
    void anUnexpectedFailureWhileRegisteringKeepsTheFileBecauseTheRowMayHaveCommitted() throws Exception {
        // Lỗi không phải ApiException (đứt kết nối lúc commit...): không biết dòng đã commit chưa. Giữ file: nếu dòng đã có thì
        // không bao giờ có dòng trỏ vào file không tồn tại; file mồ côi chỉ là rác không tốn quota.
        org.mockito.Mockito.doThrow(new org.springframework.dao.DataAccessResourceFailureException("mất kết nối")).when(store).register(
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyLong(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());

        upload("a", ownerA, "x.png", "image/png", file(PNG_HEAD, 100)).andExpect(status().isInternalServerError());

        assertThat(storedFiles(centerA)).hasSize(1);
        assertThat(count("media_assets")).isZero();
        // Dấu ghi trước khi tải lên còn đó: job dọn chưa đụng khi chưa quá một ngày (lần tải lên có thể vẫn đang chạy).
        assertThat(count("media_file_intents")).isEqualTo(1);
        assertThat(janitor.runOnce()).isZero();
        assertThat(storedFiles(centerA)).hasSize(1);

        makeIntentsDue();
        assertThat(janitor.runOnce()).isEqualTo(1);
        assertThat(storedFiles(centerA)).isEmpty();
        assertThat(count("media_file_intents")).isZero();
    }

    @Test
    void aFileDeleteThatFailsAfterCommitIsRetriedByTheJanitor() throws Exception {
        JsonNode image = body(upload("a", ownerA, "cat.png", "image/png", file(PNG_HEAD, 100)).andExpect(status().isCreated()));
        assertThat(count("media_file_intents")).as("đăng ký xong thì bỏ dấu, cùng transaction với dòng media").isZero();
        org.mockito.Mockito.doThrow(new IllegalStateException("GCS 503")).doCallRealMethod().when(storage).deletePrivate(org.mockito.ArgumentMatchers.anyString());

        mvc.perform(delete("/api/admin/media/" + image.get("id").asText()).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA))
                .andExpect(status().isNoContent());

        assertThat(count("media_assets")).isZero();
        assertThat(storedFiles(centerA)).as("xoá file lỗi, yêu cầu vẫn thành công").hasSize(1);
        assertThat(count("media_file_intents")).isEqualTo(1);
        makeIntentsDue();
        assertThat(janitor.runOnce()).isEqualTo(1);
        assertThat(storedFiles(centerA)).isEmpty();
        assertThat(count("media_file_intents")).isZero();
    }

    @Test
    void theJanitorNeverDeletesAFileThatStillHasAMediaRow() throws Exception {
        JsonNode image = body(upload("a", ownerA, "cat.png", "image/png", file(PNG_HEAD, 100)).andExpect(status().isCreated()));
        String key = jdbc.queryForObject("SELECT storage_key FROM media_assets WHERE id = ?", String.class, UUID.fromString(image.get("id").asText()));
        // Dấu lạc (không nên có) cho một file có chủ: job chỉ bỏ dấu.
        jdbc.update("INSERT INTO media_file_intents (storage_key, next_check_at) VALUES (?, now() - interval '1 minute')", key);

        assertThat(janitor.runOnce()).isZero();

        assertThat(storedFiles(centerA)).hasSize(1);
        assertThat(count("media_file_intents")).isZero();
        mvc.perform(get(image.get("url").asText())).andExpect(status().isOk());
    }

    private void makeIntentsDue() {
        jdbc.update("UPDATE media_file_intents SET next_check_at = now() - interval '1 minute'");
    }

    @Test
    void theUploadRateLimitComesFromSettingsAndRefusedAttemptsCountToo() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'media.uploads_per_hour'");

        upload("a", ownerA, "1.png", "image/png", file(PNG_HEAD, 50)).andExpect(status().isCreated());
        upload("a", ownerA, "bad.txt", "text/plain", "chữ".getBytes(StandardCharsets.UTF_8)).andExpect(status().isUnsupportedMediaType());
        upload("a", ownerA, "2.png", "image/png", file(PNG_HEAD, 50)).andExpect(status().isTooManyRequests());
        // Trung tâm khác có bộ đếm riêng.
        upload("b", ownerB, "1.png", "image/png", file(PNG_HEAD, 50)).andExpect(status().isCreated());

        assertThat(count("media_assets")).isEqualTo(2);
    }

    // ── Danh sách ─────────────────────────────────────────────────────────────

    @Test
    void theListIsPagedNewestFirstFilterableByKindAndEveryItemHasASignedUrl() throws Exception {
        for (int i = 0; i < 3; i++) {
            upload("a", ownerA, "img" + i + ".png", "image/png", file(PNG_HEAD, 50 + i)).andExpect(status().isCreated());
        }
        upload("a", ownerA, "voice.mp3", "audio/mpeg", file(MP3_HEAD, 70)).andExpect(status().isCreated());

        mvc.perform(get("/api/admin/media").param("size", "2").header("X-Forwarded-Host", host("a")).cookie(teacherA)).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(4)).andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].originalName").value("voice.mp3"))
                .andExpect(jsonPath("$.items[0].url").value(org.hamcrest.Matchers.startsWith("/api/public/media/centers/" + centerA + "/media/")));
        mvc.perform(get("/api/admin/media").param("kind", "IMAGE").header("X-Forwarded-Host", host("a")).cookie(teacherA)).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(3)).andExpect(jsonPath("$.items[0].originalName").value("img2.png"));
        mvc.perform(get("/api/admin/media").param("kind", "VIDEO").header("X-Forwarded-Host", host("a")).cookie(teacherA)).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(0));
        mvc.perform(get("/api/admin/media").param("kind", "DOCUMENT").header("X-Forwarded-Host", host("a")).cookie(teacherA)).andExpect(status().isBadRequest());
    }

    @Test
    void searchByNameIgnoresCaseAndAccentsAndPercentIsNotAWildcard() throws Exception {
        upload("a", ownerA, "Đảo-Ngôn-Ngữ.png", "image/png", file(PNG_HEAD, 50)).andExpect(status().isCreated());
        upload("a", ownerA, "cup.png", "image/png", file(PNG_HEAD, 51)).andExpect(status().isCreated());
        upload("a", ownerA, "100%.png", "image/png", file(PNG_HEAD, 52)).andExpect(status().isCreated());

        mvc.perform(get("/api/admin/media").param("q", "dao ngon").header("X-Forwarded-Host", host("a")).cookie(teacherA)).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(0));
        mvc.perform(get("/api/admin/media").param("q", "DAO-NGON").header("X-Forwarded-Host", host("a")).cookie(teacherA)).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].originalName").value("Đảo-Ngôn-Ngữ.png"))
                .andExpect(jsonPath("$.items[0].usedInLessons").value(0)).andExpect(jsonPath("$.items[0].inUse").value(false));
        mvc.perform(get("/api/admin/media").param("q", "%").header("X-Forwarded-Host", host("a")).cookie(teacherA)).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].originalName").value("100%.png"));
        mvc.perform(get("/api/admin/media").param("q", "x".repeat(101)).header("X-Forwarded-Host", host("a")).cookie(teacherA)).andExpect(status().isBadRequest());
        // Khoảng trắng hai đầu không tính vào độ dài: 100 chữ giữa 50 khoảng trắng vẫn hợp lệ.
        mvc.perform(get("/api/admin/media").param("q", " ".repeat(50) + "x".repeat(100) + " ".repeat(50)).header("X-Forwarded-Host", host("a")).cookie(teacherA))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
    }

    // ── Quyền và tách trung tâm ───────────────────────────────────────────────

    @Test
    void centerBCannotSeeOrDeleteCenterAsMedia() throws Exception {
        JsonNode view = body(upload("a", ownerA, "secret.png", "image/png", file(PNG_HEAD, 120)).andExpect(status().isCreated()));
        upload("b", ownerB, "mine.png", "image/png", file(PNG_HEAD, 80)).andExpect(status().isCreated());

        mvc.perform(delete("/api/admin/media/" + view.get("id").asText()).header("X-Forwarded-Host", host("b")).header("Origin", ORIGIN).cookie(ownerB))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("MEDIA_NOT_FOUND"));
        mvc.perform(get("/api/admin/media").header("X-Forwarded-Host", host("b")).cookie(ownerB)).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].originalName").value("mine.png"));
        // Người của B đứng ở host của A: không phải thành viên.
        mvc.perform(get("/api/admin/media").header("X-Forwarded-Host", host("a")).cookie(stranger)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("NOT_A_MEMBER"));
        upload("a", stranger, "x.png", "image/png", file(PNG_HEAD, 50)).andExpect(status().isForbidden());

        assertThat(usedBytes(centerA)).isEqualTo(120);
        assertThat(usedBytes(centerB)).isEqualTo(80);
        assertThat(count("media_assets")).isEqualTo(2);
        assertUsageMatchesRows(centerA);
        assertUsageMatchesRows(centerB);
    }

    @Test
    void anonymousRequestsAreUnauthorized() throws Exception {
        mvc.perform(get("/api/admin/media").header("X-Forwarded-Host", host("a"))).andExpect(status().isUnauthorized());
        mvc.perform(multipart("/api/admin/media").file(new MockMultipartFile("file", "a.png", "image/png", file(PNG_HEAD, 50)))
                .header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN)).andExpect(status().isUnauthorized());
    }

    @Test
    void aSuspendedCenterCannotUploadOrDeleteButCanStillList() throws Exception {
        JsonNode view = body(upload("a", ownerA, "a.png", "image/png", file(PNG_HEAD, 100)).andExpect(status().isCreated()));
        jdbc.update("UPDATE centers SET status = 'SUSPENDED' WHERE id = ?", centerA);

        upload("a", ownerA, "b.png", "image/png", file(PNG_HEAD, 100)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CENTER_NOT_EDITABLE"));
        mvc.perform(delete("/api/admin/media/" + view.get("id").asText()).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA))
                .andExpect(status().isConflict());
        mvc.perform(get("/api/admin/media").header("X-Forwarded-Host", host("a")).cookie(ownerA)).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1));

        assertThat(usedBytes(centerA)).isEqualTo(100);
        assertThat(storedFiles(centerA)).hasSize(1);
    }

    // ── Chữ ký ────────────────────────────────────────────────────────────────

    @Test
    void aTamperedOrExpiredSignedUrlGetsNothing() throws Exception {
        JsonNode view = body(upload("a", ownerA, "a.png", "image/png", file(PNG_HEAD, 100)).andExpect(status().isCreated()));
        String url = view.get("url").asText();

        mvc.perform(get(url + "x")).andExpect(status().isNotFound());
        // Sửa số hạn là sửa dữ liệu được ký, nên chữ ký sai. Hết hạn thật được thử ở LocalFileStorageTest bằng đồng hồ cố định.
        mvc.perform(get(url.replace("exp=", "exp=1"))).andExpect(status().isNotFound());
        mvc.perform(get(url.replaceAll("\\.png", ".mp3"))).andExpect(status().isNotFound());
        mvc.perform(get(url.substring(0, url.indexOf('?')))).andExpect(status().isBadRequest());
        // Một URL của B không đọc được file của A bằng cách đổi key.
        mvc.perform(get(url.replace(centerA.toString(), centerB.toString()))).andExpect(status().isNotFound());
        // Sau khi xoá, URL còn hạn cũng không còn file.
        mvc.perform(delete("/api/admin/media/" + view.get("id").asText()).header("X-Forwarded-Host", host("a")).header("Origin", ORIGIN).cookie(ownerA))
                .andExpect(status().isNoContent());
        mvc.perform(get(url)).andExpect(status().isNotFound());
    }

    // ── Hỗ trợ ────────────────────────────────────────────────────────────────

    private static String host(String suffix) {
        return "center-" + suffix + ".app.moovpark.com";
    }

    /** Đầu file là {@code head}, phần còn lại là số 7, tổng cộng {@code size} byte. */
    private static byte[] file(byte[] head, int size) {
        byte[] out = new byte[size];
        Arrays.fill(out, (byte) 7);
        System.arraycopy(head, 0, out, 0, Math.min(head.length, size));
        return out;
    }

    private ResultActions upload(String suffix, Cookie by, String name, String declaredType, byte[] content) throws Exception {
        return mvc.perform(multipart("/api/admin/media").file(new MockMultipartFile("file", name, declaredType, content))
                .header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by));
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

    private long usedBytes(UUID centerId) {
        return jdbc.queryForList("SELECT used_bytes FROM media_usage WHERE center_id = ?", Long.class, centerId).stream().findFirst().orElse(0L);
    }

    /** Bất biến của bộ đếm (V8): used_bytes = tổng size_bytes của các dòng media cùng trung tâm. */
    private void assertUsageMatchesRows(UUID centerId) {
        // Audio TTS (K8) không tính vào quota: bất biến chỉ cho các dòng khác.
        long sum = jdbc.queryForObject("SELECT COALESCE(sum(size_bytes), 0) FROM media_assets WHERE center_id = ? AND source <> 'TTS'", Long.class, centerId);
        assertThat(usedBytes(centerId)).isEqualTo(sum);
    }

    /** File thật của một trung tâm trong storage riêng tư (test dùng LocalFileStorage). */
    private List<Path> storedFiles(UUID centerId) throws Exception {
        Path dir = PRIVATE_ROOT.resolve("centers").resolve(centerId.toString()).resolve("media");
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(dir)) {
            return files.filter(p -> !p.getFileName().toString().startsWith(".upload-")).toList();
        }
    }

    private void resetSettings() {
        jdbc.update("UPDATE platform_settings SET value = '524288000' WHERE key = 'storage.quota_bytes'");
        jdbc.update("UPDATE platform_settings SET value = '5242880' WHERE key = 'media.max_image_bytes'");
        jdbc.update("UPDATE platform_settings SET value = '20971520' WHERE key = 'media.max_audio_bytes'");
        jdbc.update("UPDATE platform_settings SET value = '60' WHERE key = 'media.uploads_per_hour'");
        jdbc.update("UPDATE platform_settings SET value = '16000000' WHERE key = 'media.max_image_pixels'");
    }

    private <T> List<T> inParallel(int threads, java.util.concurrent.Callable<T> task) throws Exception {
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
