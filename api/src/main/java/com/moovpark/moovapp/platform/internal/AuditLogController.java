package com.moovpark.moovapp.platform.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.UUID;

/** Đọc nhật ký thao tác, mới nhất trước. */
@RestController
@RequestMapping("/api/moov-admin/audit-log")
class AuditLogController {

    record Entry(long id, String actorType, UUID actorId, UUID centerId, String action, String targetType, String targetId,
                 JsonNode payload, String ip, Instant createdAt) {
    }

    private final JdbcClient jdbc;
    private final ObjectMapper objectMapper;

    AuditLogController(JdbcClient jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    @GetMapping
    PageResponse<Entry> list(@RequestParam(required = false) UUID centerId,
                             @RequestParam(required = false) String action,
                             @RequestParam(required = false) Integer page,
                             @RequestParam(required = false) Integer size) {
        Paging paging = Paging.of(page, size);
        // Lọc bằng cờ boolean thay vì ghép chuỗi SQL: tham số luôn đi qua bind, không có chỗ cho SQL injection.
        String where = " WHERE (CAST(:hasCenter AS boolean) = false OR center_id = CAST(:centerId AS uuid))"
                + " AND (CAST(:hasAction AS boolean) = false OR action = :action)";
        long total = jdbc.sql("SELECT count(*) FROM audit_log" + where)
                .param("hasCenter", centerId != null).param("centerId", centerId)
                .param("hasAction", action != null && !action.isBlank()).param("action", action)
                .query(Long.class).single();
        var items = jdbc.sql("""
                        SELECT id, actor_type, actor_id, center_id, action, target_type, target_id, payload::text AS payload, ip, created_at
                          FROM audit_log""" + where + " ORDER BY id DESC LIMIT :limit OFFSET :offset")
                .param("hasCenter", centerId != null).param("centerId", centerId)
                .param("hasAction", action != null && !action.isBlank()).param("action", action)
                .param("limit", paging.size()).param("offset", paging.offset())
                .query((rs, row) -> new Entry(
                        rs.getLong("id"), rs.getString("actor_type"), rs.getObject("actor_id", UUID.class),
                        rs.getObject("center_id", UUID.class), rs.getString("action"), rs.getString("target_type"),
                        rs.getString("target_id"), parse(rs.getString("payload")), rs.getString("ip"),
                        rs.getObject("created_at", OffsetDateTime.class).toInstant()))
                .list();
        return new PageResponse<>(items, paging.page(), paging.size(), total);
    }

    private JsonNode parse(String json) {
        try {
            return json == null ? null : objectMapper.readTree(json);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("audit_log.payload không phải JSON", e);
        }
    }
}
