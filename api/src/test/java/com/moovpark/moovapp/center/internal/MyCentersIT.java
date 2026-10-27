package com.moovpark.moovapp.center.internal;

import com.moovpark.moovapp.testsupport.StaffFixtures;
import com.moovpark.moovapp.testsupport.TestDb;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Các trung tâm của người đang đăng nhập: web dùng để chuyển tới đúng trang quản trị sau khi đăng nhập. */
@SpringBootTest
@AutoConfigureMockMvc
class MyCentersIT {

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;
    StaffFixtures fixtures;

    @BeforeEach
    void setUp() {
        TestDb.resetStaffAndCenters(jdbc);
        fixtures = new StaffFixtures(mvc, jdbc, encoder);
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
    }

    @Test
    void onlyActiveMembershipsAreListedByNameWithTheirRoles() throws Exception {
        UUID staff = fixtures.createStaff("multi@example.com", "NONE");
        UUID zebra = center("zebra-english", "Zebra English");
        UUID alpha = center("alpha-math", "alpha Math");
        UUID pending = center("pending-center", "Pending");
        UUID removed = center("removed-center", "Removed");
        fixtures.addMember(zebra, staff, "OWNER", "ACTIVE");
        fixtures.addMember(alpha, staff, "TEACHER", "ACTIVE");
        fixtures.addMember(pending, staff, "TEACHER", "INVITED");
        fixtures.addMember(removed, staff, "TEACHER", "DISABLED");
        jdbc.update("UPDATE centers SET logo_url = '/api/public/files/x/logo.png' WHERE id = ?", zebra);
        Cookie cookie = fixtures.login("multi@example.com");

        mvc.perform(get("/api/me/centers").cookie(cookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].slug").value("alpha-math"))
                .andExpect(jsonPath("$[0].role").value("TEACHER"))
                .andExpect(jsonPath("$[0].kind").value("CENTER"))
                .andExpect(jsonPath("$[0].logoUrl").doesNotExist())
                .andExpect(jsonPath("$[1].slug").value("zebra-english"))
                .andExpect(jsonPath("$[1].role").value("OWNER"))
                .andExpect(jsonPath("$[1].logoUrl").value("/api/public/files/x/logo.png"));
    }

    @Test
    void someoneWithNoCenterGetsAnEmptyList() throws Exception {
        fixtures.createStaff("lonely@example.com", "NONE");

        mvc.perform(get("/api/me/centers").cookie(fixtures.login("lonely@example.com")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void theMoovLibraryShowsUpForItsOwners() throws Exception {
        UUID admin = fixtures.createStaff("admin@moov.test", "MOOV_ADMIN");
        UUID moov = jdbc.queryForObject("SELECT id FROM centers WHERE kind = 'MOOV'", UUID.class);
        fixtures.addMember(moov, admin, "OWNER", "ACTIVE");

        mvc.perform(get("/api/me/centers").cookie(fixtures.login("admin@moov.test")))
                .andExpect(jsonPath("$[0].slug").value("moov")).andExpect(jsonPath("$[0].kind").value("MOOV"));
    }

    @Test
    void itNeedsALogin() throws Exception {
        mvc.perform(get("/api/me/centers")).andExpect(status().isUnauthorized());
    }

    private UUID center(String slug, String name) {
        return jdbc.queryForObject("INSERT INTO centers (slug, name) VALUES (?, ?) RETURNING id", UUID.class, slug, name);
    }
}
