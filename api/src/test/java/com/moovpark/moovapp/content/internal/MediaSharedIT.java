package com.moovpark.moovapp.content.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.testsupport.StaffFixtures;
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
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Thư viện ảnh có ba nguồn (C3): kho ảnh chung của Moov (ảnh CHÉP vào kho của trung tâm, file riêng, tính quota) và Pixabay (bản {@code fake}: server tra theo id rồi tải, nhận diện loại,
 * trần, ghi nguồn). Ảnh luôn thuộc trung tâm dùng nó, trung tâm A/B không thấy nhau.
 */
@SpringBootTest
@AutoConfigureMockMvc
class MediaSharedIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final Path PRIVATE_ROOT = Path.of(System.getProperty("java.io.tmpdir"), "moovapp-test-files-private");

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    // Chỉ để giả "không có khoá Pixabay" ở một test: mặc định là bản fake của test.
    @MockitoSpyBean
    StockPhotos stock;
    final ObjectMapper json = new ObjectMapper();

    UUID moov;
    UUID centerA;
    UUID centerB;
    Cookie moovOwner;
    Cookie moovTeacher;
    Cookie ownerA;
    Cookie teacherA;
    Cookie ownerB;
    Cookie strangerB;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        resetSettings();
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        moov = jdbc.queryForObject("SELECT id FROM centers WHERE kind = 'MOOV'", UUID.class);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        moovOwner = member(fixtures, moov, "moov-owner@example.com", "OWNER");
        moovTeacher = member(fixtures, moov, "moov-teacher@example.com", "TEACHER");
        ownerA = member(fixtures, centerA, "owner-a@example.com", "OWNER");
        teacherA = member(fixtures, centerA, "teacher-a@example.com", "TEACHER");
        ownerB = member(fixtures, centerB, "owner-b@example.com", "OWNER");
        strangerB = member(fixtures, centerB, "stranger@example.com", "TEACHER");
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        resetSettings();
    }

    // ── Kho ảnh chung của Moov ────────────────────────────────────────────────

    @Test
    void onlyTheMoovOwnerSharesAndSharedImagesAreSearchableWithoutAccentsAndAreImagesOnly() throws Exception {
        UUID cat = moovImage("cat.png", 2000);
        UUID dog = moovImage("dog.png", 1500);
        UUID audio = UUID.fromString(body(upload("moov", moovOwner, "voice.mp3", "audio/mpeg", file(new byte[] {'I', 'D', '3', 4, 0, 0, 0, 0, 0, 0}, 300)).andExpect(status().isCreated())).get("id").asText());

        // Chưa chia sẻ: kho chung trống.
        send(get("/api/admin/media/shared"), "a", teacherA, null).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
        // Chỉ OWNER của trung tâm MOOV chia sẻ được: giáo viên MOOV và chủ trung tâm khác không.
        share("moov", moovTeacher, cat, true, "Con mèo", List.of("mèo", "thú cưng")).andExpect(status().isForbidden());
        share("a", ownerA, uploadOwn("a", ownerA), true, "x", List.of()).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("MEDIA_SHARE_MOOV_ONLY"));
        share("moov", moovOwner, cat, true, "Con mèo", List.of("mèo", "thú cưng", "mèo", " ")).andExpect(status().isOk()).andExpect(jsonPath("$.shared").value(true))
                .andExpect(jsonPath("$.title").value("Con mèo")).andExpect(jsonPath("$.tags.length()").value(2));
        share("moov", moovOwner, dog, true, null, List.of("chó")).andExpect(status().isOk());
        // Audio không chia sẻ được (kho ảnh chung chỉ có ảnh); id không có là 404.
        share("moov", moovOwner, audio, true, "Giọng", List.of()).andExpect(status().isNotFound());
        share("moov", moovOwner, UUID.randomUUID(), true, "x", List.of()).andExpect(status().isNotFound());

        send(get("/api/admin/media/shared"), "a", teacherA, null).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(2));
        // Tìm theo thẻ và tên, không phân biệt hoa thường và dấu; tên file là phương án cuối khi chưa đặt tên.
        send(get("/api/admin/media/shared").param("q", "MEO"), "a", teacherA, null).andExpect(jsonPath("$.items.length()").value(1)).andExpect(jsonPath("$.items[0].title").value("Con mèo"));
        send(get("/api/admin/media/shared").param("q", "thu cung"), "a", teacherA, null).andExpect(jsonPath("$.items.length()").value(1));
        send(get("/api/admin/media/shared").param("q", "dog"), "a", teacherA, null).andExpect(jsonPath("$.items.length()").value(1)).andExpect(jsonPath("$.items[0].title").value("dog.png"));
        send(get("/api/admin/media/shared").param("q", "khong-co"), "a", teacherA, null).andExpect(jsonPath("$.total").value(0));
        // Thôi chia sẻ thì biến mất khỏi kho.
        share("moov", moovOwner, dog, false, null, List.of()).andExpect(status().isOk()).andExpect(jsonPath("$.shared").value(false));
        send(get("/api/admin/media/shared"), "b", ownerB, null).andExpect(jsonPath("$.total").value(1));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action IN ('media.share', 'media.unshare')", Long.class)).isEqualTo(3);
    }

    @Test
    void importingCopiesTheImageIntoTheCenterWithItsOwnFileAndQuotaAndSurvivesTheOriginal() throws Exception {
        UUID cat = moovImage("cat.png", 2000);
        share("moov", moovOwner, cat, true, "Con mèo", List.of("mèo")).andExpect(status().isOk());
        String originalKey = jdbc.queryForObject("SELECT storage_key FROM media_assets WHERE id = ?", String.class, cat);

        JsonNode imported = body(send(post("/api/admin/media/shared/" + cat + "/import"), "a", teacherA, null).andExpect(status().isCreated())
                .andExpect(jsonPath("$.source").value("MOOV")).andExpect(jsonPath("$.kind").value("IMAGE")).andExpect(jsonPath("$.originalName").value("Con mèo")));
        UUID copy = UUID.fromString(imported.get("id").asText());
        assertThat(copy).isNotEqualTo(cat);
        assertThat(jdbc.queryForMap("SELECT center_id, source, source_ref, size_bytes, shared_at FROM media_assets WHERE id = ?", copy))
                .containsEntry("center_id", centerA).containsEntry("source", "MOOV").containsEntry("source_ref", cat.toString()).containsEntry("size_bytes", 2000L).containsEntry("shared_at", null);
        String copyKey = jdbc.queryForObject("SELECT storage_key FROM media_assets WHERE id = ?", String.class, copy);
        assertThat(copyKey).startsWith("centers/" + centerA + "/media/").isNotEqualTo(originalKey);
        assertThat(Files.readAllBytes(PRIVATE_ROOT.resolve(copyKey))).isEqualTo(Files.readAllBytes(PRIVATE_ROOT.resolve(originalKey)));
        assertThat(usedBytes(centerA)).as("tính quota của trung tâm nhập").isEqualTo(2000);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM media_file_intents WHERE storage_key = ?", Long.class, copyKey)).as("file đã có chủ, hết dấu mồ côi").isZero();
        assertThat(jdbc.queryForMap("SELECT action FROM audit_log WHERE action = 'media.import'")).containsEntry("action", "media.import");

        // Nhập lại: ảnh cũ, 200, không tốn thêm quota hay file; danh sách kho chung đánh dấu đã nhập.
        send(post("/api/admin/media/shared/" + cat + "/import"), "a", teacherA, null).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(copy.toString()));
        assertThat(usedBytes(centerA)).isEqualTo(2000);
        assertThat(count("media_assets WHERE center_id = '" + centerA + "'")).isEqualTo(1);
        send(get("/api/admin/media/shared"), "a", teacherA, null).andExpect(jsonPath("$.items[0].imported").value(true));
        send(get("/api/admin/media/shared"), "b", ownerB, null).andExpect(jsonPath("$.items[0].imported").value(false));

        // Ảnh có trong thư viện của A (nguồn MOOV), B không thấy.
        send(get("/api/admin/media"), "a", teacherA, null).andExpect(jsonPath("$.items[0].source").value("MOOV"));
        send(get("/api/admin/media"), "b", ownerB, null).andExpect(jsonPath("$.total").value(0));
        // Moov thôi chia sẻ rồi xoá ảnh gốc: bản chép của A không ảnh hưởng (file riêng).
        share("moov", moovOwner, cat, false, null, List.of()).andExpect(status().isOk());
        send(delete("/api/admin/media/" + cat), "moov", moovOwner, null).andExpect(status().isNoContent());
        assertThat(PRIVATE_ROOT.resolve(originalKey)).doesNotExist();
        assertThat(PRIVATE_ROOT.resolve(copyKey)).exists();
        send(get("/api/admin/media"), "a", teacherA, null).andExpect(jsonPath("$.items[0].id").value(copy.toString()));
        // Không nhập lại được ảnh đã thôi chia sẻ (và đã xoá).
        send(post("/api/admin/media/shared/" + cat + "/import"), "b", ownerB, null).andExpect(status().isNotFound());
        // Xoá bản chép (không dùng trong bài) trả quota; nhập lại được ảnh nguồn khác cùng id nhưng ở đây ảnh đã xoá: 404.
        send(delete("/api/admin/media/" + copy), "a", teacherA, null).andExpect(status().isNoContent());
        assertThat(usedBytes(centerA)).isZero();
    }

    @Test
    void anImageThatWasNeverSharedCannotBeImportedAndTheMoovCenterCannotImportItsOwn() throws Exception {
        UUID hidden = moovImage("hidden.png", 500);
        UUID shared = moovImage("shared.png", 500);
        share("moov", moovOwner, shared, true, "Chung", List.of()).andExpect(status().isOk());
        // Ảnh chưa chia sẻ, ảnh của trung tâm khác, id lạ: cùng 404, không lộ ảnh nào có thật.
        UUID ofA = UUID.fromString(body(uploadOwn("a", ownerA, "a.png", 300)).get("id").asText());
        for (UUID id : List.of(hidden, ofA, UUID.randomUUID())) {
            send(post("/api/admin/media/shared/" + id + "/import"), "b", ownerB, null).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("MEDIA_NOT_FOUND"));
        }
        send(post("/api/admin/media/shared/" + shared + "/import"), "moov", moovOwner, null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("MEDIA_SHARED_OWN"));
        assertThat(count("media_assets WHERE center_id = '" + centerB + "'")).isZero();
        // Người ngoài trung tâm không dùng được host của trung tâm.
        send(get("/api/admin/media/shared"), "a", strangerB, null).andExpect(status().isForbidden());
        send(post("/api/admin/media/shared/" + shared + "/import"), "a", strangerB, null).andExpect(status().isForbidden());
    }

    @Test
    void importingIsRefusedWhenTheCenterQuotaIsFullAndLeavesNothingBehind() throws Exception {
        UUID cat = moovImage("cat.png", 2000);
        share("moov", moovOwner, cat, true, "Mèo", List.of()).andExpect(status().isOk());
        jdbc.update("UPDATE platform_settings SET value = '1500' WHERE key = 'storage.quota_bytes'");

        send(post("/api/admin/media/shared/" + cat + "/import"), "a", teacherA, null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QUOTA_EXCEEDED"));

        assertThat(count("media_assets WHERE center_id = '" + centerA + "'")).isZero();
        assertThat(usedBytes(centerA)).isZero();
        assertThat(storedFiles(centerA)).isEmpty();
    }

    /** Ảnh Pixabay mà Moov chia sẻ phải mang ghi nguồn sang bản chép của trung tâm khác (điều khoản Pixabay). */
    @Test
    void theAttributionOfAPixabayImageTravelsWithItThroughTheSharedLibrary() throws Exception {
        UUID pixabay = UUID.fromString(body(send(post("/api/admin/media/stock/1001/import"), "moov", moovOwner, null).andExpect(status().isCreated())).get("id").asText());
        share("moov", moovOwner, pixabay, true, "Mèo Pixabay", List.of("mèo")).andExpect(status().isOk());

        send(post("/api/admin/media/shared/" + pixabay + "/import"), "a", teacherA, null).andExpect(status().isCreated()).andExpect(jsonPath("$.source").value("MOOV"))
                .andExpect(jsonPath("$.attribution.provider").value("Pixabay")).andExpect(jsonPath("$.attribution.user").value("fake-user-0"))
                .andExpect(jsonPath("$.attribution.pageUrl").value("https://pixabay.com/photos/fake-1001/"));
        send(get("/api/admin/media"), "a", teacherA, null).andExpect(jsonPath("$.items[0].attribution.provider").value("Pixabay"));
    }

    /** Moov xoá ảnh gốc đúng lúc đang nhập (đã qua tra cứu, file không còn): 404, không phải 500, và không để lại dòng hay dấu nào. */
    @Test
    void importingAnImageWhoseFileVanishedIsANotFoundAndLeavesNothingBehind() throws Exception {
        UUID cat = moovImage("cat.png", 2000);
        share("moov", moovOwner, cat, true, "Mèo", List.of()).andExpect(status().isOk());
        Files.delete(PRIVATE_ROOT.resolve(jdbc.queryForObject("SELECT storage_key FROM media_assets WHERE id = ?", String.class, cat)));

        send(post("/api/admin/media/shared/" + cat + "/import"), "a", teacherA, null).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("MEDIA_NOT_FOUND"));

        assertThat(count("media_assets WHERE center_id = '" + centerA + "'")).isZero();
        assertThat(usedBytes(centerA)).isZero();
        assertThat(count("media_file_intents WHERE storage_key LIKE 'centers/" + centerA + "/%'")).as("dấu file mồ côi đã được bỏ").isZero();
    }

    @Test
    void parallelImportsOfTheSameImageCreateExactlyOneCopy() throws Exception {
        UUID cat = moovImage("cat.png", 2000);
        share("moov", moovOwner, cat, true, "Mèo", List.of()).andExpect(status().isOk());

        List<Integer> statuses = inParallel(6, () -> send(post("/api/admin/media/shared/" + cat + "/import"), "a", teacherA, null).andReturn().getResponse().getStatus());

        assertThat(statuses).allMatch(s -> s == 200 || s == 201);
        assertThat(statuses.stream().filter(s -> s == 201).count()).isEqualTo(1);
        assertThat(count("media_assets WHERE center_id = '" + centerA + "'")).isEqualTo(1);
        assertThat(usedBytes(centerA)).as("quota tính một lần").isEqualTo(2000);
        assertThat(storedFiles(centerA)).as("file thừa của lần thua đã bị xoá").hasSize(1);
    }

    // ── Pixabay (bản fake) ────────────────────────────────────────────────────

    @Test
    void searchingAndImportingAPixabayImageRecordsTheAttributionAndIsIdempotent() throws Exception {
        send(get("/api/admin/media/usage"), "a", teacherA, null).andExpect(jsonPath("$.stockAvailable").value(true));
        send(get("/api/admin/media/stock").param("q", "cat"), "a", teacherA, null).andExpect(status().isOk()).andExpect(jsonPath("$.hits.length()").value(1))
                .andExpect(jsonPath("$.hits[0].id").value(1001)).andExpect(jsonPath("$.hits[0].imported").value(false)).andExpect(jsonPath("$.hits[0].user").value("fake-user-0"));

        JsonNode imported = body(send(post("/api/admin/media/stock/1001/import"), "a", teacherA, null).andExpect(status().isCreated()).andExpect(jsonPath("$.source").value("PIXABAY"))
                .andExpect(jsonPath("$.kind").value("IMAGE")).andExpect(jsonPath("$.attribution.provider").value("Pixabay")).andExpect(jsonPath("$.attribution.user").value("fake-user-0"))
                .andExpect(jsonPath("$.attribution.pageUrl").value("https://pixabay.com/photos/fake-1001/")));
        UUID id = UUID.fromString(imported.get("id").asText());
        assertThat(jdbc.queryForMap("SELECT center_id, source, source_ref FROM media_assets WHERE id = ?", id)).containsEntry("center_id", centerA).containsEntry("source", "PIXABAY").containsEntry("source_ref", "1001");
        assertThat(usedBytes(centerA)).isPositive();
        long used = usedBytes(centerA);

        send(post("/api/admin/media/stock/1001/import"), "a", teacherA, null).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id.toString()));
        assertThat(usedBytes(centerA)).isEqualTo(used);
        assertThat(count("media_assets WHERE center_id = '" + centerA + "'")).isEqualTo(1);
        send(get("/api/admin/media/stock").param("q", "cat"), "a", teacherA, null).andExpect(jsonPath("$.hits[0].imported").value(true));
        send(get("/api/admin/media/stock").param("q", "cat"), "b", ownerB, null).andExpect(jsonPath("$.hits[0].imported").value(false));
        // Trung tâm khác nhập riêng bản của mình.
        send(post("/api/admin/media/stock/1001/import"), "b", ownerB, null).andExpect(status().isCreated());
        assertThat(count("media_assets WHERE source = 'PIXABAY'")).isEqualTo(2);
        // Ảnh đã nhập dùng bình thường: thư viện có ghi nguồn, xoá được và nhập lại được sau khi xoá.
        send(get("/api/admin/media"), "a", teacherA, null).andExpect(jsonPath("$.items[0].attribution.provider").value("Pixabay"));
        send(delete("/api/admin/media/" + id), "a", teacherA, null).andExpect(status().isNoContent());
        send(post("/api/admin/media/stock/1001/import"), "a", teacherA, null).andExpect(status().isCreated());
    }

    @Test
    void aPixabayImageGoesThroughTheSameChecksAsAnUpload() throws Exception {
        // Không phải ảnh (HTML), quá cỡ theo nguồn, id lạ, id sai.
        send(post("/api/admin/media/stock/" + FakeStockPhotos.NOT_AN_IMAGE_ID + "/import"), "a", teacherA, null).andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("MEDIA_UNSUPPORTED"));
        send(post("/api/admin/media/stock/" + FakeStockPhotos.OVERSIZE_ID + "/import"), "a", teacherA, null).andExpect(status().isPayloadTooLarge()).andExpect(jsonPath("$.code").value("MEDIA_TOO_LARGE"));
        send(post("/api/admin/media/stock/777/import"), "a", teacherA, null).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("STOCK_NOT_FOUND"));
        send(post("/api/admin/media/stock/0/import"), "a", teacherA, null).andExpect(status().isBadRequest());
        send(post("/api/admin/media/stock/-5/import"), "a", teacherA, null).andExpect(status().isBadRequest());
        send(post("/api/admin/media/stock/abc/import"), "a", teacherA, null).andExpect(status().isBadRequest());
        // Quá trần byte của setting: file thật của bản fake là PNG nhỏ nhưng trần để 100 byte.
        jdbc.update("UPDATE platform_settings SET value = '100' WHERE key = 'media.max_image_bytes'");
        send(post("/api/admin/media/stock/1001/import"), "a", teacherA, null).andExpect(status().isPayloadTooLarge());
        jdbc.update("UPDATE platform_settings SET value = '5242880' WHERE key = 'media.max_image_bytes'");
        // Quá trần điểm ảnh: ảnh của bản fake là 300×200 = 60.000 điểm; trần setting tối thiểu 1 triệu nên không chạm được ở đây (đường này dùng chung với tải lên, MediaIT kiểm).
        // Hết quota.
        jdbc.update("UPDATE platform_settings SET value = '100' WHERE key = 'storage.quota_bytes'");
        send(post("/api/admin/media/stock/1001/import"), "a", teacherA, null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QUOTA_EXCEEDED"));
        assertThat(count("media_assets")).isZero();
        assertThat(storedFiles(centerA)).isEmpty();
    }

    @Test
    void anEmptyQueryShowsPopularImages() throws Exception {
        send(get("/api/admin/media/stock"), "a", teacherA, null).andExpect(status().isOk()).andExpect(jsonPath("$.hits.length()").value(5));
        send(get("/api/admin/media/stock").param("q", "   "), "a", teacherA, null).andExpect(status().isOk()).andExpect(jsonPath("$.hits.length()").value(5));
    }

    @Test
    void searchesAreRateLimitedPerCenter() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '3' WHERE key = 'media.stock_searches_per_hour'");
        send(get("/api/admin/media/stock").param("q", "x".repeat(101)), "a", teacherA, null).andExpect(status().isBadRequest());
        for (int i = 0; i < 3; i++) {
            send(get("/api/admin/media/stock").param("q", "cat"), "a", teacherA, null).andExpect(status().isOk());
        }
        send(get("/api/admin/media/stock").param("q", "cat"), "a", teacherA, null).andExpect(status().isTooManyRequests());
        // Trung tâm khác có hạn mức riêng.
        send(get("/api/admin/media/stock").param("q", "cat"), "b", ownerB, null).andExpect(status().isOk());
    }

    @Test
    void withoutAPixabayKeyTheStockIsOffAndNothingIsImported() throws Exception {
        doReturn(false).when(stock).available();

        send(get("/api/admin/media/usage"), "a", teacherA, null).andExpect(jsonPath("$.stockAvailable").value(false));
        send(get("/api/admin/media/stock").param("q", "cat"), "a", teacherA, null).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("STOCK_OFF"));
        send(post("/api/admin/media/stock/1001/import"), "a", teacherA, null).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("STOCK_OFF"));
        assertThat(count("media_assets")).isZero();
    }

    @Test
    void aSourceFailureIsABadGatewayWithoutDetails() throws Exception {
        org.mockito.Mockito.doThrow(new StockPhotos.StockException("STOCK_UNAVAILABLE", "boom: https://pixabay.com/api/?key=SECRET")).when(stock).search(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyInt());
        String body = send(get("/api/admin/media/stock").param("q", "cat"), "a", teacherA, null).andExpect(status().isBadGateway()).andExpect(jsonPath("$.code").value("STOCK_UNAVAILABLE"))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("SECRET").doesNotContain("pixabay.com/api");
    }

    @Test
    void importsCountAgainstTheUploadLimitOfTheCenter() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'media.uploads_per_hour'");
        send(post("/api/admin/media/stock/1001/import"), "a", teacherA, null).andExpect(status().isCreated());
        send(post("/api/admin/media/stock/1002/import"), "a", teacherA, null).andExpect(status().isCreated());
        send(post("/api/admin/media/stock/1003/import"), "a", teacherA, null).andExpect(status().isTooManyRequests());
    }

    /** Trung tâm đã đầy chỗ thì nhập ảnh Pixabay không tốn lượt gọi Pixabay nào (ngân sách chung của khoá, dùng chung mọi trung tâm). */
    @Test
    void aFullCenterDoesNotSpendAPixabayCallOnAnImport() throws Exception {
        send(post("/api/admin/media/stock/1001/import"), "a", teacherA, null).andExpect(status().isCreated());
        Long used = jdbc.queryForObject("SELECT used_bytes FROM media_usage WHERE center_id = ?", Long.class, centerA);
        jdbc.update("UPDATE platform_settings SET value = '" + used + "' WHERE key = 'storage.quota_bytes'");
        org.mockito.Mockito.clearInvocations(stock);

        send(post("/api/admin/media/stock/1002/import"), "a", teacherA, null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QUOTA_EXCEEDED"));
        org.mockito.Mockito.verify(stock, org.mockito.Mockito.never()).fetch(org.mockito.ArgumentMatchers.anyLong(), org.mockito.ArgumentMatchers.anyLong());
    }

    /** Lượt không làm gì (kho tắt, ảnh đã nhập từ trước) không đáng tính vào hạn mức: trung tâm bấm "dùng lại" nhiều lần không làm cạn hạn mức tải lên thật. */
    @Test
    void callsThatDoNoWorkDoNotSpendTheHourlyLimits() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '1' WHERE key = 'media.stock_searches_per_hour'");
        doReturn(false).when(stock).available();
        for (int i = 0; i < 3; i++) {
            send(get("/api/admin/media/stock").param("q", "cat"), "a", teacherA, null).andExpect(status().isServiceUnavailable());
            send(post("/api/admin/media/stock/1001/import"), "a", teacherA, null).andExpect(status().isServiceUnavailable());
        }
        org.mockito.Mockito.doCallRealMethod().when(stock).available();
        send(get("/api/admin/media/stock").param("q", "cat"), "a", teacherA, null).andExpect(status().isOk());

        jdbc.update("UPDATE platform_settings SET value = '1' WHERE key = 'media.uploads_per_hour'");
        send(post("/api/admin/media/stock/1001/import"), "a", teacherA, null).andExpect(status().isCreated());
        for (int i = 0; i < 3; i++) {
            send(post("/api/admin/media/stock/1001/import"), "a", teacherA, null).andExpect(status().isOk());
        }
        send(post("/api/admin/media/stock/1002/import"), "a", teacherA, null).andExpect(status().isTooManyRequests());
    }

    // ── helpers ───────────────────────────────────────────────────────────────

    private static String host(String suffix) {
        return "moov".equals(suffix) ? "moov.app.moovpark.com" : "center-" + suffix + ".app.moovpark.com";
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String suffix, Cookie by, Object body) throws Exception {
        MockHttpServletRequestBuilder builder = request.header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by);
        if (body != null) {
            builder = builder.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        return mvc.perform(builder);
    }

    private ResultActions share(String suffix, Cookie by, UUID id, boolean shared, String title, List<String> tags) throws Exception {
        Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("shared", shared);
        body.put("title", title);
        body.put("tags", tags);
        return send(put("/api/admin/media/" + id + "/shared"), suffix, by, body);
    }

    private ResultActions upload(String suffix, Cookie by, String name, String type, byte[] content) throws Exception {
        return mvc.perform(multipart("/api/admin/media").file(new MockMultipartFile("file", name, type, content)).header("X-Forwarded-Host", host(suffix)).header("Origin", ORIGIN).cookie(by));
    }

    private UUID moovImage(String name, int size) throws Exception {
        return UUID.fromString(body(upload("moov", moovOwner, name, "image/png", file(TestImages.png(8, 8), size)).andExpect(status().isCreated())).get("id").asText());
    }

    private UUID uploadOwn(String suffix, Cookie by) throws Exception {
        return UUID.fromString(body(uploadOwn(suffix, by, "own.png", 300)).get("id").asText());
    }

    private ResultActions uploadOwn(String suffix, Cookie by, String name, int size) throws Exception {
        return upload(suffix, by, name, "image/png", file(TestImages.png(8, 8), size)).andExpect(status().isCreated());
    }

    private static byte[] file(byte[] head, int size) {
        byte[] out = new byte[Math.max(size, head.length)];
        Arrays.fill(out, (byte) 7);
        System.arraycopy(head, 0, out, 0, head.length);
        return out;
    }

    private Cookie member(StaffFixtures fixtures, UUID centerId, String email, String role) throws Exception {
        UUID id = fixtures.createStaff(email, "NONE");
        fixtures.addMember(centerId, id, role, "ACTIVE");
        return fixtures.login(email);
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private long count(String tableAndWhere) {
        return jdbc.queryForObject("SELECT count(*) FROM " + tableAndWhere, Long.class);
    }

    private long usedBytes(UUID centerId) {
        return jdbc.queryForList("SELECT used_bytes FROM media_usage WHERE center_id = ?", Long.class, centerId).stream().findFirst().orElse(0L);
    }

    private List<Path> storedFiles(UUID centerId) throws Exception {
        Path dir = PRIVATE_ROOT.resolve("centers").resolve(centerId.toString()).resolve("media");
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(dir)) {
            return files.filter(p -> !p.getFileName().toString().startsWith(".")).toList();
        }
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
            for (Future<T> f : futures) {
                results.add(f.get());
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    private void resetSettings() {
        jdbc.update("UPDATE platform_settings SET value = '2147483648' WHERE key = 'storage.quota_bytes'");
        jdbc.update("UPDATE platform_settings SET value = '5242880' WHERE key = 'media.max_image_bytes'");
        jdbc.update("UPDATE platform_settings SET value = '60' WHERE key = 'media.uploads_per_hour'");
        jdbc.update("UPDATE platform_settings SET value = '16000000' WHERE key = 'media.max_image_pixels'");
        jdbc.update("UPDATE platform_settings SET value = '120' WHERE key = 'media.stock_searches_per_hour'");
        jdbc.update("DELETE FROM rate_limits");
    }
}
