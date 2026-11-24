package com.moovpark.moovapp.content.internal;

import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.content.WorldPrintImages;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.storage.FileStorage;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Thư viện thế giới của Moov (B20). Không xoá vì slug đã nằm trong snapshot khoá đã xuất bản. */
@Service
class WorldService implements WorldPrintImages {

    static final int MAX_IMAGE_BYTES = 2 * 1024 * 1024;
    static final long MAX_IMAGE_PIXELS = 16_000_000L;

    record World(String slug, String nameVi, String nameEn, String descriptionVi, String descriptionEn,
                 String planetImageUrl, String mapImageUrl, String printImageUrl, boolean active, int position) {
    }

    private final JdbcClient jdbc;
    private final FileStorage storage;
    private final AuditLog audit;

    WorldService(JdbcClient jdbc, FileStorage storage, AuditLog audit) {
        this.jdbc = jdbc;
        this.storage = storage;
        this.audit = audit;
    }

    List<World> list(boolean activeOnly) {
        return jdbc.sql("SELECT slug, name_vi, name_en, description_vi, description_en, planet_image_url, map_image_url, print_image_url, active, position FROM worlds WHERE :activeOnly = false OR active = true ORDER BY position, slug")
                .param("activeOnly", activeOnly).query((rs, row) -> row(rs)).list();
    }

    @Transactional
    World create(String slug, String nameVi, String nameEn, String descriptionVi, String descriptionEn, int position, UUID staffId) {
        try {
            jdbc.sql("INSERT INTO worlds (slug, name_vi, name_en, description_vi, description_en, position) VALUES (:slug, :vi, :en, :descriptionVi, :descriptionEn, :position)")
                    .param("slug", slug).param("vi", nameVi).param("en", nameEn).param("descriptionVi", descriptionVi).param("descriptionEn", descriptionEn).param("position", position).update();
        } catch (org.springframework.dao.DuplicateKeyException e) {
            throw new ApiException(HttpStatus.CONFLICT, "WORLD_SLUG_TAKEN", "Slug thế giới đã tồn tại.");
        }
        audit.record(AuditLog.ACTOR_STAFF, staffId, null, "world.create", "world", slug, Map.of("slug", slug));
        return require(slug);
    }

    @Transactional
    World update(String slug, String nameVi, String nameEn, String descriptionVi, String descriptionEn, Boolean active, Integer position, UUID staffId) {
        World before = require(slug);
        jdbc.sql("UPDATE worlds SET name_vi = COALESCE(:vi, name_vi), name_en = COALESCE(:en, name_en), description_vi = COALESCE(:descriptionVi, description_vi), description_en = COALESCE(:descriptionEn, description_en), active = COALESCE(:active, active), position = COALESCE(:position, position) WHERE slug = :slug")
                .param("slug", slug).param("vi", nameVi).param("en", nameEn).param("descriptionVi", descriptionVi).param("descriptionEn", descriptionEn).param("active", active).param("position", position).update();
        World after = require(slug);
        audit.record(AuditLog.ACTOR_STAFF, staffId, null, "world.update", "world", slug, Map.of("active", before.active() != after.active(), "position", after.position()));
        return after;
    }

    @Transactional
    World replaceImage(String slug, String kind, byte[] bytes, UUID staffId) {
        require(slug);
        ImageDimensions.Size dimensions = detectImage(bytes);
        MediaSniffer.Detected detected = MediaSniffer.detect(bytes, bytes.length).filter(d -> MediaSniffer.IMAGE.equals(d.kind()))
                .orElseThrow(() -> new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "INVALID_IMAGE", "Chỉ nhận ảnh PNG, JPEG hoặc WebP."));
        String column = switch (kind) {
            case "planet" -> "planet_image_url";
            case "map" -> "map_image_url";
            case "print" -> "print_image_url";
            default -> throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "kind phải là planet, map hoặc print.");
        };
        String key = "worlds/" + slug + "/" + hash(bytes) + "/" + kind + "." + detected.extension();
        String url = storage.putPublic(key, bytes, detected.contentType());
        String keyColumn = switch (kind) {
            case "planet" -> "planet_image_key";
            case "map" -> "map_image_key";
            case "print" -> "print_image_key";
            default -> throw new IllegalStateException();
        };
        jdbc.sql("UPDATE worlds SET " + column + " = :url, " + keyColumn + " = :key WHERE slug = :slug").param("url", url).param("key", key).param("slug", slug).update();
        audit.record(AuditLog.ACTOR_STAFF, staffId, null, "world.image_update", "world", slug, Map.of("kind", kind, "width", dimensions.width(), "height", dimensions.height()));
        return require(slug);
    }

    boolean isActive(String slug) {
        return Boolean.TRUE.equals(jdbc.sql("SELECT active FROM worlds WHERE slug = :slug").param("slug", slug).query(Boolean.class).optional().orElse(false));
    }

    @Override
    public java.util.Optional<byte[]> printImage(String worldSlug) {
        return jdbc.sql("SELECT print_image_key FROM worlds WHERE slug = :slug").param("slug", worldSlug)
                .query(String.class).optional().flatMap(key -> key == null ? java.util.Optional.empty() : storage.readPublic(key));
    }

    private World require(String slug) {
        return jdbc.sql("SELECT slug, name_vi, name_en, description_vi, description_en, planet_image_url, map_image_url, print_image_url, active, position FROM worlds WHERE slug = :slug")
                .param("slug", slug).query((rs, row) -> row(rs)).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "WORLD_NOT_FOUND", "Không tìm thấy thế giới."));
    }

    private static World row(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new World(rs.getString("slug"), rs.getString("name_vi"), rs.getString("name_en"), rs.getString("description_vi"), rs.getString("description_en"),
                rs.getString("planet_image_url"), rs.getString("map_image_url"), rs.getString("print_image_url"), rs.getBoolean("active"), rs.getInt("position"));
    }

    private static ImageDimensions.Size detectImage(byte[] bytes) {
        if (bytes.length > MAX_IMAGE_BYTES) throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "IMAGE_TOO_LARGE", "Ảnh tối đa 2 MB.");
        MediaSniffer.Detected detected = MediaSniffer.detect(bytes, bytes.length).filter(d -> MediaSniffer.IMAGE.equals(d.kind()))
                .orElseThrow(() -> new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "INVALID_IMAGE", "Chỉ nhận ảnh PNG, JPEG hoặc WebP."));
        return ImageDimensions.read(bytes, Math.min(bytes.length, ImageDimensions.HEAD_BYTES), detected.contentType())
                .filter(size -> size.pixels() <= MAX_IMAGE_PIXELS)
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "INVALID_IMAGE", "Ảnh không hợp lệ hoặc quá lớn."));
    }

    private static String hash(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)).substring(0, 16); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
