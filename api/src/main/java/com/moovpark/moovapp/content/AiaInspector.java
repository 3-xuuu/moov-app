package com.moovpark.moovapp.content;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

import javax.xml.XMLConstants;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.parsers.SAXParserFactory;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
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
 * Đọc cấu trúc của một file {@code .aia} (dự án App Inventor làm NGOÀI app) KHÔNG TIN file, để Buddy góp ý (Nhóm 11, K12 bước 2). Hàm thuần: không đụng DB hay đĩa, không bao giờ ghi file ra ngoài
 * bộ nhớ (zip được đọc theo luồng, không bung ra thư mục nào nên zip-slip không có đích để ghi; tên mục vẫn bị kiểm để file lạ bị từ chối sớm). Kết quả chỉ là bản TÓM TẮT cấu trúc ({@link Summary}):
 * số màn hình, thành phần theo loại, sự kiện, số khối theo loại. KHÔNG có tên dự án, tên thành phần, giá trị thuộc tính (chữ em gõ), tên file tài nguyên hay nội dung tài nguyên.
 *
 * <p>Luật:</p>
 * <ul>
 *   <li>Zip là đầu vào do người dùng đưa: đọc bằng {@link ZipInputStream} và ĐẾM byte giải nén thật (không tin kích thước khai trong tiêu đề). Tối đa {@value #MAX_ENTRIES} mục, mỗi mục tối đa
 *   {@value #MAX_ENTRY_BYTES} byte, tổng tối đa {@value #MAX_TOTAL_BYTES} byte, tỉ lệ nén tối đa {@value #MAX_RATIO} (zip bomb).</li>
 *   <li>Tên mục: không rỗng, không tuyệt đối, không có {@code ..}, không có {@code \}, ký tự NUL hay dấu {@code :} (zip-slip); trùng tên bị từ chối.</li>
 *   <li>CHỈ {@code .scm} (thiết kế, JSON bọc trong {@code #|$JSON ... |#}) và {@code .bky} (khối, XML) được đọc, mỗi file tối đa {@value #MAX_SOURCE_BYTES} byte; mọi mục khác (tài nguyên, thuộc tính
 *   dự án, thư viện ngoài) chỉ được ĐẾM byte rồi bỏ.</li>
 *   <li>XML đọc bằng SAX với DOCTYPE bị cấm hẳn, thực thể ngoài tắt, XInclude tắt, {@code FEATURE_SECURE_PROCESSING} bật (XXE, billion laughs); độ sâu và số khối có trần.</li>
 * </ul>
 */
public final class AiaInspector {

    public static final int MAX_ENTRIES = 500;
    public static final long MAX_ENTRY_BYTES = 10L * 1024 * 1024;
    public static final long MAX_TOTAL_BYTES = 40L * 1024 * 1024;
    public static final int MAX_RATIO = 100;
    public static final int MAX_SOURCE_BYTES = 2 * 1024 * 1024;
    /** Số màn hình tối đa (App Inventor cho nhiều màn hình; dự án thật hiếm khi quá vài chục). */
    public static final int MAX_SCREENS = 30;
    public static final int MAX_BLOCKS = 50_000;
    static final int MAX_DEPTH = 400;
    /** Tối đa bấy nhiêu loại thành phần, sự kiện và loại khối khác nhau trong bản tóm tắt: dự án lạ không làm bản tóm tắt phình. */
    public static final int MAX_KEYS = 80;
    /** Trần cây khối chi tiết gửi Buddy (cùng trần với Sân khấu Khối). */
    public static final int MAX_TREE_NODES = 400;
    public static final int MAX_TREE_DEPTH = 64;
    private static final JsonNodeFactory F = JsonNodeFactory.instance;
    private static final Pattern SAFE_INPUT = Pattern.compile("[A-Za-z0-9_]{1,40}");
    private static final Pattern SAFE_FIELD = Pattern.compile("[A-Za-z][A-Za-z0-9_]{0,39}");

    /** Nhỏ hơn mức này thì tỉ lệ nén không có nghĩa (mục vài chục byte nén ra vài nghìn không phải bom). */
    private static final long RATIO_FLOOR_BYTES = 64 * 1024;
    // Chỉ id dạng cố định của App Inventor đi vào bản tóm tắt: loại thành phần ({@code Button}), tên sự kiện và kiểu khối ({@code controls_if}). Tên em đặt không khớp mẫu nên không bao giờ qua.
    private static final Pattern TYPE_ID = Pattern.compile("[A-Z][A-Za-z0-9]{0,29}");
    private static final Pattern EVENT_ID = Pattern.compile("[A-Za-z][A-Za-z0-9]{0,39}");
    private static final Pattern BLOCK_TYPE = Pattern.compile("[a-z][a-z0-9_]{0,39}");

    private static final ObjectMapper JSON = new ObjectMapper(JsonFactory.builder()
            .streamReadConstraints(StreamReadConstraints.builder()
                    .maxNestingDepth(64)
                    .maxStringLength(MAX_SOURCE_BYTES)
                    .maxNameLength(256)
                    .maxDocumentLength(MAX_SOURCE_BYTES)
                    .build())
            .build());

    private AiaInspector() {
    }

    /**
     * @param screens số màn hình ({@code .scm}); @param blocks tổng số khối; @param components số thành phần theo loại ({@code Button=3}); @param events sự kiện đã xử lý dạng
     *                {@code Button.Click} (cùng dạng với rubric của bài Xưởng App); @param blockTypes số khối theo kiểu ({@code controls_if=2}); @param blockTree cây khối chi tiết đã lọc
     *                chữ/số, ẩn danh màn hình ({@code block_tree})
     */
    public record Summary(int screens, int blocks, Map<String, Integer> components, List<String> events, Map<String, Integer> blockTypes,
                          @JsonProperty("block_tree") JsonNode blockTree) {
        public Summary(int screens, int blocks, Map<String, Integer> components, List<String> events, Map<String, Integer> blockTypes) {
            this(screens, blocks, components, events, blockTypes, F.objectNode());
        }
    }

    /** File không hợp lệ; {@code reason} là mã ngắn cho log và test, {@code getMessage()} là câu cho người dùng. */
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

    /** @param compressedSize cỡ file zip (byte), để chặn tỉ lệ nén bất thường của cả file; 0 hay âm là không biết */
    public static Summary inspect(InputStream zip, long compressedSize) {
        Set<String> names = new HashSet<>();
        Map<String, Integer> components = new TreeMap<>();
        Set<String> events = new TreeSet<>();
        Map<String, Integer> blockTypes = new TreeMap<>();
        ArrayNode treeTargets = F.arrayNode();
        int[] treeNodes = {0};
        boolean[] treeTruncated = {false};
        int blockFiles = 0;
        int screens = 0;
        int blocks = 0;
        long total = 0;
        try (ZipInputStream in = new ZipInputStream(zip)) {
            ZipEntry entry;
            byte[] buffer = new byte[16 * 1024];
            while ((entry = in.getNextEntry()) != null) {
                if (names.size() >= MAX_ENTRIES) {
                    throw new Invalid("ENTRIES", "Dự án có quá nhiều tệp (tối đa " + MAX_ENTRIES + ").");
                }
                String name = entry.getName();
                checkName(name);
                if (!names.add(name)) {
                    throw new Invalid("ENTRY_DUPLICATE", "Dự án có tệp trùng tên.");
                }
                if (entry.isDirectory()) {
                    continue;
                }
                String lower = name.toLowerCase(java.util.Locale.ROOT);
                boolean scm = lower.endsWith(".scm");
                boolean bky = lower.endsWith(".bky");
                long limit = scm || bky ? MAX_SOURCE_BYTES : MAX_ENTRY_BYTES;
                // Chỉ .scm và .bky được giữ lại trong bộ nhớ; mục khác chỉ đếm byte.
                ByteArrayOutputStream kept = scm || bky ? new ByteArrayOutputStream() : null;
                long size = 0;
                int read;
                while ((read = in.read(buffer)) > 0) {
                    size += read;
                    total += read;
                    if (size > limit) {
                        throw new Invalid("ENTRY_SIZE", scm || bky ? "Một tệp thiết kế hay khối quá lớn." : "Một tệp trong dự án quá lớn.");
                    }
                    if (total > MAX_TOTAL_BYTES) {
                        throw new Invalid("TOTAL_SIZE", "Dự án giải nén ra quá lớn.");
                    }
                    if (kept != null) {
                        kept.write(buffer, 0, read);
                    }
                }
                // Cỡ nén của mục chỉ biết sau khi đọc hết mục (ZipInputStream điền lúc đó); -1 nếu không biết thì để tỉ lệ tổng ở dưới chặn.
                long compressed = entry.getCompressedSize();
                if (size > RATIO_FLOOR_BYTES && compressed > 0 && size / compressed > MAX_RATIO) {
                    throw new Invalid("RATIO", "Dự án nén bất thường.");
                }
                if (scm) {
                    if (++screens > MAX_SCREENS) {
                        throw new Invalid("SCREENS", "Dự án có quá nhiều màn hình (tối đa " + MAX_SCREENS + ").");
                    }
                    readScreen(kept.toByteArray(), components);
                } else if (bky) {
                    ArrayNode scripts = F.arrayNode();
                    blocks += readBlocks(kept.toByteArray(), blockTypes, events, MAX_BLOCKS - blocks, scripts, treeNodes, treeTruncated);
                    treeTargets.addObject().put("id", "screen_" + (++blockFiles)).put("kind", "screen").set("scripts", scripts);
                }
            }
        } catch (IOException e) {
            // ZipException (zip hỏng, kiểu nén lạ, mục lưu thẳng kèm data descriptor...) và đứt luồng cùng một câu.
            throw new Invalid("ZIP", "Tệp không phải dự án .aia hợp lệ.");
        }
        if (screens == 0) {
            throw new Invalid("NO_SCREEN", "Thiếu màn hình (.scm): đây không phải dự án App Inventor.");
        }
        if (compressedSize > 0 && total > RATIO_FLOOR_BYTES && total / compressedSize > MAX_RATIO) {
            throw new Invalid("RATIO", "Dự án nén bất thường.");
        }
        ObjectNode tree = F.objectNode().put("format", "moov-block-tree-v1").put("truncated", treeTruncated[0]);
        tree.set("targets", treeTargets);
        return new Summary(screens, blocks, cap(components), List.copyOf(events.stream().limit(MAX_KEYS).toList()), cap(blockTypes), tree);
    }

    /** Zip-slip: tên mục có đường dẫn tuyệt đối, {@code ..}, dấu {@code \} hay NUL bị từ chối ngay cả khi ta không ghi file nào. */
    static void checkName(String name) {
        if (name == null || name.isEmpty() || name.length() > 260 || name.startsWith("/") || name.indexOf('\\') >= 0 || name.indexOf('\0') >= 0 || name.indexOf(':') >= 0) {
            throw new Invalid("ENTRY_NAME", "Dự án có tệp không hợp lệ.");
        }
        for (String part : name.split("/", -1)) {
            if (part.equals("..")) {
                throw new Invalid("ENTRY_NAME", "Dự án có tệp không hợp lệ.");
            }
        }
    }

    /** {@code .scm} là JSON bọc trong chú thích {@code #|$JSON ... |#}: lấy từ dấu ngoặc nhọn mở đầu tiên tới dấu ngoặc nhọn đóng cuối cùng rồi đếm loại thành phần ({@code $Type}), bỏ mọi thứ khác. */
    private static void readScreen(byte[] scm, Map<String, Integer> components) {
        String text = new String(scm, StandardCharsets.UTF_8);
        int start = text.indexOf('{');
        int end = text.lastIndexOf('}');
        if (start < 0 || end <= start) {
            throw new Invalid("SCM", "Một tệp thiết kế (.scm) không hợp lệ.");
        }
        JsonNode root;
        try {
            root = JSON.readTree(text.substring(start, end + 1));
        } catch (IOException e) {
            throw new Invalid("SCM", "Một tệp thiết kế (.scm) không hợp lệ.");
        }
        JsonNode form = root.path("Properties");
        if (!form.isObject() || !"Form".equals(form.path("$Type").asText())) {
            throw new Invalid("SCM", "Một tệp thiết kế (.scm) không hợp lệ.");
        }
        count(components, "Form");
        walk(form.path("$Components"), components, 0);
    }

    private static void walk(JsonNode list, Map<String, Integer> components, int depth) {
        if (!list.isArray()) {
            return;
        }
        if (depth > 64) {
            throw new Invalid("SCM", "Một tệp thiết kế (.scm) lồng quá sâu.");
        }
        for (JsonNode component : list) {
            String type = component.path("$Type").asText("");
            // Thành phần mở rộng (extension) có tên kiểu dạng gói ({@code com.foo.Bar}) không qua mẫu: gộp vào "Extension".
            count(components, TYPE_ID.matcher(type).matches() ? type : "Extension");
            walk(component.path("$Components"), components, depth + 1);
        }
    }

    private static void count(Map<String, Integer> target, String key) {
        target.merge(key, 1, Integer::sum);
    }

    /** {@code .bky}: XML của Blockly. Đếm khối theo kiểu, gom sự kiện thành {@code Type.Event}, và dựng cây khối đã lọc chữ/số. @return số khối đã đọc */
    private static int readBlocks(byte[] bky, Map<String, Integer> blockTypes, Set<String> events, int budget, ArrayNode scripts, int[] treeNodes, boolean[] treeTruncated) {
        BlockCounter handler = new BlockCounter(blockTypes, events, budget, scripts, treeNodes, treeTruncated);
        try {
            SAXParserFactory factory = SAXParserFactory.newInstance();
            factory.setNamespaceAware(false);
            factory.setXIncludeAware(false);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            // DOCTYPE bị cấm hẳn: Blockly không cần nó, và đó là cửa của XXE và "billion laughs".
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
            org.xml.sax.XMLReader reader = factory.newSAXParser().getXMLReader();
            reader.setContentHandler(handler);
            // Mọi thực thể ngoài (nếu còn lọt) phân giải thành rỗng thay vì mở file hay mạng.
            reader.setEntityResolver((publicId, systemId) -> new InputSource(new ByteArrayInputStream(new byte[0])));
            reader.parse(new InputSource(new ByteArrayInputStream(bky)));
        } catch (ParserConfigurationException e) {
            throw new IllegalStateException("Bộ đọc XML không bật được chế độ an toàn", e);
        } catch (SAXException | IOException e) {
            if (e.getCause() instanceof Invalid invalid) {
                throw invalid;
            }
            throw new Invalid("BKY", "Một tệp khối (.bky) không hợp lệ.");
        }
        return handler.blocks;
    }

    private static Map<String, Integer> cap(Map<String, Integer> map) {
        Map<String, Integer> out = new TreeMap<>();
        map.entrySet().stream().limit(MAX_KEYS).forEach(e -> out.put(e.getKey(), e.getValue()));
        return Map.copyOf(out);
    }

    /**
     * Cây khối của dự án Xưởng App đã chuẩn hoá ({@code AppProjects.Checked.blocks}): chỉ giữ loại khối/opcode, tên input cố định và quan hệ cha-con; KHÔNG giữ
     * tên thành phần, tên biến, chữ, số hay giá trị em gõ. Dùng chung cho bản đã lưu và file .aia.
     */
    public static ObjectNode blockTree(JsonNode blocks) {
        ArrayNode scripts = F.arrayNode();
        int[] nodes = {0};
        boolean[] truncated = {false};
        if (blocks != null && blocks.isArray()) {
            for (JsonNode block : blocks) {
                if (nodes[0] >= MAX_TREE_NODES) {
                    truncated[0] = true;
                    break;
                }
                JsonNode node = appNode(block, nodes, truncated, 0);
                if (node != null) {
                    scripts.add(node);
                }
            }
        }
        ObjectNode root = F.objectNode().put("format", "moov-block-tree-v1").put("truncated", truncated[0]);
        root.set("targets", F.arrayNode().add(F.objectNode().put("id", "screen_1").put("kind", "screen").set("scripts", scripts)));
        return root;
    }

    private static JsonNode appNode(JsonNode block, int[] nodes, boolean[] truncated, int depth) {
        if (block == null || !block.isObject() || depth > MAX_TREE_DEPTH || nodes[0] >= MAX_TREE_NODES) {
            truncated[0] = true;
            return null;
        }
        nodes[0]++;
        String type = block.path("type").asText("");
        ObjectNode out = F.objectNode();
        if (type.equals("declare")) {
            out.put("opcode", "declare");
            JsonNode value = block.get("value");
            if (value != null && value.isObject()) {
                JsonNode child = appStatementOrExpr(value, nodes, truncated, depth + 1);
                if (child != null) {
                    out.putObject("inputs").set("value", child);
                }
            }
        } else if (type.equals("proc_def")) {
            out.put("opcode", "proc_def");
            JsonNode body = appBlocks(block.get("body"), nodes, truncated, depth + 1);
            if (body != null) {
                out.set("inputs", F.objectNode().set("body", body));
            }
        } else if (type.equals("event")) {
            out.put("opcode", "event");
            String event = block.path("event").asText("");
            if (EVENT_ID.matcher(event).matches()) {
                out.put("event", event);
            }
            JsonNode body = appBlocks(block.get("body"), nodes, truncated, depth + 1);
            if (body != null) {
                out.set("inputs", F.objectNode().set("body", body));
            }
        } else {
            return appStatementOrExpr(block, nodes, truncated, depth);
        }
        return out;
    }

    private static JsonNode appBlocks(JsonNode list, int[] nodes, boolean[] truncated, int depth) {
        if (list == null || !list.isArray()) {
            return null;
        }
        ObjectNode container = F.objectNode();
        ArrayNode blocks = container.putArray("blocks");
        for (JsonNode block : list) {
            if (nodes[0] >= MAX_TREE_NODES) {
                truncated[0] = true;
                break;
            }
            JsonNode node = appStatementOrExpr(block, nodes, truncated, depth + 1);
            if (node != null) {
                blocks.add(node);
            }
        }
        return container;
    }

    private static JsonNode appStatementOrExpr(JsonNode block, int[] nodes, boolean[] truncated, int depth) {
        if (block == null || !block.isObject() || depth > MAX_TREE_DEPTH || nodes[0] >= MAX_TREE_NODES) {
            truncated[0] = true;
            return null;
        }
        nodes[0]++;
        String type = block.path("type").asText("");
        if (!BLOCK_TYPE.matcher(type).matches()) {
            return F.objectNode().put("opcode", "other");
        }
        ObjectNode out = F.objectNode().put("opcode", type);
        switch (type) {
            case "num" -> out.removeAll().put("kind", "number");
            case "text" -> out.removeAll().put("kind", "text");
            case "bool" -> out.removeAll().put("kind", "bool");
            case "get_var" -> out.removeAll().put("kind", "variable");
            case "set_prop" -> copySafeName(out, "prop", block.path("prop"));
            case "call" -> copySafeName(out, "method", block.path("method"));
            case "get_prop" -> copySafeName(out, "prop", block.path("prop"));
            case "math", "compare", "logic" -> copySafeName(out, "op", block.path("op"));
            case "event" -> {
                String event = block.path("event").asText("");
                if (EVENT_ID.matcher(event).matches()) {
                    out.put("event", event);
                }
            }
            case "declare" -> { }
            case "proc_def" -> {
                JsonNode body = appBlocks(block.get("body"), nodes, truncated, depth + 1);
                if (body != null) {
                    out.set("body", body);
                }
            }
            default -> { }
        }
        ObjectNode inputs = F.objectNode();
        copyAppInput(inputs, "value", block.get("value"), nodes, truncated, depth + 1);
        copyAppInput(inputs, "cond", block.get("cond"), nodes, truncated, depth + 1);
        copyAppInput(inputs, "times", block.get("times"), nodes, truncated, depth + 1);
        copyAppInput(inputs, "a", block.get("a"), nodes, truncated, depth + 1);
        copyAppInput(inputs, "b", block.get("b"), nodes, truncated, depth + 1);
        copyAppInput(inputs, "item", block.get("item"), nodes, truncated, depth + 1);
        copyAppInput(inputs, "index", block.get("index"), nodes, truncated, depth + 1);
        copyAppInput(inputs, "tag", block.get("tag"), nodes, truncated, depth + 1);
        copyAppInput(inputs, "fallback", block.get("fallback"), nodes, truncated, depth + 1);
        copyAppInput(inputs, "from", block.get("from"), nodes, truncated, depth + 1);
        copyAppInput(inputs, "to", block.get("to"), nodes, truncated, depth + 1);
        copyAppList(inputs, "args", block.get("args"), nodes, truncated, depth + 1);
        copyAppList(inputs, "parts", block.get("parts"), nodes, truncated, depth + 1);
        copyAppList(inputs, "items", block.get("items"), nodes, truncated, depth + 1);
        for (String key : List.of("then", "else")) {
            JsonNode body = appBlocks(block.get(key), nodes, truncated, depth + 1);
            if (body != null) {
                inputs.set(key, body);
            }
        }
        JsonNode body = appBlocks(block.get("body"), nodes, truncated, depth + 1);
        if (body != null) {
            inputs.set("body", body);
        }
        if (!inputs.isEmpty()) {
            out.set("inputs", inputs);
        }
        return out;
    }

    private static void copySafeName(ObjectNode out, String key, JsonNode value) {
        if (value.isTextual() && SAFE_FIELD.matcher(value.asText()).matches()) {
            out.put(key, value.asText());
        }
    }

    private static void copyAppInput(ObjectNode inputs, String name, JsonNode value, int[] nodes, boolean[] truncated, int depth) {
        if (value == null || !value.isObject()) {
            return;
        }
        JsonNode node = appStatementOrExpr(value, nodes, truncated, depth);
        if (node != null) {
            inputs.set(name, node);
        }
    }

    private static void copyAppList(ObjectNode inputs, String name, JsonNode list, int[] nodes, boolean[] truncated, int depth) {
        if (list == null || !list.isArray()) {
            return;
        }
        ArrayNode out = F.arrayNode();
        for (JsonNode item : list) {
            JsonNode node = appStatementOrExpr(item, nodes, truncated, depth);
            if (node != null) {
                out.add(node);
            }
        }
        if (!out.isEmpty()) {
            inputs.set(name, out);
        }
    }

    /** Bộ đếm khối và dựng cây khối theo luồng SAX; cây bị chặn trần nên XML lớn không ăn bộ nhớ ngoài số nút. */
    private static final class BlockCounter extends DefaultHandler {
        private final Map<String, Integer> blockTypes;
        private final Set<String> events;
        private final int budget;
        private final ArrayNode scripts;
        private final int[] treeNodes;
        private final boolean[] treeTruncated;
        private final List<Elem> elements = new ArrayList<>();
        private final List<ObjectNode> blockStack = new ArrayList<>();
        private int blocks;
        private int depth;

        private static final class Elem {
            final String tag;
            final String name;
            final ObjectNode block;
            Elem(String tag, String name, ObjectNode block) {
                this.tag = tag;
                this.name = name;
                this.block = block;
            }
        }

        BlockCounter(Map<String, Integer> blockTypes, Set<String> events, int budget, ArrayNode scripts, int[] treeNodes, boolean[] treeTruncated) {
            this.blockTypes = blockTypes;
            this.events = events;
            this.budget = budget;
            this.scripts = scripts;
            this.treeNodes = treeNodes;
            this.treeTruncated = treeTruncated;
        }

        @Override
        public void startElement(String uri, String localName, String qName, Attributes attributes) throws SAXException {
            if (++depth > MAX_DEPTH) {
                throw new SAXException(new Invalid("BKY_DEPTH", "Một tệp khối (.bky) lồng quá sâu."));
            }
            String tag = qName == null ? "" : qName;
            String name = attributes.getValue("name");
            ObjectNode created = null;
            if (tag.equals("block")) {
                if (++blocks > budget) {
                    throw new SAXException(new Invalid("BLOCKS", "Dự án có quá nhiều khối (tối đa " + MAX_BLOCKS + ")."));
                }
                String type = attributes.getValue("type");
                // Kiểu khối lạ (không khớp mẫu) vẫn được đếm vào tổng, chỉ không có tên trong bản tóm tắt.
                if (type != null && BLOCK_TYPE.matcher(type).matches()) {
                    blockTypes.merge(type, 1, Integer::sum);
                }
                created = startBlock(type, attributes);
            }
            elements.add(new Elem(tag, name, created));
            if (tag.equals("block")) {
                blockStack.add(created);
            } else if (tag.equals("mutation")) {
                mutation(attributes);
            }
        }

        private ObjectNode startBlock(String type, Attributes attributes) {
            if (treeNodes[0] >= MAX_TREE_NODES || blockStack.size() > MAX_TREE_DEPTH) {
                treeTruncated[0] = true;
                return null;
            }
            ObjectNode node = F.objectNode().put("opcode", type != null && BLOCK_TYPE.matcher(type).matches() ? type : "other");
            String parentTag = elements.isEmpty() ? "" : elements.getLast().tag;
            ObjectNode owner = blockStack.isEmpty() ? null : blockStack.getLast();
            if (owner != null && parentTag.equals("value")) {
                String key = elements.getLast().name;
                if (key != null && SAFE_INPUT.matcher(key).matches()) {
                    ObjectNode inputs = objectChild(owner, "inputs");
                    inputs.set(key, node);
                }
            } else if (owner != null && parentTag.equals("statement")) {
                String key = elements.getLast().name;
                if (key != null && SAFE_INPUT.matcher(key).matches()) {
                    ObjectNode inputs = objectChild(owner, "inputs");
                    ObjectNode container = objectChild(inputs, key);
                    arrayChild(container, "blocks").add(node);
                }
            } else if (owner != null && parentTag.equals("next")) {
                owner.set("next", node);
            } else if (owner == null && (parentTag.isEmpty() || parentTag.equals("xml"))) {
                scripts.add(node);
            }
            treeNodes[0]++;
            return node;
        }

        private void mutation(Attributes attributes) {
            if (blockStack.isEmpty()) {
                return;
            }
            ObjectNode block = blockStack.getLast();
            if (block == null) {
                return;
            }
            String component = attributes.getValue("component_type");
            String event = attributes.getValue("event_name");
            if (component != null && event != null && TYPE_ID.matcher(component).matches() && EVENT_ID.matcher(event).matches()) {
                events.add(component + "." + event);
            }
            ObjectNode mutation = F.objectNode();
            for (String key : List.of("component_type", "event_name", "method_name", "property_name", "set_or_get")) {
                String value = attributes.getValue(key);
                if (value != null && SAFE_FIELD.matcher(value).matches()) {
                    mutation.put(key, value);
                }
            }
            if (!mutation.isEmpty()) {
                block.set("mutation", mutation);
            }
        }

        private static ObjectNode objectChild(ObjectNode parent, String key) {
            JsonNode existing = parent.get(key);
            if (existing != null && existing.isObject()) {
                return (ObjectNode) existing;
            }
            return parent.putObject(key);
        }

        private static ArrayNode arrayChild(ObjectNode parent, String key) {
            JsonNode existing = parent.get(key);
            if (existing != null && existing.isArray()) {
                return (ArrayNode) existing;
            }
            return parent.putArray(key);
        }

        @Override
        public void endElement(String uri, String localName, String qName) {
            String tag = qName == null ? "" : qName;
            if (!elements.isEmpty()) {
                elements.removeLast();
            }
            if (tag.equals("block") && !blockStack.isEmpty()) {
                blockStack.removeLast();
            }
            depth--;
        }
    }
}
