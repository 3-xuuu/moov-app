package com.moovpark.moovapp.platform.internal;

import com.moovpark.moovapp.testsupport.StaffFixtures;
import com.moovpark.moovapp.testsupport.TestDb;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Khu Moov admin chỉ phục vụ ở trang Moov, kiểm tra trên một Tomcat THẬT (cổng ngẫu nhiên). MockMvc không đủ: nó không giải
 * mã đường dẫn và không chạy chuỗi bộ lọc của container như Tomcat, nên không tái hiện được hai lỗi từng lọt qua
 * {@code PlatformOnlyFilter}: đường dẫn mã hoá ("/api/moov%2Dadmin/...") và header {@code Forwarded} ghi đè host.
 * Request giả lập script ở subdomain trung tâm của một Moov admin đang đăng nhập (cookie dùng chung cả tên miền).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
class MoovAdminHostBoundaryRealServerIT {

    private static final String TENANT_HOST = "victim.app.moovpark.com";
    private static final String PLATFORM_HOST = "app.moovpark.com";

    @LocalServerPort
    int port;
    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;

    private final HttpClient http = HttpClient.newHttpClient();
    private String adminCookie;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        StaffFixtures fixtures = new StaffFixtures(mvc, jdbc, encoder);
        fixtures.createCenter("victim");
        String email = "admin-" + System.nanoTime() + "@moov.test";
        fixtures.createStaff(email, "MOOV_ADMIN");
        Cookie cookie = fixtures.login(email);
        adminCookie = cookie.getName() + "=" + cookie.getValue();
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
    }

    @Test
    void theAdminCanUseMoovAdminOnThePlatformHostOnly() throws Exception {
        assertThat(get("/api/moov-admin/centers", PLATFORM_HOST, null)).isEqualTo(200);
        assertThat(get("/api/moov-admin/centers", TENANT_HOST, null)).isEqualTo(404);
    }

    @Test
    void aPercentEncodedPathIsBlockedOnACenterHost() throws Exception {
        for (String path : new String[] {"/api/moov%2Dadmin/centers", "/api/moov%2dadmin/centers", "/api/%6Doov-admin/centers"}) {
            assertThat(get(path, TENANT_HOST, null)).as(path).isEqualTo(404);
            assertThat(get(path, PLATFORM_HOST, null)).as(path + " ở trang Moov vẫn dùng được").isEqualTo(200);
        }
    }

    @Test
    void aClientForwardedHeaderCannotTurnACenterHostIntoThePlatformHost() throws Exception {
        assertThat(get("/api/moov-admin/centers", TENANT_HOST, "host=" + PLATFORM_HOST)).isEqualTo(404);
        assertThat(get("/api/moov%2Dadmin/centers", TENANT_HOST, "host=" + PLATFORM_HOST + ";proto=https")).isEqualTo(404);
    }

    /** X-Forwarded-Prefix đổi getRequestURI(): bộ chặn phải vẫn nhận ra đường dẫn của Moov admin. */
    @Test
    void aForwardedPrefixDoesNotHideTheMoovAdminPath() throws Exception {
        assertThat(get("/api/moov-admin/centers", TENANT_HOST, null, "/foo")).isEqualTo(404);
        assertThat(get("/api/moov-admin/centers", PLATFORM_HOST, null, "/foo")).isEqualTo(200);
    }

    private int get(String rawPath, String host, String forwarded) throws Exception {
        return get(rawPath, host, forwarded, null);
    }

    /** Gọi như Caddy: Host/X-Forwarded-Host do proxy đặt; {@code forwarded} và {@code prefix} là header client tự gửi thêm. */
    private int get(String rawPath, String host, String forwarded, String prefix) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + rawPath))
                .header("X-Forwarded-Host", host).header("Cookie", adminCookie).GET();
        if (forwarded != null) {
            request.header("Forwarded", forwarded);
        }
        if (prefix != null) {
            request.header("X-Forwarded-Prefix", prefix);
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.discarding()).statusCode();
    }
}
