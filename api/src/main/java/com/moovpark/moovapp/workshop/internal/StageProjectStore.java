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

/** Dự án Sân khấu Khối của học sinh và danh sách file cần dọn (V88). Chỉ SQL, không luật nghiệp vụ. */
@Repository
class StageProjectStore {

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

    StageProjectStore(JdbcClient jdbc, ObjectMapper json, ProjectHistoryStore history) {
        this.history = history;
        this.jdbc = jdbc;
        this.json = json;
    }

    /** Bài em đã lưu dự án ở trung tâm này (một câu SELECT, không đọc nội dung dự án). */
    java.util.Set<UUID> savedActivities(UUID studentId, UUID centerId) {
        return new java.util.HashSet<>(jdbc.sql("SELECT activity_id FROM stage_projects WHERE student_id = :student AND center_id = :center")
                .param("student", studentId).param("center", centerId).query(UUID.class).list());
    }

    Optional<Project> find(UUID studentId, UUID centerId, UUID activityId) {
        return jdbc.sql("SELECT storage_key, size_bytes, facts::text AS facts, version, updated_at FROM stage_projects WHERE student_id = :student AND center_id = :center AND activity_id = :activity")
                .param("student", studentId).param("center", centerId).param("activity", activityId)
                .query((rs, i) -> new Project(rs.getString("storage_key"), rs.getLong("size_bytes"), read(rs.getString("facts")), rs.getInt("version"),
                        rs.getObject("updated_at", OffsetDateTime.class).toInstant())).optional();
    }

    /**
     * Ghi dấu "file có thể mồ côi" TRƯỚC khi đưa file lên bucket: máy sập giữa chừng thì {@link #claimDue} vẫn biết key để xem có dòng nào giữ nó không rồi xoá. Một ngày sau khi ghi.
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
        Optional<Project> current = jdbc.sql("SELECT storage_key, size_bytes, facts::text AS facts, version, updated_at FROM stage_projects WHERE student_id = :student AND center_id = :center AND activity_id = :activity FOR UPDATE")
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
                            INSERT INTO stage_projects (student_id, center_id, activity_id, storage_key, size_bytes, facts)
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
            boolean kept = history.keep(ProjectHistoryStore.Kind.STAGE, studentId, centerId, activityId,
                    new ProjectHistoryStore.Version(old.version(), old.updatedAt(), old.sizeBytes(), old.facts(), old.storageKey(), null, null));
            replaced = kept ? null : old.storageKey();
            jdbc.sql("""
                            UPDATE stage_projects SET storage_key = :key, size_bytes = :size, facts = CAST(:facts AS jsonb), version = :version, updated_at = now()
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

    /** File bị thay (không phải qua {@link #save}): xoá sau {@code graceMinutes} phút, để lượt tải đang chạy xong. */
    void discard(String key, int graceMinutes) {
        jdbc.sql("INSERT INTO stage_file_trash (storage_key, delete_after) VALUES (:key, now() + make_interval(mins => :grace)) ON CONFLICT (storage_key) DO NOTHING")
                .param("key", key).param("grace", graceMinutes).update();
    }

    /** Lần lưu thua (version lệch) hay lỗi: bỏ dấu của file đã xoá. */
    void forget(String key) {
        jdbc.sql("DELETE FROM stage_file_trash WHERE storage_key = :key").param("key", key).update();
    }

    List<Entry> entries(UUID centerId, UUID activityId) {
        return jdbc.sql("SELECT student_id, version, size_bytes, updated_at, facts::text AS facts FROM stage_projects WHERE center_id = :center AND activity_id = :activity ORDER BY updated_at DESC LIMIT 200")
                .param("center", centerId).param("activity", activityId)
                .query((rs, i) -> new Entry(rs.getObject("student_id", UUID.class), rs.getInt("version"), rs.getLong("size_bytes"), rs.getObject("updated_at", OffsetDateTime.class).toInstant(),
                        read(rs.getString("facts")))).list();
    }

    /**
     * Lấy (xoá khỏi danh sách) tối đa {@code limit} key đã tới hạn, {@code FOR UPDATE SKIP LOCKED}: hai instance không dọn trùng. Key vẫn có dòng dự án giữ thì chỉ bỏ dấu, không trả về
     * (file còn chủ không bao giờ bị xoá). Bảng dấu dùng chung với Sân khấu Bé (V90) và Phòng trưng bày (V91) và dự án tự do (V92), nên "chủ" là dòng của MỘT TRONG NĂM bảng {@code stage_projects}, {@code jr_projects}, {@code showcase_items}, {@code free_projects}, {@code free_project_media}.
     */
    @Transactional
    List<String> claimDue(int limit) {
        return jdbc.sql("""
                        WITH due AS (SELECT storage_key FROM stage_file_trash WHERE delete_after <= now() ORDER BY delete_after LIMIT :limit FOR UPDATE SKIP LOCKED),
                             gone AS (DELETE FROM stage_file_trash t USING due WHERE t.storage_key = due.storage_key RETURNING t.storage_key)
                        SELECT storage_key FROM gone WHERE NOT EXISTS (SELECT 1 FROM stage_projects p WHERE p.storage_key = gone.storage_key)
                           AND NOT EXISTS (SELECT 1 FROM jr_projects j WHERE j.storage_key = gone.storage_key)
                           AND NOT EXISTS (SELECT 1 FROM project_history h WHERE h.storage_key = gone.storage_key)
                           AND NOT EXISTS (SELECT 1 FROM capstone_snapshots c WHERE c.storage_key = gone.storage_key)
                           AND NOT EXISTS (SELECT 1 FROM showcase_items s WHERE s.file_key = gone.storage_key)
                           AND NOT EXISTS (SELECT 1 FROM free_projects f WHERE f.file_key = gone.storage_key)
                           AND NOT EXISTS (SELECT 1 FROM free_project_media m WHERE m.storage_key = gone.storage_key)""")
                .param("limit", limit).query(String.class).list();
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
