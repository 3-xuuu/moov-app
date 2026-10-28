package com.moovpark.moovapp.testsupport;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Đăng nhập học sinh qua OTP thật ({@code /api/student/auth/otp}), để test dùng đúng cookie như trình duyệt. */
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
    private final RecordingOtpSender otpSender;
    private final ObjectMapper json = new ObjectMapper();

    public StudentFixtures(MockMvc mvc, JdbcTemplate jdbc, RecordingOtpSender otpSender) {
        this.mvc = mvc;
        this.jdbc = jdbc;
        this.otpSender = otpSender;
    }

    /**
     * Học sinh đăng nhập bằng số điện thoại E.164 trên trình duyệt có {@code deviceUid} (null: trình duyệt mới, api tự sinh
     * và đặt cookie).
     */
    public Browser loginWithPhone(String e164, UUID deviceUid) throws Exception {
        // Nhiều test dùng chung DB trong một context: xoá bộ đếm để không chạm giới hạn gửi OTP.
        jdbc.update("DELETE FROM rate_limits");
        mvc.perform(post("/api/student/auth/otp").header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(java.util.Map.of("identifier", e164))))
                .andExpect(status().isAccepted());
        String code = otpSender.lastCodeFor(e164);
        var request = post("/api/student/auth/otp/verify").header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(java.util.Map.of("identifier", e164, "code", code)));
        if (deviceUid != null) {
            request.cookie(new Cookie("moov_dv", deviceUid.toString()));
        }
        MvcResult result = mvc.perform(request).andExpect(status().isOk()).andReturn();
        return new Browser(result.getResponse().getCookie("moov_st"), result.getResponse().getCookie("moov_sr"),
                result.getResponse().getCookie("moov_dv"), json.readTree(result.getResponse().getContentAsString()));
    }
}
