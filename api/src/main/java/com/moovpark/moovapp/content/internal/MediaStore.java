package com.moovpark.moovapp.content.internal;

import com.moovpark.moovapp.center.CenterStatusGuard;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.quota.CenterQuotas;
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
import java.util.HashMap;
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

    /**
     * @param source UPLOAD, MOOV (chép từ kho ảnh chung) hoặc PIXABAY; @param attribution JSON {@code {provider, user, pageUrl}} của ảnh Pixabay, null nếu không có
     * @param title, tags tên và thẻ của ảnh ở kho ảnh chung (chỉ trung tâm MOOV đặt); @param sharedAt lúc chia sẻ vào kho ảnh chung, null nếu không chia sẻ
     */
    record Asset(UUID id, String kind, String contentType, long sizeBytes, String originalName, String storageKey, Instant createdAt, String source, String attribution,
                 String title, List<String> tags, Instant sharedAt) {
    }

    /** Nguồn của một dòng media khi đăng ký ({@code ref} là id ảnh ở nguồn, để nhập lại cùng ảnh thì trả ảnh cũ). */
    /** @param voice giọng TTS (chỉ audio đọc to); @param replaces id audio TTS cũ của cùng chữ bị dòng mới thay (null: không thay) */
    record Origin(String source, String ref, String attributionJson, String renderSpecJson, String locale, String voice, UUID replaces) {
        static final Origin UPLOAD = new Origin("UPLOAD", null, null);

        static Origin speech(String ref, String voice, UUID replaces) {
            return new Origin("TTS", ref, null, null, null, voice, replaces);
        }

        Origin(String source, String ref, String attributionJson, String renderSpecJson, String locale) {
            this(source, ref, attributionJson, renderSpecJson, locale, null, null);
        }

        Origin(String source, String ref, String attributionJson) {
            this(source, ref, attributionJson, null, null);
        }
    }

    /** Cột của một dòng media (câu SELECT hay RETURNING), khớp {@link #map}. */
    private static final String COLUMNS = "id, kind, content_type, size_bytes, original_name, storage_key, created_at, source, attribution::text AS attribution, title, tags, shared_at";

    /**
     * Một dòng của danh sách: file kèm tình trạng dùng. Tách khỏi {@link Asset} để các câu SELECT một file (đăng ký, xoá) không
     * mang một số "đang dùng" mà chúng không tính.
     *
     * @param usedInLessons số bài học đang dùng file ở bản nháp
     * @param inUse         đang dùng ở bản nháp HOẶC bản xuất bản mới nhất: đúng điều kiện chặn xoá ({@link #IN_USE})
     */
    record Listed(Asset asset, int usedInLessons, boolean inUse) {
    }

    /**
     * Điều kiện "đang dùng" của media {@code m}, MỘT chỗ cho cả lệnh xoá và danh sách (nhãn "Chưa dùng" không được nói an toàn để
     * xoá khi lệnh xoá sẽ từ chối). Đang dùng: có trong bản nháp của một bài (hay lời mở đầu của một khoá, V120), hoặc trong bản xuất bản MỚI NHẤT của một khoá (học
     * sinh đang đọc bản đó). Khoá đã bị Moov admin gỡ vì khiếu nại không tính: nếu tính, media của khoá bị gỡ sẽ không bao giờ xoá
     * được và không lấy lại được quota.
     */
    private static final String IN_USE = """
            (EXISTS (SELECT 1 FROM activity_media am
                       JOIN activities a ON a.id = am.activity_id
                       JOIN courses c ON c.id = a.course_id AND c.removed_at IS NULL
                      WHERE am.media_id = m.id)
             OR EXISTS (SELECT 1 FROM courses c
                         WHERE c.center_id = m.center_id AND c.removed_at IS NULL AND c.intro IS NOT NULL
                           AND jsonb_path_exists(c.intro, '$[*] ? (@.imageMediaId == $id)', jsonb_build_object('id', m.id::text)))
             OR EXISTS (SELECT 1 FROM course_version_media vm
                          JOIN course_versions v ON v.id = vm.version_id
                          JOIN courses c ON c.id = v.course_id AND c.removed_at IS NULL
                         WHERE vm.media_id = m.id
                           AND v.version = (SELECT max(version) FROM course_versions WHERE course_id = v.course_id)))""";

    /** @param centerId trung tâm sở hữu file, để trả quota và ghi nhật ký khi Moov admin gỡ */
    record RemovedMedia(UUID centerId, Asset asset) {
    }

    private final JdbcClient jdbc;
    private final CenterStatusGuard centerStatus;
    private final PlatformSettings settings;
    private final AuditLog audit;
    private final CenterQuotas quotas;

    MediaStore(JdbcClient jdbc, CenterStatusGuard centerStatus, PlatformSettings settings, AuditLog audit, CenterQuotas quotas) {
        this.quotas = quotas;
        this.jdbc = jdbc;
        this.centerStatus = centerStatus;
        this.settings = settings;
        this.audit = audit;
    }

    /** Trần của trung tâm: phần miễn phí ({@code storage.quota_bytes}) cộng các gói dung lượng còn hạn. */
    long quotaBytes(UUID centerId) {
        return settings.get("storage.quota_bytes").asLong() + quotas.extraStorageBytes(centerId);
    }

    /** Trần dự án Sân khấu Khối (setting {@code stage.max_project_bytes}): dự án mẫu của giáo viên và dự án của học sinh dùng chung một trần. */
    long maxProjectBytes() {
        return settings.get("stage.max_project_bytes").asLong();
    }

    /** Trần dự án Sân khấu Bé (setting {@code jr.max_project_bytes}): dự án mẫu của giáo viên và dự án của học sinh dùng chung một trần. */
    long maxJrProjectBytes() {
        return settings.get("jr.max_project_bytes").asLong();
    }

    /** Trần theo loại ({@code media.max_image_bytes}, {@code media.max_audio_bytes}, {@code stage.max_project_bytes}, {@code jr.max_project_bytes}). */
    long maxBytes(String kind) {
        if (MediaSniffer.PROJECT.equals(kind)) {
            return maxProjectBytes();
        }
        if (MediaSniffer.JR_PROJECT.equals(kind)) {
            return maxJrProjectBytes();
        }
        return settings.get(MediaSniffer.IMAGE.equals(kind) ? "media.max_image_bytes" : MediaSniffer.VIDEO.equals(kind) ? "media.max_video_bytes" : "media.max_audio_bytes").asLong();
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
    Asset register(UUID centerId, UUID staffId, UUID assetId, MediaSniffer.Detected type, long sizeBytes, String originalName, String storageKey, Origin origin) {
        centerStatus.lockEditable(centerId);
        // Audio TTS (K8) KHÔNG tính vào quota của trung tâm: Moov trả tiền và giới hạn nó bằng các trần read_aloud.* (số chữ, số ký tự, byte mỗi file), và thư viện của giáo viên không hiện
        // dòng TTS nên họ không xoá tay được: tính vào quota thì trung tâm bị QUOTA_EXCEEDED mà không thấy file nào. Bất biến: used_bytes = tổng size_bytes của các dòng KHÔNG phải TTS.
        boolean counted = !isUncounted(origin.source());
        Optional<Long> used = Optional.empty();
        if (counted) {
            long quota = quotaBytes(centerId);
            // Dòng đầu tiên của trung tâm đi nhánh INSERT; các lần sau đi nhánh ON CONFLICT. Cả hai đều chỉ ghi khi còn chỗ.
            used = jdbc.sql("""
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
        }
        if (origin.replaces() != null) {
            // Đổi giọng: audio cũ chỉ mất trong CÙNG transaction với dòng mới (file mới đã nằm trong storage), nên em luôn có một bản để nghe. File cũ do MediaFileJanitor xoá sau một giờ:
            // máy vừa nhận bài học còn giữ đường phát cũ thì tải lỗi và báo "Chưa nghe được" tới khi mở lại bài.
            jdbc.sql("DELETE FROM media_assets WHERE id = :id AND center_id = :center AND source = 'TTS' RETURNING storage_key")
                    .param("id", origin.replaces()).param("center", centerId).query(String.class).optional().ifPresent(this::expectDeletion);
        }
        Asset asset = jdbc.sql("""
                        INSERT INTO media_assets (id, center_id, kind, content_type, size_bytes, original_name, storage_key, created_by, source, source_ref, attribution, render_spec, locale, voice)
                        VALUES (:id, :center, :kind, :type, :size, :name, :key, :actor, :source, :ref, CAST(:attribution AS jsonb), CAST(:spec AS jsonb), :locale, :voice)
                        RETURNING
                        """ + COLUMNS)
                .param("id", assetId).param("center", centerId).param("kind", type.kind()).param("type", type.contentType())
                .param("size", sizeBytes).param("name", originalName).param("key", storageKey).param("actor", staffId)
                .param("source", origin.source()).param("ref", origin.ref()).param("attribution", origin.attributionJson())
                .param("spec", origin.renderSpecJson()).param("locale", origin.locale()).param("voice", origin.voice())
                .query(MediaStore::map).single();
        // File đã có chủ: bỏ dấu "file có thể mồ côi" trong CÙNG transaction với dòng media (V31).
        jdbc.sql("DELETE FROM media_file_intents WHERE storage_key = :key").param("key", storageKey).update();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("kind", type.kind());
        payload.put("sizeBytes", sizeBytes);
        used.ifPresent(value -> payload.put("usedBytes", value));
        if (!"UPLOAD".equals(origin.source())) {
            payload.put("source", origin.source());
            payload.put("sourceRef", origin.ref());
        }
        audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "UPLOAD".equals(origin.source()) ? "media.upload" : "media.import", "media_asset", assetId.toString(), payload);
        return asset;
    }

    /** Nguồn không tính vào quota ({@code TTS}, xem {@link #register}). */
    private static boolean isUncounted(String source) {
        return "TTS".equals(source);
    }

    /** Trả dung lượng của dòng vừa xoá (không trả cho dòng chưa từng được tính). */
    private void releaseQuota(UUID centerId, Asset asset) {
        if (!isUncounted(asset.source())) {
            jdbc.sql("UPDATE media_usage SET used_bytes = used_bytes - :size WHERE center_id = :center")
                    .param("size", asset.sizeBytes()).param("center", centerId).update();
        }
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
        // Đang dùng: xem IN_USE. Chỉ xét media của trung tâm này, nên id của trung tâm khác vẫn là 404 ở trên, không lộ gì.
        boolean inUse = jdbc.sql("SELECT " + IN_USE + " FROM media_assets m WHERE m.id = :id AND m.center_id = :center")
                .param("id", assetId).param("center", centerId).query(Boolean.class).single();
        if (inUse) {
            throw new ApiException(HttpStatus.CONFLICT, "MEDIA_IN_USE", "File đang được dùng trong bài học. Gỡ khỏi bài trước khi xoá.");
        }
        // Còn tham chiếu chỉ từ khoá đã bị gỡ: xoá trước, nếu không khoá ngoại activity_media chặn xoá dòng media.
        jdbc.sql("DELETE FROM activity_media WHERE media_id = :id").param("id", assetId).update();
        jdbc.sql("DELETE FROM course_version_media WHERE media_id = :id").param("id", assetId).update();
        Asset asset = jdbc.sql("""
                        DELETE FROM media_assets WHERE id = :id AND center_id = :center
                        RETURNING
                        """ + COLUMNS)
                .param("id", assetId).param("center", centerId)
                .query(MediaStore::map).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "MEDIA_NOT_FOUND", "Không tìm thấy file."));
        releaseQuota(centerId, asset);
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
                        RETURNING
                        """ + COLUMNS)
                .param("id", assetId).query(MediaStore::map).single();
        releaseQuota(row.centerId(), asset);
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

    /** Bộ lọc của danh sách (MỘT chỗ cho cả đếm và lấy trang, để tổng luôn khớp với các dòng trả về). */
    private static final String LIST_FILTER = """
            m.center_id = :c AND (CAST(:kind AS varchar) IS NULL AND m.kind NOT IN ('PROJECT', 'JR_PROJECT') OR m.kind = :kind)
            AND m.source <> 'TTS'
            AND (CAST(:q AS varchar) IS NULL OR position(vn_fold(CAST(:q AS varchar)) IN vn_fold(m.original_name)) > 0)""";

    /**
     * @param kind null là ảnh và audio (dự án mẫu {@code PROJECT} và {@code JR_PROJECT} chỉ hiện khi hỏi đúng loại)
     * @param query tìm theo tên file, không phân biệt hoa thường và dấu (như danh bạ, {@code vn_fold}); null hoặc rỗng là không lọc.
     *              Dùng {@code position} chứ không {@code LIKE} để % và _ trong tên không thành ký tự đại diện.
     */
    @Transactional(readOnly = true)
    PageResponse<Listed> list(UUID centerId, String kind, String query, Paging paging) {
        String q = query == null || query.isBlank() ? null : query.trim();
        long total = jdbc.sql("SELECT count(*) FROM media_assets m WHERE " + LIST_FILTER)
                .param("c", centerId).param("kind", kind).param("q", q).query(Long.class).single();
        // Hai câu con tính cho cả trang (không N+1), dùng index ix_activity_media_media.
        List<Listed> items = jdbc.sql("""
                        SELECT m.id, m.kind, m.content_type, m.size_bytes, m.original_name, m.storage_key, m.created_at, m.source, m.attribution::text AS attribution,
                               m.title, m.tags, m.shared_at,
                               (SELECT count(DISTINCT a.lesson_id) FROM activity_media am
                                  JOIN activities a ON a.id = am.activity_id
                                  JOIN courses c ON c.id = a.course_id AND c.removed_at IS NULL
                                 WHERE am.media_id = m.id) AS used_in_lessons,
                               """ + IN_USE + """
                                AS in_use
                          FROM media_assets m""" + " WHERE " + LIST_FILTER + """

                         ORDER BY m.created_at DESC, m.id LIMIT :limit OFFSET :offset""")
                .param("c", centerId).param("kind", kind).param("q", q).param("limit", paging.size()).param("offset", paging.offset())
                .query((rs, row) -> new Listed(map(rs, row), rs.getInt("used_in_lessons"), rs.getBoolean("in_use"))).list();
        return new PageResponse<>(items, paging.page(), paging.size(), total);
    }

    /**
     * Ảnh đã chia sẻ vào kho ảnh chung của trung tâm MOOV, mới nhất trước. Tìm không phân biệt hoa thường và dấu trong tên, thẻ và tên file.
     * Chỉ ảnh (kho chung không có audio).
     */
    @Transactional(readOnly = true)
    PageResponse<Asset> listShared(UUID moovCenterId, String query, Paging paging) {
        String q = query == null || query.isBlank() ? null : query.trim();
        String filter = """
                m.center_id = :c AND m.shared_at IS NOT NULL AND m.kind = 'IMAGE'
                AND (CAST(:q AS varchar) IS NULL OR position(vn_fold(CAST(:q AS varchar)) IN vn_fold(COALESCE(m.title, '') || ' ' || array_to_string(m.tags, ' ') || ' ' || m.original_name)) > 0)""";
        long total = jdbc.sql("SELECT count(*) FROM media_assets m WHERE " + filter).param("c", moovCenterId).param("q", q).query(Long.class).single();
        List<Asset> items = jdbc.sql("SELECT m.id, m.kind, m.content_type, m.size_bytes, m.original_name, m.storage_key, m.created_at, m.source, m.attribution::text AS attribution, m.title, m.tags, m.shared_at"
                        + " FROM media_assets m WHERE " + filter + " ORDER BY m.shared_at DESC, m.id LIMIT :limit OFFSET :offset")
                .param("c", moovCenterId).param("q", q).param("limit", paging.size()).param("offset", paging.offset()).query(MediaStore::map).list();
        return new PageResponse<>(items, paging.page(), paging.size(), total);
    }

    /** Dự án mẫu ({@code PROJECT}, {@code JR_PROJECT}) của CHÍNH trung tâm: rỗng nếu không có, của trung tâm khác hay là ảnh, audio (như không tồn tại). */
    @Transactional(readOnly = true)
    Optional<Asset> findProject(UUID centerId, UUID assetId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM media_assets WHERE id = :id AND center_id = :c AND kind IN ('PROJECT', 'JR_PROJECT')")
                .param("id", assetId).param("c", centerId).query(MediaStore::map).optional();
    }

    /** Ảnh ĐÃ CHIA SẺ của trung tâm MOOV (rỗng nếu chưa chia sẻ hay không phải ảnh của MOOV: như không tồn tại). */
    @Transactional(readOnly = true)
    Optional<Asset> findShared(UUID moovCenterId, UUID assetId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM media_assets WHERE id = :id AND center_id = :c AND shared_at IS NOT NULL AND kind = 'IMAGE'")
                .param("id", assetId).param("c", moovCenterId).query(MediaStore::map).optional();
    }

    /** Ảnh của trung tâm nhập từ nguồn ngoài đã có (nhập lại thì trả ảnh cũ). */
    /** Trần một file audio đọc to (K8): nhỏ hơn trong {@code read_aloud.max_audio_bytes} và {@code media.max_audio_bytes}. */
    long maxSpeechBytes() {
        return Math.min(settings.get("read_aloud.max_audio_bytes").asLong(), settings.get("media.max_audio_bytes").asLong());
    }

    /**
     * Audio đọc to (K8) của trung tâm cho các {@code refs} ({@link ReadAloudText#sourceRef}): ref sang id media. Giọng thu thật ({@code RECORDED}) thắng TTS khi cả hai cùng có. Một câu SELECT.
     */
    @Transactional(readOnly = true)
    Map<String, UUID> speechIds(UUID centerId, Collection<String> refs) {
        Map<String, UUID> out = new HashMap<>();
        if (refs.isEmpty()) {
            return out;
        }
        jdbc.sql("""
                        SELECT source_ref, id FROM media_assets
                         WHERE center_id = :c AND source IN ('TTS', 'RECORDED') AND source_ref IN (:refs)
                         ORDER BY CASE source WHEN 'TTS' THEN 0 ELSE 1 END""")
                .param("c", centerId).param("refs", refs)
                // Sắp TTS trước, RECORDED sau: put sau ghi đè put trước, nên giọng thật thắng.
                .query((rs, i) -> out.put(rs.getString("source_ref"), rs.getObject("id", UUID.class))).list();
        return out;
    }

    /** Audio của một chữ: giọng thu thật ({@code recorded}) hay TTS với tên giọng {@code voice} (null: dựng trước V147). */
    record SpeechInfo(UUID id, boolean recorded, String voice) {
    }

    /** Như {@link #speechIds}, kèm nguồn và tên giọng: để biết chữ nào chưa có audio hay còn giọng cũ. Một câu SELECT. */
    @Transactional(readOnly = true)
    Map<String, SpeechInfo> speechInfo(UUID centerId, Collection<String> refs) {
        Map<String, SpeechInfo> out = new HashMap<>();
        if (refs.isEmpty()) {
            return out;
        }
        jdbc.sql("""
                        SELECT source_ref, id, source = 'RECORDED' AS recorded, voice FROM media_assets
                         WHERE center_id = :c AND source IN ('TTS', 'RECORDED') AND source_ref IN (:refs)
                         ORDER BY CASE source WHEN 'TTS' THEN 0 ELSE 1 END""")
                .param("c", centerId).param("refs", refs)
                .query((rs, i) -> out.put(rs.getString("source_ref"), new SpeechInfo(rs.getObject("id", UUID.class), rs.getBoolean("recorded"), rs.getString("voice")))).list();
        return out;
    }

    /** Audio đọc to theo id (đường phát công khai): chỉ dòng có nguồn TTS hay RECORDED, không bao giờ media khác của bất kỳ trung tâm nào. */
    @Transactional(readOnly = true)
    Optional<Asset> findSpeech(UUID id) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM media_assets WHERE id = :id AND source IN ('TTS', 'RECORDED') AND kind = 'AUDIO'").param("id", id).query(MediaStore::map).optional();
    }

    /**
     * Dòng media AI có sẵn (cùng sha256) có CÙNG locale và render_spec với bản nháp không (so jsonb bằng nhau theo giá trị, không theo chuỗi). Null nếu chưa có dòng nào.
     * Khác nhau thì đường kéo media báo lỗi ở media[i], không lặng lẽ dùng spec cũ (V142).
     */
    @Transactional(readOnly = true)
    Boolean aiRowMatches(UUID centerId, String sha256, String locale, String renderSpecJson) {
        return jdbc.sql("""
                        SELECT locale IS NOT DISTINCT FROM :locale AND render_spec IS NOT DISTINCT FROM CAST(:spec AS jsonb)
                          FROM media_assets WHERE center_id = :c AND source = 'AI' AND source_ref = :ref""")
                .param("c", centerId).param("ref", sha256).param("locale", locale).param("spec", renderSpecJson).query(Boolean.class).optional().orElse(null);
    }

    @Transactional(readOnly = true)
    Optional<Asset> findBySource(UUID centerId, String source, String ref) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM media_assets WHERE center_id = :c AND source = :source AND source_ref = :ref")
                .param("c", centerId).param("source", source).param("ref", ref).query(MediaStore::map).optional();
    }

    /** Id ảnh nguồn (trong {@code refs}) mà trung tâm đã nhập từ nguồn {@code source}: để picker đánh dấu "đã nhập". Một câu SELECT cho cả trang. */
    @Transactional(readOnly = true)
    Set<String> importedRefs(UUID centerId, String source, Collection<String> refs) {
        if (refs.isEmpty()) {
            return Set.of();
        }
        return new HashSet<>(jdbc.sql("SELECT source_ref FROM media_assets WHERE center_id = :c AND source = :source AND source_ref IN (:refs)")
                .param("c", centerId).param("source", source).param("refs", refs).query(String.class).list());
    }

    /**
     * Chia sẻ (hay thôi chia sẻ) một ảnh của trung tâm MOOV vào kho ảnh chung, kèm tên và thẻ. Thôi chia sẻ không ảnh hưởng bản đã chép của trung tâm khác (là file riêng của họ).
     *
     * @throws ApiException 404 {@code MEDIA_NOT_FOUND} (không có, hoặc không phải ảnh), 409 {@code CENTER_NOT_EDITABLE}
     */
    @Transactional
    Asset setShared(UUID centerId, UUID staffId, UUID assetId, boolean shared, String title, List<String> tags) {
        centerStatus.lockEditable(centerId);
        Asset asset = jdbc.sql("""
                        UPDATE media_assets SET shared_at = CASE WHEN :shared THEN COALESCE(shared_at, now()) ELSE NULL END,
                                                title = CASE WHEN :shared THEN :title ELSE NULL END,
                                                tags = CASE WHEN :shared THEN CAST(:tags AS text[]) ELSE '{}' END
                         WHERE id = :id AND center_id = :center AND kind = 'IMAGE'
                        RETURNING
                        """ + COLUMNS)
                .param("shared", shared).param("title", title).param("tags", tags.toArray(String[]::new)).param("id", assetId).param("center", centerId)
                .query(MediaStore::map).optional().orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "MEDIA_NOT_FOUND", "Không tìm thấy ảnh."));
        audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, shared ? "media.share" : "media.unshare", "media_asset", assetId.toString(), Map.of("tags", tags.size()));
        return asset;
    }

    private static Asset map(ResultSet rs, int row) throws SQLException {
        java.sql.Array array = rs.getArray("tags");
        List<String> tags = new java.util.ArrayList<>();
        if (array != null) {
            for (Object tag : (Object[]) array.getArray()) {
                tags.add((String) tag);
            }
            array.free();
        }
        OffsetDateTime shared = rs.getObject("shared_at", OffsetDateTime.class);
        return new Asset(rs.getObject("id", UUID.class), rs.getString("kind"), rs.getString("content_type"), rs.getLong("size_bytes"),
                rs.getString("original_name"), rs.getString("storage_key"), rs.getObject("created_at", OffsetDateTime.class).toInstant(), rs.getString("source"),
                rs.getString("attribution"), rs.getString("title"), tags, shared == null ? null : shared.toInstant());
    }
}
