package com.moovpark.moovapp.content.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.content.CenterWorlds;
import com.moovpark.moovapp.content.internal.world.WorldScenes;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Phía đọc của thế giới riêng cho học sinh ({@link CenterWorlds}). Phía soạn (W3) nằm ở service khác, để đường đọc không kéo theo luật ghi. */
@Service
class CenterWorldReader implements CenterWorlds {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final JdbcClient jdbc;

    CenterWorldReader(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Summary> published(UUID centerId, UUID worldId) {
        return jdbc.sql("""
                        SELECT id, published_version, name, base_world FROM center_worlds
                        WHERE id = :id AND center_id = :center AND published_scene IS NOT NULL AND archived_at IS NULL""")
                .param("id", worldId).param("center", centerId)
                .query((rs, n) -> new Summary(rs.getObject("id", UUID.class), rs.getInt("published_version"), rs.getString("name"), rs.getString("base_world")))
                .optional();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<View> view(UUID centerId, UUID worldId) {
        record Row(UUID id, int version, String name, String baseWorld, String scene) {
        }
        Optional<Row> row = jdbc.sql("""
                        SELECT id, published_version, name, base_world, published_scene::text AS scene FROM center_worlds
                        WHERE id = :id AND center_id = :center AND published_scene IS NOT NULL AND archived_at IS NULL""")
                .param("id", worldId).param("center", centerId)
                .query((rs, n) -> new Row(rs.getObject("id", UUID.class), rs.getInt("published_version"), rs.getString("name"), rs.getString("base_world"), rs.getString("scene")))
                .optional();
        if (row.isEmpty()) {
            return Optional.empty();
        }
        JsonNode scene;
        try {
            scene = JSON.readTree(row.get().scene());
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cảnh đã xuất bản không phải JSON: " + worldId, e);
        }
        Map<UUID, WorldScenes.AssetUrl> urls = assetUrls(jdbc, centerId, WorldScenes.assetIds(scene));
        Row r = row.get();
        return Optional.of(new View(r.id(), r.version(), r.name(), r.baseWorld(), WorldScenes.view(scene, urls)));
    }

    /** Địa chỉ ảnh của các id đã cho. Lọc theo trung tâm lần nữa: cảnh đã qua kiểm khi lưu, đây là chốt thứ hai chứ không phải chốt duy nhất. Dùng cả cho bản xem trước của trình soạn. */
    static Map<UUID, WorldScenes.AssetUrl> assetUrls(JdbcClient jdbc, UUID centerId, Set<UUID> ids) {
        Map<UUID, WorldScenes.AssetUrl> urls = new HashMap<>();
        if (!ids.isEmpty()) {
            jdbc.sql("SELECT id, url, url_sm FROM center_world_assets WHERE center_id = :center AND id IN (:ids)")
                    .param("center", centerId).param("ids", ids)
                    .query((rs, n) -> urls.put(rs.getObject("id", UUID.class), new WorldScenes.AssetUrl(rs.getString("url"), rs.getString("url_sm")))).list();
        }
        return urls;
    }
}
