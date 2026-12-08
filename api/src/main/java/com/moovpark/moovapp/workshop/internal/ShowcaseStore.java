package com.moovpark.moovapp.workshop.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.core.simple.JdbcClient.StatementSpec;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Phòng trưng bày (V91): mục trưng bày, cảm xúc và báo cáo. Chỉ SQL, không luật nghiệp vụ. Ba bộ đếm {@code like_count}, {@code report_count} và {@code remix_count} (V92, từ free_projects) do trigger của DB giữ khớp (cùng transaction),
 * nên code này không tự cộng trừ chúng.
 */
@Repository
class ShowcaseStore {

    /** Siêu dữ liệu một mục, KHÔNG có bản chụp. {@code myReaction}: khoá cảm xúc của người hỏi, null nếu chưa thả. */
    record Meta(UUID id, UUID centerId, UUID studentId, String kind, UUID courseId, UUID activityId, String title, String status, String hiddenReason, String fileKey, long sizeBytes,
                int sourceVersion, int likeCount, int reportCount, int remixCount, String myReaction, Instant createdAt, Instant approvedAt) {
    }

    /** Bản chụp APP của một mục, cho màn chạy thử. */
    record AppSnapshot(UUID courseId, String title, int sourceVersion, JsonNode design, JsonNode blocks, List<UUID> assetIds) {
    }

    /** Một dòng danh sách (của học sinh hay giáo viên): không bản chụp. */
    record Row(UUID id, UUID studentId, String kind, UUID courseId, UUID activityId, String title, String status, String hiddenReason, int likeCount, int reportCount, int remixCount,
               String myReaction, Instant createdAt, Instant approvedAt) {
    }

    record Page(List<Row> rows, long total) {
    }

    /** Kết quả {@link #submit}: id mục và key file bị thay (null nếu không có), để người gọi đã cho vào danh sách dọn. */
    record Submitted(UUID id, int sourceVersion, String replacedKey) {
    }

    private static final String META_COLUMNS = """
            i.id, i.center_id, i.student_id, i.kind, i.course_id, i.activity_id, i.title, i.status, i.hidden_reason, i.file_key, coalesce(i.size_bytes, 0) AS size_bytes, i.source_version,
            i.like_count, i.report_count, i.remix_count, i.created_at, i.approved_at""";
    private static final String ROW_COLUMNS = """
            i.id, i.student_id, i.kind, i.course_id, i.activity_id, i.title, i.status, i.hidden_reason, i.like_count, i.report_count, i.remix_count, i.created_at, i.approved_at""";

    private final JdbcClient jdbc;
    private final ObjectMapper json;

