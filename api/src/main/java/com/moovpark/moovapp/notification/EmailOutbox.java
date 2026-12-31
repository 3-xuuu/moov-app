package com.moovpark.moovapp.notification;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.shared.crypto.PiiCipher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Base64;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** API công khai của module {@code notification}: đặt email vào hàng đợi. */
@Service
public class EmailOutbox {

    private final JdbcClient jdbc;
    private final ObjectMapper objectMapper;
    private final PiiCipher cipher;

    /** Mẫu mà {@code code} trong payload là mã OTP còn hiệu lực: lưu bản mã hoá, không lưu bản rõ. */
    public static final String OTP_TEMPLATE = "student-otp";
    /** OTP đặt hoặc đặt lại PIN phụ huynh (B16), gửi tới email tài khoản học sinh: cũng là mã còn hiệu lực nên cũng mã hoá và dọn nhanh. */
    public static final String PARENT_PIN_OTP_TEMPLATE = "parent-pin-otp";
    /** OTP gắn tài khoản có sẵn của anh chị em vào gia đình (Nhóm 12, F5): gửi tới CẢ HAI email nên cũng mã hoá và dọn nhanh như OTP khác. */
    public static final String FAMILY_ATTACH_OTP_TEMPLATE = "family-attach-otp";
    /** OTP đặt lại mật khẩu đăng nhập của bé (Nhóm 19), gửi email bố mẹ. Thư kèm tên đăng nhập: cũng lưu mã hoá như trong {@code students}. */
    public static final String CHILD_PASSWORD_OTP_TEMPLATE = "child-password-otp";
    /** OTP khi bé thêm email bố mẹ (Nhóm 19). */
    public static final String PARENT_EMAIL_OTP_TEMPLATE = "parent-email-otp";
    public static final Set<String> OTP_TEMPLATES = Set.of(OTP_TEMPLATE, PARENT_PIN_OTP_TEMPLATE, FAMILY_ATTACH_OTP_TEMPLATE, CHILD_PASSWORD_OTP_TEMPLATE, PARENT_EMAIL_OTP_TEMPLATE);
    /**
     * Mẫu gửi mã kích hoạt cho phụ huynh (B7). {@code code} là bí mật (ai có mã là dùng được), nên cũng lưu bản mã hoá.
     * Link kích hoạt KHÔNG nằm trong payload: mẫu ghép từ {@code activateUrl} (không có mã) và {@code code} lúc dựng thư.
     */
    public static final String CODE_TEMPLATE = "activation-code";
    /** Nhắc khoá sắp hết hạn gửi tới email của tài khoản học sinh (B15). Không có bí mật trong payload, nhưng địa chỉ nhận là của gia đình. */
    public static final String EXPIRY_TEMPLATE = "course-expiring";
    /** Nhắc giữ chuỗi ngày học (mỗi ngày một lần khi em chưa học): gửi tới email tài khoản học sinh, không có bí mật trong payload. */
    public static final String STREAK_TEMPLATE = "streak-reminder";
    /** Báo cáo học tập tuần gửi tới email tài khoản học sinh (B16): có số liệu học của trẻ, nên cũng dọn nhanh sau khi gửi. */
    public static final String WEEKLY_REPORT_TEMPLATE = "parent-weekly-report";
    /** Parent Pulse (Nhóm 11, K7a): báo cáo theo sự kiện gửi tới email RIÊNG của phụ huynh. Có số liệu học của trẻ nên cũng dọn nhanh sau khi gửi. */
    public static final String PARENT_PULSE_TEMPLATE = "parent-pulse";
    /** Báo PIN phụ huynh vừa được đặt hay đổi (B16): không có bí mật, chỉ để chủ email biết. */
    public static final String PARENT_PIN_CHANGED_TEMPLATE = "parent-pin-changed";
    /** Link trả tiền AI Credit gửi tới email tài khoản học sinh (B17): link mang token (ai nhận được link là trả được và thấy gói), nên mã hoá {@code payUrl}. */
    public static final String AI_PAY_LINK_TEMPLATE = "ai-pay-link";
    /** Kết quả dự án tốt nghiệp và chứng chỉ của con, gửi phụ huynh (hay email tài khoản học sinh). */
    public static final String FAMILY_PROGRESS_TEMPLATE = "family-progress";
    /** Thư gộp cho chủ và giáo viên: còn bao nhiêu dự án chờ chấm, yêu cầu chứng chỉ chờ duyệt. Chỉ có số, không có tên học sinh. */
    public static final String CENTER_REVIEW_TEMPLATE = "center-review-waiting";
    /** Kết quả yêu cầu xuất hoá đơn, gửi tới email người mua ghi trên yêu cầu (thường là phụ huynh). */
    public static final String INVOICE_ISSUED_TEMPLATE = "invoice-issued";
    public static final String INVOICE_REJECTED_TEMPLATE = "invoice-rejected";
    /** Mẫu gửi tới địa chỉ của gia đình học sinh: {@code EmailOutboxPurger} không giữ lâu sau khi gửi. */
    public static final Set<String> FAMILY_ADDRESS_TEMPLATES = Set.of(FAMILY_PROGRESS_TEMPLATE, CODE_TEMPLATE, EXPIRY_TEMPLATE, STREAK_TEMPLATE, WEEKLY_REPORT_TEMPLATE, PARENT_PULSE_TEMPLATE, PARENT_PIN_CHANGED_TEMPLATE, AI_PAY_LINK_TEMPLATE,
            INVOICE_ISSUED_TEMPLATE, INVOICE_REJECTED_TEMPLATE);
    public static final String ENCRYPTED_PREFIX = "enc:";

