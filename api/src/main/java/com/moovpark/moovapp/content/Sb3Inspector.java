package com.moovpark.moovapp.content;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Kiểm một file {@code .sb3} (dự án Sân khấu Khối) KHÔNG TIN file: hàm thuần, không đụng DB hay đĩa, dùng chung cho dự án mẫu của giáo viên ({@code content}) và dự án của học sinh
 * ({@code workshop}). File {@code .sb3} là zip do người dùng đưa lên rồi người khác tải về và mở bằng trình soạn, nên phải chặn zip bomb, tên mục lạ và dự án nạp mã từ ngoài.
 *
 * <p>Luật (plan §4.10, phần 2):</p>
 * <ul>
 *   <li>Đọc zip theo luồng ({@link ZipInputStream}) và ĐẾM byte giải nén thật: không tin kích thước khai trong tiêu đề zip. Tối đa {@value #MAX_ENTRIES} mục, mỗi mục tối đa
 *   {@value #MAX_ENTRY_BYTES} byte, tổng tối đa {@value #MAX_TOTAL_BYTES} byte, tỉ lệ nén tối đa {@value #MAX_RATIO}.</li>
 *   <li>Tên mục chỉ là {@code project.json} hoặc {@code <32 chữ số hex>.(png|svg|jpg|wav|mp3)}, không trùng: đường dẫn, thư mục, {@code ..} đều bị từ chối vì không khớp.</li>
 *   <li>{@code project.json} tối đa {@value #MAX_PROJECT_JSON_BYTES} byte, đọc bằng {@link StreamReadConstraints}; costume và sound phải trỏ tới file CÓ trong zip.</li>
 *   <li>Không nạp mã từ ngoài: {@code extensionURLs} có phần tử, hay extension ngoài {@link #ALLOWED_EXTENSIONS} là bị từ chối.</li>
 * </ul>
 *
 * <p>Kết quả {@link Facts} (tên sprite, số lần dùng từng opcode, số khối) là thứ duy nhất server dùng để chấm ({@code ActivityScorer.scoreStage}): server không chạy dự án.</p>
 */
public final class Sb3Inspector {

    public static final int MAX_ENTRIES = 300;
    public static final long MAX_ENTRY_BYTES = 10L * 1024 * 1024;
    public static final long MAX_TOTAL_BYTES = 50L * 1024 * 1024;
    public static final int MAX_RATIO = 100;
    public static final int MAX_PROJECT_JSON_BYTES = 5 * 1024 * 1024;
    /** Số sprite (kể cả sân khấu) và độ dài tên: trần của chính {@link Facts}, để dòng lưu không phình. */
    public static final int MAX_TARGETS = 100;
    public static final int MAX_NAME = 100;
    /** Trần của cây khối gửi Buddy: đủ chi tiết để chỉ khối sai nhưng không làm phình payload hay bộ nhớ với dự án khổng lồ. */
    public static final int MAX_TREE_NODES = 400;
    public static final int MAX_TREE_DEPTH = 64;
    public static final int MAX_SCRIPTS_PER_TARGET = 50;
    /** Extension được phép: các extension có sẵn trong bản build (vẽ, nhạc, đọc to, dịch, Makey Makey, khối TurboWarp, khối báo cáo tự tạo). Mọi extension khác cần mã từ ngoài hay mạng. */
    public static final Set<String> ALLOWED_EXTENSIONS = Set.of("pen", "music", "text2speech", "translate", "makeymakey", "tw", "procedures_enable_return");

    private static final JsonNodeFactory F = JsonNodeFactory.instance;
    private static final Pattern SAFE_OPCODE = Pattern.compile("[a-z][A-Za-z0-9]{0,19}_[A-Za-z0-9_]{1,60}");
    private static final Pattern SAFE_INPUT = Pattern.compile("[A-Za-z0-9_]{1,40}");
    private static final Pattern SAFE_FIELD = Pattern.compile("[A-Za-z][A-Za-z0-9_]{0,39}");

    private static final Pattern ENTRY = Pattern.compile("[0-9a-f]{32}\\.(png|svg|jpg|wav|mp3)");
    private static final String PROJECT_JSON = "project.json";
    /** Nhỏ hơn mức này thì tỉ lệ nén không có nghĩa (mục vài chục byte nén ra vài nghìn không phải bom). */
    private static final long RATIO_FLOOR_BYTES = 64 * 1024;

    private static final ObjectMapper JSON = new ObjectMapper(JsonFactory.builder()
            .streamReadConstraints(StreamReadConstraints.builder()
                    .maxNestingDepth(64)
                    .maxStringLength(MAX_PROJECT_JSON_BYTES)
                    .maxNameLength(256)
                    .maxDocumentLength(MAX_PROJECT_JSON_BYTES)
                    .build())
            .build());

    private Sb3Inspector() {
    }

    /**
     * @param sprites tên sprite theo thứ tự trong dự án, KHÔNG gồm sân khấu
     * @param opcodes số lần dùng từng opcode (đã sắp theo tên để JSON ổn định)
     * @param blocks  tổng số khối trong mọi sprite và sân khấu
     * @param blockTree cây khối chi tiết đã lọc chữ/số, ẩn danh sprite ({@code block_tree}); rỗng với dữ liệu lưu trước bản này
     */
    public record Facts(List<String> sprites, Map<String, Integer> opcodes, int blocks, @JsonProperty("block_tree") JsonNode blockTree) {
        /**
         * Facts có thể được dựng lại từ JSON ({@code ActivityScorer} đọc câu trả lời, bản lưu): trường vắng hay phần tử rỗng là dữ liệu hỏng, không phải lỗi của người chấm.
         * Chuẩn hoá về rỗng để chấm không bao giờ ném NullPointerException (500).
         */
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
            opcodes = Map.copyOf(clean);
            blockTree = blockTree == null || blockTree.isNull() ? F.objectNode() : blockTree;
        }

        public Facts(List<String> sprites, Map<String, Integer> opcodes, int blocks) {
            this(sprites, opcodes, blocks, F.objectNode());
        }
    }

    /** Dự án không hợp lệ; {@code reason} là mã ngắn cho log và test, {@code getMessage()} là câu cho người dùng. */
    public static final class Invalid extends RuntimeException {
        private final String reason;

        Invalid(String reason, String message) {
            super(message);
            this.reason = reason;
        }

        public String reason() {
            return reason;
        }
    }

    /** @throws Invalid file không phải {@code .sb3} hợp lệ hay vượt giới hạn */
    public static Facts inspect(InputStream zip, long compressedSize) {
        Set<String> names = new HashSet<>();
        byte[] projectJson = null;
        long total = 0;
        try (ZipInputStream in = new ZipInputStream(zip)) {
            ZipEntry entry;
            byte[] buffer = new byte[16 * 1024];
            while ((entry = in.getNextEntry()) != null) {
                if (names.size() >= MAX_ENTRIES) {
                    throw new Invalid("ENTRIES", "Dự án có quá nhiều tệp (tối đa " + MAX_ENTRIES + ").");
                }
                String name = entry.getName();
                boolean isProject = PROJECT_JSON.equals(name);
                if (entry.isDirectory() || !(isProject || ENTRY.matcher(name).matches())) {
                    throw new Invalid("ENTRY_NAME", "Dự án có tệp không hợp lệ.");
                }
                if (!names.add(name)) {
                    throw new Invalid("ENTRY_DUPLICATE", "Dự án có tệp trùng tên.");
                }
                long limit = isProject ? MAX_PROJECT_JSON_BYTES : MAX_ENTRY_BYTES;
                ByteArrayOutputStream json = isProject ? new ByteArrayOutputStream() : null;
                long size = 0;
                int read;
                while ((read = in.read(buffer)) > 0) {
                    size += read;
                    total += read;
                    if (size > limit) {
                        throw new Invalid("ENTRY_SIZE", isProject ? "project.json quá lớn." : "Một tệp trong dự án quá lớn.");
                    }
                    if (total > MAX_TOTAL_BYTES) {
                        throw new Invalid("TOTAL_SIZE", "Dự án giải nén ra quá lớn.");
                    }
                    if (json != null) {
                        json.write(buffer, 0, read);
                    }
                }
                // Cỡ nén của mục chỉ biết sau khi đọc hết mục (ZipInputStream điền lúc đó); -1 nếu không biết thì để tỉ lệ tổng ở dưới chặn.
                long compressed = entry.getCompressedSize();
                if (size > RATIO_FLOOR_BYTES && compressed > 0 && size / compressed > MAX_RATIO) {
                    throw new Invalid("RATIO", "Dự án nén bất thường.");
                }
                if (isProject) {
                    projectJson = json.toByteArray();
                }
            }
        } catch (IOException e) {
            // ZipException (zip hỏng, kiểu nén lạ, mục lưu thẳng kèm data descriptor...) và đứt luồng cùng một câu.
            throw new Invalid("ZIP", "Tệp không phải dự án .sb3 hợp lệ.");
        }
        if (projectJson == null) {
            throw new Invalid("NO_PROJECT", "Thiếu project.json.");
        }
        if (compressedSize > 0 && total > RATIO_FLOOR_BYTES && total / compressedSize > MAX_RATIO) {
            throw new Invalid("RATIO", "Dự án nén bất thường.");
        }
        return facts(projectJson, names);
    }

    private static Facts facts(byte[] projectJson, Set<String> entries) {
        JsonNode root;
        try {
            root = JSON.readTree(projectJson);
        } catch (IOException e) {
            throw new Invalid("PROJECT_JSON", "project.json không hợp lệ.");
        }
        if (root == null || !root.isObject() || !root.path("targets").isArray()) {
            throw new Invalid("PROJECT_JSON", "project.json không hợp lệ.");
        }
        JsonNode urls = root.path("extensionURLs");
        if (urls.isObject() ? !urls.isEmpty() : !urls.isMissingNode() && !urls.isNull()) {
            throw new Invalid("EXTENSION_URL", "Dự án không được nạp tiện ích từ địa chỉ ngoài.");
        }
        JsonNode extensions = root.path("extensions");
        if (!extensions.isMissingNode() && !extensions.isArray()) {
            throw new Invalid("PROJECT_JSON", "project.json không hợp lệ.");
        }
        for (JsonNode extension : extensions) {
            if (!extension.isTextual() || !ALLOWED_EXTENSIONS.contains(extension.asText())) {
                throw new Invalid("EXTENSION", "Dự án dùng tiện ích không được phép.");
            }
        }

        JsonNode targets = root.get("targets");
        if (targets.isEmpty() || targets.size() > MAX_TARGETS) {
            throw new Invalid("TARGETS", "Dự án cần từ 1 đến " + MAX_TARGETS + " sprite.");
        }
        List<String> sprites = new ArrayList<>();
        Map<String, Integer> opcodes = new TreeMap<>();
        int blocks = 0;
        boolean stage = false;
        ArrayNode treeTargets = F.arrayNode();
        int[] treeNodes = {0};
        boolean[] treeTruncated = {false};
        int spriteIndex = 0;
        for (JsonNode target : targets) {
            if (!target.isObject() || !target.path("name").isTextual() || target.path("name").asText().length() > MAX_NAME) {
                throw new Invalid("TARGET", "Một sprite trong dự án không hợp lệ.");
            }
            boolean isStage = target.path("isStage").asBoolean(false);
            String anonymousId;
            if (isStage) {
                stage = true;
                anonymousId = "stage";
            } else {
                sprites.add(target.path("name").asText());
                anonymousId = "sprite_" + (++spriteIndex);
            }
            checkAssets(target.path("costumes"), entries, true);
            checkAssets(target.path("sounds"), entries, false);
            JsonNode targetBlocks = target.path("blocks");
            if (!targetBlocks.isMissingNode() && !targetBlocks.isObject()) {
                throw new Invalid("TARGET", "Một sprite trong dự án không hợp lệ.");
            }
            for (JsonNode block : targetBlocks) {
                // Giá trị dạng mảng là biến hay danh sách đặt rời trên vùng làm việc, không phải khối.
                if (!block.isObject()) {
                    continue;
                }
                String opcode = block.path("opcode").asText("");
                if (opcode.isEmpty() || opcode.length() > 80) {
                    throw new Invalid("OPCODE", "Dự án có khối không hợp lệ.");
                }
                opcodes.merge(opcode, 1, Integer::sum);
                blocks++;
            }
            ObjectNode targetTree = treeTargets.addObject().put("id", anonymousId).put("kind", isStage ? "stage" : "sprite");
            targetTree.set("scripts", scripts(targetBlocks, treeNodes, treeTruncated));
        }
        if (!stage) {
            throw new Invalid("NO_STAGE", "Dự án thiếu sân khấu.");
        }
        ObjectNode tree = F.objectNode().put("format", "moov-block-tree-v1").put("truncated", treeTruncated[0]);
        tree.set("targets", treeTargets);
        return new Facts(List.copyOf(sprites), opcodes, blocks, tree);
    }

    /** Các chuỗi khối bắt đầu từ block top-level; chỉ giữ opcode, tên input/field cố định và quan hệ cha-con, KHÔNG giữ chữ/số/tên do em gõ. */
    private static ArrayNode scripts(JsonNode blocks, int[] nodes, boolean[] truncated) {
        ArrayNode out = F.arrayNode();
        if (!blocks.isObject()) {
            return out;
        }
        Set<String> top = new TreeSet<>();
        for (Map.Entry<String, JsonNode> e : iterable(blocks)) {
            JsonNode block = e.getValue();
            if (!block.isObject()) {
                continue;
            }
            boolean shadow = block.path("shadow").asBoolean(false);
            boolean topLevel = block.path("topLevel").asBoolean(false)
                    || (!shadow && (!block.has("parent") || block.get("parent").isNull()));
            if (topLevel && !shadow) {
                top.add(e.getKey());
            }
        }
        int count = 0;
        for (String id : top) {
            if (count++ >= MAX_SCRIPTS_PER_TARGET || nodes[0] >= MAX_TREE_NODES) {
                truncated[0] = true;
                break;
            }
            JsonNode node = blockNode(id, blocks, new HashSet<>(), nodes, truncated, 0);
            if (node != null) {
                out.add(node);
            }
        }
        return out;
    }

    private static JsonNode blockNode(String id, JsonNode blocks, Set<String> visiting, int[] nodes, boolean[] truncated, int depth) {
        if (id == null || depth > MAX_TREE_DEPTH || nodes[0] >= MAX_TREE_NODES) {
            truncated[0] = true;
            return null;
        }
        JsonNode block = blocks.path(id);
        if (!block.isObject() || !visiting.add(id)) {
            return null;
        }
        nodes[0]++;
        String opcode = block.path("opcode").asText("");
        String safeOpcode = SAFE_OPCODE.matcher(opcode).matches() ? opcode : "other";
        // Shadow của Scratch: trả về loại giá trị, không trả giá trị em gõ.
        if (block.path("shadow").asBoolean(false)) {
            String kind = shadowKind(safeOpcode);
            if (kind != null) {
                visiting.remove(id);
                return nodeKind(kind);
            }
        }
        ObjectNode out = F.objectNode().put("opcode", safeOpcode);
        JsonNode fields = block.path("fields");
        if (fields.isObject()) {
            ArrayNode names = F.arrayNode();
            int fieldCount = 0;
            for (Map.Entry<String, JsonNode> field : iterable(fields)) {
                if (fieldCount >= 20) {
                    break;
                }
                if (SAFE_FIELD.matcher(field.getKey()).matches()) {
                    names.add(field.getKey());
                    fieldCount++;
                }
            }
            if (!names.isEmpty()) {
                out.set("fields", names);
            }
        }
        JsonNode inputs = block.path("inputs");
        if (inputs.isObject()) {
            ObjectNode inputOut = out.putObject("inputs");
            int inputCount = 0;
            for (Map.Entry<String, JsonNode> input : iterable(inputs)) {
                if (inputCount++ >= 30) {
                    break;
                }
                String name = input.getKey();
                if (!SAFE_INPUT.matcher(name).matches()) {
                    continue;
                }
                JsonNode value = inputValue(name, input.getValue(), blocks, visiting, nodes, truncated, depth + 1);
                if (value != null) {
                    inputOut.set(name, value);
                }
            }
            if (inputOut.isEmpty()) {
                out.remove("inputs");
            }
        }
        String nextId = block.path("next").isTextual() ? block.path("next").asText() : null;
        if (nextId != null && !nextId.isBlank()) {
            JsonNode next = blockNode(nextId, blocks, visiting, nodes, truncated, depth + 1);
            if (next != null) {
                out.set("next", next);
            }
        }
        visiting.remove(id);
        return out;
    }

    private static JsonNode inputValue(String name, JsonNode input, JsonNode blocks, Set<String> visiting, int[] nodes, boolean[] truncated, int depth) {
        if (!input.isArray() || input.isEmpty()) {
            return null;
        }
        List<String> blockRefs = new ArrayList<>();
        String primitiveKind = null;
        for (int i = 1; i < input.size() && i <= 3; i++) {
            JsonNode value = input.get(i);
            if (value.isTextual() && blocks.has(value.asText())) {
                blockRefs.add(value.asText());
            } else if (value.isArray() && value.size() > 0) {
                primitiveKind = primitiveKind(value.path(0).asInt(-1));
            }
        }
        boolean substack = name.startsWith("SUBSTACK");
        if (substack) {
            ObjectNode out = F.objectNode();
            ArrayNode list = out.putArray("blocks");
            for (String ref : blockRefs) {
                JsonNode child = blockNode(ref, blocks, visiting, nodes, truncated, depth + 1);
                if (child != null) {
                    list.add(child);
                }
            }
            return out;
        }
        if (!blockRefs.isEmpty()) {
            return blockNode(blockRefs.getFirst(), blocks, visiting, nodes, truncated, depth + 1);
        }
        return primitiveKind == null ? null : nodeKind(primitiveKind);
    }

    private static ObjectNode nodeKind(String kind) {
        return F.objectNode().put("kind", kind);
    }

    private static String primitiveKind(int code) {
        return switch (code) {
            case 4, 5, 6, 7, 8 -> "number";
            case 9 -> "color";
            case 10 -> "text";
            case 11 -> "broadcast";
            case 12 -> "variable";
            case 13 -> "list";
            default -> "literal";
        };
    }

    private static String shadowKind(String opcode) {
        return switch (opcode) {
            case "math_number", "math_positive_number", "math_whole_number", "math_integer", "math_angle" -> "number";
            case "text" -> "text";
            case "colour_picker" -> "color";
            case "event_broadcast_menu" -> "broadcast";
            case "data_variable" -> "variable";
            case "data_listcontents" -> "list";
            default -> null;
        };
    }

    private static Iterable<Map.Entry<String, JsonNode>> iterable(JsonNode node) {
        return () -> node.fields();
    }

    /** Costume và sound phải trỏ tới file có trong zip (md5ext, hay assetId + dataFormat): không có thì trình soạn báo lỗi hay tải thử một địa chỉ ngoài. */
    private static void checkAssets(JsonNode assets, Set<String> entries, boolean costume) {
        if (assets.isMissingNode()) {
            return;
        }
        if (!assets.isArray()) {
            throw new Invalid("ASSET", "Dự án có hình hay âm thanh không hợp lệ.");
        }
        for (JsonNode asset : assets) {
            String file = asset.path("md5ext").asText("");
            if (file.isEmpty() && asset.path("assetId").isTextual() && asset.path("dataFormat").isTextual()) {
                file = asset.path("assetId").asText() + "." + asset.path("dataFormat").asText();
            }
            if (!entries.contains(file)) {
                throw new Invalid("ASSET", (costume ? "Hình" : "Âm thanh") + " của dự án thiếu tệp.");
            }
        }
    }
}
