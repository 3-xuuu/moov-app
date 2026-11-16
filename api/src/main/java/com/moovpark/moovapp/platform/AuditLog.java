package com.moovpark.moovapp.platform;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.shared.web.ClientIp;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Map;
import java.util.UUID;

/**
 * Nhật ký thao tác (bảng {@code audit_log}): cộng trừ credit tay, đổi trạng thái trung tâm, sửa setting, huỷ mã...
 * Chỉ ghi thêm. API công khai của module {@code platform}.
 */
@Service
public class AuditLog {

    public static final String ACTOR_STAFF = "STAFF";
    public static final String ACTOR_STUDENT = "STUDENT";
    public static final String ACTOR_SYSTEM = "SYSTEM";

    private final JdbcClient jdbc;
    private final ObjectMapper objectMapper;
    private final ClientIp clientIp;

    AuditLog(JdbcClient jdbc, ObjectMapper objectMapper, ClientIp clientIp) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
        this.clientIp = clientIp;
    }

    /**
     * Phải gọi trong transaction của chính thao tác được ghi: thao tác rollback thì dòng nhật ký cũng mất theo,
     * không có dòng nhật ký cho việc chưa từng xảy ra.
     *
     * @param actorId  null với {@link #ACTOR_SYSTEM}
     * @param centerId null nếu thao tác không thuộc trung tâm nào
     * @param action   dạng {@code nhóm.hành_động}, ví dụ {@code credit.manual_adjust}
     * @param payload  chi tiết (giá trị trước/sau, lý do). Không đưa mật khẩu, token hay OTP vào đây.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(String actorType, UUID actorId, UUID centerId, String action, String targetType, String targetId,
                       Map<String, Object> payload) {
        jdbc.sql("""
                        INSERT INTO audit_log (actor_type, actor_id, center_id, action, target_type, target_id, payload, ip)
                        VALUES (:actorType, :actorId, :centerId, :action, :targetType, :targetId, CAST(:payload AS jsonb), :ip)""")
                .param("actorType", actorType)
                .param("actorId", actorId)
                .param("centerId", centerId)
                .param("action", action)
                .param("targetType", targetType)
                .param("targetId", targetId)
                .param("payload", toJson(payload))
                .param("ip", currentIp())
                .update();
    }

    /** IP của request đang xử lý; null khi ghi từ job hoặc lúc khởi động (không có request). */
    private String currentIp() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            HttpServletRequest request = attributes.getRequest();
            String ip = clientIp.exact(request);
            return ip != null && ip.length() > 45 ? ip.substring(0, 45) : ip;
        }
        return null;
    }

    private String toJson(Map<String, Object> payload) {
        try {
            return objectMapper.writeValueAsString(payload == null ? Map.of() : payload);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("payload nhật ký không chuyển được sang JSON", e);
        }
    }
}
