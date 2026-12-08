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
 * Dự án tự do (V92): bản remix của em. Chỉ SQL, không luật nghiệp vụ. {@code showcase_items.remix_count} do trigger của DB giữ khớp, nên code này không tự cộng trừ.
 */
@Repository
class FreeProjectStore {

    /**
     * Một dự án tự do cho người chủ. {@code sourceItemId} chỉ có khi mục nguồn còn ĐÃ DUYỆT (để web dẫn về mục); {@code sourceStudentId} là em tác giả của mục nguồn (để tra nhãn), null khi mục nguồn đã
     * bị xoá.
     */
    record Project(UUID id, String kind, String title, UUID sourceItemId, UUID sourceStudentId, String fileKey, long sizeBytes, boolean takenDown, Instant createdAt) {
    }

    /** Bản APP để chạy thử. {@code takenDown}: mục nguồn đang bị ẩn, không phát nội dung. */
    record AppSnapshot(String title, JsonNode design, JsonNode blocks, boolean takenDown) {
    }

    /** Một bản sao media (ảnh, âm thanh) của dự án APP, ở key riêng của em. */
    record MediaCopy(UUID assetId, String storageKey, String contentType, long sizeBytes) {
    }

    /** Bản sao media để phát lại, kèm cờ ẩn của dự án chứa nó. */
    record MediaFile(String storageKey, String contentType, long sizeBytes, boolean takenDown) {
    }

    /** Bản remix đã có của một mục. */
    record Existing(UUID id, boolean takenDown) {
    }

    enum Outcome {
        /** Đã tạo bản sao mới. */
        CREATED,
        /** Em đã sao mục này rồi: trả bản đã có. */
        EXISTS,
        /** Đủ số dự án tối đa. */
        LIMIT,
        /** Mục nguồn không còn (đã ẩn, đã xoá, đổi loại) hay không đúng trung tâm. */
        GONE
    }

    record Remixed(Outcome outcome, UUID id) {
    }

    private static final String COLUMNS = """
            f.id, f.kind, f.title, CASE WHEN s.status = 'APPROVED' THEN s.id END AS source_item_id, s.student_id AS source_student_id, f.file_key, coalesce(f.size_bytes, 0) AS size_bytes, f.taken_down, f.created_at""";
    private static final String FROM = " FROM free_projects f LEFT JOIN showcase_items s ON s.id = f.source_item_id";

    private final JdbcClient jdbc;
    private final ObjectMapper json;

