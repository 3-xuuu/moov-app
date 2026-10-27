package com.moovpark.moovapp.notification;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.Map;

/** API công khai của module {@code notification}: đặt email vào hàng đợi. */
@Service
public class EmailOutbox {

    private final JdbcClient jdbc;
    private final ObjectMapper objectMapper;

    EmailOutbox(JdbcClient jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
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
                .param("payload", toJson(params))
                .update();
    }

    private String toJson(Map<String, Object> params) {
        try {
            return objectMapper.writeValueAsString(params);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("params không chuyển được sang JSON", e);
        }
    }
}
