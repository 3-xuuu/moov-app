package com.moovpark.moovapp.content.internal;

import com.moovpark.moovapp.testsupport.StaffFixtures;
import com.moovpark.moovapp.testsupport.TestDb;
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

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class WorldControllerIT {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder encoder;
    StaffFixtures.Admin admin;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("UPDATE worlds SET active = true");
        admin = new StaffFixtures(mvc, jdbc, encoder).newAdmin();
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("UPDATE worlds SET active = true");
        TestDb.resetStaffAndCenters(jdbc);
    }

    @Test
    void publicListReturnsOnlyActiveWorldsAndCachesForAMinute() throws Exception {
        mvc.perform(get("/api/public/worlds"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "max-age=60, public"))
                .andExpect(jsonPath("$.length()").value(8));

        mvc.perform(patch("/api/moov-admin/worlds/sky").header("Origin", StaffFixtures.ORIGIN).cookie(admin.cookie())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"active\":false}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false));

        mvc.perform(get("/api/public/worlds"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(7));
    }

    @Test
    void adminEndpointRequiresMoovAdmin() throws Exception {
        mvc.perform(get("/api/moov-admin/worlds")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/moov-admin/worlds").cookie(admin.cookie()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(8));
    }
}