    ShowcaseStore(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    // ── Đọc ─────────────────────────────────────────────────────────────────

    /** @param viewer học sinh hỏi (để biết cảm xúc của em); null cho giáo viên */
    Optional<Meta> meta(UUID id, UUID viewer) {
        return jdbc.sql("SELECT " + META_COLUMNS + ", r.emoji AS my_reaction FROM showcase_items i LEFT JOIN showcase_reactions r ON r.item_id = i.id AND r.student_id = CAST(:viewer AS uuid) WHERE i.id = :id")
                .param("id", id).param("viewer", viewer)
                .query((rs, n) -> new Meta(rs.getObject("id", UUID.class), rs.getObject("center_id", UUID.class), rs.getObject("student_id", UUID.class), rs.getString("kind"),
                        rs.getObject("course_id", UUID.class), rs.getObject("activity_id", UUID.class), rs.getString("title"), rs.getString("status"), rs.getString("hidden_reason"),
                        rs.getString("file_key"), rs.getLong("size_bytes"), rs.getInt("source_version"), rs.getInt("like_count"), rs.getInt("report_count"), rs.getInt("remix_count"), rs.getString("my_reaction"),
                        rs.getObject("created_at", OffsetDateTime.class).toInstant(), instant(rs.getObject("approved_at", OffsetDateTime.class)))).optional();
    }

    Optional<AppSnapshot> appSnapshot(UUID id) {
        return jdbc.sql("SELECT course_id, title, source_version, design::text AS design, blocks::text AS blocks, asset_ids FROM showcase_items WHERE id = :id AND kind = 'APP'").param("id", id)
                .query((rs, n) -> new AppSnapshot(rs.getObject("course_id", UUID.class), rs.getString("title"), rs.getInt("source_version"), read(rs.getString("design")), read(rs.getString("blocks")),
                        List.of((UUID[]) rs.getArray("asset_ids").getArray()))).optional();
    }

    /** Mục ĐÃ DUYỆT của một trung tâm, mới nhất trước (có thể lọc theo loại). Một câu SELECT cho cả trang kèm cảm xúc của người hỏi. */
    Page approved(UUID centerId, UUID viewer, String kind, int limit, int offset) {
        return page(centerId, viewer, "APPROVED", kind, limit, offset);
    }

    /** Hàng chờ của giáo viên: {@code status} null là mọi trạng thái. */
    Page ofCenter(UUID centerId, String status, int limit, int offset) {
        return page(centerId, null, status, null, limit, offset);
    }

    private Page page(UUID centerId, UUID viewer, String status, String kind, int limit, int offset) {
        String where = " WHERE i.center_id = :center" + (status == null ? "" : " AND i.status = :status") + (kind == null ? "" : " AND i.kind = :kind");
        long total = bind(jdbc.sql("SELECT count(*) FROM showcase_items i" + where), centerId, status, kind).query(Long.class).single();
        List<Row> rows = bind(jdbc.sql("SELECT " + ROW_COLUMNS + ", r.emoji AS my_reaction FROM showcase_items i LEFT JOIN showcase_reactions r ON r.item_id = i.id AND r.student_id = CAST(:viewer AS uuid)"
                        + where + " ORDER BY i.created_at DESC, i.id LIMIT :limit OFFSET :offset").param("viewer", viewer).param("limit", limit).param("offset", offset), centerId, status, kind)
                .query(ShowcaseStore::row).list();
        return new Page(rows, total);
    }

    /** Mục của chính em (mọi trạng thái), mới nhất trước. Mỗi em tối đa {@code showcase.max_items_per_student} mục nên không phân trang. */
    List<Row> mine(UUID studentId, UUID centerId) {
        return jdbc.sql("SELECT " + ROW_COLUMNS + ", NULL AS my_reaction FROM showcase_items i WHERE i.student_id = :student AND i.center_id = :center ORDER BY i.created_at DESC, i.id LIMIT 200")
                .param("student", studentId).param("center", centerId).query(ShowcaseStore::row).list();
    }

    /** Số mục của em ở trung tâm này, không tính mục của bài {@code exceptActivity} (gửi lại không tốn thêm chỗ). */
    int count(UUID studentId, UUID centerId, UUID exceptActivity) {
        return jdbc.sql("SELECT count(*) FROM showcase_items WHERE student_id = :student AND center_id = :center AND activity_id <> :activity")
                .param("student", studentId).param("center", centerId).param("activity", exceptActivity).query(Integer.class).single();
    }

    // ── Gửi ─────────────────────────────────────────────────────────────────

    /** Ghi dấu "file có thể mồ côi" TRƯỚC khi đưa bản sao lên bucket (cùng cách với {@code StageProjectStore.expectFile}); bảng dấu dùng chung. */
    void expectFile(String key) {
        jdbc.sql("INSERT INTO stage_file_trash (storage_key, delete_after) VALUES (:key, now() + interval '1 day') ON CONFLICT (storage_key) DO NOTHING").param("key", key).update();
    }

    /** Lần gửi thua (vượt trần) hay lỗi: bỏ dấu của file đã xoá. */
    void forget(String key) {
        jdbc.sql("DELETE FROM stage_file_trash WHERE storage_key = :key").param("key", key).update();
    }

    /** Khoá (đến hết transaction) việc gửi của một em: hai tab gửi hai bài khác nhau cùng lúc đi lần lượt, nên trần số mục không bị vượt. Khoá tư vấn như {@code WorkshopStore.lockPublishing}. */
    private void lockSubmitting(UUID studentId) {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(:key, 0))").param("key", "showcase-submit:" + studentId).query().listOfRows();
    }

