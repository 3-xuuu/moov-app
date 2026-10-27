package com.moovpark.moovapp.platform.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
class SettingsAdminService {

    record Setting(String key, JsonNode value, Instant updatedAt, UUID updatedBy) {
    }

    private final JdbcClient jdbc;
    private final ObjectMapper objectMapper;
    private final AuditLog audit;

    SettingsAdminService(JdbcClient jdbc, ObjectMapper objectMapper, AuditLog audit) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    List<Setting> list() {
        return jdbc.sql("SELECT key, value::text AS value, updated_by, updated_at FROM platform_settings ORDER BY key")
                .query((rs, row) -> new Setting(
                        rs.getString("key"),
                        parse(rs.getString("value")),
                        rs.getObject("updated_at", OffsetDateTime.class).toInstant(),
                        rs.getObject("updated_by", UUID.class)))
                .list();
    }

    @Transactional
    Setting update(String key, JsonNode newValue, UUID actor) {
        // Khoá dòng: hai Moov admin sửa cùng lúc thì nhật ký ghi đúng "trước" của từng lần.
        JsonNode before = jdbc.sql("SELECT value::text FROM platform_settings WHERE key = :key FOR UPDATE")
                .param("key", key)
                .query(String.class)
                .optional()
                .map(this::parse)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "SETTING_NOT_FOUND", "Không có setting này."));
        SettingValidator.validate(key, newValue);

        jdbc.sql("UPDATE platform_settings SET value = CAST(:value AS jsonb), updated_by = :actor, updated_at = now() WHERE key = :key")
                .param("value", newValue.toString())
                .param("actor", actor)
                .param("key", key)
                .update();

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("before", before);
        payload.put("after", newValue);
        audit.record(AuditLog.ACTOR_STAFF, actor, null, "setting.update", "setting", key, payload);
        return list().stream().filter(s -> s.key().equals(key)).findFirst().orElseThrow();
    }

    private JsonNode parse(String json) {
        try {
            return objectMapper.readTree(json);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("platform_settings không phải JSON", e);
        }
    }
}