    /**
     * Trường của payload là BÍ MẬT theo từng mẫu thư, lưu bản mã hoá: DB, bản sao lưu hay replica đọc được payload cũng không
     * lấy được. Mã OTP và mã kích hoạt (dùng là vào được), và link đặt mật khẩu, quên mật khẩu, nhận lời mời của nhân sự: token
     * trong link dùng được tới 24 giờ (7 ngày với lời mời) mà {@code staff_tokens} chỉ lưu hash (AGENTS.md, quy tắc 7), nên
     * bản rõ ở đây sẽ làm hash vô nghĩa. Thêm mẫu thư có token thì thêm vào đây VÀ vào {@code EmailOutboxPurger}.
     */
    private static final Map<String, Set<String>> SECRET_PARAMS = Map.ofEntries(
            Map.entry(OTP_TEMPLATE, Set.of("code")),
            Map.entry(PARENT_PIN_OTP_TEMPLATE, Set.of("code")),
            Map.entry(FAMILY_ATTACH_OTP_TEMPLATE, Set.of("code")),
            Map.entry(CHILD_PASSWORD_OTP_TEMPLATE, Set.of("code", "username")),
            Map.entry(PARENT_EMAIL_OTP_TEMPLATE, Set.of("code", "username")),
            Map.entry(AI_PAY_LINK_TEMPLATE, Set.of("payUrl")),
            Map.entry(CODE_TEMPLATE, Set.of("code")),
            // Link chạy thử dự án của con (K7b) mang token dùng được 30 ngày: mã hoá như mọi link có token.
            Map.entry(PARENT_PULSE_TEMPLATE, Set.of("play1Url", "play2Url")),
            Map.entry("owner-welcome", Set.of("setPasswordUrl")),
            Map.entry("admin-welcome", Set.of("setPasswordUrl")),
            Map.entry("password-reset", Set.of("resetUrl")),
            Map.entry("teacher-invite", Set.of("acceptUrl")));

    /**
     * Mẫu có token của nhân sự (mọi mẫu có bí mật trừ OTP và mã kích hoạt): {@code EmailOutboxPurger} xoá sau khi gửi xong.
     * Suy ra từ {@code SECRET_PARAMS} nên thêm mẫu mới ở một chỗ.
     */
    public static final Set<String> STAFF_TOKEN_TEMPLATES = SECRET_PARAMS.keySet().stream()
            .filter(template -> !OTP_TEMPLATES.contains(template) && !FAMILY_ADDRESS_TEMPLATES.contains(template))
            .collect(Collectors.toUnmodifiableSet());