    /**
     * Gửi (hay gửi lại) một bản chụp, MỘT transaction: khoá việc gửi của em, kiểm trần, rồi tạo mục mới ({@code newId}) hoặc THAY bản chụp của mục cũ của cùng bài (giữ id, tăng
     * {@code source_version}, về PENDING, xoá hết cảm xúc và báo cáo, bỏ người duyệt: giáo viên phải duyệt lại). Thành công thì bỏ dấu của file mới và đặt file cũ (nếu có) vào danh sách dọn sau
     * {@code graceMinutes} phút (lượt tải đang chạy xong). Quá trần là rỗng: người gọi xoá file vừa đưa lên.
     *
     * @param design null với STAGE và JR; @param fileKey null với APP
     */
    @Transactional
    Optional<Submitted> submit(UUID newId, UUID studentId, UUID centerId, String kind, UUID courseId, UUID activityId, String title, int maxItems, JsonNode design, JsonNode blocks,
                               List<UUID> assetIds, String fileKey, Long sizeBytes, JsonNode facts, int graceMinutes) {
        lockSubmitting(studentId);
        if (count(studentId, centerId, activityId) >= maxItems) {
            return Optional.empty();
        }
        Optional<ExistingRef> existing = jdbc.sql("SELECT id, file_key FROM showcase_items WHERE student_id = :student AND center_id = :center AND activity_id = :activity FOR UPDATE")
                .param("student", studentId).param("center", centerId).param("activity", activityId)
                .query((rs, n) -> new ExistingRef(rs.getObject("id", UUID.class), rs.getString("file_key"))).optional();
        UUID id;
        int version;
        String replaced = null;
        if (existing.isEmpty()) {
            id = newId;
            version = 1;
            jdbc.sql("""
                            INSERT INTO showcase_items (id, center_id, student_id, kind, course_id, activity_id, title, design, blocks, asset_ids, file_key, size_bytes, facts)
                            VALUES (:id, :center, :student, :kind, :course, :activity, :title, CAST(:design AS jsonb), CAST(:blocks AS jsonb), CAST(:assets AS uuid[]), CAST(:key AS varchar), CAST(:size AS bigint), CAST(:facts AS jsonb))""")
                    .param("id", id).param("center", centerId).param("student", studentId).param("kind", kind).param("course", courseId).param("activity", activityId).param("title", title)
                    .param("design", text(design)).param("blocks", text(blocks)).param("assets", uuidArray(assetIds)).param("key", fileKey).param("size", sizeBytes).param("facts", text(facts)).update();
        } else {
            id = existing.get().id();
            replaced = existing.get().fileKey();
            // Cảm xúc và báo cáo thuộc về bản chụp CŨ: xoá trước (trigger giữ bộ đếm khớp), rồi thay bản chụp. `created_at` đặt lại: bản gửi lại là một bài mới cho bạn xem (xếp theo ngày gửi).
            jdbc.sql("DELETE FROM showcase_reactions WHERE item_id = :id").param("id", id).update();
            jdbc.sql("DELETE FROM showcase_reports WHERE item_id = :id").param("id", id).update();
            version = jdbc.sql("""
                            UPDATE showcase_items SET kind = :kind, course_id = :course, title = :title, status = 'PENDING', hidden_reason = NULL, approved_by = NULL, approved_at = NULL,
                                   design = CAST(:design AS jsonb), blocks = CAST(:blocks AS jsonb), asset_ids = CAST(:assets AS uuid[]), file_key = CAST(:key AS varchar), size_bytes = CAST(:size AS bigint), facts = CAST(:facts AS jsonb),
                                   source_version = source_version + 1, like_count = 0, report_count = 0, created_at = now(), updated_at = now()
                             WHERE id = :id RETURNING source_version""")
                    .param("id", id).param("kind", kind).param("course", courseId).param("title", title).param("design", text(design)).param("blocks", text(blocks)).param("assets", uuidArray(assetIds))
                    .param("key", fileKey).param("size", sizeBytes).param("facts", text(facts)).query(Integer.class).single();
        }
        if (fileKey != null) {
            jdbc.sql("DELETE FROM stage_file_trash WHERE storage_key = :key").param("key", fileKey).update();
        }
        if (replaced != null) {
            jdbc.sql("INSERT INTO stage_file_trash (storage_key, delete_after) VALUES (:key, now() + make_interval(mins => :grace)) ON CONFLICT (storage_key) DO NOTHING")
                    .param("key", replaced).param("grace", graceMinutes).update();
        }
        return Optional.of(new Submitted(id, version, replaced));
    }

    private record ExistingRef(UUID id, String fileKey) {
    }

    // ── Cảm xúc ─────────────────────────────────────────────────────────────

