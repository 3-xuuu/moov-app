package com.moovpark.moovapp.content.internal.world;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Cảnh đường mòn (Nhóm 13): luật kiểm, dựng bản xem và trộn mép ảnh. */
class WorldTrailScenesTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final UUID TILE = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final WorldScenes.Assets ASSETS = new WorldScenes.Assets() {
        @Override
        public boolean isRoom(UUID id) {
            return false;
        }

        @Override
        public boolean isSticker(UUID id) {
            return false;
        }

        @Override
        public boolean isTile(UUID id) {
            return TILE.equals(id);
        }
    };

    private static JsonNode scene(String tileJson) throws Exception {
        return JSON.readTree("{\"kind\":\"trail\",\"tile\":" + tileJson + "}");
    }

    private static String good() {
        return "{\"art\":{\"asset\":\"" + TILE + "\"},\"ratio\":[1024,1184],\"sky\":\"#FCC15E\",\"pins\":[[500,60],[480,300]]}";
    }

    @Test
    void acceptsATrailSceneAndRebuildsItFromCheckedFields() throws Exception {
        WorldScenes.Checked checked = WorldScenes.normalize(scene(good()), "pyramid", 12, ASSETS);
        assertThat(checked.scene().at("/tile/sky").asText()).isEqualTo("#fcc15e");
        assertThat(checked.scene().at("/tile/pins")).hasSize(2);
        assertThat(checked.assetIds()).containsExactly(TILE);
    }

    @Test
    void rejectsBadTrailScenes() {
        assertInvalid(good().replace("\"pins\"", "\"extra\":1,\"pins\""), "trường lạ");
        assertInvalid(good().replace("[[500,60],[480,300]]", "[]"), "chấm");
        assertInvalid(good().replace("[500,60]", "[1001,60]"), "ngoài ảnh");
        assertInvalid(good().replace("[1024,1184]", "[1024,400]"), "tỉ lệ");
        assertInvalid(good().replace("#FCC15E", "red"), "màu");
        assertInvalid(good().replace(TILE.toString(), UUID.randomUUID().toString()), "không dùng được");
        assertInvalid(good().replace("\"asset\":\"" + TILE + "\"", "\"moov\":\"khong-co\""), "danh sách");
        StringBuilder many = new StringBuilder("[");
        for (int i = 0; i < 13; i++) {
            many.append(i == 0 ? "" : ",").append("[10,").append(i * 10).append("]");
        }
        assertInvalid(good().replace("[[500,60],[480,300]]", many.append("]").toString()), "chấm");
    }

    @Test
    void ratioComesFromTheRealUploadNotFromTheClient() throws Exception {
        WorldScenes.Assets real = new WorldScenes.Assets() {
            @Override
            public boolean isRoom(UUID id) {
                return false;
            }

            @Override
            public boolean isSticker(UUID id) {
                return false;
            }

            @Override
            public boolean isTile(UUID id) {
                return true;
            }

            @Override
            public int[] tileRatio(UUID id) {
                return new int[] {1024, 1184};
            }
        };
        JsonNode checked = WorldScenes.normalize(scene(good().replace("[1024,1184]", "[1024,1638]")), "pyramid", 12, real).scene();
        assertThat(checked.at("/tile/ratio/1").asInt()).isEqualTo(1184);
    }

    @Test
    void roomsAndTrailDoNotMix() throws Exception {
        assertThatThrownBy(() -> WorldScenes.normalize(JSON.readTree("{\"kind\":\"trail\",\"rooms\":[],\"tile\":" + good() + "}"), "pyramid", 12, ASSETS)).isInstanceOf(WorldScenes.Invalid.class);
        assertThatThrownBy(() -> WorldScenes.normalize(JSON.readTree("{\"kind\":\"x\",\"rooms\":[]}"), "pyramid", 12, ASSETS)).isInstanceOf(WorldScenes.Invalid.class);
        assertThatThrownBy(() -> WorldScenes.normalize(JSON.readTree("{\"tile\":" + good() + "}"), "pyramid", 12, ASSETS)).isInstanceOf(WorldScenes.Invalid.class);
    }

    @Test
    void viewReplacesTheAssetWithUrls() throws Exception {
        JsonNode stored = WorldScenes.normalize(scene(good()), "pyramid", 12, ASSETS).scene();
        JsonNode view = WorldScenes.view(stored, Map.of(TILE, new WorldScenes.AssetUrl("https://s/t.jpg", "https://s/t-sm.jpg")));
        assertThat(view.at("/tile/art/src").asText()).isEqualTo("https://s/t.jpg");
        assertThat(view.at("/tile/ratio/1").asInt()).isEqualTo(1184);
        assertThat(WorldScenes.view(stored, Map.of()).at("/tile/art").isMissingNode()).isTrue();
        assertThat(WorldScenes.assetIds(stored)).containsExactly(TILE);
    }

    @Test
    void seamBlenderMakesTheLastRowContinueIntoTheFirst() {
        BufferedImage src = new BufferedImage(64, 400, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < 400; y++) {
            for (int x = 0; x < 64; x++) {
                src.setRGB(x, y, y < 304 ? 0x204060 : 0xe0a040);
            }
        }
        BufferedImage out = SeamBlender.blend(src);
        assertThat(out.getHeight()).isEqualTo(304);
        // Hàng đầu = hàng 304 của ảnh gốc (màu cuối), hàng cuối = hàng 303 (màu giữa): hai hàng liền nhau trong ảnh gốc nên nối khít.
        assertThat(out.getRGB(0, 0) & 0xffffff).isEqualTo(0xe0a040);
        // Ảnh gốc có hai dải khác màu hẳn nhau: điểm khớp cao. Ảnh phẳng thì thấp.
        assertThat(SeamBlender.score(src)).isGreaterThan(SeamBlender.WARN_ABOVE);
    }

    @Test
    void tileUploadIsFittedBlendedAndRejectedWhenTheShapeIsWrong() throws Exception {
        WorldArtProcessor.TileResult ok = WorldArtProcessor.tile(png(1024, 1280));
        assertThat(ok.width()).isEqualTo(1024);
        assertThat(ok.height()).isEqualTo(1280 - 96);
        assertThat(ok.small()).isNotEmpty();
        WorldArtProcessor.TileResult big = WorldArtProcessor.tile(png(3000, 3600));
        assertThat(big.width()).isEqualTo(2048);
        assertThatThrownBy(() -> WorldArtProcessor.tile(png(1000, 700))).hasMessageContaining("0,9");
        assertThatThrownBy(() -> WorldArtProcessor.tile(png(300, 400))).isInstanceOf(com.moovpark.moovapp.shared.error.ApiException.class);
    }

    @Test
    void horizontalTileUsesTheSameBlendOnTheOtherAxis() throws Exception {
        // Ảnh ngang 1280x1024: dải cắt ở bên phải, ra ảnh rộng 1184, cao 1024; bản ngang và dọc của cùng một file là hai ảnh khác nhau (khoá chống trùng).
        byte[] file = png(1280, 1024);
        WorldArtProcessor.TileResult h = WorldArtProcessor.tile(file, true);
        assertThat(h.width()).isEqualTo(1280 - 96);
        assertThat(h.height()).isEqualTo(1024);
        assertThat(h.small()).isNotEmpty();
        assertThat(h.sha256()).isNotEqualTo(WorldArtProcessor.sha256(file)).isEqualTo(WorldArtProcessor.tileSha(file, true));
        // Ảnh dọc không phải ảnh ngang.
        assertThatThrownBy(() -> WorldArtProcessor.tile(png(1024, 1280), true)).isInstanceOf(com.moovpark.moovapp.shared.error.ApiException.class);
    }

    @Test
    void horizontalTemplateExistsAndViewCarriesTheDirection() throws Exception {
        assertThat(WorldTemplates.trail("pyramid", true)).isNotNull();
        assertThat(WorldTemplates.trail("pyramid", true).at("/tile/dir").asText()).isEqualTo("h");
    }

    private static byte[] png(int w, int h) throws Exception {
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    /** Cùng file ca mẫu với {@code web/e2e/world-trail-scenes.spec.ts}: hai bên phải cho cùng kết quả. */
    @Test
    void sharedCasesAgreeWithTheWebCopy() throws Exception {
        JsonNode file = JSON.readTree(new java.io.File("src/test/resources/world-scene-cases/trail-cases.json"));
        UUID tile = UUID.fromString(file.get("tileAsset").asText());
        WorldScenes.Assets assets = new WorldScenes.Assets() {
            @Override
            public boolean isRoom(UUID id) {
                return false;
            }

            @Override
            public boolean isSticker(UUID id) {
                return false;
            }

            @Override
            public boolean isTile(UUID id) {
                return tile.equals(id);
            }
        };
        for (JsonNode c : file.get("cases")) {
            try {
                WorldScenes.normalize(c.get("scene"), "pyramid", 12, assets);
                assertThat(c.get("valid").asBoolean()).as(c.get("name").asText()).isTrue();
            } catch (WorldScenes.Invalid e) {
                assertThat(c.get("valid").asBoolean()).as(c.get("name").asText() + ": " + e.getMessage()).isFalse();
                assertThat(e.getMessage().toLowerCase()).contains(c.get("error").asText().toLowerCase());
            }
        }
    }

    private static void assertInvalid(String tile, String message) {
        assertThatThrownBy(() -> WorldScenes.normalize(scene(tile), "pyramid", 12, ASSETS)).isInstanceOf(WorldScenes.Invalid.class).satisfies(e -> assertThat(e.getMessage().toLowerCase()).contains(message));
    }
}
