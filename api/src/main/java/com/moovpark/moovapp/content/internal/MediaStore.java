package com.moovpark.moovapp.content.internal;

import com.moovpark.moovapp.center.CenterStatusGuard;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Phần DB của thư viện media: dòng {@code media_assets} và bộ đếm {@code media_usage}. Mọi phương thức là một
 * transaction ngắn; việc gọi storage (ghi, xoá file) do {@link MediaService} làm NGOÀI transaction (AGENTS.md, mục
 * Transaction), nên tách thành bean riêng để proxy {@code @Transactional} có tác dụng.
 */
@Service
class MediaStore {

    record Asset(UUID id, String kind, String contentType, long sizeBytes, String originalName, String storageKey, Instant createdAt) {
    }

    /** @param centerId trung tâm sở hữu file, để trả quota và ghi nhật ký khi Moov admin gỡ */
    record RemovedMedia(UUID centerId, Asset asset) {
    }

    private final JdbcClient jdbc;
    private final CenterStatusGuard centerStatus;
    private final PlatformSettings settings;
    private final AuditLog audit;

    MediaStore(JdbcClient jdbc, CenterStatusGuard centerStatus, PlatformSettings settings, AuditLog audit) {
        this.jdbc = jdbc;
        this.centerStatus = centerStatus;
        this.settings = settings;
        this.audit = audit;
    }

    long quotaBytes() {
        return settings.get("storage.quota_bytes").asLong();
    }

    /** Trần theo loại ({@code media.max_image_bytes}, {@code media.max_audio_bytes}). */
    long maxBytes(String kind) {
        return settings.get(MediaSniffer.IMAGE.equals(kind) ? "media.max_image_bytes" : "media.max_audio_bytes").asLong();
    }

    /** Trần số điểm ảnh của một ảnh ({@code media.max_image_pixels}). */
    long maxImagePixels() {
        return settings.get("media.max_image_pixels").asLong();
    }

    @Transactional(readOnly = true)
    long usedBytes(UUID centerId) {
        return jdbc.sql("SELECT used_bytes FROM media_usage WHERE center_id = :c").param("c", centerId)
                .query(Long.class).optional().orElse(0L);
    }

    /** Kiểm tra sớm trước khi nhận file lớn, để trung tâm bị khoá không phải đợi tải xong mới bị từ chối. */
    @Transactional(readOnly = true)
    void requireEditable(UUID centerId) {
        centerStatus.checkEditable(centerId);
    }

