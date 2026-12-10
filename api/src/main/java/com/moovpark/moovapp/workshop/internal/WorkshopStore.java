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

    /** Một dòng app đã xuất bản (V86). {@code assetIds}: media của bài mà dự án dùng, chụp lúc xuất bản. */
    record Publication(UUID id, UUID studentId, UUID centerId, UUID courseId, UUID activityId, int generation, String visibility, String name, String icon,
                       JsonNode design, JsonNode blocks, List<UUID> assetIds, int version, Instant updatedAt) {
    }

    /** Kết quả ghi: id và generation giữ nguyên khi xuất bản lại (link không đổi), version tăng. */
    record Published(UUID id, int generation, int version) {
    }

    /** Dòng cho giáo viên: không có dự án, không có token. */
    record PublicationEntry(UUID id, UUID studentId, UUID activityId, String name, String visibility, Instant updatedAt) {
    }

    private static final String PUBLICATION_COLUMNS = """
            id, student_id, center_id, course_id, activity_id, generation, visibility, name, icon, design::text AS design, blocks::text AS blocks, asset_ids, version, updated_at""";

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final ProjectHistoryStore history;

    WorkshopStore(JdbcClient jdbc, ObjectMapper json, ProjectHistoryStore history) {
        this.history = history;
        this.jdbc = jdbc;
        this.json = json;
    }

    /** Bài em đã lưu dự án ở trung tâm này (một câu SELECT, không đọc nội dung dự án). */
    java.util.Set<UUID> savedActivities(UUID studentId, UUID centerId) {
        return new java.util.HashSet<>(jdbc.sql("SELECT activity_id FROM app_projects WHERE student_id = :student AND center_id = :center")
                .param("student", studentId).param("center", centerId).query(UUID.class).list());
    }

    Optional<Project> find(UUID studentId, UUID centerId, UUID activityId) {
        return jdbc.sql("SELECT design::text AS design, blocks::text AS blocks, version, updated_at FROM app_projects WHERE student_id = :student AND center_id = :center AND activity_id = :activity")
                .param("student", studentId).param("center", centerId).param("activity", activityId)
                .query((rs, i) -> new Project(read(rs.getString("design")), read(rs.getString("blocks")), rs.getInt("version"), rs.getObject("updated_at", OffsetDateTime.class).toInstant())).optional();
    }

    /**
     * Tạo dự án lần đầu ({@code expected == 0}) hoặc ghi đè khi {@code version} đang lưu đúng bằng {@code expected}. Một transaction khoá dòng đúng version: hai máy ghi cùng lúc thì chỉ
     * một bên thắng (bên kia đợi khoá rồi thấy version đã đổi). Bản bị thay có thể thành một bản lịch sử ({@link ProjectHistoryStore#keep}).
     *
     * @return version mới, hoặc rỗng nếu version lệch (409)
     */
    @org.springframework.transaction.annotation.Transactional
    Optional<Integer> save(UUID studentId, UUID centerId, UUID activityId, int expected, JsonNode design, JsonNode blocks) {
        String designText = text(design);
        String blocksText = text(blocks);
        if (expected == 0) {
            return jdbc.sql("""
                            INSERT INTO app_projects (student_id, center_id, activity_id, design, blocks) VALUES (:student, :center, :activity, CAST(:design AS jsonb), CAST(:blocks AS jsonb))
                            ON CONFLICT DO NOTHING RETURNING version""")
                    .param("student", studentId).param("center", centerId).param("activity", activityId).param("design", designText).param("blocks", blocksText).query(Integer.class).optional();
        }
        // Khoá dòng đúng version rồi mới ghi (H2): bản bị thay có thể thành một bản lịch sử; version lệch thì không khoá được gì và là 409 như trước.
        Optional<Project> old = jdbc.sql("""
                        SELECT design::text AS design, blocks::text AS blocks, version, updated_at FROM app_projects
                         WHERE student_id = :student AND center_id = :center AND activity_id = :activity AND version = :expected FOR UPDATE""")
                .param("student", studentId).param("center", centerId).param("activity", activityId).param("expected", expected)
                .query((rs, i) -> new Project(read(rs.getString("design")), read(rs.getString("blocks")), rs.getInt("version"), rs.getObject("updated_at", OffsetDateTime.class).toInstant()))
                .optional();
        if (old.isEmpty()) {
            return Optional.empty();
        }
        Project replaced = old.get();
        long size = (long) text(replaced.design()).getBytes(java.nio.charset.StandardCharsets.UTF_8).length + text(replaced.blocks()).getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        history.keep(ProjectHistoryStore.Kind.APP, studentId, centerId, activityId,
                new ProjectHistoryStore.Version(replaced.version(), replaced.updatedAt(), size, null, null, replaced.design(), replaced.blocks()));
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

    // ── Bản xuất bản (E1) ────────────────────────────────────────────────────

    Optional<Publication> findPublication(UUID studentId, UUID centerId, UUID activityId) {
        return jdbc.sql("SELECT " + PUBLICATION_COLUMNS + " FROM app_publications WHERE student_id = :student AND center_id = :center AND activity_id = :activity")
                .param("student", studentId).param("center", centerId).param("activity", activityId).query(this::publication).optional();
    }

    Optional<Publication> findPublicationByHash(String tokenHash) {
        return jdbc.sql("SELECT " + PUBLICATION_COLUMNS + " FROM app_publications WHERE token_hash = :hash").param("hash", tokenHash).query(this::publication).optional();
    }

    /**
     * Khoá (đến hết transaction) việc xuất bản của một em: hai tab xuất bản hai bài khác nhau cùng lúc đi lần lượt, nên trần số app không bị vượt. Dùng khoá tư vấn chứ không khoá dòng
     * `students`: khoá dòng (kể cả NO KEY UPDATE) làm các chỗ khác chờ không cần thiết.
     */
    void lockPublishing(UUID studentId) {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(:key, 0))").param("key", "app-publish:" + studentId).query().listOfRows();
    }

    /** Số app đã xuất bản của em ở trung tâm này, không tính dự án {@code exceptActivity} (xuất bản lại không tốn thêm chỗ). */
    int countPublications(UUID studentId, UUID centerId, UUID exceptActivity) {
        return jdbc.sql("SELECT count(*) FROM app_publications WHERE student_id = :student AND center_id = :center AND activity_id <> :activity")
                .param("student", studentId).param("center", centerId).param("activity", exceptActivity).query(Integer.class).single();
    }

    /**
     * Xuất bản lần đầu (dùng {@code newId} và {@code tokenHash}) hoặc xuất bản lại: giữ id, generation và token_hash (link không đổi), thay bản chụp và tăng version. Một câu lệnh nguyên tử trên
     * UNIQUE (học sinh, trung tâm, bài tập): hai máy bấm cùng lúc không tạo hai dòng.
     */
    Published upsertPublication(UUID newId, String tokenHash, UUID studentId, UUID centerId, UUID courseId, UUID activityId, String visibility, String name, String icon,
                                JsonNode design, JsonNode blocks, List<UUID> assetIds) {
        return jdbc.sql("""
                        INSERT INTO app_publications (id, student_id, center_id, course_id, activity_id, token_hash, visibility, name, icon, design, blocks, asset_ids)
                        VALUES (:id, :student, :center, :course, :activity, :hash, :visibility, :name, :icon, CAST(:design AS jsonb), CAST(:blocks AS jsonb), CAST(:assets AS uuid[]))
                        ON CONFLICT (student_id, center_id, activity_id) DO UPDATE
                           SET course_id = EXCLUDED.course_id, visibility = EXCLUDED.visibility, name = EXCLUDED.name, icon = EXCLUDED.icon, design = EXCLUDED.design, blocks = EXCLUDED.blocks,
                               asset_ids = EXCLUDED.asset_ids, version = app_publications.version + 1, updated_at = now()
                        RETURNING id, generation, version""")
                .param("id", newId).param("student", studentId).param("center", centerId).param("course", courseId).param("activity", activityId).param("hash", tokenHash)
                .param("visibility", visibility).param("name", name).param("icon", icon).param("design", text(design)).param("blocks", text(blocks)).param("assets", uuidArray(assetIds))
                .query((rs, i) -> new Published(rs.getObject("id", UUID.class), rs.getInt("generation"), rs.getInt("version"))).single();
    }

    /** Đổi link: generation tăng và hash mới, CHỈ khi generation đang lưu đúng bằng {@code expected} (hai lần đổi song song không để lại hash không khớp token nào). */
    boolean rotate(UUID id, int expected, String newHash) {
        return jdbc.sql("UPDATE app_publications SET generation = generation + 1, token_hash = :hash, updated_at = now() WHERE id = :id AND generation = :expected")
                .param("id", id).param("expected", expected).param("hash", newHash).update() > 0;
    }

    boolean deletePublication(UUID studentId, UUID centerId, UUID activityId) {
        return jdbc.sql("DELETE FROM app_publications WHERE student_id = :student AND center_id = :center AND activity_id = :activity")
                .param("student", studentId).param("center", centerId).param("activity", activityId).update() > 0;
    }

    /** Giáo viên gỡ: chỉ app của chính trung tâm (id của trung tâm khác không xoá được gì). @return bài tập của dòng bị xoá, rỗng nếu không có */
    Optional<UUID> deletePublicationOfCenter(UUID centerId, UUID id) {
        return jdbc.sql("DELETE FROM app_publications WHERE id = :id AND center_id = :center RETURNING activity_id").param("id", id).param("center", centerId).query(UUID.class).optional();
    }

    List<PublicationEntry> publicationsOfCenter(UUID centerId, int limit) {
        return jdbc.sql("SELECT id, student_id, activity_id, name, visibility, updated_at FROM app_publications WHERE center_id = :center ORDER BY updated_at DESC, id LIMIT :limit")
                .param("center", centerId).param("limit", limit)
                .query((rs, i) -> new PublicationEntry(rs.getObject("id", UUID.class), rs.getObject("student_id", UUID.class), rs.getObject("activity_id", UUID.class),
                        rs.getString("name"), rs.getString("visibility"), rs.getObject("updated_at", OffsetDateTime.class).toInstant())).list();
    }

    private Publication publication(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        UUID[] assets = (UUID[]) rs.getArray("asset_ids").getArray();
        return new Publication(rs.getObject("id", UUID.class), rs.getObject("student_id", UUID.class), rs.getObject("center_id", UUID.class), rs.getObject("course_id", UUID.class),
                rs.getObject("activity_id", UUID.class), rs.getInt("generation"), rs.getString("visibility"), rs.getString("name"), rs.getString("icon"), read(rs.getString("design")),
                read(rs.getString("blocks")), List.of(assets), rs.getInt("version"), rs.getObject("updated_at", OffsetDateTime.class).toInstant());
    }

    private static String uuidArray(List<UUID> ids) {
        return "{" + ids.stream().map(UUID::toString).collect(java.util.stream.Collectors.joining(",")) + "}";
    }
}
