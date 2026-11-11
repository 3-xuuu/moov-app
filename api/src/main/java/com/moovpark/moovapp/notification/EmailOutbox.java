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

/** API công khai của module {@code notification}: đặt email vào hàng đợi. */
@Service
public class EmailOutbox {

    private final JdbcClient jdbc;
    private final ObjectMapper objectMapper;
    private final PiiCipher cipher;

    /** Mẫu mà {@code code} trong payload là mã OTP còn hiệu lực: lưu bản mã hoá, không lưu bản rõ. */
    public static final String OTP_TEMPLATE = "student-otp";
    /**
     * Mẫu gửi mã kích hoạt cho phụ huynh (B7). {@code code} là bí mật (ai có mã là dùng được), nên cũng lưu bản mã hoá.
     * Link kích hoạt KHÔNG nằm trong payload: mẫu ghép từ {@code activateUrl} (không có mã) và {@code code} lúc dựng thư.
     */
    public static final String CODE_TEMPLATE = "activation-code";
    /** AAD của bản mã {@code code}; {@code EmailOutboxProcessor} giải mã bằng cùng giá trị. */
    public static final String OTP_CONTEXT = "email_outbox.payload.code";
    public static final String ENCRYPTED_PREFIX = "enc:";

    /** Mẫu có trường {@code code} phải mã hoá khi lưu. */
    public static boolean protectsCode(String template) {
        return OTP_TEMPLATE.equals(template) || CODE_TEMPLATE.equals(template);
    }

    EmailOutbox(JdbcClient jdbc, ObjectMapper objectMapper, PiiCipher cipher) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
        this.cipher = cipher;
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

    /** Mã đang còn dùng được: DB, bản sao lưu hay replica đọc được payload cũng không lấy được mã. */
    private Map<String, Object> protect(String template, Map<String, Object> params) {
        if (!protectsCode(template) || !(params.get("code") instanceof String code)) {
            return params;
        }
        Map<String, Object> copy = new HashMap<>(params);
        copy.put("code", ENCRYPTED_PREFIX + Base64.getEncoder().encodeToString(cipher.encrypt(OTP_CONTEXT, code)));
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
