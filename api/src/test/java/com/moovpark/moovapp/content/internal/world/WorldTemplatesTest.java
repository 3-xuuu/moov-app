package com.moovpark.moovapp.content.internal.world;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.content.WorldCollectibles;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Mẫu 8 thế giới Moov: bản của api ({@code resources/worlds}) và bản của web ({@code rooms/templates}) phải GIỐNG TỪNG BYTE (app học sinh vẽ cảnh mẫu từ bản web, api chép mẫu từ bản của nó), và mỗi
 * mẫu phải qua chính luật cảnh của thế giới riêng (để chép mẫu rồi sửa không bao giờ ra cảnh không hợp lệ).
 */
class WorldTemplatesTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Path WEB = Path.of("..", "web", "src", "features", "student", "ui", "map", "rooms", "templates");
    private static final Path API = Path.of("src", "main", "resources", "worlds");

    @Test
    void webAndApiCopiesAreIdentical() throws IOException {
        for (String slug : WorldCollectibles.WORLD_ORDER) {
            assertThat(Files.readString(API.resolve(slug + ".json"))).as("mẫu %s", slug).isEqualTo(Files.readString(WEB.resolve(slug + ".json")));
        }
    }

    @Test
    void everyTemplatePassesTheWorldSceneRules() throws Exception {
        assertThat(WorldTemplates.slugs()).containsExactlyElementsOf(WorldCollectibles.WORLD_ORDER);
        WorldScenes.Assets none = new WorldScenes.Assets() {
            public boolean isRoom(UUID id) {
                return false;
            }

            public boolean isSticker(UUID id) {
                return false;
            }
        };
        for (String slug : WorldTemplates.slugs()) {
            JsonNode scene = WorldTemplates.scene(slug);
            WorldScenes.Checked checked = WorldScenes.normalize(scene, slug, WorldScenes.MAX_ROOMS, none);
            // Chuẩn hoá không đổi nội dung của mẫu (mẫu đã ở dạng chuẩn): chép mẫu ra đúng như file.
            assertThat(checked.scene()).as("mẫu %s", slug).isEqualTo(scene);
            assertThat(checked.assetIds()).isEmpty();
        }
    }

    @Test
    void everyTemplateHidesEachCollectibleOfItsWorldExactlyOnce() {
        for (String slug : WorldTemplates.slugs()) {
            var found = new java.util.ArrayList<String>();
            WorldTemplates.scene(slug).path("rooms").forEach(room -> room.path("objects").forEach(o -> {
                if (o.has("collectible")) {
                    found.add(o.get("collectible").asText());
                }
            }));
            assertThat(found).as("mẫu %s", slug).containsExactlyInAnyOrderElementsOf(WorldCollectibles.items(slug));
        }
    }

    @Test
    void templateIsACopyNotTheSharedInstance() {
        WorldTemplates.scene("castle");
        ((com.fasterxml.jackson.databind.node.ObjectNode) WorldTemplates.scene("castle")).removeAll();
        assertThat(WorldTemplates.scene("castle").path("rooms").size()).isEqualTo(8);
        assertThat(WorldTemplates.scene("nope")).isNull();
        assertThat(WorldTemplates.roomArt()).contains("castle/gate").doesNotContain("castle/nope");
        assertThat(WorldTemplates.objectArt()).contains("icon-star");
    }

    @Test
    void trailTemplatesAreIdenticalOnBothSidesPassTheRulesAndHaveTheirImages() throws Exception {
        assertThat(WorldTemplates.trailSlugs()).contains("pyramid", "jungle", "ocean", "space", "robot", "ice", "castle", "sky");
        for (String slug : WorldTemplates.trailSlugs()) {
            assertThat(Files.readString(API.resolve("trail-" + slug + ".json"))).as("mẫu đường mòn %s", slug).isEqualTo(Files.readString(WEB.resolve("trail-" + slug + ".json")));
            JsonNode scene = WorldTemplates.trail(slug);
            WorldScenes.Assets none = new WorldScenes.Assets() {
                public boolean isRoom(UUID id) {
                    return false;
                }

                public boolean isSticker(UUID id) {
                    return false;
                }
            };
            assertThat(WorldScenes.normalize(scene, slug, WorldScenes.MAX_ROOMS, none).scene()).isEqualTo(scene);
            String art = scene.at("/tile/art/moov").asText();
            Path dir = Path.of("..", "web", "public", "site", "trail");
            assertThat(dir.resolve(art + ".webp")).exists();
            assertThat(dir.resolve(art + "-sm.webp")).exists();
        }
    }

    /** Mẫu Robot nay dùng ảnh mới, nhưng thế giới trung tâm đã chép từ mẫu cũ vẫn phải lưu lại được, giữ nguyên ảnh, tỉ lệ và chấm. */
    @Test
    void retiredTrailArtStaysValidForWorldsCopiedFromTheOldTemplate() throws Exception {
        assertThat(WorldTemplates.trail("robot").at("/tile/art/moov").asText()).isEqualTo("robot/road");
        JsonNode copied = new com.fasterxml.jackson.databind.ObjectMapper().readTree("""
                {"kind":"trail","tile":{"art":{"moov":"robot/tile"},"ratio":[1024,1184],"sky":"#83bbe6","pins":[[500,150],[520,400],[480,650],[500,900]]}}""");
        WorldScenes.Assets none = new WorldScenes.Assets() {
            public boolean isRoom(UUID id) {
                return false;
            }

            public boolean isSticker(UUID id) {
                return false;
            }
        };
        assertThat(WorldScenes.normalize(copied, "robot", WorldScenes.MAX_ROOMS, none).scene()).isEqualTo(copied);
        assertThat(Path.of("..", "web", "public", "site", "trail", "robot", "tile.webp")).exists();
        assertThat(Path.of("..", "web", "public", "site", "trail", "robot", "tile-sm.webp")).exists();
    }
}
