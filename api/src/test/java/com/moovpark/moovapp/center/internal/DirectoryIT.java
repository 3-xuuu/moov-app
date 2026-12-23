package com.moovpark.moovapp.center.internal;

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

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Danh bạ trung tâm công khai (V22): trung tâm tự bật, chỉ trung tâm thuê đang ACTIVE mới lộ, và chủ trung tâm A không
 * đọc, không sửa được cấu hình của B.
 */
@SpringBootTest
@AutoConfigureMockMvc
class DirectoryIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String PLATFORM = "app.moovpark.com";
    private static final String HOST_A = "center-a.app.moovpark.com";
    private static final String HOST_B = "center-b.app.moovpark.com";
    private static final String LISTED_A = "{\"listed\":true,\"description\":\"Tiếng Anh cho bé\",\"subjects\":[\"Tiếng Anh\",\"Cambridge\"]}";
    private static final String LISTED_B = "{\"listed\":true,\"description\":\"Toán tư duy\",\"subjects\":[\"Toán\"]}";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    DirectoryService directory;
    final ObjectMapper json = new ObjectMapper();

    StaffFixtures fixtures;
    UUID centerA;
    UUID centerB;
    Cookie ownerA;
    Cookie ownerB;
    Cookie teacherA;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        centerB = fixtures.createCenter("center-b");
        jdbc.update("UPDATE centers SET billing_country = 'SG' WHERE id = ?", centerB);
        ownerA = member(centerA, "owner-a@example.com", "OWNER");
        ownerB = member(centerB, "owner-b@example.com", "OWNER");
        teacherA = member(centerA, "teacher-a@example.com", "TEACHER");
        jdbc.update("UPDATE platform_settings SET value = '6' WHERE key = 'directory.max_subjects'");
        jdbc.update("UPDATE platform_settings SET value = '120' WHERE key = 'directory.searches_per_minute'");
        jdbc.update("DELETE FROM rate_limits");
        directory.evictFacets();
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
    }

    // ── Mặc định và bật/tắt ───────────────────────────────────────────────────

    @Test
    void noCenterIsListedUntilItsOwnerTurnsItOn() throws Exception {
        search("").andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0)).andExpect(jsonPath("$.items").isEmpty())
                .andExpect(jsonPath("$.countries").isEmpty()).andExpect(jsonPath("$.subjects").isEmpty());
        mvc.perform(get("/api/admin/directory").header("X-Forwarded-Host", HOST_A).cookie(ownerA))
                .andExpect(status().isOk()).andExpect(jsonPath("$.listed").value(false))
                .andExpect(jsonPath("$.description").doesNotExist()).andExpect(jsonPath("$.subjects").isEmpty());
    }

    @Test
    void aListedCenterShowsOnlyWhatAnyVisitorMaySee() throws Exception {
        jdbc.update("UPDATE centers SET credit_balance = 77, primary_color = '#ff8800' WHERE id = ?", centerA);
        update(ownerA, HOST_A, LISTED_A).andExpect(status().isOk()).andExpect(jsonPath("$.listed").value(true));

        JsonNode page = body(search("").andExpect(status().isOk()));

        assertThat(page.get("total").asInt()).isEqualTo(1);
        JsonNode entry = page.get("items").get(0);
        assertThat(entry.fieldNames()).toIterable()
                .containsExactlyInAnyOrder("slug", "origin", "name", "logoUrl", "primaryColor", "description", "country", "subjects");
        assertThat(entry.get("slug").asText()).isEqualTo("center-a");
        assertThat(entry.get("name").asText()).isEqualTo("Center center-a");
        assertThat(entry.get("primaryColor").asText()).isEqualTo("#ff8800");
        assertThat(entry.get("country").asText()).isEqualTo("VN");
        assertThat(texts(entry.get("subjects"))).containsExactly("Tiếng Anh", "Cambridge");
        assertThat(page.toString()).doesNotContain("77");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'center.directory_update' AND center_id = ?", Integer.class, centerA)).isEqualTo(1);
    }

    @Test
    void turningItOffHidesTheCenterButKeepsWhatWasTyped() throws Exception {
        update(ownerA, HOST_A, LISTED_A).andExpect(status().isOk());

        update(ownerA, HOST_A, LISTED_A.replace("\"listed\":true", "\"listed\":false")).andExpect(status().isOk());

        search("").andExpect(jsonPath("$.total").value(0));
        mvc.perform(get("/api/admin/directory").header("X-Forwarded-Host", HOST_A).cookie(ownerA))
                .andExpect(jsonPath("$.listed").value(false)).andExpect(jsonPath("$.description").value("Tiếng Anh cho bé"));
    }

    @Test
    void suspendedClosedAndMoovCentersNeverShow() throws Exception {
        update(ownerA, HOST_A, LISTED_A).andExpect(status().isOk());
        update(ownerB, HOST_B, LISTED_B).andExpect(status().isOk());
        search("").andExpect(jsonPath("$.total").value(2));

        jdbc.update("UPDATE centers SET status = 'SUSPENDED' WHERE id = ?", centerA);
        directory.evictFacets();
        search("").andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].slug").value("center-b"))
                .andExpect(jsonPath("$.countries.length()").value(1)).andExpect(jsonPath("$.subjects.length()").value(1));
        jdbc.update("UPDATE centers SET status = 'CLOSED' WHERE id = ?", centerB);
        search("").andExpect(jsonPath("$.total").value(0));

        // Trung tâm MOOV (kho giáo trình, không có app học sinh) không bật được, và dù dữ liệu bị bật tay vẫn không lộ.
        UUID moov = jdbc.queryForObject("SELECT id FROM centers WHERE kind = 'MOOV'", UUID.class);
        Cookie moovOwner = member(moov, "moov-owner@example.com", "OWNER");
        update(moovOwner, "moov.app.moovpark.com", LISTED_B).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("DIRECTORY_NOT_AVAILABLE"));
        jdbc.update("UPDATE centers SET directory_listed = true, directory_description = 'x' WHERE id = ?", moov);
        search("").andExpect(jsonPath("$.total").value(0));
    }

    // ── Trang riêng một trung tâm ─────────────────────────────────────────────

    @Test
    void oneCenterPageShowsTheSameCardAndHidesWhatTheListHides() throws Exception {
        update(ownerA, HOST_A, LISTED_A).andExpect(status().isOk());
        jdbc.update("UPDATE centers SET credit_balance = 77 WHERE id = ?", centerA);

        JsonNode entry = body(one("center-a").andExpect(status().isOk()));
        assertThat(entry.fieldNames()).toIterable()
                .containsExactlyInAnyOrder("slug", "origin", "name", "logoUrl", "primaryColor", "description", "country", "subjects");
        assertThat(entry.get("slug").asText()).isEqualTo("center-a");
        assertThat(texts(entry.get("subjects"))).containsExactly("Tiếng Anh", "Cambridge");
        assertThat(entry.toString()).doesNotContain("77");

        // Chưa bật, bị Moov gỡ, không hoạt động, MOOV, slug sai dạng và slug lạ: cùng một 404.
        one("center-b").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CENTER_NOT_FOUND"));
        jdbc.update("UPDATE centers SET directory_blocked = true WHERE id = ?", centerA);
        one("center-a").andExpect(status().isNotFound());
        jdbc.update("UPDATE centers SET directory_blocked = false, status = 'SUSPENDED' WHERE id = ?", centerA);
        one("center-a").andExpect(status().isNotFound());
        jdbc.update("UPDATE centers SET status = 'ACTIVE' WHERE id = ?", centerA);
        one("center-a").andExpect(status().isOk());
        jdbc.update("UPDATE centers SET directory_listed = true, directory_description = 'x' WHERE kind = 'MOOV'");
        one("moov").andExpect(status().isNotFound());
        one("Center-A").andExpect(status().isNotFound());
        one("a").andExpect(status().isNotFound());
        one("khong-co-trung-tam-nay").andExpect(status().isNotFound());
    }

    @Test
    void oneCenterPageIsRateLimitedLikeTheList() throws Exception {
        update(ownerA, HOST_A, LISTED_A).andExpect(status().isOk());
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'directory.searches_per_minute'");
        one("center-a").andExpect(status().isOk());
        one("center-a").andExpect(status().isOk());
        one("center-a").andExpect(status().isTooManyRequests());
    }

    // ── Tìm và lọc ────────────────────────────────────────────────────────────

    @Test
    void searchByNameCountryAndSubjectIgnoresCaseAndTreatsWildcardsAsText() throws Exception {
        update(ownerA, HOST_A, LISTED_A).andExpect(status().isOk());
        update(ownerB, HOST_B, LISTED_B).andExpect(status().isOk());

        search("?q=CENTER-A").andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].slug").value("center-a"));
        search("?country=sg").andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].slug").value("center-b"));
        search("?subject=cambridge").andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].slug").value("center-a"));
        search("?subject=cambridge&country=SG").andExpect(jsonPath("$.total").value(0));
        search("?q=%25").andExpect(jsonPath("$.total").value(0));
        search("?q=_enter").andExpect(jsonPath("$.total").value(0));
        // Bộ lọc luôn liệt kê mọi giá trị đang có, không co lại theo kết quả đang lọc.
        search("?q=center-a").andExpect(jsonPath("$.countries.length()").value(2)).andExpect(jsonPath("$.subjects.length()").value(3));
    }

    @Test
    void searchAndOrderUseTheNameParentsSeeOnTheCard() throws Exception {
        update(ownerA, HOST_A, LISTED_A).andExpect(status().isOk());
        update(ownerB, HOST_B, LISTED_B).andExpect(status().isOk());
        // center-a đặt tên app: thẻ hiện "Zebra English", nên tìm và xếp theo tên đó, không theo tên trung tâm.
        jdbc.update("UPDATE centers SET app_name = 'Zebra English' WHERE id = ?", centerA);

        search("?q=zebra").andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].name").value("Zebra English"));
        // Không cần gõ dấu, và gõ dấu hay hoa thường đều ra cùng kết quả (vn_fold, V25).
        jdbc.update("UPDATE centers SET app_name = 'Anh Ngữ Đông Hà' WHERE id = ?", centerB);
        search("?q=anh ngu dong ha").andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].slug").value("center-b"));
        search("?q=ĐÔNG HÀ").andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].slug").value("center-b"));
        search("?q=đông").andExpect(jsonPath("$.total").value(1));
        // Tên lưu dạng tổ hợp (NFD, như gõ Unikey "Unicode tổ hợp" hay dán từ macOS) vẫn tìm được không dấu (V26).
        jdbc.update("UPDATE centers SET app_name = ? WHERE id = ?", java.text.Normalizer.normalize("Anh Ngữ Đông Hà", java.text.Normalizer.Form.NFD), centerB);
        search("?q=anh ngu dong ha").andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].slug").value("center-b"));
        search("?q=Anh Ngữ").andExpect(jsonPath("$.total").value(1));
        jdbc.update("UPDATE centers SET app_name = NULL WHERE id = ?", centerB);
        search("?q=center-a").andExpect(jsonPath("$.total").value(0));
        search("").andExpect(jsonPath("$.items[0].slug").value("center-b")).andExpect(jsonPath("$.items[1].slug").value("center-a"));
    }

    @Test
    void controlCharactersAndDecomposedAccentsAreNormalized() throws Exception {
        // "Toán" gõ dạng tổ hợp (NFD, như macOS) phải là cùng một môn với dạng dựng sẵn (NFC).
        String decomposed = "Toa\u0301n";
        update(ownerA, HOST_A, "{\"listed\":true,\"description\":\"Dòng 1\\u0000\\nDòng 2\",\"subjects\":[\"" + decomposed + "\\u0000\"]}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.description").value("Dòng 1 Dòng 2"))
                .andExpect(jsonPath("$.subjects[0]").value("Toán"));
        update(ownerB, HOST_B, LISTED_B).andExpect(status().isOk());

        search("").andExpect(jsonPath("$.subjects.length()").value(1)).andExpect(jsonPath("$.subjects[0]").value("Toán"));
        mvc.perform(get("/api/public/directory").param("subject", decomposed).header("X-Forwarded-Host", PLATFORM))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(2));
        mvc.perform(get("/api/public/directory").param("q", "\u0000").header("X-Forwarded-Host", PLATFORM))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(2));
        mvc.perform(get("/api/public/directory").param("subject", "toán\u0000").header("X-Forwarded-Host", PLATFORM))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(2));
    }

    @Test
    void pagingIsStableAndOutOfRangeValuesAreClamped() throws Exception {
        update(ownerA, HOST_A, LISTED_A).andExpect(status().isOk());
        update(ownerB, HOST_B, LISTED_B).andExpect(status().isOk());

        search("?size=1").andExpect(jsonPath("$.total").value(2)).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].slug").value("center-a"));
        search("?size=1&page=1").andExpect(jsonPath("$.items[0].slug").value("center-b"));
        search("?size=100000&page=-5").andExpect(status().isOk()).andExpect(jsonPath("$.size").value(DirectoryController.MAX_PAGE_SIZE))
                .andExpect(jsonPath("$.page").value(0));
    }

    // ── Kiểm tra dữ liệu ──────────────────────────────────────────────────────

    @Test
    void turningItOnNeedsADescription() throws Exception {
        for (String body : List.of("{\"listed\":true}", "{\"listed\":true,\"description\":\"  \"}")) {
            update(ownerA, HOST_A, body).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("DIRECTORY_INCOMPLETE"));
        }
        search("").andExpect(jsonPath("$.total").value(0));
    }

    @Test
    void theCountryIsTheCentersOwnAndCannotBeSetHere() throws Exception {
        // Tab mở từ trước bản này còn gửi "region"; "country" gửi lên cũng bị bỏ qua: quốc gia chỉ đổi ở mục Thương hiệu.
        update(ownerA, HOST_A, "{\"listed\":true,\"description\":\"Có giới thiệu\",\"region\":\"HCMC\",\"country\":\"SG\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.country").value("VN")).andExpect(jsonPath("$.region").doesNotExist());
        search("?country=VN").andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].country").value("VN"));
        search("?country=SG").andExpect(jsonPath("$.total").value(0));
        // Cột cũ không được để trống khi trung tâm đã lên danh bạ: bản trước V159 lỗi khi gặp null (lùi bản). Chữ đã gõ thì giữ.
        assertThat(jdbc.queryForObject("SELECT directory_region FROM centers WHERE id = ?", String.class, centerA)).isEqualTo("VN");
        jdbc.update("UPDATE centers SET directory_region = 'TP. HCM' WHERE id = ?", centerA);
        update(ownerA, HOST_A, LISTED_A).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT directory_region FROM centers WHERE id = ?", String.class, centerA)).isEqualTo("TP. HCM");
        // Không phải mã nước: không có kết quả, không lỗi (trang công khai).
        search("?country=HCMC").andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
    }

    @Test
    void htmlOverlongTextAndTooManySubjectsAreRefused() throws Exception {
        for (String body : List.of("{}", "{\"listed\":false,\"description\":\"<script>alert(1)</script>\"}",
                "{\"listed\":false,\"subjects\":[\"<i>Toán</i>\"]}",
                "{\"listed\":false,\"description\":\"" + "x".repeat(501) + "\"}",
                "{\"listed\":false,\"subjects\":[\"" + "x".repeat(41) + "\"]}")) {
            update(ownerA, HOST_A, body).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        }
        assertThat(jdbc.queryForObject("SELECT directory_description IS NULL AND directory_subjects = '[]'::jsonb FROM centers WHERE id = ?", Boolean.class, centerA)).isTrue();
    }

    @Test
    void subjectsAreTrimmedAndDeduplicated() throws Exception {
        update(ownerA, HOST_A, "{\"listed\":false,\"subjects\":[\"  Toán \",\"toán\",\"  \",\"Tiếng Anh\"]}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.subjects.length()").value(2))
                .andExpect(jsonPath("$.subjects[0]").value("Toán")).andExpect(jsonPath("$.subjects[1]").value("Tiếng Anh"));
    }

    @Test
    void theSubjectLimitComesFromPlatformSettings() throws Exception {
        String seven = "{\"listed\":false,\"subjects\":[\"1\",\"2\",\"3\",\"4\",\"5\",\"6\",\"7\"]}";
        update(ownerA, HOST_A, seven).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("DIRECTORY_TOO_MANY_SUBJECTS"));
        mvc.perform(get("/api/admin/directory").header("X-Forwarded-Host", HOST_A).cookie(ownerA)).andExpect(jsonPath("$.maxSubjects").value(6));

        jdbc.update("UPDATE platform_settings SET value = '7' WHERE key = 'directory.max_subjects'");
        update(ownerA, HOST_A, seven).andExpect(status().isOk()).andExpect(jsonPath("$.subjects.length()").value(7))
                .andExpect(jsonPath("$.maxSubjects").value(7));
    }

    @Test
    void searchesAreRateLimitedPerClientIpBySetting() throws Exception {
        jdbc.update("UPDATE platform_settings SET value = '2' WHERE key = 'directory.searches_per_minute'");

        for (int i = 0; i < 2; i++) {
            mvc.perform(get("/api/public/directory").header("X-Client-IP", "203.0.113.7")).andExpect(status().isOk());
        }
        mvc.perform(get("/api/public/directory").header("X-Client-IP", "203.0.113.7"))
                .andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("RATE_LIMITED"));
        // Người xem khác (IP khác) không bị ảnh hưởng.
        mvc.perform(get("/api/public/directory").header("X-Client-IP", "203.0.113.8")).andExpect(status().isOk());
    }

    @Test
    void filtersAreCachedBrieflyAndRefreshedWhenACenterChangesItsListing() throws Exception {
        update(ownerA, HOST_A, LISTED_A).andExpect(status().isOk());
        search("").andExpect(jsonPath("$.countries.length()").value(1));

        // Thay đổi không qua service (đổi trạng thái): danh sách đúng ngay, bộ lọc còn giữ tới khi cache hết hạn.
        jdbc.update("UPDATE centers SET status = 'SUSPENDED' WHERE id = ?", centerA);
        search("").andExpect(jsonPath("$.total").value(0)).andExpect(jsonPath("$.countries.length()").value(1));

        // Chủ trung tâm lưu danh bạ thì bộ lọc tính lại ngay.
        update(ownerB, HOST_B, LISTED_B).andExpect(status().isOk());
        search("").andExpect(jsonPath("$.countries.length()").value(1)).andExpect(jsonPath("$.countries[0]").value("SG"));
    }

    // ── Moov admin gỡ khỏi danh bạ ────────────────────────────────────────────

    @Test
    void moovAdminRemovesACenterFromTheDirectoryAndPutsItBack() throws Exception {
        StaffFixtures.Admin admin = fixtures.newAdmin();
        update(ownerA, HOST_A, LISTED_A).andExpect(status().isOk());
        search("").andExpect(jsonPath("$.total").value(1));

        block(admin.cookie(), centerA, "{\"blocked\":true,\"reason\":\"Nội dung quảng cáo sai\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.listed").value(true)).andExpect(jsonPath("$.blocked").value(true));

        search("").andExpect(jsonPath("$.total").value(0)).andExpect(jsonPath("$.countries").isEmpty());
        // Chủ trung tâm thấy mình bị gỡ, và tự bật lại không có tác dụng.
        mvc.perform(get("/api/admin/directory").header("X-Forwarded-Host", HOST_A).cookie(ownerA))
                .andExpect(jsonPath("$.listed").value(true)).andExpect(jsonPath("$.blocked").value(true));
        update(ownerA, HOST_A, LISTED_A).andExpect(status().isOk()).andExpect(jsonPath("$.blocked").value(true));
        search("").andExpect(jsonPath("$.total").value(0));
        assertThat(jdbc.queryForObject("SELECT payload->>'reason' FROM audit_log WHERE action = 'center.directory_block' AND center_id = ?", String.class, centerA))
                .isEqualTo("Nội dung quảng cáo sai");

        block(admin.cookie(), centerA, "{\"blocked\":false,\"reason\":\"Đã sửa nội dung\"}").andExpect(jsonPath("$.blocked").value(false));
        search("").andExpect(jsonPath("$.total").value(1));
        mvc.perform(get("/api/moov-admin/centers/" + centerA + "/directory").cookie(admin.cookie()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.listed").value(true)).andExpect(jsonPath("$.blocked").value(false));
    }

    @Test
    void onlyMoovAdminsModerateAndAReasonIsRequired() throws Exception {
        StaffFixtures.Admin admin = fixtures.newAdmin();
        String body = "{\"blocked\":true,\"reason\":\"Lý do hợp lệ\"}";

        block(ownerA, centerA, body).andExpect(status().isForbidden());
        mvc.perform(get("/api/moov-admin/centers/" + centerA + "/directory").cookie(ownerA)).andExpect(status().isForbidden());
        mvc.perform(put("/api/moov-admin/centers/" + centerA + "/directory").header("Origin", ORIGIN)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isUnauthorized());
        for (String bad : List.of("{\"blocked\":true}", "{\"blocked\":true,\"reason\":\"x\"}", "{\"reason\":\"Thiếu trường blocked\"}")) {
            block(admin.cookie(), centerA, bad).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        }
        block(admin.cookie(), UUID.randomUUID(), body).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CENTER_NOT_FOUND"));
        assertThat(jdbc.queryForObject("SELECT directory_blocked FROM centers WHERE id = ?", Boolean.class, centerA)).isFalse();
    }

    // ── Quyền ─────────────────────────────────────────────────────────────────

    @Test
    void aTeacherCannotReadOrChangeTheDirectorySettings() throws Exception {
        mvc.perform(get("/api/admin/directory").header("X-Forwarded-Host", HOST_A).cookie(teacherA))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        update(teacherA, HOST_A, LISTED_A).andExpect(status().isForbidden());
        search("").andExpect(jsonPath("$.total").value(0));
    }

    @Test
    void centerAOwnerCannotReadOrChangeCenterBSettings() throws Exception {
        update(ownerB, HOST_B, LISTED_B).andExpect(status().isOk());

        mvc.perform(get("/api/admin/directory").header("X-Forwarded-Host", HOST_B).cookie(ownerA)).andExpect(status().isForbidden());
        update(ownerA, HOST_B, "{\"listed\":false,\"description\":\"Hacked\"}").andExpect(status().isForbidden());

        mvc.perform(get("/api/admin/directory").header("X-Forwarded-Host", HOST_B).cookie(ownerB))
                .andExpect(jsonPath("$.listed").value(true)).andExpect(jsonPath("$.description").value("Toán tư duy"));
        assertThat(jdbc.queryForObject("SELECT directory_listed FROM centers WHERE id = ?", Boolean.class, centerA)).isFalse();
    }

    @Test
    void anonymousCallersCannotUseTheAdminEndpointsButCanSearch() throws Exception {
        mvc.perform(get("/api/admin/directory").header("X-Forwarded-Host", HOST_A)).andExpect(status().isUnauthorized());
        mvc.perform(put("/api/admin/directory").header("X-Forwarded-Host", HOST_A).header("Origin", ORIGIN)
                .contentType(MediaType.APPLICATION_JSON).content(LISTED_A)).andExpect(status().isUnauthorized());
        update(ownerA, PLATFORM, LISTED_A).andExpect(status().isNotFound());
        // Danh bạ không theo host: trang phụ huynh gọi từ app.moovpark.com, và mở từ subdomain trung tâm cũng ra cùng kết quả.
        mvc.perform(get("/api/public/directory").header("X-Forwarded-Host", HOST_A)).andExpect(status().isOk());
    }

    // ── Hỗ trợ ────────────────────────────────────────────────────────────────

    private Cookie member(UUID centerId, String email, String role) throws Exception {
        UUID id = fixtures.createStaff(email, "NONE");
        fixtures.addMember(centerId, id, role, "ACTIVE");
        return fixtures.login(email);
    }

    private ResultActions one(String slug) throws Exception {
        return mvc.perform(get("/api/public/directory/" + slug).header("X-Forwarded-Host", PLATFORM));
    }

    private ResultActions search(String query) throws Exception {
        return mvc.perform(get("/api/public/directory" + query).header("X-Forwarded-Host", PLATFORM));
    }

    private ResultActions update(Cookie cookie, String host, String body) throws Exception {
        return mvc.perform(put("/api/admin/directory").header("X-Forwarded-Host", host).header("Origin", ORIGIN).cookie(cookie)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions block(Cookie cookie, UUID centerId, String body) throws Exception {
        return mvc.perform(put("/api/moov-admin/centers/" + centerId + "/directory").header("X-Forwarded-Host", PLATFORM).header("Origin", ORIGIN)
                .cookie(cookie).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
    }

    private static List<String> texts(JsonNode array) {
        List<String> out = new ArrayList<>();
        array.forEach(node -> out.add(node.asText()));
        return out;
    }
}
