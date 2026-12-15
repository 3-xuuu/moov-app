package com.moovpark.moovapp.content.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.center.CenterStatusGuard;
import com.moovpark.moovapp.content.internal.world.WorldArtProcessor;
import com.moovpark.moovapp.content.internal.world.WorldScenes;
import com.moovpark.moovapp.content.internal.world.WorldTemplates;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.text.FreeTextPolicy;
import com.moovpark.moovapp.storage.FileStorage;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Phía SOẠN của thế giới riêng (Nhóm 9, W3, V87); phía đọc cho học sinh là {@link CenterWorldReader}. Trung tâm chép một mẫu Moov thành thế giới riêng, sửa NHÁP (tự lưu, kiểm {@code draft_version})
 * và bấm xuất bản để học sinh thấy; cảnh nào cũng qua {@link WorldScenes#normalize} (dựng lại từ trường đã kiểm) ở cả hai chỗ ghi (lưu nháp, xuất bản). Mọi câu SQL lọc theo {@code center_id} do controller
 * lấy từ host; id của trung tâm khác là 404 như không có.
 *
 * <p>Ảnh tải lên (phòng, đồ vật) xử lý và ghi lên storage NGOÀI transaction (bản GCS là lời gọi HTTP); transaction chỉ bọc câu INSERT và nhật ký. File đặt theo hash nội dung nên ghi lại cùng ảnh là ghi đè
 * chính nó (an toàn khi hai request cùng ảnh chạy song song).</p>
 */
@Service
class WorldAdminService {

    static final int MAX_NAME = 60;
    private static final ObjectMapper JSON = new ObjectMapper();

    /** Mẫu Moov chép được (đang hiện và có file mẫu). */
    record WorldTemplate(String slug, String nameVi, String nameEn, int rooms, boolean trail, boolean trailH) {
    }

    record WorldSummary(UUID id, String name, String baseWorld, int draftVersion, int publishedVersion, Instant publishedAt, Instant updatedAt, boolean unpublishedChanges, int courses, int rooms, String kind, int pins) {
    }

    /**
     * @param scene   cảnh nháp ở dạng tham chiếu (cái trình soạn gửi lại khi lưu)
     * @param preview cùng cảnh đã đổi ảnh ra đường dẫn, cùng hình với bản học sinh nhận: xem trước dùng thẳng
     */
    record WorldDetail(UUID id, String name, String baseWorld, int draftVersion, int publishedVersion, Instant publishedAt, boolean unpublishedChanges, int courses, int maxRooms, JsonNode scene, JsonNode preview) {
    }

    record WorldAsset(UUID id, String kind, String url, String urlSm, Instant createdAt, Integer ratioW, Integer ratioH, Integer seamScore) {

    }

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final CenterStatusGuard centerStatus;
    private final PlatformSettings settings;
    private final AuditLog audit;
    private final FileStorage storage;
    private final WorldService worlds;

    WorldAdminService(JdbcClient jdbc, TransactionTemplate tx, CenterStatusGuard centerStatus, PlatformSettings settings, AuditLog audit, FileStorage storage, WorldService worlds) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.centerStatus = centerStatus;
        this.settings = settings;
        this.audit = audit;
        this.storage = storage;
        this.worlds = worlds;
    }

    // ── Đọc ───────────────────────────────────────────────────────────────────

    List<WorldTemplate> templates() {
        return worlds.list(true).stream().filter(w -> WorldTemplates.slugs().contains(w.slug()))
                .map(w -> new WorldTemplate(w.slug(), w.nameVi(), w.nameEn(), WorldTemplates.scene(w.slug()).path("rooms").size(), WorldTemplates.trail(w.slug()) != null, WorldTemplates.trail(w.slug(), true) != null)).toList();
    }

    /**
     * Số khoá còn dùng thế giới `w` (bí danh của bảng `center_worlds` ở câu gọi): bản NHÁP trỏ tới nó, hoặc bản xuất bản MỚI NHẤT (cái học sinh đọc) trỏ tới nó. Khoá đã lưu trữ vẫn tính vì học sinh
     * còn học ở đó; khoá bị Moov admin gỡ thì không. Gỡ thế giới khỏi khoá chưa đủ: phải xuất bản lại khoá thì snapshot mới thôi nhắc tới nó.
     */
    private static final String COURSES_USING = """
            (SELECT count(*) FROM courses c
              WHERE c.center_id = w.center_id AND c.removed_at IS NULL
                AND (c.custom_world_id = w.id
                     OR (SELECT v.snapshot ->> 'customWorldId' FROM course_versions v WHERE v.course_id = c.id ORDER BY v.version DESC LIMIT 1) = w.id::text))""";

    @Transactional(readOnly = true)
    List<WorldSummary> list(UUID centerId) {
        return jdbc.sql("""
                        SELECT w.id, w.name, w.base_world, w.draft_version, w.published_version, w.published_at, w.updated_at,
                               w.published_scene IS DISTINCT FROM w.draft_scene AS changed,
                               jsonb_array_length(w.draft_scene -> 'rooms') AS rooms,
                               coalesce(w.draft_scene ->> 'kind', 'rooms') AS kind,
                               coalesce(jsonb_array_length(w.draft_scene -> 'tile' -> 'pins'), 0) AS pins,
                               %s AS courses
                          FROM center_worlds w
                         WHERE w.center_id = :center AND w.archived_at IS NULL
                         ORDER BY w.updated_at DESC, w.id""".formatted(COURSES_USING))
                .param("center", centerId)
                .query((rs, n) -> new WorldSummary(rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("base_world"), rs.getInt("draft_version"), rs.getInt("published_version"),
                        instant(rs.getObject("published_at", OffsetDateTime.class)), instant(rs.getObject("updated_at", OffsetDateTime.class)), rs.getBoolean("changed"), rs.getInt("courses"), rs.getInt("rooms"), rs.getString("kind"), rs.getInt("pins")))
                .list();
    }

    @Transactional(readOnly = true)
    WorldDetail get(UUID centerId, UUID worldId) {
        return detail(centerId, worldId);
    }

    /** Trần cứng của setting {@code world.max_assets_per_center} (SettingValidator): danh sách không bao giờ cắt ảnh trung tâm đã tải, kể cả khi Moov admin nâng trần. */
    private static final int ASSET_LIST_CAP = 10_000;

    @Transactional(readOnly = true)
    List<WorldAsset> assets(UUID centerId, String kind) {
        return jdbc.sql("""
                        SELECT id, kind, url, url_sm, created_at, ratio_w, ratio_h, seam_score FROM center_world_assets
                         WHERE center_id = :center AND (CAST(:kind AS varchar) IS NULL OR kind = :kind)
                         ORDER BY created_at DESC, id LIMIT :cap""")
                .param("center", centerId).param("kind", kind).param("cap", ASSET_LIST_CAP)
                .query((rs, n) -> asset(rs)).list();
    }

    // ── Ghi: thế giới ─────────────────────────────────────────────────────────

    /** Chép một mẫu Moov thành thế giới riêng (nháp, chưa xuất bản). */
    @Transactional
    WorldDetail create(UUID centerId, UUID staffId, String baseWorld, String rawName, boolean trail, boolean horizontal) {
        centerStatus.lockEditable(centerId);
        String name = name(rawName);
        if (!worlds.isActive(baseWorld) || !WorldTemplates.slugs().contains(baseWorld)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "WORLD_UNAVAILABLE", "Thế giới mẫu không tồn tại hoặc đang ẩn.");
        }
        JsonNode template = trail ? WorldTemplates.trail(baseWorld, horizontal) : WorldTemplates.scene(baseWorld);
        if (template == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "WORLD_UNAVAILABLE", "Thế giới này chưa có bản đồ đường mòn mẫu.");
        }
        JsonNode scene = check(template, baseWorld, centerId).scene();
        return insert(centerId, staffId, baseWorld, name, scene, "content.world_create", Map.of("baseWorld", baseWorld, "kind", trail ? (horizontal ? "trail-h" : "trail") : "rooms"));
    }

    @Transactional
    WorldDetail duplicate(UUID centerId, UUID staffId, UUID worldId) {
        centerStatus.lockEditable(centerId);
        Row source = lockWorld(centerId, worldId);
        String suffix = " (bản sao)";
        String name = source.name().length() + suffix.length() > MAX_NAME ? source.name().substring(0, MAX_NAME - suffix.length()) + suffix : source.name() + suffix;
        return insert(centerId, staffId, source.baseWorld(), name, source.draft(), "content.world_duplicate", Map.of("from", worldId.toString()));
    }

    /** Lưu nháp. {@code version} là {@code draft_version} client đang giữ: lệch thì 409 (người khác vừa lưu), không ghi đè lặng lẽ. {@code rawName} null là giữ tên. */
    @Transactional
    WorldDetail saveDraft(UUID centerId, UUID worldId, int version, String rawName, JsonNode rawScene) {
        centerStatus.lockEditable(centerId);
        Row row = lockWorld(centerId, worldId);
        if (row.draftVersion() != version) {
            throw conflict();
        }
        String name = rawName == null ? row.name() : name(rawName);
        WorldScenes.Checked checked = check(rawScene, row.baseWorld(), centerId);
        jdbc.sql("""
                        UPDATE center_worlds SET draft_scene = CAST(:scene AS jsonb), name = :name, draft_version = draft_version + 1, updated_at = clock_timestamp()
                         WHERE id = :id AND center_id = :center AND draft_version = :version""")
                .param("scene", write(checked.scene())).param("name", name).param("id", worldId).param("center", centerId).param("version", version).update();
        return detail(centerId, worldId);
    }

    /** Xuất bản nháp hiện tại: học sinh thấy bản này (và các bản sau) mà không cần xuất bản lại khoá. Nháp không đổi so với bản đang xuất bản thì không làm gì. */
    @Transactional
    WorldDetail publish(UUID centerId, UUID staffId, UUID worldId) {
        centerStatus.lockEditable(centerId);
        Row row = lockWorld(centerId, worldId);
        // Dựng lại một lần nữa: ảnh dùng trong nháp vẫn phải còn và đúng loại, luật cảnh có thể đã đổi từ lúc lưu.
        WorldScenes.Checked checked = check(row.draft(), row.baseWorld(), centerId);
        String scene = write(checked.scene());
        int changed = jdbc.sql("""
                        UPDATE center_worlds SET published_scene = CAST(:scene AS jsonb), published_version = published_version + 1, published_at = clock_timestamp(), updated_at = clock_timestamp()
                         WHERE id = :id AND center_id = :center AND published_scene IS DISTINCT FROM CAST(:scene AS jsonb)""")
                .param("scene", scene).param("id", worldId).param("center", centerId).update();
        if (changed > 0) {
            audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "content.world_publish", "center_world", worldId.toString(),
                    Map.of("version", row.publishedVersion() + 1, "kind", checked.scene().path("kind").asText("rooms"), "rooms", checked.scene().path("rooms").size(), "pins", checked.scene().path("tile").path("pins").size()));
        }
        return detail(centerId, worldId);
    }

    /**
     * Lưu trữ (ẩn khỏi danh sách; học sinh rơi về cảnh mẫu). Đang được khoá dùng thì 409: gỡ khỏi khoá trước. Lặp lại không sao. Không xoá hẳn: bản ghi còn được snapshot khoá cũ nhắc tới.
     */
    @Transactional
    void archive(UUID centerId, UUID staffId, UUID worldId) {
        centerStatus.lockEditable(centerId);
        // Khoá dòng thế giới TRƯỚC khi đếm khoá dùng nó: gắn thế giới vào khoá cũng khoá dòng này (SHARE), nên không có khoá nào lọt qua giữa lúc đếm và lúc lưu trữ.
        Optional<Boolean> archived = jdbc.sql("SELECT archived_at IS NOT NULL FROM center_worlds WHERE id = :id AND center_id = :center FOR UPDATE")
                .param("id", worldId).param("center", centerId).query(Boolean.class).optional();
        if (archived.isEmpty()) {
            throw notFound();
        }
        if (archived.get()) {
            return;
        }
        int courses = jdbc.sql("SELECT " + COURSES_USING + " FROM center_worlds w WHERE w.id = :id")
                .param("id", worldId).query(Integer.class).single();
        if (courses > 0) {
            throw new ApiException(HttpStatus.CONFLICT, "WORLD_IN_USE", "Thế giới đang được " + courses + " khoá dùng: gỡ khỏi các khoá đó và xuất bản lại khoá trước.");
        }
        jdbc.sql("UPDATE center_worlds SET archived_at = clock_timestamp(), updated_at = clock_timestamp() WHERE id = :id").param("id", worldId).update();
        audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "content.world_archive", "center_world", worldId.toString(), Map.of());
    }

    // ── Ghi: ảnh ──────────────────────────────────────────────────────────────

    /**
     * Tải một ảnh phòng hay đồ vật. Cùng ảnh gốc (SHA-256) tải lại thì trả bản đã có, không tốn quota. Xử lý và ghi storage ngoài transaction; quota đếm lại trong transaction dưới khoá tư vấn
     * theo trung tâm (hai lần tải song song không cùng vượt trần).
     *
     * @param kind {@code ROOM}, {@code STICKER} hay {@code TILE}
     */
    WorldAsset upload(UUID centerId, UUID staffId, String kind, byte[] bytes, boolean horizontal) {
        String sha = "TILE".equals(kind) ? WorldArtProcessor.tileSha(bytes, horizontal) : WorldArtProcessor.sha256(bytes);
        Optional<WorldAsset> existing = findAsset(centerId, kind, sha);
        if (existing.isPresent()) {
            return existing.get();
        }
        centerStatus.checkEditable(centerId);
        int max = settings.getInt("world.max_assets_per_center");
        if (countAssets(centerId) >= max) {
            throw assetLimit(max);
        }
        WorldArtProcessor.TileResult tile = "TILE".equals(kind) ? WorldArtProcessor.tile(bytes, horizontal) : null;
        WorldArtProcessor.Result processed = tile != null ? new WorldArtProcessor.Result(tile.sha256(), tile.main(), tile.small())
                : "ROOM".equals(kind) ? WorldArtProcessor.room(bytes) : WorldArtProcessor.sticker(bytes);
        String base = "center-worlds/" + centerId + "/" + sha.substring(0, 32) + "/";
        boolean jpeg = !"STICKER".equals(kind);
        String key = base + ("ROOM".equals(kind) ? "room.jpg" : tile != null ? "tile.jpg" : "sticker.png");
        String url = storage.putPublic(key, processed.main(), jpeg ? "image/jpeg" : "image/png");
        String urlSm = processed.small() == null ? null : storage.putPublic(base + (tile != null ? "tile-sm.jpg" : "room-sm.jpg"), processed.small(), "image/jpeg");
        WorldAsset saved = tx.execute(status -> {
            centerStatus.lockEditable(centerId);
            lockQuota(centerId);
            Optional<WorldAsset> raced = findAsset(centerId, kind, sha);
            if (raced.isPresent()) {
                return raced.get();
            }
            if (countAssets(centerId) >= max) {
                throw assetLimit(max);
            }
            UUID id = jdbc.sql("""
                            INSERT INTO center_world_assets (center_id, kind, url, url_sm, key, sha256, bytes, ratio_w, ratio_h, seam_score) VALUES (:center, :kind, :url, :urlSm, :key, :sha, :bytes, :rw, :rh, :seam)
                            RETURNING id""")
                    .param("center", centerId).param("kind", kind).param("url", url).param("urlSm", urlSm).param("key", key).param("sha", sha).param("bytes", processed.main().length)
                    .param("rw", tile == null ? null : tile.width()).param("rh", tile == null ? null : tile.height()).param("seam", tile == null ? null : tile.seamScore())
                    .query(UUID.class).single();
            audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "content.world_asset_upload", "center_world_asset", id.toString(), Map.of("kind", kind, "bytes", processed.main().length));
            return findAsset(centerId, kind, sha).orElseThrow();
        });
        return saved;
    }

    // ── Nội bộ ────────────────────────────────────────────────────────────────

    private record Row(UUID id, String name, String baseWorld, int draftVersion, int publishedVersion, JsonNode draft) {
    }

    /** Khoá dòng thế giới CHƯA lưu trữ của trung tâm (FOR UPDATE: hai lần lưu nháp, hay lưu nháp và xuất bản, đi lần lượt). */
    private Row lockWorld(UUID centerId, UUID worldId) {
        return jdbc.sql("""
                        SELECT id, name, base_world, draft_version, published_version, draft_scene::text AS draft FROM center_worlds
                         WHERE id = :id AND center_id = :center AND archived_at IS NULL FOR UPDATE""")
                .param("id", worldId).param("center", centerId)
                .query((rs, n) -> new Row(rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("base_world"), rs.getInt("draft_version"), rs.getInt("published_version"), read(rs.getString("draft"))))
                .optional().orElseThrow(WorldAdminService::notFound);
    }

    private WorldDetail detail(UUID centerId, UUID worldId) {
        record Head(UUID id, String name, String baseWorld, int draftVersion, int publishedVersion, Instant publishedAt, boolean changed, int courses, String scene) {
        }
        Head head = jdbc.sql("""
                        SELECT w.id, w.name, w.base_world, w.draft_version, w.published_version, w.published_at, w.published_scene IS DISTINCT FROM w.draft_scene AS changed, w.draft_scene::text AS scene,
                               %s AS courses
                          FROM center_worlds w WHERE w.id = :id AND w.center_id = :center AND w.archived_at IS NULL""".formatted(COURSES_USING))
                .param("id", worldId).param("center", centerId)
                .query((rs, n) -> new Head(rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("base_world"), rs.getInt("draft_version"), rs.getInt("published_version"),
                        instant(rs.getObject("published_at", OffsetDateTime.class)), rs.getBoolean("changed"), rs.getInt("courses"), rs.getString("scene")))
                .optional().orElseThrow(WorldAdminService::notFound);
        JsonNode scene = read(head.scene());
        JsonNode preview = WorldScenes.view(scene, CenterWorldReader.assetUrls(jdbc, centerId, WorldScenes.assetIds(scene)));
        return new WorldDetail(head.id(), head.name(), head.baseWorld(), head.draftVersion(), head.publishedVersion(), head.publishedAt(), head.changed(), head.courses(), Math.min(settings.getInt("world.max_rooms"), WorldScenes.MAX_ROOMS), scene, preview);
    }

    private WorldDetail insert(UUID centerId, UUID staffId, String baseWorld, String name, JsonNode scene, String action, Map<String, Object> payload) {
        lockQuota(centerId);
        int max = settings.getInt("world.max_per_center");
        int count = jdbc.sql("SELECT count(*) FROM center_worlds WHERE center_id = :center AND archived_at IS NULL").param("center", centerId).query(Integer.class).single();
        if (count >= max) {
            throw new ApiException(HttpStatus.CONFLICT, "WORLD_LIMIT", "Mỗi trung tâm tối đa " + max + " thế giới riêng. Lưu trữ bớt thế giới không dùng.");
        }
        UUID id = jdbc.sql("""
                        INSERT INTO center_worlds (center_id, base_world, name, draft_scene) VALUES (:center, :base, :name, CAST(:scene AS jsonb)) RETURNING id""")
                .param("center", centerId).param("base", baseWorld).param("name", name).param("scene", write(scene)).query(UUID.class).single();
        audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, action, "center_world", id.toString(), payload);
        return detail(centerId, id);
    }

    /** Kiểm và chuẩn hoá cảnh; ảnh trung tâm phải là của CHÍNH trung tâm này và đúng loại. */
    private WorldScenes.Checked check(JsonNode raw, String baseWorld, UUID centerId) {
        Map<UUID, String> kinds = new HashMap<>();
        Map<UUID, int[]> ratios = new HashMap<>();
        jdbc.sql("SELECT id, kind, ratio_w, ratio_h FROM center_world_assets WHERE center_id = :center").param("center", centerId)
                .query((rs, n) -> {
                    UUID id = rs.getObject("id", UUID.class);
                    kinds.put(id, rs.getString("kind"));
                    if (rs.getObject("ratio_w") != null) {
                        ratios.put(id, new int[] {rs.getInt("ratio_w"), rs.getInt("ratio_h")});
                    }
                    return id;
                }).list();
        try {
            return WorldScenes.normalize(raw, baseWorld, settings.getInt("world.max_rooms"), new WorldScenes.Assets() {
                @Override
                public boolean isRoom(UUID id) {
                    return "ROOM".equals(kinds.get(id));
                }

                @Override
                public boolean isSticker(UUID id) {
                    return "STICKER".equals(kinds.get(id));
                }

                @Override
                public boolean isTile(UUID id) {
                    return "TILE".equals(kinds.get(id));
                }

                @Override
                public int[] tileRatio(UUID id) {
                    return ratios.get(id);
                }
            });
        } catch (WorldScenes.Invalid e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "WORLD_SCENE_INVALID", e.getMessage());
        }
    }

    private static String name(String raw) {
        String accepted = FreeTextPolicy.accept(raw, 1, MAX_NAME);
        if (accepted == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "WORLD_NAME_INVALID", "Tên thế giới từ 1 đến " + MAX_NAME + " ký tự, không có liên kết hay số điện thoại.");
        }
        return accepted;
    }

    private void lockQuota(UUID centerId) {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtext(:key))").param("key", "center-worlds:" + centerId).query(Object.class).single();
    }

    private Optional<WorldAsset> findAsset(UUID centerId, String kind, String sha) {
        return jdbc.sql("SELECT id, kind, url, url_sm, created_at, ratio_w, ratio_h, seam_score FROM center_world_assets WHERE center_id = :center AND kind = :kind AND sha256 = :sha")
                .param("center", centerId).param("kind", kind).param("sha", sha).query((rs, n) -> asset(rs)).optional();
    }

    private int countAssets(UUID centerId) {
        return jdbc.sql("SELECT count(*) FROM center_world_assets WHERE center_id = :center").param("center", centerId).query(Integer.class).single();
    }

    private static WorldAsset asset(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new WorldAsset(rs.getObject("id", UUID.class), rs.getString("kind"), rs.getString("url"), rs.getString("url_sm"), instant(rs.getObject("created_at", OffsetDateTime.class)), (Integer) rs.getObject("ratio_w"), (Integer) rs.getObject("ratio_h"), (Integer) rs.getObject("seam_score"));
    }

    private static ApiException assetLimit(int max) {
        return new ApiException(HttpStatus.CONFLICT, "WORLD_ASSET_LIMIT", "Mỗi trung tâm tối đa " + max + " ảnh cho thế giới riêng.");
    }

    private static ApiException conflict() {
        return new ApiException(HttpStatus.CONFLICT, "WORLD_VERSION_CONFLICT", "Thế giới vừa được lưu ở nơi khác: tải lại bản mới rồi sửa tiếp.");
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "WORLD_NOT_FOUND", "Không tìm thấy thế giới.");
    }

    private static Instant instant(OffsetDateTime time) {
        return time == null ? null : time.toInstant();
    }

    private static JsonNode read(String json) {
        try {
            return JSON.readTree(json);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cảnh không phải JSON", e);
        }
    }

    private static String write(JsonNode node) {
        try {
            return JSON.writeValueAsString(node);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
