package com.moovpark.moovapp.center.internal;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Có đặt MOOV_BOOTSTRAP_ADMIN_EMAIL: tạo trung tâm MOOV và Moov admin đầu tiên. */
@SpringBootTest(properties = "moovapp.bootstrap.admin-email=Boss@Moov.test")
@AutoConfigureMockMvc
class MoovBootstrapIT {

    private static final String ORIGIN = "https://app.moovpark.com";

    @Autowired
    MoovBootstrap bootstrap;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    com.moovpark.moovapp.notification.EmailOutbox outbox;
    @Autowired
    MockMvc mvc;

    /** Đưa DB về trạng thái chưa bootstrap, rồi từng test tự gọi bootstrap(). */
    @BeforeEach
    void reset() {
        jdbc.update("DELETE FROM email_outbox");
        jdbc.update("DELETE FROM staff_tokens");
        jdbc.update("DELETE FROM refresh_tokens");
        jdbc.update("DELETE FROM center_members");
        jdbc.update("DELETE FROM staff_users");
        jdbc.update("DELETE FROM centers WHERE kind = 'MOOV'");
        jdbc.update("DELETE FROM rate_limits");
    }

    @Test
    void firstStartCreatesTheMoovCenterAndTheFirstAdmin() {
        bootstrap.bootstrap();

        assertThat(jdbc.queryForMap("SELECT slug, name, kind, status, locale FROM centers WHERE kind = 'MOOV'"))
                .containsEntry("slug", "moov").containsEntry("name", "Moov").containsEntry("kind", "MOOV")
                .containsEntry("status", "ACTIVE").containsEntry("locale", "vi");
        assertThat(jdbc.queryForMap("SELECT email, platform_role, password_hash, email_verified_at, full_name FROM staff_users"))
                .containsEntry("email", "boss@moov.test").containsEntry("platform_role", "MOOV_ADMIN")
                .containsEntry("password_hash", null).containsEntry("email_verified_at", null).containsEntry("full_name", "Moov Admin");
        assertThat(jdbc.queryForMap("SELECT m.role, m.status FROM center_members m JOIN centers c ON c.id = m.center_id WHERE c.kind = 'MOOV'"))
                .containsEntry("role", "OWNER").containsEntry("status", "ACTIVE");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM staff_tokens WHERE purpose = 'SET_PASSWORD'", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForMap("SELECT to_email, template FROM email_outbox"))
                .containsEntry("to_email", "boss@moov.test").containsEntry("template", "admin-welcome");
    }

    @Test
    void runningAgainChangesNothing() {
        bootstrap.bootstrap();

        bootstrap.bootstrap();
        bootstrap.bootstrap();

        assertThat(count("centers WHERE kind = 'MOOV'")).isEqualTo(1);
        assertThat(count("staff_users WHERE platform_role = 'MOOV_ADMIN'")).isEqualTo(1);
        assertThat(count("email_outbox")).isEqualTo(1);
        assertThat(count("staff_tokens")).isEqualTo(1);
    }

    @Test
    void severalInstancesStartingAtOnceCreateEverythingExactlyOnce() throws Exception {
        int instances = 6;
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(instances);
        List<Future<?>> runs = new ArrayList<>();
        for (int i = 0; i < instances; i++) {
            runs.add(pool.submit(() -> {
                start.await();
                bootstrap.bootstrap();
                return null;
            }));
        }
        start.countDown();
        for (Future<?> run : runs) {
            run.get(); // không instance nào được ném lỗi
        }
        pool.shutdown();

        assertThat(count("centers WHERE kind = 'MOOV'")).isEqualTo(1);
        assertThat(count("staff_users WHERE platform_role = 'MOOV_ADMIN'")).isEqualTo(1);
        assertThat(count("email_outbox")).isEqualTo(1);
    }

    @Test
    void theEmailedLinkLetsTheAdminSetAPasswordAndSignIn() throws Exception {
        bootstrap.bootstrap();
        String url = outbox.revealValue("setPasswordUrl", jdbc.queryForObject("SELECT payload->>'setPasswordUrl' FROM email_outbox", String.class));
        assertThat(url).startsWith("https://app.moovpark.com/set-password?token=");
        String token = url.substring(url.indexOf("token=") + 6);

        mvc.perform(post("/api/auth/set-password").header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + token + "\",\"password\":\"admin-password-1\"}"))
                .andExpect(status().isNoContent());
        MvcResult login = mvc.perform(post("/api/auth/login").header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"boss@moov.test\",\"password\":\"admin-password-1\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.platformRole").value("MOOV_ADMIN")).andReturn();

        String access = login.getResponse().getHeaders("Set-Cookie").stream().filter(h -> h.startsWith("moov_at=")).findFirst().orElseThrow();
        mvc.perform(get("/api/auth/me").cookie(new jakarta.servlet.http.Cookie("moov_at", access.substring(8, access.indexOf(';')))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.platformRole").value("MOOV_ADMIN"));
    }

    @Test
    void anExistingAdminIsNeverReplacedByANewConfiguredEmail() {
        jdbc.update("INSERT INTO centers (kind, slug, name) VALUES ('MOOV', 'moov', 'Moov')");
        jdbc.update("INSERT INTO staff_users (email, full_name, platform_role) VALUES ('old-admin@moov.test', 'Old', 'MOOV_ADMIN')");

        bootstrap.bootstrap();

        assertThat(count("staff_users")).isEqualTo(1);
        assertThat(count("email_outbox")).isZero();
    }

    @Test
    void anEmailThatAlreadyBelongsToAnAccountIsNotPromoted() {
        jdbc.update("INSERT INTO staff_users (email, full_name) VALUES ('boss@moov.test', 'Center Owner')");

        bootstrap.bootstrap();

        assertThat(jdbc.queryForObject("SELECT platform_role FROM staff_users WHERE email = 'boss@moov.test'", String.class)).isEqualTo("NONE");
        assertThat(count("staff_users WHERE platform_role = 'MOOV_ADMIN'")).isZero();
        assertThat(count("email_outbox")).isZero();
        assertThat(count("centers WHERE kind = 'MOOV'")).as("trung tâm MOOV vẫn được tạo").isEqualTo(1);
    }

    private int count(String fromWhere) {
        return jdbc.queryForObject("SELECT count(*) FROM " + fromWhere, Integer.class);
    }
}
