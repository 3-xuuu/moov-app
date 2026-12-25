package com.moovpark.moovapp.center.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.center.internal.AppLayouts.AppLayout;
import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.shared.error.ApiException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Đọc và ghi {@code centers.app_layout}. Bố cục trùng mặc định được lưu là NULL, nên mặc định của Moov đổi sau này thì trung tâm chưa chỉnh gì đổi theo. */
@Service
class AppLayoutStore {

    private final JdbcClient jdbc;
    private final AuditLog audit;
    private final ObjectMapper json;

    AppLayoutStore(JdbcClient jdbc, AuditLog audit, ObjectMapper json) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.json = json;
    }

    @Transactional(readOnly = true)
    public AppLayout get(UUID centerId) {
        return parse(stored(centerId, ""));
    }

    /** @throws ApiException 400 {@code INVALID_APP_LAYOUT} */
    @Transactional
    public AppLayout update(CenterAccess.Context center, JsonNode raw) {
        AppLayout next = AppLayouts.normalize(raw)
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "INVALID_APP_LAYOUT", "Bố cục app không hợp lệ."));
        AppLayout before = parse(stored(center.centerId(), " FOR UPDATE"));
        if (next.equals(before)) {
            return next;
        }
        jdbc.sql("UPDATE centers SET app_layout = CAST(:layout AS jsonb), updated_at = now() WHERE id = :id")
                .param("layout", next.equals(AppLayouts.DEFAULT) ? null : write(next)).param("id", center.centerId()).update();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("from", before);
        payload.put("to", next);
        audit.record(AuditLog.ACTOR_STAFF, center.staffId(), center.centerId(), "center.app_layout_update", "center", center.centerId().toString(), payload);
        return next;
    }

    /** Bố cục đã lưu; NULL hoặc không còn hợp lệ (mã đã bỏ khỏi app) thì là mặc định, không làm hỏng app học sinh. */
    AppLayout parse(String stored) {
        if (stored == null) {
            return AppLayouts.DEFAULT;
        }
        try {
            return AppLayouts.normalize(json.readTree(stored)).orElse(AppLayouts.DEFAULT);
        } catch (JsonProcessingException e) {
            return AppLayouts.DEFAULT;
        }
    }

    private String stored(UUID centerId, String lock) {
        return jdbc.sql("SELECT app_layout::text FROM centers WHERE id = :id" + lock).param("id", centerId).query((rs, i) -> java.util.Optional.ofNullable(rs.getString(1))).single().orElse(null);
    }

    private String write(AppLayout layout) {
        try {
            return json.writeValueAsString(layout);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
