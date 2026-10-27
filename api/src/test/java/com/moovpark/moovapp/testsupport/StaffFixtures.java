package com.moovpark.moovapp.testsupport;

import jakarta.servlet.http.Cookie;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Tạo nhân sự và đăng nhập thật qua {@code /api/auth/login}, để test dùng đúng cookie như trình duyệt. */
public class StaffFixtures {

    public static final String PASSWORD = "fixture-password-1";
    public static final String ORIGIN = "https://app.moovpark.com";

    private final MockMvc mvc;
    private final JdbcTemplate jdbc;
    private final PasswordEncoder encoder;

    public StaffFixtures(MockMvc mvc, JdbcTemplate jdbc, PasswordEncoder encoder) {
        this.mvc = mvc;
        this.jdbc = jdbc;
        this.encoder = encoder;
    }

    /** Tài khoản đã xác minh email, mật khẩu {@link #PASSWORD}. @param platformRole NONE hoặc MOOV_ADMIN */
    public UUID createStaff(String email, String platformRole) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                        INSERT INTO staff_users (id, email, password_hash, full_name, platform_role, email_verified_at)
                        VALUES (?, ?, ?, 'Fixture', ?, now())""",
                id, email, encoder.encode(PASSWORD), platformRole);
        return id;
    }

    /** Trung tâm loại CENTER, trạng thái ACTIVE. */
    public UUID createCenter(String slug) {
        return jdbc.queryForObject("INSERT INTO centers (slug, name) VALUES (?, ?) RETURNING id", UUID.class, slug, "Center " + slug);
    }

    /** @param role OWNER hoặc TEACHER @param status INVITED, ACTIVE hoặc DISABLED */
    public void addMember(UUID centerId, UUID staffId, String role, String status) {
        jdbc.update("INSERT INTO center_members (center_id, staff_user_id, role, status, joined_at) VALUES (?, ?, ?, ?, now())",
                centerId, staffId, role, status);
    }

    /** Đăng nhập và trả cookie access token. */
    public Cookie login(String email) throws Exception {
        // Nhiều test dùng chung DB trong một context: xoá bộ đếm để không chạm giới hạn đăng nhập theo IP.
        jdbc.update("DELETE FROM rate_limits");
        MvcResult result = mvc.perform(post("/api/auth/login").header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk()).andReturn();
        String header = result.getResponse().getHeaders("Set-Cookie").stream()
                .filter(h -> h.startsWith("moov_at=")).findFirst().orElseThrow();
        return new Cookie("moov_at", header.substring("moov_at=".length(), header.indexOf(';')));
    }

    public record Admin(UUID id, Cookie cookie) {
    }

    public Admin newAdmin() throws Exception {
        String email = "admin-" + UUID.randomUUID() + "@moov.test";
        UUID id = createStaff(email, "MOOV_ADMIN");
        return new Admin(id, login(email));
    }
}
