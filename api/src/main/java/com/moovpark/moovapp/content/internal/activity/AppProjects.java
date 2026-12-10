package com.moovpark.moovapp.content.internal.activity;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Dự án Xưởng App (B28): kiểm CHẶT và chuẩn hoá JSON của một dự án, và chấm rubric. Dự án gồm {@code design} ({@code {screens: [...], components: [...]}}: {@code screens} là tên các màn hình ({@code Screen1} luôn có, tối đa {@value #MAX_SCREENS}; thiếu thì coi là một màn {@code Screen1}), {@code components} là danh sách phẳng, thứ tự là thứ tự hiện, mỗi thành phần có {@code screen}, thiếu thì là {@code Screen1}; tên thành phần là duy nhất trên cả dự án, kể cả so với tên màn hình)
 * và {@code blocks} (danh sách khối cấp cao: {@code declare} biến toàn cục và {@code event} trình xử lý sự kiện, mỗi cái có cây lệnh). Mọi thứ nằm trong danh sách cho phép: loại
 * thành phần, thuộc tính (kiểu và khoảng giá trị), sự kiện, phương thức, loại khối. KHÔNG có khối gọi mạng hay chạy mã (bộ chạy ở web không dùng {@code eval}). Kết quả là bản dựng LẠI
 * từ các trường đã kiểm (không giữ trường lạ), nên cỡ lưu trữ bị chặn thật. Hàm thuần, tất định, không đụng DB: dùng chung cho nội dung bài (dự án mẫu), lúc nộp và lúc tự lưu.
 *
 * <p>Giới hạn: {@link #MAX_BYTES} byte JSON, {@link #MAX_COMPONENTS} thành phần, {@link #MAX_BLOCKS} khối, độ sâu {@link #MAX_DEPTH}. Media (ảnh, âm thanh) chỉ lấy từ danh sách của bài:
 * em không tải file lên.</p>
 */
public final class AppProjects {

    public static final int MAX_BYTES = 200_000;
    public static final int MAX_COMPONENTS = 100;
    /** Số màn hình tối đa (Nhóm 10, A1): {@code Screen1} đến {@code Screen9}, tối đa 5 cái. */
    public static final int MAX_SCREENS = 5;
    public static final int MAX_BLOCKS = 500;
    /** Số thủ tục và số tham số mỗi thủ tục (Nhóm 10, A2). */
    public static final int MAX_PROCS = 10;
    public static final int MAX_PARAMS = 3;
    public static final int MAX_DEPTH = 24;
    static final int MAX_TEXT = 500;

    /** Lỗi nội dung dự án (câu tiếng Việt cho người dùng). */
    public static final class Invalid extends Exception {
        public Invalid(String message) {
            super(message);
        }
    }

    /** Dự án đã chuẩn hoá và các số liệu cho rubric. {@code events} có dạng {@code Button.Click}. */
    public record Checked(ObjectNode design, ArrayNode blocks, int blockCount, Set<String> componentTypes, Set<String> events) {
    }

    private static final JsonNodeFactory F = JsonNodeFactory.instance;
    private static final Pattern ID = Pattern.compile("[A-Za-z][A-Za-z0-9]{0,24}");
    /** Tên màn hình. Thành phần chỉ không được trùng tên một màn hình ĐANG có (dự án cũ có thể đã có thành phần tên {@code Screen2}; web thêm màn mới thì tránh tên đã dùng). */
    private static final Pattern SCREEN_ID = Pattern.compile("Screen[1-9]");
    private static final Pattern VAR = Pattern.compile("[A-Za-z_][A-Za-z0-9_]{0,24}");
    private static final Pattern COLOR = Pattern.compile("#[0-9a-fA-F]{6}");
    private static final Pattern UUID_PATTERN = Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");

    /** Loại thành phần của màn hình. {@code CONTAINERS} chứa được thành phần khác; {@code HIDDEN} không hiện trên màn hình (chỉ ở gốc). */
    public static final Set<String> TYPES = Set.of("Button", "Label", "Image", "TextBox", "HorizontalArrangement", "VerticalArrangement", "Sound", "Timer", "ShakeSensor",
            "Slider", "CheckBox", "Notifier", "TextToSpeech", "TinyDB", "Canvas", "ImageSprite", "Ball",
            "AccelerometerSensor", "OrientationSensor", "Pedometer", "LocationSensor", "BarcodeScanner", "SpeechRecognizer", "Translator");
    static final Set<String> CONTAINERS = Set.of("HorizontalArrangement", "VerticalArrangement");
    /** Nhân vật trên khung vẽ: CHỈ nằm trong một {@code Canvas} (và {@code Canvas} chỉ chứa chúng), toạ độ tính trong khung đó. */
    static final Set<String> SPRITES = Set.of("ImageSprite", "Ball");
    static final int MAX_SPRITES_PER_CANVAS = 20;
    static final Set<String> HIDDEN = Set.of("Sound", "Timer", "ShakeSensor", "Notifier", "TextToSpeech", "TinyDB",
            "AccelerometerSensor", "OrientationSensor", "Pedometer", "LocationSensor", "BarcodeScanner", "SpeechRecognizer", "Translator");
    /**
     * Thành phần cần phụ huynh bật cảm biến (K9a): chạy trên máy em, dữ liệu KHÔNG gửi về server. Web đọc cờ {@code sensorsEnabled} của cài đặt phụ huynh;
     * api chỉ giữ danh sách này làm nguồn sự thật cho test (web có bản sao {@code SENSOR_TYPES} ở {@code model.ts}).
     */
    public static final Set<String> SENSORS = Set.of("AccelerometerSensor", "OrientationSensor", "Pedometer", "LocationSensor", "BarcodeScanner", "SpeechRecognizer");

    private enum Kind {TEXT, HINT, BOOL, INT, COLOR, IMAGE, AUDIO}

    private record Prop(Kind kind, int min, int max, boolean writable) {
    }

    private static Prop text(boolean writable) {
        return new Prop(Kind.TEXT, 0, MAX_TEXT, writable);
    }

    private static final Map<String, Map<String, Prop>> PROPS = Map.ofEntries(
            Map.entry("Button", Map.of("Text", text(true), "Enabled", new Prop(Kind.BOOL, 0, 0, true), "BackgroundColor", new Prop(Kind.COLOR, 0, 0, true))),
            Map.entry("Label", Map.of("Text", text(true), "FontSize", new Prop(Kind.INT, 8, 48, true), "TextColor", new Prop(Kind.COLOR, 0, 0, true))),
            Map.entry("Image", Map.of("Picture", new Prop(Kind.IMAGE, 0, 0, true), "Width", new Prop(Kind.INT, 10, 400, false), "Height", new Prop(Kind.INT, 10, 400, false))),
            Map.entry("TextBox", Map.of("Text", text(true), "Hint", new Prop(Kind.HINT, 0, 100, true))),
            Map.entry("HorizontalArrangement", Map.<String, Prop>of()),
            Map.entry("VerticalArrangement", Map.<String, Prop>of()),
            Map.entry("Sound", Map.of("Source", new Prop(Kind.AUDIO, 0, 0, true))),
            Map.entry("Timer", Map.of("Interval", new Prop(Kind.INT, 100, 60_000, true), "Enabled", new Prop(Kind.BOOL, 0, 0, true))),
            Map.entry("ShakeSensor", Map.of("Enabled", new Prop(Kind.BOOL, 0, 0, true))),
            // Slider: Min và Max đặt lúc thiết kế; khi chạy Value luôn nằm giữa hai đầu (bộ chạy kẹp).
            Map.entry("Slider", Map.of("Min", new Prop(Kind.INT, -1000, 1000, false), "Max", new Prop(Kind.INT, -1000, 1000, false), "Value", new Prop(Kind.INT, -1000, 1000, true))),
            Map.entry("CheckBox", Map.of("Text", text(true), "Checked", new Prop(Kind.BOOL, 0, 0, true))),
            // Thành phần ẩn không có thuộc tính để chỉnh. Notifier.Choice chỉ có khi chạy (đọc trong AfterChoosing), không lưu trong thiết kế.
            Map.entry("Notifier", Map.of("Choice", new Prop(Kind.TEXT, 0, MAX_TEXT, false))),
            Map.entry("TextToSpeech", Map.<String, Prop>of()),
            Map.entry("TinyDB", Map.<String, Prop>of()),
            // Cảm biến (K9a): giá trị chỉ có khi chạy (RUNTIME_ONLY), không lưu trong thiết kế. Máy tính dùng bảng giả lập.
            Map.entry("AccelerometerSensor", Map.of("Enabled", new Prop(Kind.BOOL, 0, 0, true), "XAccel", new Prop(Kind.INT, -100, 100, false),
                    "YAccel", new Prop(Kind.INT, -100, 100, false), "ZAccel", new Prop(Kind.INT, -100, 100, false))),
            Map.entry("OrientationSensor", Map.of("Enabled", new Prop(Kind.BOOL, 0, 0, true), "Azimuth", new Prop(Kind.INT, 0, 360, false),
                    "Pitch", new Prop(Kind.INT, -180, 180, false), "Roll", new Prop(Kind.INT, -180, 180, false))),
            Map.entry("Pedometer", Map.of("SimpleSteps", new Prop(Kind.INT, 0, 1_000_000, false))),
            Map.entry("LocationSensor", Map.of("Enabled", new Prop(Kind.BOOL, 0, 0, true), "Latitude", new Prop(Kind.INT, -90, 90, false),
                    "Longitude", new Prop(Kind.INT, -180, 180, false))),
            Map.entry("BarcodeScanner", Map.of("Result", new Prop(Kind.TEXT, 0, MAX_TEXT, false))),
            Map.entry("SpeechRecognizer", Map.of("Result", new Prop(Kind.TEXT, 0, MAX_TEXT, false))),
            // Translator (K9): dịch qua api (proxy AI), kết quả chỉ có khi chạy. KHÔNG nằm trong SENSORS: không chạm cảm biến nào; công tắc là "phụ huynh cho dùng AI", api kiểm mỗi lượt.
            Map.entry("Translator", Map.of("Result", new Prop(Kind.TEXT, 0, MAX_TEXT, false))),
            // Canvas (A4): kích thước đặt lúc thiết kế (vừa khung điện thoại); toạ độ chạm chỉ có khi chạy.
            Map.entry("Canvas", Map.of("Width", new Prop(Kind.INT, 100, 300, false), "Height", new Prop(Kind.INT, 100, 400, false), "BackgroundColor", new Prop(Kind.COLOR, 0, 0, true),
                    "PaintColor", new Prop(Kind.COLOR, 0, 0, true), "LineWidth", new Prop(Kind.INT, 1, 20, true), "TouchedX", new Prop(Kind.INT, -1000, 1000, false),
                    "TouchedY", new Prop(Kind.INT, -1000, 1000, false))),
            Map.entry("ImageSprite", spriteProps(Map.of("Picture", new Prop(Kind.IMAGE, 0, 0, true), "Width", new Prop(Kind.INT, 10, 200, false), "Height", new Prop(Kind.INT, 10, 200, false)))),
            Map.entry("Ball", spriteProps(Map.of("PaintColor", new Prop(Kind.COLOR, 0, 0, true), "Radius", new Prop(Kind.INT, 2, 60, false)))));

    /** Thuộc tính chung của nhân vật (vị trí tính từ góc trên trái trong khung, tốc độ điểm ảnh mỗi giây, hướng độ: 0 sang phải, 90 lên), cộng phần riêng của từng loại. */
    private static Map<String, Prop> spriteProps(Map<String, Prop> own) {
        Map<String, Prop> all = new HashMap<>(own);
        all.put("X", new Prop(Kind.INT, 0, 300, true));
        all.put("Y", new Prop(Kind.INT, 0, 400, true));
        all.put("Speed", new Prop(Kind.INT, 0, 400, true));
        all.put("Heading", new Prop(Kind.INT, 0, 359, true));
        all.put("Visible", new Prop(Kind.BOOL, 0, 0, true));
        all.put("Enabled", new Prop(Kind.BOOL, 0, 0, true));
        // Chỉ có khi chạy: nơi kéo, cạnh vừa chạm và nhân vật vừa va (đọc trong trình xử lý sự kiện).
        all.put("DragX", new Prop(Kind.INT, -1000, 1000, false));
        all.put("DragY", new Prop(Kind.INT, -1000, 1000, false));
        all.put("Edge", new Prop(Kind.TEXT, 0, 10, false));
        all.put("Other", new Prop(Kind.TEXT, 0, 25, false));
        return Map.copyOf(all);
    }

    /** Thuộc tính chỉ có khi chạy (khối đọc được): không được lưu trong thiết kế, nếu không chữ trong đó lọt qua phép quét liên hệ (`AppTexts` chỉ quét `Text`, `Hint`). */
    private static final Set<String> RUNTIME_ONLY = Set.of("Notifier.Choice", "Canvas.TouchedX", "Canvas.TouchedY", "ImageSprite.DragX", "ImageSprite.DragY", "ImageSprite.Edge", "ImageSprite.Other",
            "Ball.DragX", "Ball.DragY", "Ball.Edge", "Ball.Other",
            "AccelerometerSensor.XAccel", "AccelerometerSensor.YAccel", "AccelerometerSensor.ZAccel", "OrientationSensor.Azimuth", "OrientationSensor.Pitch", "OrientationSensor.Roll",
            "Pedometer.SimpleSteps", "LocationSensor.Latitude", "LocationSensor.Longitude", "BarcodeScanner.Result", "SpeechRecognizer.Result", "Translator.Result");

    /** Sự kiện của từng loại thành phần ({@code Screen} là màn hình {@code Screen1}). */
    static final Map<String, Set<String>> EVENTS = Map.ofEntries(Map.entry("Button", Set.of("Click")), Map.entry("Timer", Set.of("Tick")), Map.entry("ShakeSensor", Set.of("Shaking")),
            Map.entry("Screen", Set.of("Initialize")), Map.entry("TextBox", Set.of("TextChanged")), Map.entry("Slider", Set.of("ValueChanged")), Map.entry("CheckBox", Set.of("Changed")),
            Map.entry("Notifier", Set.of("AfterChoosing")), Map.entry("AccelerometerSensor", Set.of("AccelerationChanged")),
            Map.entry("OrientationSensor", Set.of("OrientationChanged")), Map.entry("LocationSensor", Set.of("LocationChanged")), Map.entry("BarcodeScanner", Set.of("AfterScan")),
            Map.entry("SpeechRecognizer", Set.of("AfterGettingText")), Map.entry("Translator", Set.of("AfterTranslate")), Map.entry("Canvas", Set.of("Touched", "Dragged")),
            Map.entry("ImageSprite", Set.of("Touched", "Dragged", "CollidedWith", "EdgeReached")), Map.entry("Ball", Set.of("Touched", "Dragged", "CollidedWith", "EdgeReached")));
    /** Phương thức của từng loại thành phần, kèm SỐ ĐỐI SỐ (đúng số này, không hơn không kém). */
    static final Map<String, Map<String, Integer>> METHODS = Map.ofEntries(Map.entry("Sound", Map.of("Play", 0, "Stop", 0)),
            Map.entry("Notifier", Map.of("ShowAlert", 1, "ShowChooseDialog", 3)), Map.entry("TextToSpeech", Map.of("Speak", 1, "Stop", 0)),
            // TinyDB: lưu khoá-giá trị ở máy em (localStorage). Đọc bằng khối giá trị `db_get`, không phải phương thức.
            Map.entry("TinyDB", Map.of("StoreValue", 2, "ClearTag", 1, "ClearAll", 0)),
            // Cảm biến (K9a): Pedometer đếm bước từ cảm biến chuyển động; DoScan mở máy quét; GetText nghe một câu.
            Map.entry("Pedometer", Map.of("Start", 0, "Stop", 0, "Reset", 0)), Map.entry("BarcodeScanner", Map.of("DoScan", 0)), Map.entry("SpeechRecognizer", Map.of("GetText", 0)),
            // Translator (K9): Translate(chữ, ngôn ngữ đích) gọi proxy dịch; kết quả về ở Result rồi AfterTranslate.
            Map.entry("Translator", Map.of("Translate", 2)),
            // Canvas vẽ lên khung; nhân vật dời tới (x, y) hay bật lại khi chạm cạnh (tên cạnh: left, right, top, bottom).
            Map.entry("Canvas", Map.of("Clear", 0, "DrawPoint", 2, "DrawLine", 4, "DrawCircle", 3)), Map.entry("ImageSprite", Map.of("MoveTo", 2, "Bounce", 1)), Map.entry("Ball", Map.of("MoveTo", 2, "Bounce", 1)));
    static final String SCREEN = "Screen1";

    private static final Set<String> MATH = Set.of("+", "-", "*", "/", "%");
    private static final Set<String> COMPARE = Set.of("==", "!=", "<", "<=", ">", ">=");
    private static final Set<String> LOGIC = Set.of("and", "or");

    private AppProjects() {
    }

    /**
     * Kiểm và chuẩn hoá một dự án.
     *
     * @param imageIds id media ảnh của bài; @param audioIds id media âm thanh của bài (chuỗi UUID chữ thường)
     * @throws Invalid dự án sai luật
     */
    public static Checked check(JsonNode design, JsonNode blocks, Set<String> imageIds, Set<String> audioIds) throws Invalid {
        if (design == null || !design.isObject() || blocks == null || !blocks.isArray()) {
            throw new Invalid("dự án cần design (đối tượng) và blocks (danh sách)");
        }
        if (design.toString().length() + blocks.toString().length() > MAX_BYTES) {
            throw new Invalid("dự án quá lớn (tối đa " + MAX_BYTES / 1000 + " KB)");
        }
        Context ctx = new Context(imageIds, audioIds);
        ObjectNode outDesign = checkDesign(design, ctx);
        ArrayNode outBlocks = checkBlocks(blocks, ctx);
        if (ctx.blockCount > MAX_BLOCKS) {
            throw new Invalid("dự án có quá " + MAX_BLOCKS + " khối");
        }
        // Screen1 luôn có và không phải thành phần em thêm: không tính vào rubric.
        Set<String> types = new LinkedHashSet<>(ctx.types.values());
        types.remove("Screen");
        return new Checked(outDesign, outBlocks, ctx.blockCount, types, ctx.events);
    }

    private static final class Context {
        final Set<String> images;
        final Set<String> audios;
        /** id thành phần sang loại; {@code Screen1} luôn có. */
        final Map<String, String> types = new HashMap<>();
        final Set<String> events = new LinkedHashSet<>();
        /** Tên các màn hình theo thứ tự khai. */
        final Set<String> screens = new LinkedHashSet<>();
        final Set<String> variables = new HashSet<>();
        /** Tên thủ tục sang số tham số (khai trước khi kiểm thân, như biến toàn cục: gọi thủ tục khai sau được). */
        final Map<String, Integer> procs = new HashMap<>();
        /** Tham số của thủ tục đang kiểm (rỗng ngoài thân thủ tục): che biến toàn cục cùng tên. */
        Set<String> params = Set.of();
        int blockCount;

        Context(Set<String> images, Set<String> audios) {
            this.images = images;
            this.audios = audios;
        }
    }

    // ── Thiết kế ─────────────────────────────────────────────────────────────

    private static ObjectNode checkDesign(JsonNode design, Context ctx) throws Invalid {
        JsonNode list = design.get("components");
        if (list == null || !list.isArray()) {
            throw new Invalid("design.components phải là danh sách");
        }
        if (list.size() > MAX_COMPONENTS) {
            throw new Invalid("dự án có quá " + MAX_COMPONENTS + " thành phần");
        }
        ArrayNode outScreens = checkScreens(design.get("screens"), ctx);
        ArrayNode out = F.arrayNode();
        // id khối xếp sang màn hình của nó: thành phần con phải cùng màn với khối chứa.
        Map<String, String> containers = new HashMap<>();
        Map<String, Integer> spriteCounts = new HashMap<>();
        for (JsonNode node : list) {
            if (!node.isObject()) {
                throw new Invalid("thành phần sai định dạng");
            }
            String id = str(node, "id");
            String type = str(node, "type");
            if (id == null || !ID.matcher(id).matches()) {
                throw new Invalid("tên thành phần không hợp lệ (chữ và số, bắt đầu bằng chữ, tối đa 25 ký tự): " + (id == null ? "?" : id));
            }
            if (type == null || !TYPES.contains(type)) {
                throw new Invalid("loại thành phần không có: " + type);
            }
            if (ctx.types.containsKey(id)) {
                throw new Invalid("hai thành phần trùng tên: " + id);
            }
            String screen = node.get("screen") == null || node.get("screen").isNull() ? SCREEN : str(node, "screen");
            if (screen == null || !ctx.screens.contains(screen)) {
                throw new Invalid("thành phần " + id + " ở màn hình không có: " + screen);
            }
            JsonNode parentNode = node.get("parent");
            String parent = parentNode == null || parentNode.isNull() ? null : parentNode.isTextual() ? parentNode.asText() : "";
            if (SPRITES.contains(type) != (parent != null && "Canvas".equals(ctx.types.get(parent)))) {
                throw new Invalid(SPRITES.contains(type) ? "nhân vật " + id + " phải nằm trong một Canvas đã khai trước nó" : "Canvas chỉ chứa ImageSprite và Ball, không chứa " + id);
            }
            if (parent != null && !containers.containsKey(parent)) {
                throw new Invalid("thành phần " + id + " phải nằm trong một khối xếp ngang hay dọc (hay một Canvas, nếu là nhân vật) đã khai trước nó");
            }
            if (parent != null && !screen.equals(containers.get(parent))) {
                throw new Invalid("thành phần " + id + " phải ở cùng màn hình với khối xếp chứa nó");
            }
            if (parent != null && HIDDEN.contains(type)) {
                throw new Invalid("thành phần ẩn " + id + " không đặt trong khối xếp được");
            }
            ObjectNode props = checkProps(id, type, node.get("props"), ctx);
            ObjectNode canonical = out.addObject();
            canonical.put("id", id);
            canonical.put("type", type);
            canonical.put("screen", screen);
            if (parent == null) {
                canonical.putNull("parent");
            } else {
                canonical.put("parent", parent);
            }
            canonical.set("props", props);
            ctx.types.put(id, type);
            if (CONTAINERS.contains(type) || "Canvas".equals(type)) {
                containers.put(id, screen);
            }
            if (SPRITES.contains(type) && spriteCounts.merge(parent, 1, Integer::sum) > MAX_SPRITES_PER_CANVAS) {
                throw new Invalid("một Canvas chứa tối đa " + MAX_SPRITES_PER_CANVAS + " nhân vật");
            }
        }
        ObjectNode result = F.objectNode();
        result.set("screens", outScreens);
        result.set("components", out);
        return result;
    }

    /** Danh sách màn hình: thiếu thì một màn {@code Screen1}; {@code Screen1} luôn đứng đầu; tên duy nhất. Mỗi màn là một "thành phần" loại {@code Screen} để khối nhắc tới được. */
    private static ArrayNode checkScreens(JsonNode screens, Context ctx) throws Invalid {
        ArrayNode out = F.arrayNode();
        if (screens == null || screens.isNull()) {
            ctx.screens.add(SCREEN);
        } else {
            if (!screens.isArray() || screens.isEmpty() || screens.size() > MAX_SCREENS) {
                throw new Invalid("design.screens phải là danh sách từ 1 đến " + MAX_SCREENS + " màn hình");
            }
            for (JsonNode node : screens) {
                String name = node.isTextual() ? node.asText() : null;
                if (name == null || !SCREEN_ID.matcher(name).matches()) {
                    throw new Invalid("tên màn hình không hợp lệ (Screen1 đến Screen9): " + (name == null ? "?" : name));
                }
                if (!ctx.screens.add(name)) {
                    throw new Invalid("hai màn hình trùng tên: " + name);
                }
            }
            if (!SCREEN.equals(screens.get(0).asText())) {
                throw new Invalid("màn hình đầu tiên phải là " + SCREEN);
            }
        }
        for (String name : ctx.screens) {
            out.add(name);
            ctx.types.put(name, "Screen");
        }
        return out;
    }

    private static ObjectNode checkProps(String id, String type, JsonNode props, Context ctx) throws Invalid {
        ObjectNode out = F.objectNode();
        if (props == null || props.isNull()) {
            return out;
        }
        if (!props.isObject()) {
            throw new Invalid("thuộc tính của " + id + " sai định dạng");
        }
        Map<String, Prop> allowed = PROPS.get(type);
        for (Iterator<Map.Entry<String, JsonNode>> it = props.fields(); it.hasNext(); ) {
            Map.Entry<String, JsonNode> entry = it.next();
            Prop prop = allowed.get(entry.getKey());
            if (prop == null) {
                throw new Invalid(id + " không có thuộc tính " + entry.getKey());
            }
            if (RUNTIME_ONLY.contains(type + "." + entry.getKey())) {
                throw new Invalid(id + "." + entry.getKey() + " chỉ có khi chạy, không đặt trong thiết kế");
            }
            out.set(entry.getKey(), value(id + "." + entry.getKey(), prop, entry.getValue(), ctx));
        }
        return out;
    }

    private static JsonNode value(String where, Prop prop, JsonNode v, Context ctx) throws Invalid {
        switch (prop.kind()) {
            case TEXT, HINT -> {
                if (!v.isTextual() || v.asText().length() > prop.max() || hasBadChars(v.asText())) {
                    throw new Invalid(where + " phải là chữ tối đa " + prop.max() + " ký tự, không có ký tự điều khiển");
                }
                return F.textNode(v.asText());
            }
            case BOOL -> {
                if (!v.isBoolean()) {
                    throw new Invalid(where + " phải là đúng hoặc sai");
                }
                return F.booleanNode(v.asBoolean());
            }
            case INT -> {
                if (!v.isIntegralNumber() || v.asLong() < prop.min() || v.asLong() > prop.max()) {
                    throw new Invalid(where + " phải là số nguyên từ " + prop.min() + " đến " + prop.max());
                }
                return F.numberNode(v.asInt());
            }
            case COLOR -> {
                if (!v.isTextual() || !COLOR.matcher(v.asText()).matches()) {
                    throw new Invalid(where + " phải là màu dạng #rrggbb");
                }
                return F.textNode(v.asText().toLowerCase());
            }
            case IMAGE, AUDIO -> {
                Set<String> media = prop.kind() == Kind.IMAGE ? ctx.images : ctx.audios;
                if (!v.isTextual() || !UUID_PATTERN.matcher(v.asText()).matches() || !media.contains(v.asText())) {
                    throw new Invalid(where + " chỉ chọn được " + (prop.kind() == Kind.IMAGE ? "ảnh" : "âm thanh") + " có sẵn của bài");
                }
                return F.textNode(v.asText());
            }
        }
        throw new IllegalStateException();
    }

    // ── Khối ─────────────────────────────────────────────────────────────────

    private static ArrayNode checkBlocks(JsonNode blocks, Context ctx) throws Invalid {
        ArrayNode out = F.arrayNode();
        // Biến toàn cục khai trước mọi trình xử lý (khối `declare` đứng đâu trong danh sách cũng được): gom tên trước khi kiểm cây lệnh.
        for (JsonNode node : blocks) {
            if (node.isObject() && "declare".equals(str(node, "type"))) {
                String name = str(node, "name");
                if (name == null || !VAR.matcher(name).matches()) {
                    throw new Invalid("tên biến không hợp lệ");
                }
                if (!ctx.variables.add(name)) {
                    throw new Invalid("hai biến trùng tên: " + name);
                }
            }
        }
        for (JsonNode node : blocks) {
            if (node.isObject() && "proc_def".equals(str(node, "type"))) {
                String name = str(node, "name");
                if (name == null || !VAR.matcher(name).matches()) {
                    throw new Invalid("tên thủ tục không hợp lệ");
                }
                if (ctx.procs.size() >= MAX_PROCS) {
                    throw new Invalid("dự án có quá " + MAX_PROCS + " thủ tục");
                }
                if (ctx.procs.put(name, paramNames(node).size()) != null) {
                    throw new Invalid("hai thủ tục trùng tên: " + name);
                }
            }
        }
        Set<String> handlers = new HashSet<>();
        for (JsonNode node : blocks) {
            if (!node.isObject()) {
                throw new Invalid("khối sai định dạng");
            }
            ctx.blockCount++;
            String type = str(node, "type");
            if ("declare".equals(type)) {
                ObjectNode declare = out.addObject();
                declare.put("type", "declare");
                declare.put("name", str(node, "name"));
                declare.set("value", expr(node.get("value"), ctx, 1));
            } else if ("proc_def".equals(type)) {
                List<String> params = paramNames(node);
                ObjectNode def = out.addObject();
                def.put("type", "proc_def");
                def.put("name", str(node, "name"));
                ArrayNode names = def.putArray("params");
                params.forEach(names::add);
                ctx.params = new HashSet<>(params);
                try {
                    def.set("body", statements(node.get("body"), ctx, 1));
                } finally {
                    ctx.params = Set.of();
                }
            } else if ("event".equals(type)) {
                String component = str(node, "component");
                String event = str(node, "event");
                String componentType = component == null ? null : ctx.types.get(component);
                if (componentType == null || event == null || !EVENTS.getOrDefault(componentType, Set.of()).contains(event)) {
                    throw new Invalid("sự kiện không có: " + component + "." + event);
                }
                if (!handlers.add(component + "." + event)) {
                    throw new Invalid("hai trình xử lý cho cùng sự kiện " + component + "." + event);
                }
                ctx.events.add(componentType + "." + event);
                ObjectNode handler = out.addObject();
                handler.put("type", "event");
                handler.put("component", component);
                handler.put("event", event);
                handler.set("body", statements(node.get("body"), ctx, 1));
            } else {
                throw new Invalid("khối cấp cao phải là khai báo biến, thủ tục hay trình xử lý sự kiện");
            }
        }
        return out;
    }

    private static ArrayNode statements(JsonNode list, Context ctx, int depth) throws Invalid {
        if (list == null || !list.isArray()) {
            throw new Invalid("thân khối phải là danh sách lệnh");
        }
        if (depth > MAX_DEPTH) {
            throw new Invalid("khối lồng nhau quá sâu (tối đa " + MAX_DEPTH + " tầng)");
        }
        ArrayNode out = F.arrayNode();
        for (JsonNode node : list) {
            if (!node.isObject()) {
                throw new Invalid("lệnh sai định dạng");
            }
            ctx.blockCount++;
            if (ctx.blockCount > MAX_BLOCKS) {
                throw new Invalid("dự án có quá " + MAX_BLOCKS + " khối");
            }
            String type = str(node, "type");
            ObjectNode stmt = out.addObject();
            stmt.put("type", type == null ? "" : type);
            switch (type == null ? "" : type) {
                case "set_prop" -> {
                    String component = str(node, "component");
                    String prop = str(node, "prop");
                    Prop def = propOf(component, prop, ctx);
                    if (!def.writable()) {
                        throw new Invalid("không đặt được thuộc tính " + component + "." + prop + " khi chạy");
                    }
                    stmt.put("component", component);
                    stmt.put("prop", prop);
                    stmt.set("value", expr(node.get("value"), ctx, depth + 1));
                }
                case "call" -> {
                    String component = str(node, "component");
                    String method = str(node, "method");
                    String componentType = component == null ? null : ctx.types.get(component);
                    Integer arity = componentType == null || method == null ? null : METHODS.getOrDefault(componentType, Map.of()).get(method);
                    if (arity == null) {
                        throw new Invalid("phương thức không có: " + component + "." + method);
                    }
                    stmt.put("component", component);
                    stmt.put("method", method);
                    ArrayNode args = argList(node, arity, component + "." + method, ctx, depth);
                    if (!args.isEmpty()) {
                        stmt.set("args", args);
                    }
                }
                case "proc_call" -> {
                    String name = str(node, "name");
                    Integer arity = name == null ? null : ctx.procs.get(name);
                    if (arity == null) {
                        throw new Invalid("thủ tục chưa khai báo: " + name);
                    }
                    stmt.put("name", name);
                    stmt.set("args", argList(node, arity, name, ctx, depth));
                }
                case "if" -> {
                    stmt.set("cond", expr(node.get("cond"), ctx, depth + 1));
                    stmt.set("then", statements(node.get("then"), ctx, depth + 1));
                    stmt.set("else", node.has("else") && !node.get("else").isNull() ? statements(node.get("else"), ctx, depth + 1) : F.arrayNode());
                }
                case "repeat" -> {
                    stmt.set("times", expr(node.get("times"), ctx, depth + 1));
                    stmt.set("body", statements(node.get("body"), ctx, depth + 1));
                }
                case "while" -> {
                    stmt.set("cond", expr(node.get("cond"), ctx, depth + 1));
                    stmt.set("body", statements(node.get("body"), ctx, depth + 1));
                }
                case "set_var" -> {
                    String name = variable(node, ctx);
                    stmt.put("name", name);
                    stmt.set("value", expr(node.get("value"), ctx, depth + 1));
                }
                case "list_add" -> {
                    String name = variable(node, ctx);
                    stmt.put("name", name);
                    stmt.set("item", expr(node.get("item"), ctx, depth + 1));
                }
                case "open_screen" -> {
                    String screen = str(node, "screen");
                    if (screen == null || !ctx.screens.contains(screen)) {
                        throw new Invalid("màn hình không có: " + screen);
                    }
                    stmt.put("screen", screen);
                }
                case "close_screen" -> {
                }
                default -> throw new Invalid("loại lệnh không có: " + type);
            }
        }
        return out;
    }

    private static JsonNode expr(JsonNode node, Context ctx, int depth) throws Invalid {
        if (node == null || !node.isObject()) {
            throw new Invalid("thiếu giá trị của một khối");
        }
        if (depth > MAX_DEPTH) {
            throw new Invalid("khối lồng nhau quá sâu (tối đa " + MAX_DEPTH + " tầng)");
        }
        ctx.blockCount++;
        if (ctx.blockCount > MAX_BLOCKS) {
            throw new Invalid("dự án có quá " + MAX_BLOCKS + " khối");
        }
        String type = str(node, "type");
        ObjectNode out = F.objectNode();
        out.put("type", type == null ? "" : type);
        switch (type == null ? "" : type) {
            case "num" -> {
                JsonNode v = node.get("value");
                if (v == null || !v.isNumber() || !Double.isFinite(v.asDouble()) || Math.abs(v.asDouble()) > 1e12) {
                    throw new Invalid("số không hợp lệ");
                }
                out.set("value", v.isIntegralNumber() ? F.numberNode(v.asLong()) : F.numberNode(v.asDouble()));
            }
            case "text" -> {
                JsonNode v = node.get("value");
                if (v == null || !v.isTextual() || v.asText().length() > MAX_TEXT || hasBadChars(v.asText())) {
                    throw new Invalid("chữ trong khối tối đa " + MAX_TEXT + " ký tự, không có ký tự điều khiển");
                }
                out.put("value", v.asText());
            }
            case "bool" -> {
                JsonNode v = node.get("value");
                if (v == null || !v.isBoolean()) {
                    throw new Invalid("giá trị đúng sai không hợp lệ");
                }
                out.put("value", v.asBoolean());
            }
            case "get_prop" -> {
                String component = str(node, "component");
                String prop = str(node, "prop");
                propOf(component, prop, ctx);
                out.put("component", component);
                out.put("prop", prop);
            }
            case "get_var" -> out.put("name", variable(node, ctx));
            case "math" -> {
                String op = str(node, "op");
                if (op == null || !MATH.contains(op)) {
                    throw new Invalid("phép tính không có: " + op);
                }
                out.put("op", op);
                out.set("a", expr(node.get("a"), ctx, depth + 1));
                out.set("b", expr(node.get("b"), ctx, depth + 1));
            }
            case "compare" -> {
                String op = str(node, "op");
                if (op == null || !COMPARE.contains(op)) {
                    throw new Invalid("phép so sánh không có: " + op);
                }
                out.put("op", op);
                out.set("a", expr(node.get("a"), ctx, depth + 1));
                out.set("b", expr(node.get("b"), ctx, depth + 1));
            }
            case "logic" -> {
                String op = str(node, "op");
                if (op == null || !LOGIC.contains(op)) {
                    throw new Invalid("phép logic không có: " + op);
                }
                out.put("op", op);
                out.set("a", expr(node.get("a"), ctx, depth + 1));
                out.set("b", expr(node.get("b"), ctx, depth + 1));
            }
            case "not", "text_length", "list_length" -> out.set("a", expr(node.get("a"), ctx, depth + 1));
            case "join" -> {
                JsonNode parts = node.get("parts");
                if (parts == null || !parts.isArray() || parts.isEmpty() || parts.size() > 10) {
                    throw new Invalid("khối nối chữ cần từ 1 đến 10 phần");
                }
                ArrayNode list = out.putArray("parts");
                for (JsonNode part : parts) {
                    list.add(expr(part, ctx, depth + 1));
                }
            }
            case "random_int" -> {
                out.set("from", expr(node.get("from"), ctx, depth + 1));
                out.set("to", expr(node.get("to"), ctx, depth + 1));
            }
            case "list_create" -> {
                JsonNode items = node.get("items");
                if (items == null || !items.isArray() || items.size() > 50) {
                    throw new Invalid("danh sách tối đa 50 phần tử");
                }
                ArrayNode list = out.putArray("items");
                for (JsonNode item : items) {
                    list.add(expr(item, ctx, depth + 1));
                }
            }
            case "list_get" -> {
                out.put("name", variable(node, ctx));
                out.set("index", expr(node.get("index"), ctx, depth + 1));
            }
            case "db_get" -> {
                String component = str(node, "component");
                if (component == null || !"TinyDB".equals(ctx.types.get(component))) {
                    throw new Invalid("khối đọc dữ liệu cần một thành phần TinyDB: " + component);
                }
                out.put("component", component);
                out.set("tag", expr(node.get("tag"), ctx, depth + 1));
                out.set("fallback", expr(node.get("fallback"), ctx, depth + 1));
            }
            default -> throw new Invalid("loại khối giá trị không có: " + type);
        }
        return out;
    }

    /** Tên tham số của một khối {@code proc_def}: tối đa {@link #MAX_PARAMS}, mỗi tên hợp lệ và không trùng. */
    private static List<String> paramNames(JsonNode node) throws Invalid {
        JsonNode params = node.get("params");
        List<String> names = new ArrayList<>();
        if (params == null || params.isNull()) {
            return names;
        }
        if (!params.isArray() || params.size() > MAX_PARAMS) {
            throw new Invalid("thủ tục có tối đa " + MAX_PARAMS + " tham số");
        }
        for (JsonNode param : params) {
            if (!param.isTextual() || !VAR.matcher(param.asText()).matches() || names.contains(param.asText())) {
                throw new Invalid("tên tham số không hợp lệ hay trùng: " + param);
            }
            names.add(param.asText());
        }
        return names;
    }

    /** Đối số của lệnh gọi: đúng {@code arity} biểu thức (thiếu, thừa hay không phải danh sách đều là lỗi). */
    private static ArrayNode argList(JsonNode node, int arity, String what, Context ctx, int depth) throws Invalid {
        JsonNode list = node.get("args");
        int size = list == null || list.isNull() ? 0 : list.isArray() ? list.size() : -1;
        if (size != arity) {
            throw new Invalid(what + " cần " + arity + " đối số");
        }
        ArrayNode out = F.arrayNode();
        for (int i = 0; i < arity; i++) {
            out.add(expr(list.get(i), ctx, depth + 1));
        }
        return out;
    }

    private static Prop propOf(String component, String prop, Context ctx) throws Invalid {
        String type = component == null ? null : ctx.types.get(component);
        Prop def = type == null || prop == null ? null : PROPS.getOrDefault(type, Map.of()).get(prop);
        if (def == null) {
            throw new Invalid("thuộc tính không có: " + component + "." + prop);
        }
        return def;
    }

    private static String variable(JsonNode node, Context ctx) throws Invalid {
        String name = str(node, "name");
        if (name == null || !(ctx.variables.contains(name) || ctx.params.contains(name))) {
            throw new Invalid("biến chưa khai báo: " + name);
        }
        return name;
    }

    /**
     * Chữ có ký tự mà Postgres (jsonb) từ chối hay không nên có trong chữ của em: ký tự điều khiển (trừ xuống dòng và tab, kể cả U+0000) và surrogate lẻ. Từ chối ở đây để trả 400
     * dễ hiểu thay vì 500 lúc ghi DB.
     */
    static boolean hasBadChars(String text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if ((c < 0x20 && c != '\n' && c != '\t') || c == 0x7F) {
                return true;
            }
            if (Character.isHighSurrogate(c)) {
                if (i + 1 >= text.length() || !Character.isLowSurrogate(text.charAt(i + 1))) {
                    return true;
                }
                i++;
            } else if (Character.isLowSurrogate(c)) {
                return true;
            }
        }
        return false;
    }

    private static String str(JsonNode node, String field) {
        JsonNode v = node.get(field);
        return v != null && v.isTextual() ? v.asText() : null;
    }

    // ── Rubric ───────────────────────────────────────────────────────────────

    /** Một điều kiện của rubric và có đạt không. {@code kind}: {@code component}, {@code event} hay {@code blocks}. */
    public record RubricCheck(String kind, String name, boolean ok) {
    }

    /**
     * Chấm rubric trên dự án đã kiểm, tất định: mỗi thành phần bắt buộc, mỗi sự kiện bắt buộc ({@code Button.Click}) và (nếu {@code minBlocks > 0}) số khối tối thiểu là một
     * điều kiện; điểm là tỉ lệ điều kiện đạt (không có điều kiện nào thì 1: dự án hợp lệ là đủ).
     */
    public static List<RubricCheck> rubric(Checked project, List<String> requiredComponents, List<String> requiredEvents, int minBlocks) {
        List<RubricCheck> checks = new ArrayList<>();
        for (String type : requiredComponents) {
            checks.add(new RubricCheck("component", type, project.componentTypes().contains(type)));
        }
        for (String event : requiredEvents) {
            checks.add(new RubricCheck("event", event, project.events().contains(event)));
        }
        if (minBlocks > 0) {
            checks.add(new RubricCheck("blocks", Integer.toString(minBlocks), project.blockCount() >= minBlocks));
        }
        return checks;
    }
}