    /**
     * Thả hay đổi cảm xúc, MỘT câu lệnh: chỉ khi mục còn ĐÃ DUYỆT ở đúng trung tâm. Đổi emoji không đổi {@code like_count} (trigger chỉ chạy khi thêm hay xoá dòng).
     *
     * @return false nếu mục không còn ở trạng thái đã duyệt (404)
     */
    boolean react(UUID itemId, UUID centerId, UUID studentId, String emoji) {
        return jdbc.sql("""
                        INSERT INTO showcase_reactions (item_id, student_id, emoji)
                        SELECT id, :student, :emoji FROM showcase_items WHERE id = :item AND center_id = :center AND status = 'APPROVED'
                        ON CONFLICT (item_id, student_id) DO UPDATE SET emoji = EXCLUDED.emoji""")
                .param("item", itemId).param("center", centerId).param("student", studentId).param("emoji", emoji).update() > 0;
    }

    /** Bỏ cảm xúc (không có thì thôi). Chỉ dòng của chính em. */
    void unreact(UUID itemId, UUID studentId) {
        jdbc.sql("DELETE FROM showcase_reactions WHERE item_id = :item AND student_id = :student").param("item", itemId).param("student", studentId).update();
    }

    // ── Báo cáo ─────────────────────────────────────────────────────────────

    /**
     * Báo cáo một mục (mỗi em một lần: báo lại là không sao). Hai câu trong MỘT transaction: thêm dòng báo cáo (trigger tăng {@code report_count}), rồi MỘT câu UPDATE có điều kiện đưa mục ĐÃ DUYỆT sang
     * HIDDEN/REPORTED khi đủ {@code threshold} em khác nhau. Người báo cùng lúc đi lần lượt qua khoá dòng của mục nên bên nào cũng thấy số đủ.
     *
     * @return false nếu mục không còn ở trạng thái đã duyệt ở đúng trung tâm (404)
     */
    @Transactional
    boolean report(UUID itemId, UUID centerId, UUID studentId, String reason, int threshold) {
        int inserted = jdbc.sql("""
                        INSERT INTO showcase_reports (item_id, student_id, reason)
                        SELECT id, :student, :reason FROM showcase_items WHERE id = :item AND center_id = :center AND status = 'APPROVED'
                        ON CONFLICT (item_id, student_id) DO NOTHING""")
                .param("item", itemId).param("center", centerId).param("student", studentId).param("reason", reason).update();
        if (inserted == 0) {
            // Hoặc mục không còn hiện, hoặc em đã báo rồi (không sao): chỉ phân biệt hai ca bằng việc em đã có dòng hay chưa.
            return jdbc.sql("SELECT EXISTS (SELECT 1 FROM showcase_reports r JOIN showcase_items i ON i.id = r.item_id WHERE r.item_id = :item AND r.student_id = :student AND i.center_id = :center AND i.status = 'APPROVED')")
                    .param("item", itemId).param("student", studentId).param("center", centerId).query(Boolean.class).single();
        }
        int hidden = jdbc.sql("UPDATE showcase_items SET status = 'HIDDEN', hidden_reason = 'REPORTED', updated_at = now() WHERE id = :item AND status = 'APPROVED' AND report_count >= :threshold")
                .param("item", itemId).param("threshold", threshold).update();
        if (hidden > 0) {
            takeDownCopies(itemId);
        }
        return true;
    }

    // ── Kiểm duyệt ──────────────────────────────────────────────────────────

    /**
     * Duyệt: PENDING hay HIDDEN sang APPROVED, MỘT câu UPDATE có điều kiện. Xoá báo cáo cũ (giáo viên đã xem và cho qua, em báo lại được) trong cùng transaction.
     *
     * @return số dòng đổi: 0 là đã duyệt rồi hay không có mục (người gọi phân biệt bằng {@link #meta})
     */
    @Transactional
    int approve(UUID itemId, UUID centerId, UUID staffId) {
        int changed = jdbc.sql("""
                        UPDATE showcase_items SET status = 'APPROVED', hidden_reason = NULL, approved_by = :staff, approved_at = now(), updated_at = now()
                         WHERE id = :item AND center_id = :center AND status IN ('PENDING', 'HIDDEN')""")
                .param("item", itemId).param("center", centerId).param("staff", staffId).update();
        if (changed > 0) {
            jdbc.sql("DELETE FROM showcase_reports WHERE item_id = :item").param("item", itemId).update();
            // Duyệt lại thì mở lại các bản remix của ĐÚNG phiên bản này (bản của phiên bản cũ đã bị ẩn vì nội dung xấu ở lại bị ẩn).
            jdbc.sql("UPDATE free_projects f SET taken_down = false FROM showcase_items i WHERE i.id = :item AND f.source_item_id = i.id AND f.source_version = i.source_version")
                    .param("item", itemId).update();
        }
        return changed;
    }