    /**
     * Ghi nhận một file đã nằm trong storage: giữ chỗ dung lượng (một câu UPDATE có điều kiện, nên hai upload song song
     * không cùng lọt qua khi chỉ còn chỗ cho một), rồi thêm dòng và nhật ký. Cả ba cùng transaction.
     *
     * @throws ApiException 409 {@code QUOTA_EXCEEDED}, 409 {@code CENTER_NOT_EDITABLE}
     */
    @Transactional
    Asset register(UUID centerId, UUID staffId, UUID assetId, MediaSniffer.Detected type, long sizeBytes, String originalName, String storageKey) {
        centerStatus.lockEditable(centerId);
        long quota = quotaBytes();
        // Dòng đầu tiên của trung tâm đi nhánh INSERT; các lần sau đi nhánh ON CONFLICT. Cả hai đều chỉ ghi khi còn chỗ.
        Optional<Long> used = jdbc.sql("""
                        INSERT INTO media_usage (center_id, used_bytes)
                        SELECT :center, CAST(:size AS bigint) WHERE CAST(:size AS bigint) <= CAST(:quota AS bigint)
                        ON CONFLICT (center_id) DO UPDATE SET used_bytes = media_usage.used_bytes + CAST(:size AS bigint)
                         WHERE media_usage.used_bytes + CAST(:size AS bigint) <= CAST(:quota AS bigint)
                        RETURNING used_bytes""")
                .param("center", centerId).param("size", sizeBytes).param("quota", quota)
                .query(Long.class).optional();
        if (used.isEmpty()) {
            throw new ApiException(HttpStatus.CONFLICT, "QUOTA_EXCEEDED", "Thư viện media đã đầy. Xoá bớt file hoặc liên hệ Moov.");
        }
        Asset asset = jdbc.sql("""
                        INSERT INTO media_assets (id, center_id, kind, content_type, size_bytes, original_name, storage_key, created_by)
                        VALUES (:id, :center, :kind, :type, :size, :name, :key, :actor)
                        RETURNING id, kind, content_type, size_bytes, original_name, storage_key, created_at""")
                .param("id", assetId).param("center", centerId).param("kind", type.kind()).param("type", type.contentType())
                .param("size", sizeBytes).param("name", originalName).param("key", storageKey).param("actor", staffId)
                .query(MediaStore::map).single();
        // File đã có chủ: bỏ dấu "file có thể mồ côi" trong CÙNG transaction với dòng media (V31).
        jdbc.sql("DELETE FROM media_file_intents WHERE storage_key = :key").param("key", storageKey).update();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("kind", type.kind());
        payload.put("sizeBytes", sizeBytes);
        payload.put("usedBytes", used.get());
        audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "media.upload", "media_asset", assetId.toString(), payload);
        return asset;
    }

    /**
     * Xoá dòng và trả dung lượng. Chưa xoá file trong storage: người gọi làm sau khi commit.
     *
     * @throws ApiException 404 {@code MEDIA_NOT_FOUND} (không có, hoặc của trung tâm khác), 409 {@code MEDIA_IN_USE},
     *                      409 {@code CENTER_NOT_EDITABLE}
     */
    @Transactional
    Asset remove(UUID centerId, UUID staffId, UUID assetId) {
        centerStatus.lockEditable(centerId);
        // Khoá dòng media TRƯỚC khi xét "đang dùng": một lần lưu bài đang tham chiếu media này (đã khoá SHARE ở checkMedia, chưa commit)
        // phải xong trước, nên không bỏ sót dòng activity_media chưa commit và không dội lên thành lỗi khoá ngoại 500. Không có dòng
        // (hoặc của trung tâm khác) là 404.
        jdbc.sql("SELECT id FROM media_assets WHERE id = :id AND center_id = :center FOR UPDATE")
                .param("id", assetId).param("center", centerId).query(UUID.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "MEDIA_NOT_FOUND", "Không tìm thấy file."));
        // Đang dùng: có trong bản nháp của một bài, hoặc trong bản xuất bản MỚI NHẤT của một khoá (học sinh đang đọc bản đó).
        // Khoá đã bị Moov admin gỡ vì khiếu nại không tính: nếu tính, media của khoá bị gỡ sẽ không bao giờ xoá được và
        // không lấy lại được quota. Chỉ xét media của trung tâm này, nên id của trung tâm khác vẫn là 404 bên dưới, không lộ gì.
        boolean inUse = jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM media_assets m
                                         JOIN activity_media am ON am.media_id = m.id
                                         JOIN activities a ON a.id = am.activity_id
                                         JOIN courses c ON c.id = a.course_id AND c.removed_at IS NULL
                                        WHERE m.id = :id AND m.center_id = :center)
                            OR EXISTS (SELECT 1 FROM media_assets m
                                         JOIN course_version_media vm ON vm.media_id = m.id
                                         JOIN course_versions v ON v.id = vm.version_id
                                         JOIN courses c ON c.id = v.course_id AND c.removed_at IS NULL
                                        WHERE m.id = :id AND m.center_id = :center
                                          AND v.version = (SELECT max(version) FROM course_versions WHERE course_id = v.course_id))""")
                .param("id", assetId).param("center", centerId).query(Boolean.class).single();
        if (inUse) {
            throw new ApiException(HttpStatus.CONFLICT, "MEDIA_IN_USE", "File đang được dùng trong bài học. Gỡ khỏi bài trước khi xoá.");
        }
        // Còn tham chiếu chỉ từ khoá đã bị gỡ: xoá trước, nếu không khoá ngoại activity_media chặn xoá dòng media.
        jdbc.sql("DELETE FROM activity_media WHERE media_id = :id").param("id", assetId).update();
        jdbc.sql("DELETE FROM course_version_media WHERE media_id = :id").param("id", assetId).update();
        Asset asset = jdbc.sql("""
                        DELETE FROM media_assets WHERE id = :id AND center_id = :center
                        RETURNING id, kind, content_type, size_bytes, original_name, storage_key, created_at""")
                .param("id", assetId).param("center", centerId)
                .query(MediaStore::map).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "MEDIA_NOT_FOUND", "Không tìm thấy file."));
        jdbc.sql("UPDATE media_usage SET used_bytes = used_bytes - :size WHERE center_id = :center")
                .param("size", asset.sizeBytes()).param("center", centerId).update();
        expectDeletion(asset.storageKey());
        audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "media.delete", "media_asset", assetId.toString(),
                Map.of("kind", asset.kind(), "sizeBytes", asset.sizeBytes()));
        return asset;
    }

    /**
     * Moov admin gỡ media vì khiếu nại (B10): xoá cả file khỏi mọi bài đang dùng, không chặn vì "đang dùng". Dòng
     * {@code activity_media} và {@code course_version_media} bị xoá trước; bài đã xuất bản còn id media nhưng lúc phát
     * {@code MediaUrls} không tìm thấy nên bỏ URL (ảnh/audio biến mất), không làm hỏng cả bài. File trong storage do người
     * gọi xoá sau khi transaction commit.
     *
     * @throws ApiException 404 {@code MEDIA_NOT_FOUND}
     */
    @Transactional
    RemovedMedia removeForModeration(UUID assetId, String reason, UUID actorStaffId) {
        record Row(UUID centerId) {
        }
        Row row = jdbc.sql("SELECT center_id FROM media_assets WHERE id = :id FOR UPDATE")
                .param("id", assetId).query((rs, i) -> new Row(rs.getObject("center_id", UUID.class))).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "MEDIA_NOT_FOUND", "Không tìm thấy file."));
        jdbc.sql("DELETE FROM activity_media WHERE media_id = :id").param("id", assetId).update();
        jdbc.sql("DELETE FROM course_version_media WHERE media_id = :id").param("id", assetId).update();
        Asset asset = jdbc.sql("""
                        DELETE FROM media_assets WHERE id = :id
                        RETURNING id, kind, content_type, size_bytes, original_name, storage_key, created_at""")
                .param("id", assetId).query(MediaStore::map).single();
        jdbc.sql("UPDATE media_usage SET used_bytes = used_bytes - :size WHERE center_id = :center")
                .param("size", asset.sizeBytes()).param("center", row.centerId()).update();
        expectDeletion(asset.storageKey());
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("kind", asset.kind());
        payload.put("sizeBytes", asset.sizeBytes());
        payload.put("reason", reason);
        audit.record(AuditLog.ACTOR_STAFF, actorStaffId, row.centerId(), "content.media_removal", "media_asset",
                assetId.toString(), payload);
        return new RemovedMedia(row.centerId(), asset);
    }

    // ── File có thể mồ côi (V31, MediaFileJanitor) ──────────────────────────────────────────────

    /**
     * Ghi dấu TRƯỚC khi tải file lên (transaction riêng, commit ngay): nếu sau đó không dòng media nào nhận file, job dọn xoá
     * nó sau {@code checkAfter}. {@link #register} bỏ dấu trong cùng transaction thêm dòng.
     */
    @Transactional
    void expectUpload(String storageKey, Duration checkAfter) {
        jdbc.sql("""
                        INSERT INTO media_file_intents (storage_key, next_check_at) VALUES (:key, now() + make_interval(secs => :secs))
                        ON CONFLICT (storage_key) DO UPDATE SET next_check_at = EXCLUDED.next_check_at""")
                .param("key", storageKey).param("secs", checkAfter.toSeconds()).update();
    }

    /** Trong transaction xoá dòng media: file xoá sau commit; xoá lỗi thì job thử lại sau một giờ. */
    private void expectDeletion(String storageKey) {
        jdbc.sql("""
                        INSERT INTO media_file_intents (storage_key, next_check_at) VALUES (:key, now() + interval '1 hour')
                        ON CONFLICT (storage_key) DO UPDATE SET next_check_at = EXCLUDED.next_check_at""")
                .param("key", storageKey).update();
    }

    /** File đã xoá xong (hoặc đã có chủ): bỏ dấu. */
    @Transactional
    void settled(String storageKey) {
        jdbc.sql("DELETE FROM media_file_intents WHERE storage_key = :key").param("key", storageKey).update();
    }

    /**
     * Nhận tối đa {@code limit} dấu đã quá hạn bằng cách lùi mốc thêm một giờ: instance khác bỏ qua (SKIP LOCKED), lượt này
     * không nhận lại chúng, và dấu nào xử lý lỗi thì một giờ sau được thử lại. Việc xoá file làm sau, ngoài transaction.
     */
    @Transactional
    List<String> claimDueIntents(int limit) {
        return jdbc.sql("""
                        UPDATE media_file_intents SET next_check_at = now() + interval '1 hour'
                         WHERE storage_key IN (SELECT storage_key FROM media_file_intents
                                                WHERE next_check_at <= now()
                                                ORDER BY next_check_at
                                                LIMIT :limit
                                                FOR UPDATE SKIP LOCKED)
                        RETURNING storage_key""")
                .param("limit", limit).query(String.class).list();
    }

    /** Key nào trong {@code keys} đang có dòng media: file có chủ, không được xoá. */
    @Transactional(readOnly = true)
    Set<String> ownedKeys(Collection<String> keys) {
        return new HashSet<>(jdbc.sql("SELECT storage_key FROM media_assets WHERE storage_key IN (:keys)")
                .param("keys", keys).query(String.class).list());
    }

    /** @param kind null là cả hai loại */
    @Transactional(readOnly = true)
    PageResponse<Asset> list(UUID centerId, String kind, Paging paging) {
        long total = jdbc.sql("SELECT count(*) FROM media_assets WHERE center_id = :c AND (CAST(:kind AS varchar) IS NULL OR kind = :kind)")
                .param("c", centerId).param("kind", kind).query(Long.class).single();
        List<Asset> items = jdbc.sql("""
                        SELECT id, kind, content_type, size_bytes, original_name, storage_key, created_at
                          FROM media_assets WHERE center_id = :c AND (CAST(:kind AS varchar) IS NULL OR kind = :kind)
                         ORDER BY created_at DESC, id LIMIT :limit OFFSET :offset""")
                .param("c", centerId).param("kind", kind).param("limit", paging.size()).param("offset", paging.offset())
                .query(MediaStore::map).list();
        return new PageResponse<>(items, paging.page(), paging.size(), total);
    }

    private static Asset map(ResultSet rs, int row) throws SQLException {
        return new Asset(rs.getObject("id", UUID.class), rs.getString("kind"), rs.getString("content_type"), rs.getLong("size_bytes"),
                rs.getString("original_name"), rs.getString("storage_key"), rs.getObject("created_at", OffsetDateTime.class).toInstant());
    }
}
