package com.moovpark.moovapp.platform;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * Đọc setting của Moov (bảng {@code platform_settings}): giá credit, số mã mỗi lô, quota, số thiết bị, mức nạp tối thiểu.
 * Mọi con số nghiệp vụ lấy từ đây, không hardcode (AGENTS.md, quy tắc 8). Moov admin đổi qua {@code /api/moov-admin/settings}.
 *
 * <p>Chưa cache: mỗi lần đọc là một câu SELECT theo khoá chính. Gọi trên đường nóng (mỗi request học bài) thì thêm cache
 * có thời hạn ngắn ở đây, đừng cache ở nơi gọi.</p>
 */
@Service
public class PlatformSettings {

    private final JdbcClient jdbc;
    private final ObjectMapper objectMapper;

    PlatformSettings(JdbcClient jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    /** @throws IllegalStateException nếu thiếu khoá: setting được seed bằng migration nên thiếu là lỗi cấu hình. */
    public JsonNode get(String key) {
        String json = jdbc.sql("SELECT value::text FROM platform_settings WHERE key = :key")
                .param("key", key)
                .query(String.class)
                .optional()
                .orElseThrow(() -> new IllegalStateException("Thiếu platform_settings: " + key));
        try {
            return objectMapper.readTree(json);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("platform_settings " + key + " không phải JSON", e);
        }
    }

    public boolean getBoolean(String key) {
        JsonNode value = get(key);
        if (!value.isBoolean()) {
            throw new IllegalStateException("platform_settings " + key + " không phải true/false: " + value);
        }
        return value.booleanValue();
    }

    public int getInt(String key) {
        JsonNode value = get(key);
        if (!value.isIntegralNumber() || !value.canConvertToInt()) {
            throw new IllegalStateException("platform_settings " + key + " không phải số nguyên: " + value);
        }
        return value.intValue();
    }
}