    FreeProjectStore(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /** Dự án tự do của em ở trung tâm này, mới nhất trước. Mỗi em tối đa {@code showcase.free_projects_max} (trần 100) nên không phân trang. */
    List<Project> list(UUID studentId, UUID centerId) {
        return jdbc.sql("SELECT " + COLUMNS + FROM + " WHERE f.student_id = :student AND f.center_id = :center ORDER BY f.created_at DESC, f.id LIMIT 200")
                .param("student", studentId).param("center", centerId).query(FreeProjectStore::project).list();
    }

    /** Chỉ dự án của CHÍNH em ở đúng trung tâm: của bạn hay id lạ đều là rỗng. */
    Optional<Project> find(UUID id, UUID studentId, UUID centerId) {
        return jdbc.sql("SELECT " + COLUMNS + FROM + " WHERE f.id = :id AND f.student_id = :student AND f.center_id = :center")
                .param("id", id).param("student", studentId).param("center", centerId).query(FreeProjectStore::project).optional();
    }

    /** Bản em đã sao từ mục này (nếu có). */
    Optional<Existing> findRemix(UUID studentId, UUID centerId, UUID itemId) {
        return jdbc.sql("SELECT id, taken_down FROM free_projects WHERE student_id = :student AND center_id = :center AND source_item_id = :item")
                .param("student", studentId).param("center", centerId).param("item", itemId).query((rs, n) -> new Existing(rs.getObject("id", UUID.class), rs.getBoolean("taken_down"))).optional();
    }

    int count(UUID studentId, UUID centerId) {
        return jdbc.sql("SELECT count(*) FROM free_projects WHERE student_id = :student AND center_id = :center").param("student", studentId).param("center", centerId).query(Integer.class).single();
    }

    Optional<AppSnapshot> appSnapshot(UUID id, UUID studentId, UUID centerId) {
        return jdbc.sql("SELECT title, design::text AS design, blocks::text AS blocks, taken_down FROM free_projects WHERE id = :id AND student_id = :student AND center_id = :center AND kind = 'APP'")
                .param("id", id).param("student", studentId).param("center", centerId)
                .query((rs, n) -> new AppSnapshot(rs.getString("title"), read(rs.getString("design")), read(rs.getString("blocks")), rs.getBoolean("taken_down"))).optional();
    }

    /** Các bản sao media của dự án APP của em (rỗng nếu dự án không phải của em). */
    List<MediaCopy> media(UUID id, UUID studentId, UUID centerId) {
        return jdbc.sql("""
                        SELECT m.asset_id, m.storage_key, m.content_type, m.size_bytes FROM free_project_media m JOIN free_projects f ON f.id = m.free_project_id
                         WHERE f.id = :id AND f.student_id = :student AND f.center_id = :center ORDER BY m.asset_id""")
                .param("id", id).param("student", studentId).param("center", centerId)
                .query((rs, n) -> new MediaCopy(rs.getObject("asset_id", UUID.class), rs.getString("storage_key"), rs.getString("content_type"), rs.getLong("size_bytes"))).list();
    }

    Optional<MediaFile> mediaFile(UUID id, UUID studentId, UUID centerId, UUID assetId) {
        return jdbc.sql("""
                        SELECT m.storage_key, m.content_type, m.size_bytes, f.taken_down FROM free_project_media m JOIN free_projects f ON f.id = m.free_project_id
                         WHERE f.id = :id AND f.student_id = :student AND f.center_id = :center AND m.asset_id = :asset""")
                .param("id", id).param("student", studentId).param("center", centerId).param("asset", assetId)
                .query((rs, n) -> new MediaFile(rs.getString("storage_key"), rs.getString("content_type"), rs.getLong("size_bytes"), rs.getBoolean("taken_down"))).optional();
    }

    /** Ghi dấu "file có thể mồ côi" TRƯỚC khi đưa bản sao lên bucket (cùng cách với {@code ShowcaseStore.expectFile}); bảng dấu dùng chung. */
    void expectFile(String key) {
        jdbc.sql("INSERT INTO stage_file_trash (storage_key, delete_after) VALUES (:key, now() + interval '1 day') ON CONFLICT (storage_key) DO NOTHING").param("key", key).update();
    }

    /** Remix thua hay lỗi: bỏ dấu của file đã xoá. */
    void forget(String key) {
        jdbc.sql("DELETE FROM stage_file_trash WHERE storage_key = :key").param("key", key).update();
    }

    /**
     * Sao một mục trưng bày ĐÃ DUYỆT của đúng trung tâm thành dự án tự do của em, MỘT transaction: khoá (đến hết transaction) việc remix của em để hai tab không vượt trần, bỏ bản remix cũ đang bị ẩn
     * của mục này (không dùng được, em sao lại để lấy bản mới), trả bản đã có nếu còn dùng được, kiểm trần, rồi MỘT câu {@code INSERT ... SELECT} chép tiêu đề, thiết kế, khối và danh sách media từ mục
     * (chỉ khi mục còn ĐÃ DUYỆT ở đúng trung tâm, đúng loại {@code kind} và đúng {@code sourceVersion} em đã sao file và media: ẩn, đổi loại hay gửi lại giữa chừng là {@code GONE}). Câu SELECT khoá dòng
     * mục bằng {@code FOR SHARE}: ẩn mục (câu UPDATE khoá dòng đó, rồi đánh dấu bản sao trong cùng transaction) hoặc chờ bản sao này commit rồi thấy nó, hoặc làm câu này thấy mục đã ẩn.
     * Thành công thì thêm dòng media và bỏ dấu của các file mới.
     *
     * @param fileKey key bản sao ở bucket (STAGE, JR) hay null (APP); @param sizeBytes cỡ file hay null; @param media bản sao media đã đưa lên bucket (APP)
     */
    @Transactional
    Remixed remix(UUID newId, UUID studentId, UUID centerId, UUID itemId, String kind, int sourceVersion, int max, String fileKey, Long sizeBytes, List<MediaCopy> media) {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(:key, 0))").param("key", "free-project:" + studentId).query().listOfRows();
        jdbc.sql("DELETE FROM free_projects WHERE student_id = :student AND center_id = :center AND source_item_id = :item AND taken_down")
                .param("student", studentId).param("center", centerId).param("item", itemId).update();
        Optional<Existing> existing = findRemix(studentId, centerId, itemId);
        if (existing.isPresent()) {
            return new Remixed(Outcome.EXISTS, existing.get().id());
        }
        if (count(studentId, centerId) >= max) {
            return new Remixed(Outcome.LIMIT, null);
        }
        int inserted = jdbc.sql("""
                        INSERT INTO free_projects (id, center_id, student_id, kind, title, source_item_id, source_version, design, blocks, asset_ids, file_key, size_bytes)
                        SELECT :id, i.center_id, :student, i.kind, i.title, i.id, i.source_version, i.design, i.blocks, i.asset_ids, CAST(:key AS varchar), CAST(:size AS bigint)
                          FROM showcase_items i WHERE i.id = :item AND i.center_id = :center AND i.status = 'APPROVED' AND i.kind = :kind AND i.source_version = :version FOR SHARE OF i""")
                .param("id", newId).param("student", studentId).param("item", itemId).param("center", centerId).param("kind", kind).param("version", sourceVersion).param("key", fileKey).param("size", sizeBytes)
                .update();
        if (inserted == 0) {
            return new Remixed(Outcome.GONE, null);
        }
        for (MediaCopy copy : media) {
            jdbc.sql("INSERT INTO free_project_media (free_project_id, asset_id, storage_key, content_type, size_bytes) VALUES (:id, :asset, :key, :type, :size)")
                    .param("id", newId).param("asset", copy.assetId()).param("key", copy.storageKey()).param("type", copy.contentType()).param("size", copy.sizeBytes()).update();
            forget(copy.storageKey());
        }
        if (fileKey != null) {
            forget(fileKey);
        }
        return new Remixed(Outcome.CREATED, newId);
    }

    /** Em xoá dự án của CHÍNH mình (của bạn hay không có thì 0 dòng, người gọi không phân biệt). File đi theo nhờ trigger. */
    boolean deleteOwn(UUID id, UUID studentId, UUID centerId) {
        return jdbc.sql("DELETE FROM free_projects WHERE id = :id AND student_id = :student AND center_id = :center").param("id", id).param("student", studentId).param("center", centerId).update() > 0;
    }

    private static Project project(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new Project(rs.getObject("id", UUID.class), rs.getString("kind"), rs.getString("title"), rs.getObject("source_item_id", UUID.class), rs.getObject("source_student_id", UUID.class),
                rs.getString("file_key"), rs.getLong("size_bytes"), rs.getBoolean("taken_down"), rs.getObject("created_at", OffsetDateTime.class).toInstant());
    }

    private JsonNode read(String value) {
        try {
            return json.readTree(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