    /** AAD của bản mã một trường: chép bản mã của trường này sang trường khác thì không giải mã được. */
    private static String context(String param) {
        return "email_outbox.payload." + param;
    }

    /**
     * Giải mã các trường bí mật của một payload đọc từ DB, ngay trước khi gửi (chỉ nằm trong bộ nhớ, không ghi lại DB).
     *
     * @throws IllegalStateException nếu một trường không giải mã được (sai khoá sau khi khôi phục DB, dữ liệu bị sửa)
     */
    public Map<String, Object> reveal(String template, Map<String, Object> params) {
        Set<String> secrets = SECRET_PARAMS.getOrDefault(template, Set.of());
        if (secrets.isEmpty()) {
            return params;
        }
        Map<String, Object> copy = new HashMap<>(params);
        for (String param : secrets) {
            if (params.get(param) instanceof String stored) {
                copy.put(param, revealValue(param, stored));
            }
        }
        return copy;
    }

    /**
     * Giải mã một giá trị đọc từ payload ({@code enc:...}); giá trị không mã hoá thì trả nguyên. Dùng ngay trước khi gửi
     * (chỉ nằm trong bộ nhớ) và trong test.
     */
    public String revealValue(String param, String stored) {
        if (stored == null || !stored.startsWith(ENCRYPTED_PREFIX)) {
            return stored;
        }
        return cipher.decrypt(context(param), Base64.getDecoder().decode(stored.substring(ENCRYPTED_PREFIX.length())));
    }

    EmailOutbox(JdbcClient jdbc, ObjectMapper objectMapper, PiiCipher cipher) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
        this.cipher = cipher;
    }

    /**
     * Tham số (giá trị {@code true}) của thư gửi học sinh hay phụ huynh khi trung tâm bật "ẩn Moov App" (C4): khung thư bỏ thanh tên Moov App và chân thư nhắc Moov, tiêu đề bỏ chữ Moov App. Vẫn GIỮ
     * link pháp lý của từng mẫu (không phải trang trí: là chống mạo danh). Dùng {@link #branded}.
     */
    public static final String HIDE_MOOV_BADGE = "hideMoovBadge";

    /** Bản sao của {@code params} có cờ {@link #HIDE_MOOV_BADGE} khi {@code hide}; không thì trả nguyên. Dùng được với {@code Map.of}. */
    public static Map<String, Object> branded(Map<String, Object> params, boolean hide) {
        if (!hide) {
            return params;
        }
        Map<String, Object> copy = new HashMap<>(params);
        copy.put(HIDE_MOOV_BADGE, true);
        return copy;
    }

    /**
     * Phải gọi trong transaction của việc sinh ra email (tạo trung tâm, mời giáo viên...): rollback thì email
     * cũng mất theo, commit thì chắc chắn có email. Gọi ngoài transaction sẽ ném exception.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueue(String toEmail, String template, String locale, Map<String, Object> params) {
        jdbc.sql("""
                        INSERT INTO email_outbox (to_email, template, locale, payload)
                        VALUES (:to, :template, :locale, CAST(:payload AS jsonb))""")
                .param("to", toEmail.trim().toLowerCase(Locale.ROOT))
                .param("template", template)
                .param("locale", locale)
                .param("payload", toJson(protect(template, params)))
                .update();
    }

    /** Mã hoá các trường bí mật của mẫu (xem {@code SECRET_PARAMS}); trường không phải chuỗi hoặc vắng thì bỏ qua. */
    private Map<String, Object> protect(String template, Map<String, Object> params) {
        Set<String> secrets = SECRET_PARAMS.getOrDefault(template, Set.of());
        if (secrets.isEmpty()) {
            return params;
        }
        Map<String, Object> copy = new HashMap<>(params);
        for (String param : secrets) {
            if (params.get(param) instanceof String value) {
                copy.put(param, ENCRYPTED_PREFIX + Base64.getEncoder().encodeToString(cipher.encrypt(context(param), value)));
            }
        }
        return copy;
    }

    private String toJson(Map<String, Object> params) {
        try {
            return objectMapper.writeValueAsString(params);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("params không chuyển được sang JSON", e);
        }
    }
}
