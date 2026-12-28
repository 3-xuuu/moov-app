package com.moovpark.moovapp.center.internal;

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

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Chính sách bảo mật riêng của trung tâm (V183): chỉ chủ trung tâm sửa, link phải là https, và host nào chỉ đọc được chính sách của trung tâm đó. */
@SpringBootTest
@AutoConfigureMockMvc
class PrivacyPolicyIT {

    private static final String ORIGIN = StaffFixtures.ORIGIN;
    private static final String HOST_A = "center-a.app.moovpark.com";
    private static final String HOST_B = "center-b.app.moovpark.com";
    private static final String ADMIN = "/api/admin/privacy-policy";
    private static final String PUBLIC = "/api/public/centers/current/privacy-policy";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    final ObjectMapper json = new ObjectMapper();

    StaffFixtures fixtures;
    UUID centerA;
    Cookie ownerA;
    Cookie ownerB;
    Cookie teacherA;

    @BeforeEach
    void setUp() throws Exception {
        jdbc.update("DELETE FROM rate_limits");
        TestDb.resetStaffAndCenters(jdbc);
        fixtures = new StaffFixtures(mvc, jdbc, encoder);
        centerA = fixtures.createCenter("center-a");
        UUID centerB = fixtures.createCenter("center-b");
        ownerA = member(centerA, "owner-a@example.com", "OWNER");
        ownerB = member(centerB, "owner-b@example.com", "OWNER");
        teacherA = member(centerA, "teacher-a@example.com", "TEACHER");
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
    }

    @Test
    void ownerSavesALinkThenTextThenRemovesIt() throws Exception {
        save(ownerA, HOST_A, "https://example.com/privacy?lang=vi", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.url").value("https://example.com/privacy?lang=vi")).andExpect(jsonPath("$.updatedAt").exists());
        current(HOST_A).andExpect(jsonPath("$.privacyPolicyUrl").value("https://example.com/privacy?lang=vi")).andExpect(jsonPath("$.hasPrivacyPolicyText").value(false));

        save(ownerA, HOST_A, "", "  Dòng một\r\n\r\nDòng hai  ").andExpect(status().isOk())
                .andExpect(jsonPath("$.url").doesNotExist()).andExpect(jsonPath("$.text").value("Dòng một\n\nDòng hai"));
        read(HOST_A).andExpect(status().isOk()).andExpect(jsonPath("$.text").value("Dòng một\n\nDòng hai"));
        // Trang nào cũng gọi /current: chỉ báo có văn bản, không mang cả văn bản.
        String body = current(HOST_A).andExpect(jsonPath("$.hasPrivacyPolicyText").value(true)).andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("Dòng một");
        mvc.perform(get(ADMIN).header("X-Forwarded-Host", HOST_A).cookie(ownerA)).andExpect(jsonPath("$.text").value("Dòng một\n\nDòng hai"));

        save(ownerA, HOST_A, null, "   ").andExpect(status().isOk()).andExpect(jsonPath("$.text").doesNotExist()).andExpect(jsonPath("$.updatedAt").doesNotExist());
        current(HOST_A).andExpect(jsonPath("$.hasPrivacyPolicyText").value(false)).andExpect(jsonPath("$.privacyPolicyUrl").doesNotExist());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE action = 'center.privacy_policy_update' AND center_id = ?", Integer.class, centerA)).isEqualTo(3);
    }

    @Test
    void onlyTheOwnerOfThisCenterMayReadOrChangeTheSetting() throws Exception {
        save(teacherA, HOST_A, "https://example.com/p", null).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mvc.perform(get(ADMIN).header("X-Forwarded-Host", HOST_A).cookie(teacherA)).andExpect(status().isForbidden());
        save(ownerB, HOST_A, "https://example.com/p", null).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_A_MEMBER"));
        mvc.perform(get(ADMIN).header("X-Forwarded-Host", HOST_A).cookie(ownerB)).andExpect(status().isForbidden());
        read(HOST_A).andExpect(jsonPath("$.url").doesNotExist());
    }

    @Test
    void badInputIsRefusedAndNothingIsSaved() throws Exception {
        for (String url : new String[] {"http://example.com/p", "javascript:alert(1)", "https://", "https:///p", "https://user:pw@example.com/p",
                "https://exa mple.com", "example.com/privacy", "//example.com/p", "https://example.com/" + "a".repeat(500)}) {
            save(ownerA, HOST_A, url, null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PRIVACY_POLICY_URL_INVALID"));
        }
        save(ownerA, HOST_A, "https://example.com/p", "Chữ").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PRIVACY_POLICY_BOTH"));
        save(ownerA, HOST_A, null, "<b>x</b>").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PRIVACY_POLICY_TEXT_INVALID"));
        save(ownerA, HOST_A, null, "a".repeat(20_001)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PRIVACY_POLICY_TEXT_TOO_LONG"));
        read(HOST_A).andExpect(jsonPath("$.url").doesNotExist()).andExpect(jsonPath("$.text").doesNotExist());
        save(ownerA, HOST_A, null, "a".repeat(20_000)).andExpect(status().isOk());
    }

    @Test
    void thePublicReadReturnsOnlyTheHostsCenter() throws Exception {
        save(ownerA, HOST_A, null, "Của A").andExpect(status().isOk());
        save(ownerB, HOST_B, "https://b.example.com/p", null).andExpect(status().isOk());

        read(HOST_A).andExpect(jsonPath("$.text").value("Của A")).andExpect(jsonPath("$.url").doesNotExist());
        read(HOST_B).andExpect(jsonPath("$.url").value("https://b.example.com/p")).andExpect(jsonPath("$.text").doesNotExist());
        read("khong-co.app.moovpark.com").andExpect(status().isNotFound());
        read("moov.app.moovpark.com").andExpect(status().isNotFound());
        // Trung tâm bị khoá vẫn giữ dữ liệu học sinh: chính sách vẫn đọc được.
        jdbc.update("UPDATE centers SET status = 'SUSPENDED' WHERE id = ?", centerA);
        read(HOST_A).andExpect(status().isOk()).andExpect(jsonPath("$.text").value("Của A"));
    }

    private ResultActions save(Cookie who, String host, String url, String text) throws Exception {
        Map<String, String> body = new HashMap<>();
        body.put("url", url);
        body.put("text", text);
        return mvc.perform(put(ADMIN).header("X-Forwarded-Host", host).header("Origin", ORIGIN).cookie(who)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private ResultActions read(String host) throws Exception {
        return mvc.perform(get(PUBLIC).header("X-Forwarded-Host", host));
    }

    private ResultActions current(String host) throws Exception {
        return mvc.perform(get("/api/public/centers/current").header("X-Forwarded-Host", host)).andExpect(status().isOk());
    }

    private Cookie member(UUID center, String email, String role) throws Exception {
        UUID id = fixtures.createStaff(email, "NONE");
        fixtures.addMember(center, id, role, "ACTIVE");
        return fixtures.login(email);
    }
}
