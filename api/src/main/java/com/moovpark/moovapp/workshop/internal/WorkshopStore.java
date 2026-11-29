package com.moovpark.moovapp.workshop.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Dự án của học sinh và mã chạy thử (V73). Chỉ SQL, không luật nghiệp vụ. */
@Repository
class WorkshopStore {

    record Project(JsonNode design, JsonNode blocks, int version, Instant updatedAt) {
    }

    record PreviewCode(String code, UUID studentId, UUID centerId, UUID courseId, UUID activityId, Instant expiresAt) {
    }

    private final JdbcClient jdbc;
    private final ObjectMapper json;

    WorkshopStore(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    Optional<Project> find(UUID studentId, UUID centerId, UUID activityId) {
        return jdbc.sql("SELECT design::text AS design, blocks::text AS blocks, version, updated_at FROM app_projects WHERE student_id = :student AND center_id = :center AND activity_id = :activity")
                .param("student", studentId).param("center", centerId).param("activity", activityId)
                .query((rs, i) -> new Project(read(rs.getString("design")), read(rs.getString("blocks")), rs.getInt("version"), rs.getObject("updated_at", OffsetDateTime.class).toInstant())).optional();
    }

    /**
     * Tạo dự án lần đầu ({@code expected == 0}) hoặc ghi đè khi {@code version} đang lưu đúng bằng {@code expected}. Một câu lệnh nguyên tử: hai máy ghi cùng lúc thì chỉ một bên thắng.
     *
     * @return version mới, hoặc rỗng nếu version lệch (409)
     */
    Optional<Integer> save(UUID studentId, UUID centerId, UUID activityId, int expected, JsonNode design, JsonNode blocks) {
        String designText = text(design);
        String blocksText = text(blocks);
        if (expected == 0) {
            return jdbc.sql("""
                            INSERT INTO app_projects (student_id, center_id, activity_id, design, blocks) VALUES (:student, :center, :activity, CAST(:design AS jsonb), CAST(:blocks AS jsonb))
                            ON CONFLICT DO NOTHING RETURNING version""")
                    .param("student", studentId).param("center", centerId).param("activity", activityId).param("design", designText).param("blocks", blocksText).query(Integer.class).optional();
        }
        return jdbc.sql("""
                        UPDATE app_projects SET design = CAST(:design AS jsonb), blocks = CAST(:blocks AS jsonb), version = version + 1, updated_at = now()
                         WHERE student_id = :student AND center_id = :center AND activity_id = :activity AND version = :expected RETURNING version""")
                .param("student", studentId).param("center", centerId).param("activity", activityId).param("expected", expected).param("design", designText).param("blocks", blocksText)
                .query(Integer.class).optional();
    }

    int activeCodes(UUID studentId, UUID centerId) {
        return jdbc.sql("SELECT count(*) FROM app_preview_codes WHERE student_id = :student AND center_id = :center AND expires_at > now()")
                .param("student", studentId).param("center", centerId).query(Integer.class).single();
    }

    /** @return false nếu mã đã có (trùng ngẫu nhiên: người gọi sinh mã khác) */
    boolean insertCode(String code, UUID studentId, UUID centerId, UUID courseId, UUID activityId, Instant expiresAt) {
        return jdbc.sql("""
                        INSERT INTO app_preview_codes (code, student_id, center_id, course_id, activity_id, expires_at)
                        SELECT :code, :student, :center, :course, :activity, :expires
                         WHERE NOT EXISTS (SELECT 1 FROM app_preview_codes WHERE code = :code AND expires_at > now())
                        ON CONFLICT (code) DO UPDATE SET student_id = EXCLUDED.student_id, center_id = EXCLUDED.center_id, course_id = EXCLUDED.course_id, activity_id = EXCLUDED.activity_id,
                                                         expires_at = EXCLUDED.expires_at, created_at = now()
                              WHERE app_preview_codes.expires_at <= now()""")
                .param("code", code).param("student", studentId).param("center", centerId).param("course", courseId).param("activity", activityId).param("expires", OffsetDateTime.ofInstant(expiresAt, java.time.ZoneOffset.UTC))
                .update() > 0;
    }

    Optional<PreviewCode> findCode(String code) {
        return jdbc.sql("SELECT code, student_id, center_id, course_id, activity_id, expires_at FROM app_preview_codes WHERE code = :code AND expires_at > now()")
                .param("code", code).query((rs, i) -> new PreviewCode(rs.getString("code"), rs.getObject("student_id", UUID.class), rs.getObject("center_id", UUID.class),
                        rs.getObject("course_id", UUID.class), rs.getObject("activity_id", UUID.class), rs.getObject("expires_at", OffsetDateTime.class).toInstant())).optional();
    }

    /** Mã hết hạn từ hơn một giờ: dọn (gọi mỗi lần tạo mã mới, không cần job riêng). */
    void purgeExpired() {
        jdbc.sql("DELETE FROM app_preview_codes WHERE expires_at < now() - interval '1 hour'").update();
    }

    /** Học sinh có dự án ở trung tâm này cho bài này không (giáo viên xem). */
    List<UUID> studentsWithProject(UUID centerId, UUID activityId) {
        return jdbc.sql("SELECT student_id FROM app_projects WHERE center_id = :center AND activity_id = :activity ORDER BY updated_at DESC LIMIT 200")
                .param("center", centerId).param("activity", activityId).query(UUID.class).list();
    }

    private String text(JsonNode node) {
        try {
            return json.writeValueAsString(node);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private JsonNode read(String text) {
        try {
            return json.readTree(text);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("app_projects chứa JSON hỏng", e);
        }
    }
}
