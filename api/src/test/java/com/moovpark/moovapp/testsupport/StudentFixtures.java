package com.moovpark.moovapp.testsupport;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.notification.EmailOutbox;
import jakarta.servlet.http.Cookie;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Đăng nhập học sinh qua OTP thật ({@code /api/student/auth/otp}), để test dùng đúng cookie như trình duyệt. Học sinh chỉ
 * đăng nhập bằng email (plan GĐ2, Lát 0): OTP đọc từ {@code email_outbox} và giải mã như worker gửi thư.
 */
public class StudentFixtures {

    public static final String ORIGIN = StaffFixtures.ORIGIN;

    /** Một trình duyệt đã đăng nhập: ba cookie của học sinh. */
    public record Browser(Cookie access, Cookie refresh, Cookie device, JsonNode session) {

        public UUID studentId() {
            return UUID.fromString(session.get("student").get("id").asText());
        }

        public Cookie[] cookies() {
            return new Cookie[]{access, device};
        }
    }

    private final MockMvc mvc;
    private final JdbcTemplate jdbc;
    private final EmailOutbox outbox;
    private final ObjectMapper json = new ObjectMapper();

    public StudentFixtures(MockMvc mvc, JdbcTemplate jdbc, EmailOutbox outbox) {
        this.mvc = mvc;
        this.jdbc = jdbc;
        this.outbox = outbox;
    }

    /**
     * Học sinh đăng nhập bằng email trên trình duyệt có {@code deviceUid} (null: trình duyệt mới, api tự sinh và đặt cookie).
     */
    public Browser login(String email, UUID deviceUid) throws Exception {
        // Nhiều test dùng chung DB trong một context: xoá bộ đếm để không chạm giới hạn gửi OTP.
        jdbc.update("DELETE FROM rate_limits");
        mvc.perform(post("/api/student/auth/otp").header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(java.util.Map.of("identifier", email))))
                .andExpect(status().isAccepted());
        String code = lastOtp(email);
        // Thư OTP đã đọc xong thì bỏ khỏi hàng đợi (prod: bộ dọn xoá sau 10 phút). Test khác đếm email_outbox như đếm thư mã
        // kích hoạt gửi phụ huynh; trước 19/11 OTP đi qua SĐT nên không có dòng nào ở đây.
        jdbc.update("DELETE FROM email_outbox WHERE template = 'student-otp' AND to_email = ?", email);
        var request = post("/api/student/auth/otp/verify").header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(java.util.Map.of("identifier", email, "code", code)));
        if (deviceUid != null) {
            request.cookie(new Cookie("moov_dv", deviceUid.toString()));
        }
        MvcResult result = mvc.perform(request).andExpect(status().isOk()).andReturn();
        return new Browser(result.getResponse().getCookie("moov_st"), result.getResponse().getCookie("moov_sr"),
                result.getResponse().getCookie("moov_dv"), json.readTree(result.getResponse().getContentAsString()));
    }

    /** OTP của lần gửi gần nhất tới email này, giải mã từ hàng đợi email (mỗi lần gửi là một transaction nên created_at khác nhau). */
    public String lastOtp(String email) {
        String stored = jdbc.queryForObject("""
                SELECT payload->>'code' FROM email_outbox WHERE template = 'student-otp' AND to_email = ?
                 ORDER BY created_at DESC LIMIT 1""", String.class, email);
        return outbox.revealValue("code", stored);
    }
}
