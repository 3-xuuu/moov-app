package com.moovpark.moovapp.content.internal.world;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.content.WorldCollectibles;
import com.moovpark.moovapp.shared.text.FreeTextPolicy;

import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Cảnh của một thế giới riêng (Nhóm 9, W1): kiểm CHẶT và chuẩn hoá JSON, rồi dựng bản xem cho học sinh. Hàm thuần, tất định, không đụng DB (mẫu: {@code AppProjects}). Kết quả là bản dựng
 * LẠI từ các trường đã kiểm (không giữ trường lạ), nên cỡ lưu trữ bị chặn thật.
 *
 * <p>Cảnh là {@code {rooms: [...]}}, mỗi phòng có {@code id}, {@code name} (tuỳ chọn), {@code art} (ảnh nền), {@code sky} (3 màu {@code #rrggbb}, nền chuyển màu khi ảnh chưa tải), {@code objects}
 * (đồ vật), {@code slots} (chỗ đặt bài học, từ dưới lên) và {@code chest} (rương cuối chặng). Toạ độ là điểm ảnh của khung {@value #ROOM_W}×{@value #ROOM_H}.</p>
 *
 * <p>Ảnh KHÔNG BAO GIỜ là URL tự do hay CSS: chỉ {@code {moov: "castle/gate"}} (danh sách cho phép lấy từ các file mẫu, {@link WorldTemplates}) hoặc {@code {asset: <uuid>}} (ảnh của chính
 * trung tâm; người gọi đưa {@link Assets} để kiểm quyền sở hữu và loại ảnh). Đồ sưu tầm ({@code collectible}) chỉ lấy từ danh mục của thế giới gốc ({@link WorldCollectibles}): mỗi món tối đa
 * một lần trong cả cảnh, mỗi phòng tối đa một món.</p>
 *
 * <p>Web (W4) sẽ có bản sao luật ở {@code web/src/shared/worldScene.ts}; hai bên chạy chung bộ ca mẫu {@code world-scene-cases/cases.json}. Đổi luật ở một bên thì đổi cả hai VÀ thêm ca mẫu.</p>
 */
public final class WorldScenes {

    public static final int ROOM_W = 360;
    public static final int ROOM_H = 540;
    /** Trần cứng của số phòng (setting {@code world.max_rooms} chỉ hạ được, không nâng quá). Cùng số với {@code SettingValidator}. */
    public static final int MAX_ROOMS = 12;
    // Hằng của SCHEMA như MAX_ROOMS (và như giới hạn của AppProjects), không phải quota theo trung tâm: 6 chỗ đặt bài là sức chứa của một phòng ở bản đồ (`SLOTS_PER_ROOM` của web, `placeLessons`),
    // 12 đồ vật và khoảng rộng đồ vật giữ cảnh dưới 64 KB và chạm được trên màn hình nhỏ. Đổi thì đổi cả bản sao ở web và thêm ca mẫu. Quota theo trung tâm (số thế giới, số phòng, ảnh) là setting `world.*`.
    public static final int MAX_SLOTS = 6;
    public static final int MAX_OBJECTS = 12;
    public static final int MAX_NAME = 40;
    /** Bản đồ đường mòn: số chấm bài trên một ảnh, và khoảng tỉ lệ cao/rộng của ảnh (nhân 100). */
    public static final int MAX_PINS = 12;
    public static final int MIN_TILE_ASPECT = 80;
    public static final int MAX_TILE_ASPECT = 160;
    /** Cùng số với {@code ck_center_worlds_size} (V87). */
    public static final int MAX_BYTES = 65_536;
    static final int MIN_OBJECT_WIDTH = 16;
    static final int MAX_OBJECT_WIDTH = 128;

    public static final Set<String> MOTIONS = Set.of("float", "sway", "blink", "hop", "none");

    /** Lỗi nội dung cảnh (câu tiếng Việt cho người dùng). */
    public static final class Invalid extends Exception {
        public Invalid(String message) {
            super(message);
        }
    }

    /** Ảnh của trung tâm: có phải ảnh PHÒNG (hay ĐỒ VẬT) của chính trung tâm này không. Cài đặt ở service (đọc {@code center_world_assets} theo trung tâm lấy từ host). */
    public interface Assets {
        boolean isRoom(UUID id);

        boolean isSticker(UUID id);

        /** Ảnh tile (bản đồ đường mòn) của chính trung tâm. */
        default boolean isTile(UUID id) {
            return false;
        }

        /** Cỡ thật {@code [rộng, cao]} của ảnh tile đã xử lý, hoặc null nếu không biết. Cảnh lấy tỉ lệ từ đây, không tin số client gửi (sai thì ảnh bị méo, chấm lệch khỏi đường). */
        default int[] tileRatio(UUID id) {
            return null;
        }
    }

    /** Cảnh đã chuẩn hoá và các id ảnh trung tâm nó dùng. */
    public record Checked(ObjectNode scene, Set<UUID> assetIds) {
    }

    /** Địa chỉ của một ảnh đã tải lên (công khai, không hết hạn); {@code urlSm} chỉ có ở ảnh phòng. */
    public record AssetUrl(String url, String urlSm) {
    }

    private static final JsonNodeFactory F = JsonNodeFactory.instance;
    private static final Pattern ROOM_ID = Pattern.compile("[a-z0-9][a-z0-9-]{0,29}");
    private static final Pattern OBJECT_ID = Pattern.compile("[a-z0-9][a-z0-9-]{0,19}");
    private static final Pattern COLOR = Pattern.compile("#[0-9a-fA-F]{6}");
    private static final Pattern UUID_PATTERN = Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");

    private WorldScenes() {
    }

    /**
     * Kiểm và chuẩn hoá cảnh nháp.
     *
     * @param raw       JSON người dùng gửi
     * @param baseWorld thế giới mẫu gốc (danh mục đồ sưu tầm lấy theo nó)
     * @param maxRooms  trần số phòng của trung tâm (setting {@code world.max_rooms}; kẹp về {@link #MAX_ROOMS})
     * @param assets    kiểm ảnh trung tâm
     */
    public static Checked normalize(JsonNode raw, String baseWorld, int maxRooms, Assets assets) throws Invalid {
        if (raw == null || !raw.isObject()) {
            throw new Invalid("Cảnh phải là một đối tượng.");
        }
        rejectUnknown(raw, Set.of("rooms", "kind", "tile"), "Cảnh");
        JsonNode kind = raw.get("kind");
        if (kind != null && !kind.isNull() && "trail".equals(kind.asText())) {
            if (raw.has("rooms")) {
                throw new Invalid("Cảnh đường mòn không có phòng.");
            }
            return trail(raw.get("tile"), assets);
        }
        if (kind != null && !kind.isNull() && !"rooms".equals(kind.asText())) {
            throw new Invalid("Kiểu cảnh không có.");
        }
        if (raw.has("tile")) {
            throw new Invalid("Cảnh phòng không có ảnh đường mòn.");
        }
        List<String> catalog = WorldCollectibles.items(baseWorld);
        if (catalog == null) {
            throw new Invalid("Thế giới gốc không hợp lệ.");
        }
        JsonNode rooms = raw.get("rooms");
        int limit = Math.min(Math.max(maxRooms, 1), MAX_ROOMS);
        if (rooms == null || !rooms.isArray() || rooms.isEmpty() || rooms.size() > limit) {
            throw new Invalid("Thế giới cần từ 1 đến " + limit + " phòng.");
        }
        ObjectNode scene = F.objectNode();
        ArrayNode outRooms = scene.putArray("rooms");
        Set<String> roomIds = new HashSet<>();
        Set<String> collectibles = new HashSet<>();
        Set<UUID> assetIds = new LinkedHashSet<>();
        int index = 0;
        for (JsonNode room : rooms) {
            index++;
            String where = "Phòng " + index;
            if (!room.isObject()) {
                throw new Invalid(where + " không hợp lệ.");
            }
            rejectUnknown(room, Set.of("id", "name", "art", "sky", "objects", "slots", "chest"), where);
            ObjectNode out = outRooms.addObject();
            String id = text(room, "id", where);
            if (!ROOM_ID.matcher(id).matches() || !roomIds.add(id)) {
                throw new Invalid(where + ": mã phòng sai dạng hoặc bị trùng.");
            }
            out.put("id", id);
            JsonNode name = room.get("name");
            if (name != null && !name.isNull()) {
                if (!name.isTextual()) {
                    throw new Invalid(where + ": tên phòng phải là chữ.");
                }
                String accepted = FreeTextPolicy.accept(name.asText(), 1, MAX_NAME);
                if (accepted == null) {
                    throw new Invalid(where + ": tên phòng không hợp lệ (1 đến " + MAX_NAME + " ký tự, không có liên kết hay số điện thoại).");
                }
                out.put("name", accepted);
            }
            out.set("art", art(room.get("art"), where + ": ảnh nền", WorldTemplates.roomArt(), true, assets, assetIds));
            out.set("sky", sky(room.get("sky"), where));
            ArrayNode outObjects = out.putArray("objects");
            JsonNode objects = room.get("objects");
            if (objects == null || !objects.isArray()) {
                throw new Invalid(where + ": thiếu danh sách đồ vật.");
            }
            if (objects.size() > MAX_OBJECTS) {
                throw new Invalid(where + ": tối đa " + MAX_OBJECTS + " đồ vật.");
            }
            Set<String> objectIds = new HashSet<>();
            boolean hasCollectible = false;
            for (JsonNode object : objects) {
                ObjectNode o = object(object, where, catalog, assets, assetIds);
                if (!objectIds.add(o.get("id").asText())) {
                    throw new Invalid(where + ": hai đồ vật trùng mã.");
                }
                if (o.has("collectible")) {
                    if (hasCollectible) {
                        throw new Invalid(where + ": mỗi phòng chỉ giấu tối đa một món sưu tầm.");
                    }
                    hasCollectible = true;
                    if (!collectibles.add(o.get("collectible").asText())) {
                        throw new Invalid(where + ": món sưu tầm đã dùng ở phòng khác.");
                    }
                }
                outObjects.add(o);
            }
            JsonNode slots = room.get("slots");
            if (slots == null || !slots.isArray()) {
                throw new Invalid(where + ": thiếu danh sách chỗ đặt bài học.");
            }
            if (slots.isEmpty() || slots.size() > MAX_SLOTS) {
                throw new Invalid(where + ": cần từ 1 đến " + MAX_SLOTS + " chỗ đặt bài học.");
            }
            ArrayNode outSlots = out.putArray("slots");
            for (JsonNode slot : slots) {
                outSlots.add(point(slot, where + ": chỗ đặt bài học"));
            }
            out.set("chest", point(room.get("chest"), where + ": rương"));
        }
        if (storedSize(scene) > MAX_BYTES) {
            throw new Invalid("Cảnh quá lớn (tối đa " + MAX_BYTES / 1024 + " KB).");
        }
        return new Checked(scene, assetIds);
    }

    /**
     * Cỡ của cảnh khi đã nằm trong jsonb: Postgres in thêm một khoảng trắng sau mỗi {@code :} và {@code ,}, nên cỡ gọn của Jackson nhỏ hơn thứ {@code ck_center_worlds_size} đo. Cộng số ký tự
     * {@code :} và {@code ,} (đếm cả trong chuỗi: ước lượng dư, không bao giờ thiếu) để chốt ở đây luôn chặt hơn chốt của DB.
     */
    static int storedSize(JsonNode scene) {
        String compact = scene.toString();
        int extra = 0;
        for (int i = 0; i < compact.length(); i++) {
            char c = compact.charAt(i);
            if (c == ':' || c == ',') {
                extra++;
            }
        }
        return compact.getBytes(java.nio.charset.StandardCharsets.UTF_8).length + extra;
    }

    /**
     * Bản học sinh xem: ảnh đã đổi ra đường dẫn ({@code art: {src, srcSm}}, đồ vật có {@code src}), khớp {@code RoomSpec} của web. Ảnh trung tâm đã mất khỏi {@code urls} thì phòng không có
     * ảnh (chỉ còn nền màu) và đồ vật đó bị bỏ, không lỗi.
     */
    public static ObjectNode view(JsonNode scene, Map<UUID, AssetUrl> urls) {
        ObjectNode out = F.objectNode();
        if (scene.hasNonNull("tile")) {
            return trailView(scene.get("tile"), urls);
        }
        ArrayNode rooms = out.putArray("rooms");
        for (JsonNode room : scene.path("rooms")) {
            ObjectNode r = rooms.addObject();
            r.put("id", room.path("id").asText());
            if (room.hasNonNull("name")) {
                r.put("name", room.get("name").asText());
            }
            ObjectNode art = roomArtUrl(room.path("art"), urls);
            if (art != null) {
                r.set("art", art);
            }
            r.set("sky", room.path("sky").deepCopy());
            ArrayNode objects = r.putArray("objects");
            for (JsonNode object : room.path("objects")) {
                String src = objectUrl(object.path("art"), urls);
                if (src == null) {
                    continue;
                }
                ObjectNode o = objects.addObject();
                o.put("id", object.path("id").asText());
                o.put("src", src);
                o.put("x", object.path("x").asInt());
                o.put("y", object.path("y").asInt());
                o.put("w", object.path("w").asInt());
                o.put("motion", object.path("motion").asText());
                if (object.hasNonNull("collectible")) {
                    o.put("collectible", object.get("collectible").asText());
                }
            }
            r.set("slots", room.path("slots").deepCopy());
            r.set("chest", room.path("chest").deepCopy());
        }
        return out;
    }

    /** Id ảnh trung tâm mà một cảnh (đã chuẩn hoá) nhắc tới. */
    public static Set<UUID> assetIds(JsonNode scene) {
        Set<UUID> out = new LinkedHashSet<>();
        addAsset(scene.path("tile").path("art"), out);
        for (JsonNode room : scene.path("rooms")) {
            addAsset(room.path("art"), out);
            for (JsonNode object : room.path("objects")) {
                addAsset(object.path("art"), out);
            }
        }
        return out;
    }

    private static void addAsset(JsonNode art, Set<UUID> out) {
        if (art.hasNonNull("asset")) {
            out.add(UUID.fromString(art.get("asset").asText()));
        }
    }

    private static ObjectNode roomArtUrl(JsonNode art, Map<UUID, AssetUrl> urls) {
        ObjectNode out = F.objectNode();
        if (art.hasNonNull("moov")) {
            out.put("src", "/site/rooms/" + art.get("moov").asText() + ".webp");
            out.put("srcSm", "/site/rooms/" + art.get("moov").asText() + "-sm.webp");
            return out;
        }
        AssetUrl url = art.hasNonNull("asset") ? urls.get(UUID.fromString(art.get("asset").asText())) : null;
        if (url == null || url.urlSm() == null) {
            return null;
        }
        out.put("src", url.url());
        out.put("srcSm", url.urlSm());
        return out;
    }

    private static String objectUrl(JsonNode art, Map<UUID, AssetUrl> urls) {
        if (art.hasNonNull("moov")) {
            return "/site/" + art.get("moov").asText() + ".webp";
        }
        AssetUrl url = art.hasNonNull("asset") ? urls.get(UUID.fromString(art.get("asset").asText())) : null;
        return url == null ? null : url.url();
    }

    /**
     * Cảnh đường mòn: {@code {kind: "trail", tile: {art, ratio: [w, h], sky, pins: [[x, y]...]}}}. Chấm bài theo THỨ TỰ (chấm n là bài n; hết chấm thì ảnh lặp lại), toạ độ là phần mười phần trăm của ảnh
     * (0 đến 1000, nên một chữ số lẻ sau khi chia 10). {@code ratio} chỉ để dựng khung đúng tỉ lệ trước khi ảnh tải xong; tỉ lệ cao/rộng phải trong khoảng cho phép.
     */
    private static Checked trail(JsonNode tile, Assets assets) throws Invalid {
        if (tile == null || !tile.isObject()) {
            throw new Invalid("Cảnh đường mòn thiếu ảnh nền.");
        }
        rejectUnknown(tile, Set.of("art", "ratio", "sky", "pins", "dir"), "Ảnh đường mòn");
        boolean horizontal = horizontal(tile);
        Set<UUID> assetIds = new LinkedHashSet<>();
        ObjectNode scene = F.objectNode();
        scene.put("kind", "trail");
        ObjectNode out = scene.putObject("tile");
        if (horizontal) {
            out.put("dir", "h");
        }
        out.set("art", trailArt(tile.get("art"), assets, assetIds));
        if (out.path("art").has("moov") && out.path("art").get("moov").asText().endsWith("-h") != horizontal) {
            throw new Invalid("Ảnh nền Moov không hợp hướng đi của bản đồ.");
        }
        JsonNode ratio = tile.get("ratio");
        if (ratio == null || !ratio.isArray() || ratio.size() != 2 || !ratio.get(0).isIntegralNumber() || !ratio.get(1).isIntegralNumber()
                || !ratio.get(0).canConvertToInt() || !ratio.get(1).canConvertToInt()) {
            throw new Invalid("Tỉ lệ ảnh phải là cặp số nguyên.");
        }
        int w = ratio.get(0).asInt();
        int h = ratio.get(1).asInt();
        // Hướng ngang: ảnh xoay 90 độ, nên "dài" là chiều rộng (dài bằng 0,8 đến 1,6 lần cao).
        int along = horizontal ? w : h;
        int across = horizontal ? h : w;
        if (w < 1 || w > (horizontal ? 8192 : 4096) || h < 1 || h > 8192 || along * 100 < across * MIN_TILE_ASPECT || along * 100 > across * MAX_TILE_ASPECT) {
            throw new Invalid(horizontal ? "Tỉ lệ ảnh nằm ngoài khoảng cho phép (rộng bằng 0,8 đến 1,6 lần cao)." : "Tỉ lệ ảnh nằm ngoài khoảng cho phép (cao bằng 0,8 đến 1,6 lần rộng).");
        }
        if (art(out).hasNonNull("asset")) {
            int[] real = assets.tileRatio(UUID.fromString(art(out).get("asset").asText()));
            if (real != null) {
                w = real[0];
                h = real[1];
                // Tỉ lệ thật của ảnh phải hợp hướng đang chọn (ảnh dọc không dùng cho bản đồ ngang và ngược lại).
                int realAlong = horizontal ? w : h;
                int realAcross = horizontal ? h : w;
                if (realAlong * 100 < realAcross * MIN_TILE_ASPECT || realAlong * 100 > realAcross * MAX_TILE_ASPECT) {
                    throw new Invalid("Ảnh nền không hợp hướng đi của bản đồ.");
                }
            }
        }
        if (art(out).hasNonNull("moov")) {
            // Ảnh Moov: tỉ lệ là của mẫu, không tin số client gửi (sai thì ảnh bị méo, chấm lệch khỏi đường).
            int[] real = WorldTemplates.trailRatio(art(out).get("moov").asText());
            if (real != null) {
                w = real[0];
                h = real[1];
            }
        }
        out.set("ratio", F.arrayNode().add(w).add(h));
        JsonNode sky = tile.get("sky");
        if (sky == null || !sky.isTextual() || !COLOR.matcher(sky.asText()).matches()) {
            throw new Invalid("Màu nền phải dạng #rrggbb.");
        }
        out.put("sky", sky.asText().toLowerCase(java.util.Locale.ROOT));
        JsonNode pins = tile.get("pins");
        if (pins == null || !pins.isArray() || pins.isEmpty() || pins.size() > MAX_PINS) {
            throw new Invalid("Cần từ 1 đến " + MAX_PINS + " chấm bài trên ảnh.");
        }
        ArrayNode outPins = out.putArray("pins");
        for (JsonNode pin : pins) {
            if (!pin.isArray() || pin.size() != 2 || !pin.get(0).isIntegralNumber() || !pin.get(1).isIntegralNumber()
                    || !pin.get(0).canConvertToInt() || !pin.get(1).canConvertToInt()) {
                throw new Invalid("Chấm bài phải là cặp số nguyên.");
            }
            int x = pin.get(0).asInt();
            int y = pin.get(1).asInt();
            if (x < 0 || x > 1000 || y < 0 || y > 1000) {
                throw new Invalid("Chấm bài nằm ngoài ảnh.");
            }
            outPins.add(F.arrayNode().add(x).add(y));
        }
        if (storedSize(scene) > MAX_BYTES) {
            throw new Invalid("Cảnh quá lớn (tối đa " + MAX_BYTES / 1024 + " KB).");
        }
        return new Checked(scene, assetIds);
    }

    /** {@code dir}: vắng hay {@code "v"} là đi dọc (mặc định), {@code "h"} là đi ngang (từ trái sang phải). */
    private static boolean horizontal(JsonNode tile) throws Invalid {
        JsonNode dir = tile.get("dir");
        if (dir == null || dir.isNull()) {
            return false;
        }
        if (!dir.isTextual() || !("h".equals(dir.asText()) || "v".equals(dir.asText()))) {
            throw new Invalid("Hướng đi phải là \"v\" (dọc) hoặc \"h\" (ngang).");
        }
        return "h".equals(dir.asText());
    }

    private static JsonNode art(ObjectNode tile) {
        return tile.path("art");
    }

    private static ObjectNode trailArt(JsonNode raw, Assets assets, Set<UUID> assetIds) throws Invalid {
        if (raw == null || !raw.isObject() || raw.size() != 1) {
            throw new Invalid("Ảnh nền không hợp lệ.");
        }
        ObjectNode out = F.objectNode();
        if (raw.has("moov")) {
            JsonNode value = raw.get("moov");
            if (!value.isTextual() || !WorldTemplates.trailArt().contains(value.asText())) {
                throw new Invalid("Ảnh nền Moov không có trong danh sách.");
            }
            return out.put("moov", value.asText());
        }
        JsonNode value = raw.get("asset");
        if (value == null || !value.isTextual() || !UUID_PATTERN.matcher(value.asText()).matches()) {
            throw new Invalid("Ảnh nền không hợp lệ.");
        }
        UUID id = UUID.fromString(value.asText());
        if (!assets.isTile(id)) {
            throw new Invalid("Ảnh nền không dùng được (chưa tải lên hoặc sai loại).");
        }
        assetIds.add(id);
        return out.put("asset", id.toString());
    }

    private static ObjectNode trailView(JsonNode tile, Map<UUID, AssetUrl> urls) {
        ObjectNode out = F.objectNode();
        out.put("kind", "trail");
        ObjectNode t = out.putObject("tile");
        JsonNode art = tile.path("art");
        if (art.hasNonNull("moov")) {
            t.putObject("art").put("src", "/site/trail/" + art.get("moov").asText() + ".webp").put("srcSm", "/site/trail/" + art.get("moov").asText() + "-sm.webp");
        } else {
            AssetUrl url = art.hasNonNull("asset") ? urls.get(UUID.fromString(art.get("asset").asText())) : null;
            if (url != null && url.urlSm() != null) {
                t.putObject("art").put("src", url.url()).put("srcSm", url.urlSm());
            }
        }
        t.put("dir", "h".equals(tile.path("dir").asText()) ? "h" : "v");
        t.set("ratio", tile.path("ratio").deepCopy());
        t.set("sky", tile.path("sky").deepCopy());
        t.set("pins", tile.path("pins").deepCopy());
        return out;
    }

    private static ObjectNode object(JsonNode raw, String where, List<String> catalog, Assets assets, Set<UUID> assetIds) throws Invalid {
        if (!raw.isObject()) {
            throw new Invalid(where + ": đồ vật không hợp lệ.");
        }
        rejectUnknown(raw, Set.of("id", "art", "x", "y", "w", "motion", "collectible"), where + ": đồ vật");
        ObjectNode out = F.objectNode();
        String id = text(raw, "id", where + ": đồ vật");
        if (!OBJECT_ID.matcher(id).matches()) {
            throw new Invalid(where + ": mã đồ vật sai dạng.");
        }
        out.put("id", id);
        out.set("art", art(raw.get("art"), where + ": ảnh đồ vật", WorldTemplates.objectArt(), false, assets, assetIds));
        out.put("x", integer(raw, "x", 0, ROOM_W, where + ": đồ vật"));
        out.put("y", integer(raw, "y", 0, ROOM_H, where + ": đồ vật"));
        out.put("w", integer(raw, "w", MIN_OBJECT_WIDTH, MAX_OBJECT_WIDTH, where + ": đồ vật"));
        String motion = text(raw, "motion", where + ": đồ vật");
        if (!MOTIONS.contains(motion)) {
            throw new Invalid(where + ": kiểu chuyển động không có.");
        }
        out.put("motion", motion);
        JsonNode collectible = raw.get("collectible");
        if (collectible != null && !collectible.isNull()) {
            if (!collectible.isTextual() || !catalog.contains(collectible.asText())) {
                throw new Invalid(where + ": món sưu tầm không thuộc thế giới gốc.");
            }
            out.put("collectible", collectible.asText());
        }
        return out;
    }

    private static ObjectNode art(JsonNode raw, String what, Set<String> moovAllowed, boolean room, Assets assets, Set<UUID> assetIds) throws Invalid {
        if (raw == null || !raw.isObject() || raw.size() != 1) {
            throw new Invalid(what + " không hợp lệ.");
        }
        ObjectNode out = F.objectNode();
        if (raw.has("moov")) {
            JsonNode value = raw.get("moov");
            if (!value.isTextual() || !moovAllowed.contains(value.asText())) {
                throw new Invalid(what + ": ảnh Moov không có trong danh sách.");
            }
            out.put("moov", value.asText());
            return out;
        }
        JsonNode value = raw.get("asset");
        if (value == null || !value.isTextual() || !UUID_PATTERN.matcher(value.asText()).matches()) {
            throw new Invalid(what + " không hợp lệ.");
        }
        UUID id = UUID.fromString(value.asText());
        // Cùng một lỗi cho "không có", "của trung tâm khác" và "sai loại": không dò được ảnh của trung tâm khác.
        if (!(room ? assets.isRoom(id) : assets.isSticker(id))) {
            throw new Invalid(what + ": ảnh không dùng được (chưa tải lên hoặc sai loại).");
        }
        assetIds.add(id);
        out.put("asset", id.toString());
        return out;
    }

    private static ArrayNode sky(JsonNode raw, String where) throws Invalid {
        if (raw == null || !raw.isArray() || raw.size() != 3) {
            throw new Invalid(where + ": nền cần đúng 3 màu.");
        }
        ArrayNode out = F.arrayNode();
        for (JsonNode color : raw) {
            if (!color.isTextual() || !COLOR.matcher(color.asText()).matches()) {
                throw new Invalid(where + ": màu nền phải dạng #rrggbb.");
            }
            out.add(color.asText().toLowerCase(java.util.Locale.ROOT));
        }
        return out;
    }

    private static ArrayNode point(JsonNode raw, String what) throws Invalid {
        if (raw == null || !raw.isArray() || raw.size() != 2 || !raw.get(0).isIntegralNumber() || !raw.get(1).isIntegralNumber()
                || !raw.get(0).canConvertToInt() || !raw.get(1).canConvertToInt()) {
            throw new Invalid(what + " phải là cặp số nguyên.");
        }
        int x = raw.get(0).asInt();
        int y = raw.get(1).asInt();
        if (x < 0 || x > ROOM_W || y < 0 || y > ROOM_H) {
            throw new Invalid(what + " nằm ngoài khung phòng.");
        }
        return F.arrayNode().add(x).add(y);
    }

    private static int integer(JsonNode raw, String field, int min, int max, String what) throws Invalid {
        JsonNode value = raw.get(field);
        if (value == null || !value.isIntegralNumber() || !value.canConvertToInt() || value.asInt() < min || value.asInt() > max) {
            throw new Invalid(what + ": " + field + " phải là số nguyên từ " + min + " đến " + max + ".");
        }
        return value.asInt();
    }

    private static String text(JsonNode raw, String field, String what) throws Invalid {
        JsonNode value = raw.get(field);
        if (value == null || !value.isTextual()) {
            throw new Invalid(what + ": thiếu " + field + ".");
        }
        return value.asText();
    }

    private static void rejectUnknown(JsonNode raw, Set<String> allowed, String what) throws Invalid {
        Iterator<String> names = raw.fieldNames();
        while (names.hasNext()) {
            if (!allowed.contains(names.next())) {
                throw new Invalid(what + " có trường lạ.");
            }
        }
    }
}