    /** Ẩn do giáo viên: PENDING, APPROVED hay HIDDEN do báo cáo sang HIDDEN/TEACHER. Ẩn rồi (do giáo viên) thì 0 dòng. */
    @Transactional
    int hide(UUID itemId, UUID centerId) {
        int changed = jdbc.sql("""
                        UPDATE showcase_items SET status = 'HIDDEN', hidden_reason = 'TEACHER', updated_at = now()
                         WHERE id = :item AND center_id = :center AND NOT (status = 'HIDDEN' AND hidden_reason = 'TEACHER')""")
                .param("item", itemId).param("center", centerId).update();
        if (changed > 0) {
            takeDownCopies(itemId);
        }
        return changed;
    }

    /**
     * Ẩn mục (giáo viên hay đủ báo cáo): các bản remix của ĐÚNG phiên bản hiện tại của mục không còn phát nội dung (`taken_down`) tới khi mục được duyệt lại. Chạy trong CÙNG transaction với câu UPDATE mục
     * (khoá dòng mục tới hết transaction): remix đồng thời khoá dòng mục bằng FOR SHARE nên hoặc thấy mục đã ẩn (không sao ra bản mới), hoặc bản sao vừa thêm đã commit trước khi câu này chạy.
     */
    private void takeDownCopies(UUID itemId) {
        jdbc.sql("UPDATE free_projects f SET taken_down = true FROM showcase_items i WHERE i.id = :item AND f.source_item_id = i.id AND f.source_version = i.source_version")
                .param("item", itemId).update();
    }

    /** Xoá mục của đúng trung tâm (giáo viên) cùng các bản remix của nó. File đi theo nhờ trigger. @return false nếu không có */
    @Transactional
    boolean deleteOfCenter(UUID itemId, UUID centerId) {
        // Giáo viên xoá mục (nội dung không phù hợp): xoá luôn mọi bản remix của nó (file đi theo nhờ trigger), nếu không bản sao vẫn phát được. Em tự xoá mục của mình thì bản remix của bạn còn (xem deleteOwn).
        jdbc.sql("DELETE FROM free_projects f USING showcase_items i WHERE f.source_item_id = i.id AND i.id = :item AND i.center_id = :center").param("item", itemId).param("center", centerId).update();
        return jdbc.sql("DELETE FROM showcase_items WHERE id = :item AND center_id = :center").param("item", itemId).param("center", centerId).update() > 0;
    }

    /** Em xoá mục của chính mình (không có hay của bạn thì 0 dòng, người gọi không phân biệt). File đi theo nhờ trigger. */
    boolean deleteOwn(UUID itemId, UUID centerId, UUID studentId) {
        return jdbc.sql("DELETE FROM showcase_items WHERE id = :item AND center_id = :center AND student_id = :student").param("item", itemId).param("center", centerId).param("student", studentId)
                .update() > 0;
    }

    // ── Giúp việc ───────────────────────────────────────────────────────────

    private static StatementSpec bind(StatementSpec spec, UUID centerId, String status, String kind) {
        spec = spec.param("center", centerId);
        if (status != null) {
            spec = spec.param("status", status);
        }
        if (kind != null) {
            spec = spec.param("kind", kind);
        }
        return spec;
    }

    private static Row row(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new Row(rs.getObject("id", UUID.class), rs.getObject("student_id", UUID.class), rs.getString("kind"), rs.getObject("course_id", UUID.class), rs.getObject("activity_id", UUID.class),
                rs.getString("title"), rs.getString("status"), rs.getString("hidden_reason"), rs.getInt("like_count"), rs.getInt("report_count"), rs.getInt("remix_count"), rs.getString("my_reaction"),
                rs.getObject("created_at", OffsetDateTime.class).toInstant(), instant(rs.getObject("approved_at", OffsetDateTime.class)));
    }

    private static Instant instant(OffsetDateTime time) {
        return time == null ? null : time.toInstant();
    }

    private static String uuidArray(List<UUID> ids) {
        return "{" + ids.stream().map(UUID::toString).collect(java.util.stream.Collectors.joining(",")) + "}";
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

    private JsonNode read(String value) {
        try {
            return json.readTree(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("showcase_items chứa JSON hỏng", e);
        }
    }
}
