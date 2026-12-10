package com.moovpark.moovapp.workshop.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.platform.PlatformSettings;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Lịch sử bản lưu của dự án học sinh (Nhóm 10, H2, V94 {@code project_history}). Bản ĐANG lưu ở bảng dự án của từng loại; đây chỉ giữ các bản cũ, cách nhau ít nhất
 * {@code workshop.history_interval_minutes} phút, và {@link #trim} giữ {@code workshop.history_keep} bản mới nhất mỗi dự án. Chỉ giáo viên đọc (chỉ đọc, theo trung tâm của host).
 */
@Component
class ProjectHistoryStore {

    enum Kind { APP, STAGE, JR }

    /**
     * Một bản cũ. {@code storageKey}, {@code facts}: STAGE và JR; {@code design}, {@code blocks}: APP, chỉ có khi đọc một bản ({@link #find}), danh sách không đọc nội dung.
     */
    record Version(int version, Instant savedAt, long sizeBytes, JsonNode facts, String storageKey, JsonNode design, JsonNode blocks) {
    }

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final PlatformSettings settings;

    ProjectHistoryStore(JdbcClient jdbc, ObjectMapper json, PlatformSettings settings) {
        this.jdbc = jdbc;
        this.json = json;
        this.settings = settings;
    }

    /**
     * Gọi TRONG transaction của lần lưu, khi bản {@code replaced} vừa bị thay (dòng dự án đã khoá {@code FOR UPDATE}, nên hai lần lưu không cùng chen vào). Giữ nó làm một bản lịch sử
     * nếu bản lịch sử mới nhất của dự án cũ hơn nó ít nhất {@code workshop.history_interval_minutes} phút (hay chưa có bản nào).
     *
     * @return true nếu đã giữ: file của bản cũ (STAGE, JR) KHÔNG được đưa vào danh sách dọn
     */
    boolean keep(Kind kind, UUID studentId, UUID centerId, UUID activityId, Version replaced) {
        int interval = settings.getInt("workshop.history_interval_minutes");
        return jdbc.sql("""
                        INSERT INTO project_history (kind, student_id, center_id, activity_id, version, storage_key, size_bytes, facts, design, blocks, saved_at)
                        SELECT :kind, :student, :center, :activity, :version, :key, :size, CAST(:facts AS jsonb), CAST(:design AS jsonb), CAST(:blocks AS jsonb), :savedAt
                         WHERE NOT EXISTS (SELECT 1 FROM project_history h
                                            WHERE h.kind = :kind AND h.student_id = :student AND h.center_id = :center AND h.activity_id = :activity
                                              AND h.saved_at > CAST(:savedAt AS timestamptz) - make_interval(mins => :interval))
                        ON CONFLICT DO NOTHING""")
                .param("kind", kind.name()).param("student", studentId).param("center", centerId).param("activity", activityId).param("version", replaced.version())
                .param("key", replaced.storageKey()).param("size", replaced.sizeBytes()).param("facts", text(replaced.facts())).param("design", text(replaced.design()))
                .param("blocks", text(replaced.blocks())).param("savedAt", OffsetDateTime.ofInstant(replaced.savedAt(), ZoneOffset.UTC)).param("interval", interval)
                .update() == 1;
    }

    /** Các bản cũ của một dự án, mới nhất trước (không đọc nội dung dự án). */
    List<Version> list(Kind kind, UUID centerId, UUID activityId, UUID studentId) {
        return jdbc.sql("""
                        SELECT version, saved_at, size_bytes, facts::text AS facts FROM project_history
                         WHERE kind = :kind AND center_id = :center AND activity_id = :activity AND student_id = :student
                         ORDER BY saved_at DESC, version DESC""")
                .param("kind", kind.name()).param("center", centerId).param("activity", activityId).param("student", studentId)
                .query((rs, i) -> new Version(rs.getInt("version"), rs.getObject("saved_at", OffsetDateTime.class).toInstant(), rs.getLong("size_bytes"), read(rs.getString("facts")),
                        null, null, null)).list();
    }

    /** Một bản cũ, đủ nội dung (key file hay JSON dự án); trung tâm khác hay version không có là rỗng. */
    Optional<Version> find(Kind kind, UUID centerId, UUID activityId, UUID studentId, int version) {
        return jdbc.sql("""
                        SELECT version, saved_at, size_bytes, facts::text AS facts, storage_key, design::text AS design, blocks::text AS blocks FROM project_history
                         WHERE kind = :kind AND center_id = :center AND activity_id = :activity AND student_id = :student AND version = :version""")
                .param("kind", kind.name()).param("center", centerId).param("activity", activityId).param("student", studentId).param("version", version)
                .query((rs, i) -> new Version(rs.getInt("version"), rs.getObject("saved_at", OffsetDateTime.class).toInstant(), rs.getLong("size_bytes"), read(rs.getString("facts")),
                        rs.getString("storage_key"), read(rs.getString("design")), read(rs.getString("blocks")))).optional();
    }

    /**
     * Xoá các bản ngoài {@code workshop.history_keep} bản mới nhất của mỗi dự án (trigger đặt file của chúng vào {@code stage_file_trash}). Hai instance chạy cùng lúc chỉ xoá trùng
     * những dòng mà bên kia đã xoá (0 dòng), nên không cần khoá tư vấn.
     *
     * @return số bản đã xoá
     */
    int trim() {
        return jdbc.sql("""
                        DELETE FROM project_history WHERE id IN (
                            SELECT id FROM (SELECT id, row_number() OVER (PARTITION BY kind, student_id, center_id, activity_id ORDER BY saved_at DESC, version DESC) AS rank
                                              FROM project_history) ranked
                             WHERE rank > :keep)""")
                .param("keep", settings.getInt("workshop.history_keep")).update();
    }

    private String text(JsonNode node) {
        if (node == null) {
            return null;
        }
        try {
            return json.writeValueAsString(node);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private JsonNode read(String text) {
        if (text == null) {
            return null;
        }
        try {
            return json.readTree(text);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
