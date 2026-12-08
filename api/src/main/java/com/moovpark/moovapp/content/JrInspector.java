package com.moovpark.moovapp.content;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.util.Base64;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Kiểm một file dự án Sân khấu Bé ({@code project.json} khi tải về, định dạng "moov-jr v1": JSON, KHÔNG phải zip) KHÔNG TIN file: hàm thuần, không đụng DB hay đĩa, dùng chung cho dự án mẫu của giáo viên
 * ({@code content}) và dự án của học sinh ({@code workshop}). File do người dùng đưa lên rồi người khác tải về và mở bằng trình soạn ScratchJr, nên phải chặn thân quá lớn, cấu trúc lạ,
 * khối ngoài danh sách và file đính kèm không hợp lệ.
 *
 * <p>Hình dạng: {@code {"v":1,"project":{...JSON dự án ScratchJr...},"files":{"<md5>.<đuôi>":"<base64>"}}}.</p>
 * <ul>
 *   <li>Khoá gốc chỉ {@code v}, {@code project}, {@code files} ({@code files} có thể vắng). JSON bị từ chối khi trùng khoá hay còn dữ liệu sau tài liệu.</li>
 *   <li>{@code project}: {@code pages} là 1 đến {@value #MAX_PAGES} tên trang khác nhau, {@code currentPage} là một trong số đó; mỗi trang có đối tượng {@code project[<trang>]} với
 *   {@code sprites} (tối đa {@value #MAX_SPRITES} tên, mỗi tên có đối tượng {@code trang[<tên>]}). Khoá khác trong {@code project} bị từ chối; trang chỉ có thêm các khoá của ScratchJr thật: {@code num}, {@code textstartat} (số),
 *   {@code lastSprite}, {@code layers} và {@code md5} hay {@code bkg} (nền, xét như file tham chiếu).</li>
 *   <li>Sprite có chuỗi {@code md5} hay {@code name}; {@code scripts} tối đa {@value #MAX_STRIPS} dải, mỗi dải tối đa {@value #MAX_BLOCKS_PER_STRIP} khối, mỗi khối là mảng bắt đầu bằng một
 *   opcode trong {@link #OPCODES} (danh sách cho phép đúng theo ScratchJr), tham số chỉ null, số hay chuỗi (tối đa {@value #MAX_STRING} ký tự). Thuộc tính khác của sprite chỉ nhận giá trị
 *   vô hướng (số, chuỗi, đúng sai, null) và {@code sounds} là danh sách tên tệp.</li>
 *   <li>{@code files}: tên khớp {@code <32 chữ số hex>.(png|svg|jpg|wav|mp3|m4a|webm)}, giá trị là base64 chuẩn, mỗi tệp giải mã tối đa {@value #MAX_FILE_BYTES} byte, tối đa {@value #MAX_FILES} tệp.
 *   Hình hay âm thanh của em (tên là 32 chữ số hex cộng đuôi) mà sprite và trang tham chiếu phải CÓ trong {@code files}; tên còn lại phải là tên thư viện của trình soạn (như {@code Star.svg}, không có {@code /}), bỏ qua; tên có đường dẫn bị từ chối.</li>
 *   <li>Cả file tối đa {@value #MAX_BYTES} byte (trần cứng; setting {@code jr.max_project_bytes} chỉ hạ thấp hơn, ở nơi đọc thân).</li>
 * </ul>
 *
 * <p>Kết quả {@link Facts} là thứ duy nhất server dùng để chấm ({@code ActivityScorer.scoreJr}): server không chạy dự án.</p>
 */
public final class JrInspector {

    /** Trần cứng của cả file (bằng trần của Sân khấu Khối: Caddy cho 11 MB ở {@code @jr_upload}). */
    public static final int MAX_BYTES = 10 * 1024 * 1024;
    public static final int MAX_PAGES = 8;
    public static final int MAX_SPRITES = 8;
    public static final int MAX_STRIPS = 20;
    public static final int MAX_BLOCKS_PER_STRIP = 200;
    /** Một khối: opcode và tối đa chừng này tham số (khối thật của ScratchJr có 0 đến 2). */
    public static final int MAX_BLOCK_ELEMENTS = 8;
    /** Tầng lồng tối đa của khối lặp, và vị trí phần tử thân vòng lặp trong khối. */
    public static final int MAX_NESTING = 3;
    private static final int BODY_INDEX = 4;
    public static final int MAX_STRING = 200;
    /** Chữ trong hộp chữ của em (`str`). */
    public static final int MAX_TEXT = 500;
    public static final int MAX_FILES = 60;
    public static final int MAX_FILE_BYTES = 2 * 1024 * 1024;
    /** Số thuộc tính của một sprite, để đối tượng không phình. */
    private static final int MAX_SPRITE_KEYS = 40;
    private static final int MAX_SOUNDS = 20;
    /** Độ dài chuỗi base64 lớn nhất của một tệp tối đa {@link #MAX_FILE_BYTES} byte. */
    private static final int MAX_ENCODED_FILE = (MAX_FILE_BYTES + 2) / 3 * 4;

    /**
     * Opcode cho phép, đúng theo {@code BlockSpecs} của ScratchJr (khối khởi động, chuyển động, giao diện, âm thanh, điều khiển và các dấu caret của khối lặp). Mọi opcode khác bị từ chối.
     * Dùng chung với {@code ActivityCodec} (rubric {@code requiredOpcodes} phải nằm trong danh sách này).
     */
    public static final Set<String> OPCODES = Set.of("onflag", "onmessage", "onclick", "ontouch", "message", "repeat", "forward", "back", "up", "down", "right", "left", "home", "hop",
            "wait", "setspeed", "stopmine", "say", "show", "hide", "grow", "shrink", "same", "playsnd", "playusersnd", "endstack", "forever", "gotopage", "caretstart", "caretend",
            "caretrepeat", "caretcmd");

    private static final Pattern FILE_NAME = Pattern.compile("[0-9a-f]{32}\\.(png|svg|jpg|wav|mp3|m4a|webm)");
    /** Tên hình hay âm thanh thư viện của trình soạn (xem {@code media.json} của ScratchJr): không có đường dẫn, chỉ chữ, số, khoảng trắng, gạch. */
    private static final Pattern LIBRARY_NAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9 _\\-]{0,59}\\.(png|svg|jpg|mp3|wav|m4a)");
    private static final Set<String> ROOT_KEYS = Set.of("v", "project", "files");
    private static final Set<String> RESERVED = Set.of("pages", "currentPage", "sprites", "num", "bkg", "md5", "layers", "lastSprite", "textstartat");

    private static final ObjectMapper JSON = new ObjectMapper(JsonFactory.builder()
            .streamReadConstraints(StreamReadConstraints.builder()
                    .maxNestingDepth(32)
                    // Chuỗi dài nhất hợp lệ là base64 của một tệp; mọi chuỗi khác bị chặn ngắn hơn nhiều ở luật bên dưới.
                    .maxStringLength(MAX_ENCODED_FILE + 16)
                    .maxNameLength(256)
                    .maxDocumentLength(MAX_BYTES)
                    .build())
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .build())
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    private JrInspector() {
    }

    /**
     * @param pages   số trang
     * @param sprites tên hiển thị của các nhân vật ở trang có NHIỀU nhân vật nhất (trang đầu khi bằng nhau), không loại trùng tên, không tính hộp chữ: {@code name}, không có thì {@code md5}
     * @param opcodes số lần dùng từng opcode (đã sắp theo tên để JSON ổn định)
     * @param blocks  tổng số khối trong mọi sprite và mọi trang, ĐẾM CẢ dấu caret của khối lặp ({@code caretstart}, {@code caretend}, {@code caretrepeat}, {@code caretcmd}): mỗi phần tử
     *                của dải là một khối
     */
    public record Facts(int pages, List<String> sprites, Map<String, Integer> opcodes, int blocks) {
        /** Facts dựng lại từ JSON (bản lưu, câu trả lời): trường vắng hay phần tử rỗng chuẩn hoá về rỗng để chấm không ném NullPointerException (500). */
        public Facts {
            sprites = sprites == null ? List.of() : sprites.stream().filter(java.util.Objects::nonNull).toList();
            Map<String, Integer> clean = new java.util.LinkedHashMap<>();
            if (opcodes != null) {
                opcodes.forEach((key, count) -> {
                    if (key != null && count != null) {
                        clean.put(key, count);
                    }
                });
            }
            // Giữ thứ tự theo tên (Map.copyOf bỏ thứ tự): JSON lưu và trả về giống nhau ở mọi lần chạy.
            opcodes = java.util.Collections.unmodifiableMap(new TreeMap<>(clean));
        }
    }

    /** Lý do từ chối (mã ngắn cho log và test). */
    public enum Reason {
        TOO_LARGE, JSON, VERSION, ROOT_KEY, PAGES, PAGE, SPRITES, SPRITE, SCRIPTS, STRIP, BLOCK, OPCODE, ARG, ASSET, FILES, FILE_NAME, FILE_BASE64, FILE_SIZE
    }

    /** Dự án không hợp lệ; {@code reason} cho log và test, {@code getMessage()} là câu cho người dùng. */
    public static final class Invalid extends RuntimeException {
        private final Reason reason;

        Invalid(Reason reason, String message) {
            super(message);
            this.reason = reason;
        }

        public Reason reason() {
            return reason;
        }
    }

    /** @throws Invalid file không phải dự án Sân khấu Bé hợp lệ hay vượt giới hạn */
    public static Facts inspect(byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            throw new Invalid(Reason.JSON, "Dự án rỗng.");
        }
        if (bytes.length > MAX_BYTES) {
            throw new Invalid(Reason.TOO_LARGE, "Dự án quá lớn.");
        }
        JsonNode root;
        try {
            root = JSON.readTree(bytes);
        } catch (IOException e) {
            // Gồm cả vượt StreamReadConstraints, khoá trùng, dữ liệu thừa sau tài liệu.
            throw new Invalid(Reason.JSON, "Tệp không phải dự án Sân khấu Bé hợp lệ.");
        }
        if (root == null || !root.isObject()) {
            throw new Invalid(Reason.JSON, "Tệp không phải dự án Sân khấu Bé hợp lệ.");
        }
        for (Iterator<String> names = root.fieldNames(); names.hasNext(); ) {
            if (!ROOT_KEYS.contains(names.next())) {
                throw new Invalid(Reason.ROOT_KEY, "Dự án có phần không hợp lệ.");
            }
        }
        JsonNode version = root.get("v");
        if (version == null || !version.isIntegralNumber() || version.asInt() != 1) {
            throw new Invalid(Reason.VERSION, "Phiên bản dự án không được hỗ trợ.");
        }
        Set<String> files = files(root.get("files"));
        return project(root.get("project"), files);
    }

    private static Set<String> files(JsonNode node) {
        if (node == null || node.isNull()) {
            return Set.of();
        }
        if (!node.isObject() || node.size() > MAX_FILES) {
            throw new Invalid(Reason.FILES, "Dự án có quá nhiều tệp (tối đa " + MAX_FILES + ").");
        }
        Set<String> names = new HashSet<>();
        for (Map.Entry<String, JsonNode> entry : node.properties()) {
            if (!FILE_NAME.matcher(entry.getKey()).matches()) {
                throw new Invalid(Reason.FILE_NAME, "Dự án có tệp không hợp lệ.");
            }
            JsonNode value = entry.getValue();
            if (!value.isTextual()) {
                throw new Invalid(Reason.FILE_BASE64, "Một tệp trong dự án không đọc được.");
            }
            String encoded = value.asText();
            if (encoded.length() > MAX_ENCODED_FILE) {
                throw new Invalid(Reason.FILE_SIZE, "Một tệp trong dự án quá lớn.");
            }
            byte[] decoded;
            try {
                decoded = Base64.getDecoder().decode(encoded);
            } catch (IllegalArgumentException e) {
                throw new Invalid(Reason.FILE_BASE64, "Một tệp trong dự án không đọc được.");
            }
            if (decoded.length == 0 || decoded.length > MAX_FILE_BYTES) {
                throw new Invalid(decoded.length == 0 ? Reason.FILE_BASE64 : Reason.FILE_SIZE, decoded.length == 0 ? "Một tệp trong dự án rỗng." : "Một tệp trong dự án quá lớn.");
            }
            names.add(entry.getKey());
        }
        return names;
    }

    private static Facts project(JsonNode project, Set<String> files) {
        if (project == null || !project.isObject()) {
            throw new Invalid(Reason.PAGES, "Dự án thiếu nội dung.");
        }
        JsonNode pagesNode = project.get("pages");
        if (pagesNode == null || !pagesNode.isArray() || pagesNode.isEmpty() || pagesNode.size() > MAX_PAGES) {
            throw new Invalid(Reason.PAGES, "Dự án cần từ 1 đến " + MAX_PAGES + " trang.");
        }
        Set<String> pages = new LinkedHashSet<>();
        for (JsonNode page : pagesNode) {
            String name = name(page);
            if (name == null || RESERVED.contains(name) || !pages.add(name)) {
                throw new Invalid(Reason.PAGES, "Tên trang không hợp lệ hay bị trùng.");
            }
        }
        JsonNode current = project.get("currentPage");
        if (current == null || !current.isTextual() || !pages.contains(current.asText())) {
            throw new Invalid(Reason.PAGES, "Trang hiện tại không có trong dự án.");
        }
        // Khoá của project chỉ là pages, currentPage và tên các trang.
        for (Iterator<String> names = project.fieldNames(); names.hasNext(); ) {
            String key = names.next();
            if (!"pages".equals(key) && !"currentPage".equals(key) && !pages.contains(key)) {
                throw new Invalid(Reason.PAGE, "Dự án có phần không hợp lệ.");
            }
        }
        // Nhân vật của trang ĐÔNG NHẤT (trang đầu khi bằng nhau), tính từng trang một: hai nhân vật cùng hình trên một trang (Star 1, Star 2) là hai nhân vật,
        // nhưng chép một nhân vật sang nhiều trang không làm tăng số nhân vật (nếu không, `minSprites` đạt được chỉ bằng cách thêm trang).
        List<String> sprites = List.of();
        Map<String, Integer> opcodes = new TreeMap<>();
        int[] blocks = {0};
        for (String page : pages) {
            JsonNode node = project.get(page);
            if (node == null || !node.isObject()) {
                throw new Invalid(Reason.PAGE, "Một trang trong dự án không hợp lệ.");
            }
            List<String> onPage = new java.util.ArrayList<>();
            page(node, files, onPage, opcodes, blocks);
            if (onPage.size() > sprites.size()) {
                sprites = onPage;
            }
        }
        return new Facts(pages.size(), List.copyOf(sprites), opcodes, blocks[0]);
    }

    private static void page(JsonNode page, Set<String> files, List<String> displayNames, Map<String, Integer> opcodes, int[] blocks) {
        JsonNode spritesNode = page.get("sprites");
        if (spritesNode == null || !spritesNode.isArray() || spritesNode.size() > MAX_SPRITES) {
            throw new Invalid(Reason.SPRITES, "Mỗi trang có tối đa " + MAX_SPRITES + " nhân vật.");
        }
        Set<String> sprites = new LinkedHashSet<>();
        for (JsonNode sprite : spritesNode) {
            String name = name(sprite);
            if (name == null || RESERVED.contains(name) || !sprites.add(name)) {
                throw new Invalid(Reason.SPRITES, "Tên nhân vật không hợp lệ hay bị trùng.");
            }
        }
        for (Iterator<String> names = page.fieldNames(); names.hasNext(); ) {
            String key = names.next();
            if ("sprites".equals(key) || sprites.contains(key)) {
                continue;
            }
            JsonNode value = page.get(key);
            // Khoá trang của ScratchJr thật (xem mẫu Star): num, textstartat, lastSprite, layers, md5 (nền). `bkg` giữ lại cho file dựng tay.
            if (("num".equals(key) || "textstartat".equals(key)) && value.isNumber()) {
                continue;
            }
            if ("lastSprite".equals(key) && (value.isNull() || (value.isTextual() && value.asText().length() <= MAX_STRING))) {
                continue;
            }
            if ("layers".equals(key) && value.isArray() && value.size() <= 2 * MAX_SPRITES && stringsOnly(value)) {
                continue;
            }
            if (("bkg".equals(key) || "md5".equals(key)) && value.isTextual()) {
                asset(value.asText(), files);
                continue;
            }
            throw new Invalid(Reason.PAGE, "Một trang trong dự án có phần không hợp lệ.");
        }
        for (String name : sprites) {
            JsonNode sprite = page.get(name);
            if (sprite == null || !sprite.isObject()) {
                throw new Invalid(Reason.SPRITE, "Một nhân vật trong dự án không hợp lệ.");
            }
            String display = sprite(sprite, files, opcodes, blocks);
            if (display != null) {
                displayNames.add(display);
            }
        }
    }

    /** @return tên hiển thị của sprite, hay null với hộp chữ (type {@code text}: không có hình, không tính là nhân vật) */
    private static String sprite(JsonNode sprite, Set<String> files, Map<String, Integer> opcodes, int[] blocks) {
        if (sprite.size() > MAX_SPRITE_KEYS) {
            throw new Invalid(Reason.SPRITE, "Một nhân vật trong dự án không hợp lệ.");
        }
        JsonNode md5 = sprite.get("md5");
        JsonNode name = sprite.get("name");
        boolean textBox = sprite.path("type").isTextual() && "text".equals(sprite.path("type").asText());
        if (!textBox && !(md5 != null && md5.isTextual()) && !(name != null && name.isTextual())) {
            throw new Invalid(Reason.SPRITE, "Một nhân vật trong dự án thiếu hình hay tên.");
        }
        if (name != null && name.isTextual() && name.asText().length() > MAX_STRING) {
            throw new Invalid(Reason.SPRITE, "Tên nhân vật quá dài.");
        }
        if (md5 != null && md5.isTextual()) {
            asset(md5.asText(), files);
        }
        for (Map.Entry<String, JsonNode> entry : sprite.properties()) {
            String key = entry.getKey();
            JsonNode value = entry.getValue();
            if ("scripts".equals(key)) {
                scripts(value, opcodes, blocks);
            } else if ("sounds".equals(key)) {
                if (!value.isArray() || value.size() > MAX_SOUNDS) {
                    throw new Invalid(Reason.SPRITE, "Âm thanh của nhân vật không hợp lệ.");
                }
                for (JsonNode sound : value) {
                    if (!sound.isTextual()) {
                        throw new Invalid(Reason.SPRITE, "Âm thanh của nhân vật không hợp lệ.");
                    }
                    asset(sound.asText(), files);
                }
            } else if (!isScalar(value) || (value.isTextual() && value.asText().length() > (("str".equals(key)) ? MAX_TEXT : MAX_STRING))) {
                throw new Invalid(Reason.SPRITE, "Một nhân vật trong dự án có thuộc tính không hợp lệ.");
            }
        }
        if (textBox) {
            return null;
        }
        return name != null && name.isTextual() ? name.asText() : md5.asText();
    }

    private static void scripts(JsonNode scripts, Map<String, Integer> opcodes, int[] blocks) {
        if (!scripts.isArray() || scripts.size() > MAX_STRIPS) {
            throw new Invalid(Reason.SCRIPTS, "Mỗi nhân vật có tối đa " + MAX_STRIPS + " dải khối.");
        }
        for (JsonNode strip : scripts) {
            strip(strip, 0, opcodes, blocks);
        }
    }

    /**
     * Một dải khối: mỗi khối là {@code [opcode, tham số, x, y]}; khối {@code repeat} có thêm phần tử thứ 5 là một dải con (thân vòng lặp), kiểm đệ quy tới
     * {@value #MAX_NESTING} tầng. Tham số chỉ null, số hay chuỗi.
     */
    private static void strip(JsonNode strip, int depth, Map<String, Integer> opcodes, int[] blocks) {
        if (!strip.isArray() || strip.size() > MAX_BLOCKS_PER_STRIP) {
            throw new Invalid(Reason.STRIP, "Mỗi dải có tối đa " + MAX_BLOCKS_PER_STRIP + " khối.");
        }
        for (JsonNode block : strip) {
            if (!block.isArray() || block.isEmpty() || block.size() > MAX_BLOCK_ELEMENTS || !block.get(0).isTextual()) {
                throw new Invalid(Reason.BLOCK, "Dự án có khối không hợp lệ.");
            }
            String opcode = block.get(0).asText();
            if (!OPCODES.contains(opcode)) {
                throw new Invalid(Reason.OPCODE, "Dự án có khối không được phép.");
            }
            for (int i = 1; i < block.size(); i++) {
                JsonNode arg = block.get(i);
                if (i == BODY_INDEX && "repeat".equals(opcode) && arg.isArray()) {
                    if (depth + 1 > MAX_NESTING) {
                        throw new Invalid(Reason.BLOCK, "Khối lặp lồng quá sâu.");
                    }
                    strip(arg, depth + 1, opcodes, blocks);
                    continue;
                }
                if (!isScalar(arg) || arg.isBoolean() || (arg.isTextual() && arg.asText().length() > MAX_STRING)) {
                    throw new Invalid(Reason.ARG, "Một khối trong dự án có tham số không hợp lệ.");
                }
            }
            opcodes.merge(opcode, 1, Integer::sum);
            blocks[0]++;
        }
    }

    private static boolean stringsOnly(JsonNode array) {
        for (JsonNode item : array) {
            if (!item.isTextual() || item.asText().length() > MAX_STRING) {
                return false;
            }
        }
        return true;
    }

    private static void asset(String name, Set<String> files) {
        if (name.isEmpty() || name.length() > MAX_STRING) {
            throw new Invalid(Reason.ASSET, "Dự án có hình hay âm thanh không hợp lệ.");
        }
        if (FILE_NAME.matcher(name).matches()) {
            // Tệp em tạo (tên là md5 của nội dung): phải nằm trong `files`.
            if (!files.contains(name)) {
                throw new Invalid(Reason.ASSET, "Hình hay âm thanh của dự án thiếu tệp.");
            }
        } else if (!LIBRARY_NAME.matcher(name).matches()) {
            // Còn lại là tên trong thư viện đóng gói sẵn của trình soạn (như Star.svg, Farm.svg, pop.mp3): không phải tệp trong dự án, không có đường dẫn.
            throw new Invalid(Reason.ASSET, "Hình hay âm thanh của dự án có tên không hợp lệ.");
        }
    }

    private static boolean isScalar(JsonNode node) {
        return node.isNull() || node.isNumber() || node.isTextual() || node.isBoolean();
    }

    /** @return chuỗi không trống tối đa {@link #MAX_STRING} ký tự, hay null */
    private static String name(JsonNode node) {
        if (!node.isTextual()) {
            return null;
        }
        String text = node.asText();
        return text.isEmpty() || text.length() > MAX_STRING ? null : text;
    }
}
