package com.moovpark.moovapp.workshop.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Dự án Sân khấu Bé của học sinh (V90). Danh sách file cần dọn là {@code stage_file_trash} của V88, dùng chung với Sân khấu Khối (chỉ là danh sách key): lấy key tới hạn để xoá nằm ở
 * {@code StageProjectStore.claimDue} (kiểm key không còn dòng nào giữ ở CẢ HAI bảng dự án). Chỉ SQL, không luật nghiệp vụ.
 */
@Repository
class JrProjectStore {

    record Project(String storageKey, long sizeBytes, JsonNode facts, int version, Instant updatedAt) {
    }

    /** Dòng cho giáo viên: không có file, không có key. */
    record Entry(UUID studentId, int version, long sizeBytes, Instant updatedAt, JsonNode facts) {
    }

    /** Kết quả {@link #save}: version mới và key của file bị thay (null khi lưu lần đầu, hay khi bản cũ được giữ làm lịch sử), để người gọi cho vào danh sách dọn. */
    record Saved(int version, String replacedKey) {
    }

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final ProjectHistoryStore history;

    JrProjectStore(JdbcClient jdbc, ObjectMapper json, ProjectHistoryStore history) {
        this.history = history;
        this.jdbc = jdbc;
        this.json = json;
    }

    /** Bài em đã lưu dự án ở trung tâm này (một câu SELECT, không đọc nội dung dự án). */
    java.util.Set<UUID> savedActivities(UUID studentId, UUID centerId) {
        return new java.util.HashSet<>(jdbc.sql("SELECT activity_id FROM jr_projects WHERE student_id = :student AND center_id = :center")
                .param("student", studentId).param("center", centerId).query(UUID.class).list());
    }

    Optional<Project> find(UUID studentId, UUID centerId, UUID activityId) {
        return jdbc.sql("SELECT storage_key, size_bytes, facts::text AS facts, version, updated_at FROM jr_projects WHERE student_id = :student AND center_id = :center AND activity_id = :activity")
                .param("student", studentId).param("center", centerId).param("activity", activityId)
                .query((rs, i) -> new Project(rs.getString("storage_key"), rs.getLong("size_bytes"), read(rs.getString("facts")), rs.getInt("version"),
                        rs.getObject("updated_at", OffsetDateTime.class).toInstant())).optional();
    }

    /**
     * Ghi dấu "file có thể mồ côi" TRƯỚC khi đưa file lên bucket: máy sập giữa chừng thì {@code StageProjectStore.claimDue} vẫn biết key để xem có dòng nào giữ nó không rồi xoá. Một ngày sau khi ghi.
     */
    void expectFile(String key) {
        jdbc.sql("INSERT INTO stage_file_trash (storage_key, delete_after) VALUES (:key, now() + interval '1 day') ON CONFLICT (storage_key) DO NOTHING").param("key", key).update();
    }

    /**
     * Một transaction: khoá dòng (nếu có), so version, ghi đè (hoặc tạo lần đầu khi {@code expected == 0}). Thành công thì bỏ dấu của file mới và đặt file cũ vào danh sách dọn (sau
     * {@code graceMinutes} phút, để lượt tải đang chạy xong). Lệch version là rỗng: người gọi xoá file vừa đưa lên.
     */
    @Transactional
    Optional<Saved> save(UUID studentId, UUID centerId, UUID activityId, int expected, String key, long size, JsonNode facts, int graceMinutes) {
        Optional<Project> current = jdbc.sql("SELECT storage_key, size_bytes, facts::text AS facts, version, updated_at FROM jr_projects WHERE student_id = :student AND center_id = :center AND activity_id = :activity FOR UPDATE")
                .param("student", studentId).param("center", centerId).param("activity", activityId)
                .query((rs, i) -> new Project(rs.getString("storage_key"), rs.getLong("size_bytes"), read(rs.getString("facts")), rs.getInt("version"),
                        rs.getObject("updated_at", OffsetDateTime.class).toInstant())).optional();
        int version;
        String replaced = null;
        if (current.isEmpty()) {
            if (expected != 0) {
                return Optional.empty();
            }
            // Hai lần lưu đầu song song: ON CONFLICT DO NOTHING, bên thua thấy 0 dòng.
            int inserted = jdbc.sql("""
                            INSERT INTO jr_projects (student_id, center_id, activity_id, storage_key, size_bytes, facts)
                            VALUES (:student, :center, :activity, :key, :size, CAST(:facts AS jsonb)) ON CONFLICT DO NOTHING""")
                    .param("student", studentId).param("center", centerId).param("activity", activityId).param("key", key).param("size", size).param("facts", text(facts)).update();
            if (inserted == 0) {
                return Optional.empty();
            }
            version = 1;
        } else {
            if (current.get().version() != expected) {
                return Optional.empty();
            }
            version = expected + 1;
            Project old = current.get();
            // Bản bị thay thành một bản lịch sử (H2) nếu đủ cách bản lịch sử trước; giữ thì file của nó không vào danh sách dọn.
            boolean kept = history.keep(ProjectHistoryStore.Kind.JR, studentId, centerId, activityId,
                    new ProjectHistoryStore.Version(old.version(), old.updatedAt(), old.sizeBytes(), old.facts(), old.storageKey(), null, null));
            replaced = kept ? null : old.storageKey();
            jdbc.sql("""
                            UPDATE jr_projects SET storage_key = :key, size_bytes = :size, facts = CAST(:facts AS jsonb), version = :version, updated_at = now()
                             WHERE student_id = :student AND center_id = :center AND activity_id = :activity""")
                    .param("student", studentId).param("center", centerId).param("activity", activityId).param("key", key).param("size", size).param("facts", text(facts)).param("version", version).update();
        }
        jdbc.sql("DELETE FROM stage_file_trash WHERE storage_key = :key").param("key", key).update();
        if (replaced != null) {
            jdbc.sql("INSERT INTO stage_file_trash (storage_key, delete_after) VALUES (:key, now() + make_interval(mins => :grace)) ON CONFLICT (storage_key) DO NOTHING")
                    .param("key", replaced).param("grace", graceMinutes).update();
        }
        return Optional.of(new Saved(version, replaced));
    }

    /** Lần lưu thua (version lệch) hay lỗi: bỏ dấu của file đã xoá. */
    void forget(String key) {
        jdbc.sql("DELETE FROM stage_file_trash WHERE storage_key = :key").param("key", key).update();
    }

    List<Entry> entries(UUID centerId, UUID activityId) {
        return jdbc.sql("SELECT student_id, version, size_bytes, updated_at, facts::text AS facts FROM jr_projects WHERE center_id = :center AND activity_id = :activity ORDER BY updated_at DESC LIMIT 200")
                .param("center", centerId).param("activity", activityId)
                .query((rs, i) -> new Entry(rs.getObject("student_id", UUID.class), rs.getInt("version"), rs.getLong("size_bytes"), rs.getObject("updated_at", OffsetDateTime.class).toInstant(),
                        read(rs.getString("facts")))).list();
    }

    private JsonNode read(String value) {
        try {
            return json.readTree(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private String text(JsonNode node) {
        try {
            return json.writeValueAsString(node);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
