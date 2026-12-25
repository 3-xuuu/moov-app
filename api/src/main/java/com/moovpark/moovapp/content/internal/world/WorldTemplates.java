package com.moovpark.moovapp.content.internal.world;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.content.WorldCollectibles;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Cảnh của 8 thế giới Moov, dùng làm MẪU để trung tâm chép (Nhóm 9, W1). Mỗi mẫu là một file {@code worlds/<slug>.json} trong resources; web có bản sao y hệt ở
 * {@code web/src/features/student/ui/map/rooms/templates/<slug>.json} (app học sinh vẽ cảnh mẫu từ đó), và test {@code WorldTemplatesTest} kiểm hai bản giống từng byte: sửa một bên thì
 * chép sang bên kia. Nạp một lần lúc dùng đầu tiên rồi giữ trong bộ nhớ (8 file, vài chục KB).
 *
 * <p>Danh sách ảnh CHO PHÉP của thế giới riêng ({@link #roomArt()}, {@link #objectArt()}) cũng lấy từ các file này: ảnh Moov nào chưa nằm trong mẫu nào thì không dùng được.</p>
 */
public final class WorldTemplates {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Map<String, ObjectNode> SCENES = load();
    private static final Set<String> ROOM_ART = collect("art");
    private static final Set<String> OBJECT_ART = collectObjectArt();
    /** Mẫu bản đồ đường mòn (Nhóm 13): file tuỳ chọn {@code worlds/trail-<slug>.json}, mỗi thế giới một ảnh tile. */
    private static final Map<String, ObjectNode> TRAILS = loadTrails();
    /**
     * Ảnh tile CŨ mà mẫu không còn dùng (Nhóm 14 thay bằng {@code <slug>/road}) nhưng thế giới riêng của trung tâm đã chép thì vẫn trỏ tới, với chấm đặt theo đường của ảnh cũ: phải còn
     * hợp lệ và giữ đúng tỉ lệ. Bản sao ở web: {@code RETIRED_TRAIL_ART} trong {@code shared/worldScene.ts}.
     */
    private static final Map<String, int[]> RETIRED_TRAIL_ART = Map.of("robot/tile", new int[] {1024, 1184});
    private static final Set<String> TRAIL_ART = collectTrailArt();

    private WorldTemplates() {
    }

    /** Cảnh mẫu của một thế giới (bản sao, sửa thoải mái), hoặc {@code null} nếu không có mẫu. */
    public static ObjectNode scene(String slug) {
        ObjectNode scene = slug == null ? null : SCENES.get(slug);
        return scene == null ? null : scene.deepCopy();
    }

    /** Cảnh đường mòn mẫu của một thế giới (bản sao), hoặc {@code null} nếu thế giới chưa có. */
    public static ObjectNode trail(String slug) {
        ObjectNode scene = slug == null ? null : TRAILS.get(slug);
        return scene == null ? null : scene.deepCopy();
    }

    /** Cảnh đường mòn mẫu theo hướng (bản sao): ngang là file {@code trail-<slug>-h.json}, khoá {@code <slug>-h}. */
    public static ObjectNode trail(String slug, boolean horizontal) {
        return trail(horizontal && slug != null ? slug + "-h" : slug);
    }

    /** Slug các thế giới đã có mẫu đường mòn (kèm hậu tố {@code -h} cho mẫu đi ngang). */
    public static Set<String> trailSlugs() {
        return TRAILS.keySet();
    }

    /** Tỉ lệ thật {@code [rộng, cao]} của ảnh tile Moov (theo mẫu), hoặc {@code null} nếu không có ảnh đó. */
    public static int[] trailRatio(String moovArt) {
        int[] retired = RETIRED_TRAIL_ART.get(moovArt);
        if (retired != null) {
            return retired.clone();
        }
        for (ObjectNode scene : TRAILS.values()) {
            JsonNode tile = scene.path("tile");
            if (moovArt.equals(tile.path("art").path("moov").asText()) && tile.path("ratio").size() == 2) {
                return new int[] {tile.path("ratio").get(0).asInt(), tile.path("ratio").get(1).asInt()};
            }
        }
        return null;
    }

    /** Ảnh tile của Moov dùng được, dạng {@code pyramid/tile}. */
    public static Set<String> trailArt() {
        return TRAIL_ART;
    }

    /** Slug các thế giới có mẫu, theo thứ tự hành trình. */
    public static Set<String> slugs() {
        return SCENES.keySet();
    }

    /** Ảnh phòng của Moov dùng được, dạng {@code castle/gate}. */
    public static Set<String> roomArt() {
        return ROOM_ART;
    }

    /** Ảnh đồ vật của Moov dùng được, dạng {@code icon-star}. */
    public static Set<String> objectArt() {
        return OBJECT_ART;
    }

    private static Map<String, ObjectNode> load() {
        Map<String, ObjectNode> out = new LinkedHashMap<>();
        for (String slug : WorldCollectibles.WORLD_ORDER) {
            try (InputStream in = WorldTemplates.class.getResourceAsStream("/worlds/" + slug + ".json")) {
                if (in == null) {
                    throw new IllegalStateException("Thiếu mẫu thế giới: worlds/" + slug + ".json");
                }
                out.put(slug, (ObjectNode) JSON.readTree(in));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        return java.util.Collections.unmodifiableMap(out);
    }

    private static Map<String, ObjectNode> loadTrails() {
        Map<String, ObjectNode> out = new LinkedHashMap<>();
        for (String world : WorldCollectibles.WORLD_ORDER) {
            for (String slug : new String[] {world, world + "-h"}) {
                try (InputStream in = WorldTemplates.class.getResourceAsStream("/worlds/trail-" + slug + ".json")) {
                    if (in != null) {
                        out.put(slug, (ObjectNode) JSON.readTree(in));
                    }
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }
        }
        return java.util.Collections.unmodifiableMap(out);
    }

    private static Set<String> collectTrailArt() {
        Set<String> out = new LinkedHashSet<>();
        for (ObjectNode scene : TRAILS.values()) {
            String art = scene.path("tile").path("art").path("moov").asText();
            if (art.isBlank()) {
                throw new IllegalStateException("Mẫu đường mòn thiếu tile.art.moov");
            }
            out.add(art);
        }
        out.addAll(RETIRED_TRAIL_ART.keySet());
        return java.util.Collections.unmodifiableSet(out);
    }

    private static Set<String> collect(String field) {
        Set<String> out = new LinkedHashSet<>();
        for (ObjectNode scene : SCENES.values()) {
            for (JsonNode room : scene.path("rooms")) {
                out.add(room.path(field).path("moov").asText());
            }
        }
        return java.util.Collections.unmodifiableSet(out);
    }

    private static Set<String> collectObjectArt() {
        Set<String> out = new LinkedHashSet<>();
        for (ObjectNode scene : SCENES.values()) {
            for (JsonNode room : scene.path("rooms")) {
                for (JsonNode object : room.path("objects")) {
                    out.add(object.path("art").path("moov").asText());
                }
            }
        }
        return java.util.Collections.unmodifiableSet(out);
    }
}
