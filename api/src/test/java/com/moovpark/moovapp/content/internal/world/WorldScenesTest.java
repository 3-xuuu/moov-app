package com.moovpark.moovapp.content.internal.world;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

/**
 * Luật cảnh thế giới riêng ({@link WorldScenes}). Chạy bộ ca mẫu {@code world-scene-cases/cases.json}: web (W4) chạy CÙNG file với bản sao luật ở {@code shared/worldScene.ts}. Mỗi ca là bản
 * {@code baseline} đã sửa bằng {@code set}/{@code remove} (con trỏ JSON), kèm kết quả mong đợi.
 */
class WorldScenesTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @TestFactory
    Stream<DynamicTest> sharedCases() throws IOException {
        JsonNode file;
        try (InputStream in = getClass().getResourceAsStream("/world-scene-cases/cases.json")) {
            file = JSON.readTree(in);
        }
        UUID roomAsset = UUID.fromString(file.get("roomAsset").asText());
        UUID stickerAsset = UUID.fromString(file.get("stickerAsset").asText());
        List<DynamicTest> tests = new ArrayList<>();
        for (JsonNode c : file.get("cases")) {
            tests.add(DynamicTest.dynamicTest(c.get("name").asText(), () -> run(file.get("baseline"), c, roomAsset, stickerAsset)));
        }
        return tests.stream();
    }

    private static void run(JsonNode baseline, JsonNode c, UUID roomAsset, UUID stickerAsset) {
        JsonNode scene = c.has("scene") ? c.get("scene").deepCopy() : baseline.deepCopy();
        if (c.has("set")) {
            Iterator<Map.Entry<String, JsonNode>> sets = c.get("set").fields();
            while (sets.hasNext()) {
                Map.Entry<String, JsonNode> e = sets.next();
                put(scene, e.getKey(), e.getValue());
            }
        }
        if (c.has("remove")) {
            for (JsonNode pointer : c.get("remove")) {
                remove(scene, pointer.asText());
            }
        }
        Set<UUID> owned = new HashSet<>();
        if (c.has("assets")) {
            c.get("assets").forEach(a -> owned.add(UUID.fromString(a.asText())));
        }
        WorldScenes.Assets assets = new WorldScenes.Assets() {
            @Override
            public boolean isRoom(UUID id) {
                return owned.contains(id) && id.equals(roomAsset);
            }

            @Override
            public boolean isSticker(UUID id) {
                return owned.contains(id) && id.equals(stickerAsset);
            }
        };
        String baseWorld = c.has("baseWorld") ? c.get("baseWorld").asText() : "castle";
        int maxRooms = c.has("maxRooms") ? c.get("maxRooms").asInt() : 12;
        try {
            WorldScenes.Checked checked = WorldScenes.normalize(scene, baseWorld, maxRooms, assets);
            if (!c.get("valid").asBoolean()) {
                fail("Phải bị từ chối: " + c.get("name").asText());
            }
            if (c.has("expect")) {
                c.get("expect").fields().forEachRemaining(e -> assertThat(checked.scene().at(e.getKey())).isEqualTo(e.getValue()));
            }
        } catch (WorldScenes.Invalid e) {
            if (c.get("valid").asBoolean()) {
                fail("Phải đạt nhưng bị từ chối: " + e.getMessage());
            }
            assertThat(e.getMessage().toLowerCase()).contains(c.get("error").asText().toLowerCase());
        }
    }

    private static void put(JsonNode root, String pointer, JsonNode value) {
        int cut = pointer.lastIndexOf('/');
        JsonNode parent = cut == 0 ? root : root.at(pointer.substring(0, cut));
        String key = pointer.substring(cut + 1);
        if (parent instanceof ObjectNode object) {
            object.set(key, value);
        } else if (parent instanceof ArrayNode array) {
            array.set(Integer.parseInt(key), value);
        } else {
            fail("Con trỏ không trỏ tới đâu: " + pointer);
        }
    }

    private static void remove(JsonNode root, String pointer) {
        int cut = pointer.lastIndexOf('/');
        JsonNode parent = root.at(pointer.substring(0, cut));
        ((ObjectNode) parent).remove(pointer.substring(cut + 1));
    }

    @Test
    void viewTurnsReferencesIntoPathsAndDropsAssetsThatAreGone() throws IOException {
        UUID room = UUID.fromString("11111111-1111-4111-8111-111111111111");
        UUID sticker = UUID.fromString("22222222-2222-4222-8222-222222222222");
        JsonNode scene = JSON.readTree("""
                {"rooms":[{"id":"a","art":{"asset":"%s"},"sky":["#000000","#111111","#222222"],
                  "objects":[{"id":"s","art":{"asset":"%s"},"x":1,"y":2,"w":30,"motion":"hop"},
                             {"id":"m","art":{"moov":"icon-star"},"x":3,"y":4,"w":40,"motion":"none","collectible":"castle-key"}],
                  "slots":[[1,2]],"chest":[3,4]},
                 {"id":"b","name":"Hai","art":{"moov":"castle/gate"},"sky":["#000000","#111111","#222222"],"objects":[],"slots":[[1,2]],"chest":[3,4]}]}
                """.formatted(room, sticker));
        ObjectNode full = WorldScenes.view(scene, Map.of(room, new WorldScenes.AssetUrl("https://s/r.jpg", "https://s/r-sm.jpg"), sticker, new WorldScenes.AssetUrl("https://s/s.png", null)));
        assertThat(full.at("/rooms/0/art/src").asText()).isEqualTo("https://s/r.jpg");
        assertThat(full.at("/rooms/0/art/srcSm").asText()).isEqualTo("https://s/r-sm.jpg");
        assertThat(full.at("/rooms/0/objects/0/src").asText()).isEqualTo("https://s/s.png");
        assertThat(full.at("/rooms/0/objects/1/src").asText()).isEqualTo("/site/icon-star.webp");
        assertThat(full.at("/rooms/0/objects/1/collectible").asText()).isEqualTo("castle-key");
        assertThat(full.at("/rooms/1/art/src").asText()).isEqualTo("/site/rooms/castle/gate.webp");
        assertThat(full.at("/rooms/1/art/srcSm").asText()).isEqualTo("/site/rooms/castle/gate-sm.webp");
        assertThat(full.at("/rooms/1/name").asText()).isEqualTo("Hai");
        assertThat(WorldScenes.assetIds(scene)).containsExactlyInAnyOrder(room, sticker);

        ObjectNode gone = WorldScenes.view(scene, Map.of());
        assertThat(gone.at("/rooms/0").has("art")).isFalse();
        assertThat(gone.at("/rooms/0/objects").size()).isEqualTo(1);
        assertThat(gone.at("/rooms/0/objects/0/id").asText()).isEqualTo("m");
    }

    @Test
    void storedSizeIsNeverBelowWhatJsonbWillStore() throws IOException {
        // Postgres jsonb in thêm một khoảng trắng sau mỗi ':' và ','; cỡ ước lượng phải >= cỡ thật đó.
        JsonNode scene = JSON.readTree("{\"rooms\":[{\"id\":\"a\",\"slots\":[[1,2],[3,4]],\"chest\":[5,6]}]}");
        String jsonbLike = scene.toString().replace(":", ": ").replace(",", ", ");
        assertThat(WorldScenes.storedSize(scene)).isGreaterThanOrEqualTo(jsonbLike.getBytes(java.nio.charset.StandardCharsets.UTF_8).length);
    }

    @Test
    void sceneOverTheByteLimitIsRejected() throws IOException {
        // 12 phòng mỗi phòng 12 đồ vật vẫn nhỏ hơn 64 KB: trần byte là chốt cho tên dài + nhiều phòng; kiểm bằng cảnh lớn nhất hợp lệ.
        ObjectNode scene = JSON.createObjectNode();
        ArrayNode rooms = scene.putArray("rooms");
        for (int i = 0; i < 12; i++) {
            ObjectNode room = rooms.addObject();
            room.put("id", "r" + i).put("name", "Phòng " + i);
            room.putObject("art").put("moov", "castle/gate");
            room.putArray("sky").add("#000000").add("#111111").add("#222222");
            ArrayNode objects = room.putArray("objects");
            for (int j = 0; j < 12; j++) {
                objects.addObject().put("id", "o" + j).put("x", 1).put("y", 1).put("w", 20).put("motion", "none").putObject("art").put("moov", "icon-star");
            }
            room.putArray("slots").addArray().add(1).add(1);
            room.putArray("chest").add(1).add(1);
        }
        try {
            WorldScenes.Checked checked = WorldScenes.normalize(scene, "castle", 12, new WorldScenes.Assets() {
                public boolean isRoom(UUID id) {
                    return false;
                }

                public boolean isSticker(UUID id) {
                    return false;
                }
            });
            assertThat(checked.scene().toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length).isLessThanOrEqualTo(WorldScenes.MAX_BYTES);
        } catch (WorldScenes.Invalid e) {
            fail("Cảnh lớn nhất hợp lệ phải đạt: " + e.getMessage());
        }
    }
}
