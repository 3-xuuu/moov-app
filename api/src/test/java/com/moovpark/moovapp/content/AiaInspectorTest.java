package com.moovpark.moovapp.content;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

/** {@link AiaInspector}: tóm tắt cấu trúc, và các cửa tấn công của một file zip do người dùng đưa (zip-slip, zip bomb, XXE, billion laughs). */
class AiaInspectorTest {

    private static final String SCM = "#|\n$JSON\n{\"authURL\":[\"ai2.appinventor.mit.edu\"],\"YaVersion\":\"208\",\"Source\":\"Form\",\"Properties\":{\"$Name\":\"Screen1\",\"$Type\":\"Form\",\"$Version\":\"27\","
            + "\"AppName\":\"BiMat-Nguyen-0901234567\",\"Title\":\"Số của Na 0901234567\",\"$Components\":["
            + "{\"$Name\":\"NutCuaNa\",\"$Type\":\"Button\",\"$Version\":\"6\",\"Text\":\"Gọi Na 0901234567\"},"
            + "{\"$Name\":\"Khung\",\"$Type\":\"HorizontalArrangement\",\"$Version\":\"4\",\"$Components\":[{\"$Name\":\"Nhan1\",\"$Type\":\"Label\",\"$Version\":\"5\",\"Text\":\"na@example.com\"}]},"
            + "{\"$Name\":\"Ext1\",\"$Type\":\"com.example.Thing\",\"$Version\":\"1\"}]}}\n|#";
    private static final String BKY = "<xml xmlns=\"http://www.w3.org/1999/xhtml\"><block type=\"component_event\" id=\"a\" x=\"10\" y=\"10\">"
            + "<mutation component_type=\"Button\" is_generic=\"false\" instance_name=\"NutCuaNa\" event_name=\"Click\"></mutation><field name=\"COMPONENT_SELECTOR\">NutCuaNa</field>"
            + "<statement name=\"DO\"><block type=\"component_set_get\" id=\"b\"><mutation component_type=\"Label\" set_or_get=\"set\" property_name=\"Text\" instance_name=\"Nhan1\"></mutation>"
            + "<value name=\"VALUE\"><block type=\"text\" id=\"c\"><field name=\"TEXT\">Số của Na 0901234567</field></block></value></block></statement></block>"
            + "<block type=\"controls_if\" id=\"d\"></block></xml>";

    private static byte[] zip(Map<String, byte[]> entries) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (ZipOutputStream out = new ZipOutputStream(bytes)) {
                for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                    out.putNextEntry(new ZipEntry(entry.getKey()));
                    out.write(entry.getValue());
                    out.closeEntry();
                }
            }
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Map<String, byte[]> project() {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("youngandroidproject/project.properties", "name=BiMat\n".getBytes(StandardCharsets.UTF_8));
        entries.put("src/appinventor/ai_na/BiMat/Screen1.scm", SCM.getBytes(StandardCharsets.UTF_8));
        entries.put("src/appinventor/ai_na/BiMat/Screen1.bky", BKY.getBytes(StandardCharsets.UTF_8));
        entries.put("assets/anh-cua-na.png", new byte[]{1, 2, 3});
        return entries;
    }

    private static AiaInspector.Summary inspect(byte[] file) {
        return AiaInspector.inspect(new ByteArrayInputStream(file), file.length);
    }

    private static String reason(byte[] file) {
        try {
            inspect(file);
        } catch (AiaInspector.Invalid e) {
            return e.reason();
        }
        return "ACCEPTED";
    }

    @Test
    void summarisesStructureOnlyAndNeverCarriesNamesTypedTextOrAssets() {
        AiaInspector.Summary summary = inspect(zip(project()));
        assertThat(summary.screens()).isEqualTo(1);
        assertThat(summary.components()).containsEntry("Button", 1).containsEntry("Label", 1).containsEntry("HorizontalArrangement", 1).containsEntry("Form", 1).containsEntry("Extension", 1);
        assertThat(summary.events()).containsExactly("Button.Click");
        assertThat(summary.blocks()).isEqualTo(4);
        assertThat(summary.blockTypes()).containsEntry("component_event", 1).containsEntry("text", 1).containsEntry("controls_if", 1);
        com.fasterxml.jackson.databind.JsonNode tree = summary.blockTree();
        assertThat(tree.path("format").asText()).isEqualTo("moov-block-tree-v1");
        assertThat(tree.at("/targets/0/id").asText()).isEqualTo("screen_1");
        assertThat(tree.at("/targets/0/scripts/0/opcode").asText()).isEqualTo("component_event");
        assertThat(tree.at("/targets/0/scripts/0/mutation/component_type").asText()).isEqualTo("Button");
        assertThat(tree.at("/targets/0/scripts/0/inputs/DO/blocks/0/opcode").asText()).isEqualTo("component_set_get");
        assertThat(tree.at("/targets/0/scripts/0/inputs/DO/blocks/0/inputs/VALUE/opcode").asText()).isEqualTo("text");
        assertThat(tree.at("/targets/0/scripts/1/opcode").asText()).isEqualTo("controls_if");
        String all = summary.toString();
        assertThat(all).doesNotContain("0901234567").doesNotContain("NutCuaNa").doesNotContain("Nhan1").doesNotContain("na@example.com").doesNotContain("BiMat").doesNotContain("anh-cua-na")
                .doesNotContain("ai_na").doesNotContain("Gọi Na").doesNotContain("com.example");
    }

    @Test
    void theSavedProjectBlockTreeKeepsStructureAndScrubsNamesTextAndNumbers() throws Exception {
        com.fasterxml.jackson.databind.JsonNode blocks = new com.fasterxml.jackson.databind.ObjectMapper().readTree("["
                + "{\"type\":\"declare\",\"name\":\"mySecret\",\"value\":{\"type\":\"text\",\"value\":\"Xin chào Na 0901234567\"}},"
                + "{\"type\":\"event\",\"component\":\"NutCuaNa\",\"event\":\"Click\",\"body\":["
                + "{\"type\":\"if\",\"cond\":{\"type\":\"compare\",\"op\":\"EQ\",\"a\":{\"type\":\"get_var\",\"name\":\"mySecret\"},\"b\":{\"type\":\"num\",\"value\":42}},"
                + "\"then\":[{\"type\":\"set_prop\",\"component\":\"Nhan1\",\"prop\":\"Text\",\"value\":{\"type\":\"text\",\"value\":\"Bí mật\"}}],\"else\":[]}]}]");
        com.fasterxml.jackson.databind.JsonNode tree = AiaInspector.blockTree(blocks);
        assertThat(tree.path("format").asText()).isEqualTo("moov-block-tree-v1");
        assertThat(tree.at("/targets/0/scripts/0/opcode").asText()).isEqualTo("declare");
        assertThat(tree.at("/targets/0/scripts/0/inputs/value/kind").asText()).isEqualTo("text");
        assertThat(tree.at("/targets/0/scripts/1/opcode").asText()).isEqualTo("event");
        assertThat(tree.at("/targets/0/scripts/1/event").asText()).isEqualTo("Click");
        assertThat(tree.at("/targets/0/scripts/1/inputs/body/blocks/0/opcode").asText()).isEqualTo("if");
        assertThat(tree.at("/targets/0/scripts/1/inputs/body/blocks/0/inputs/cond/inputs/a/kind").asText()).isEqualTo("variable");
        assertThat(tree.at("/targets/0/scripts/1/inputs/body/blocks/0/inputs/cond/inputs/b/kind").asText()).isEqualTo("number");
        assertThat(tree.at("/targets/0/scripts/1/inputs/body/blocks/0/inputs/then/blocks/0/prop").asText()).isEqualTo("Text");
        String all = tree.toString();
        assertThat(all).doesNotContain("mySecret").doesNotContain("0901234567").doesNotContain("Xin chào").doesNotContain("Bí mật").doesNotContain("NutCuaNa")
                .doesNotContain("Nhan1").doesNotContain("42");
    }

    @Test
    void zipSlipAndOddEntryNamesAreRefusedEvenThoughNothingIsWritten() {
        for (String name : new String[]{"../evil.scm", "src/../../evil.bky", "/etc/passwd", "a\\b.scm", "C:/x.scm", "src/\u0000x.scm"}) {
            Map<String, byte[]> entries = project();
            entries.put(name, new byte[]{1});
            assertThat(reason(zip(entries))).as(name).isEqualTo("ENTRY_NAME");
        }
    }

    @Test
    void duplicateEntriesAndTooManyEntriesAreRefused() throws IOException {
        // ZipOutputStream không cho hai mục cùng tên: dựng thủ công bằng cách đổi tên một mục sau khi ghi.
        byte[] original = zip(Map.of("src/a/Screen1.scm", SCM.getBytes(StandardCharsets.UTF_8), "src/a/Screen2.scm", SCM.getBytes(StandardCharsets.UTF_8)));
        String text = new String(original, StandardCharsets.ISO_8859_1).replace("Screen2.scm", "Screen1.scm");
        assertThat(reason(text.getBytes(StandardCharsets.ISO_8859_1))).isEqualTo("ENTRY_DUPLICATE");

        Map<String, byte[]> many = project();
        for (int i = 0; i < AiaInspector.MAX_ENTRIES; i++) {
            many.put("assets/f" + i + ".txt", new byte[]{1});
        }
        assertThat(reason(zip(many))).isEqualTo("ENTRIES");
    }

    @Test
    void zipBombsAreStoppedByTheCountedUncompressedBytesNotTheHeader() {
        // Một mục tài nguyên giải nén quá trần từng mục (11 MiB toàn số 0 chỉ nén còn vài chục KB).
        Map<String, byte[]> big = project();
        big.put("assets/bom.bin", new byte[(int) AiaInspector.MAX_ENTRY_BYTES + 1]);
        assertThat(reason(zip(big))).isEqualTo("ENTRY_SIZE");

        // Mỗi mục dưới trần nhưng tổng quá trần: 5 x 9 MiB.
        Map<String, byte[]> total = project();
        for (int i = 0; i < 5; i++) {
            total.put("assets/p" + i + ".bin", new byte[9 * 1024 * 1024]);
        }
        assertThat(reason(zip(total))).isIn("TOTAL_SIZE", "RATIO");

        // Tỉ lệ nén bất thường ở một mục vừa phải (3 MiB số 0).
        Map<String, byte[]> ratio = project();
        ratio.put("assets/z.bin", new byte[3 * 1024 * 1024]);
        assertThat(reason(zip(ratio))).isEqualTo("RATIO");

        // .scm hay .bky quá 2 MiB bị chặn dù chỉ là chữ.
        Map<String, byte[]> source = project();
        source.put("src/a/Screen2.bky", ("<xml>" + " ".repeat(AiaInspector.MAX_SOURCE_BYTES) + "</xml>").getBytes(StandardCharsets.UTF_8));
        assertThat(reason(zip(source))).isEqualTo("ENTRY_SIZE");
    }

    @Test
    void anExternalEntityInTheBlocksFileIsNeverResolved() {
        String xxe = "<?xml version=\"1.0\"?><!DOCTYPE xml [<!ENTITY secret SYSTEM \"file:///etc/passwd\">]><xml><block type=\"text\"><field name=\"TEXT\">&secret;</field></block></xml>";
        Map<String, byte[]> entries = project();
        entries.put("src/appinventor/ai_na/BiMat/Screen1.bky", xxe.getBytes(StandardCharsets.UTF_8));
        // DOCTYPE bị cấm hẳn: không có thực thể nào được dựng, và file bị từ chối.
        assertThat(reason(zip(entries))).isEqualTo("BKY");

        String laughs = "<?xml version=\"1.0\"?><!DOCTYPE lolz [<!ENTITY lol \"lol\"><!ENTITY lol2 \"&lol;&lol;&lol;&lol;&lol;&lol;&lol;&lol;&lol;&lol;\">]><xml>&lol2;</xml>";
        entries.put("src/appinventor/ai_na/BiMat/Screen1.bky", laughs.getBytes(StandardCharsets.UTF_8));
        assertThat(reason(zip(entries))).isEqualTo("BKY");
    }

    @Test
    void brokenOrForeignFilesAreRefusedWithAShortReason() {
        assertThat(reason("không phải zip".getBytes(StandardCharsets.UTF_8))).isIn("ZIP", "NO_SCREEN");
        Map<String, byte[]> noScreen = new LinkedHashMap<>();
        noScreen.put("youngandroidproject/project.properties", new byte[]{1});
        assertThat(reason(zip(noScreen))).isEqualTo("NO_SCREEN");
        Map<String, byte[]> badScm = project();
        badScm.put("src/appinventor/ai_na/BiMat/Screen1.scm", "#|\n$JSON\nkhông phải json\n|#".getBytes(StandardCharsets.UTF_8));
        assertThat(reason(zip(badScm))).isEqualTo("SCM");
        Map<String, byte[]> notForm = project();
        notForm.put("src/appinventor/ai_na/BiMat/Screen1.scm", "#|\n$JSON\n{\"Properties\":{\"$Type\":\"Button\"}}\n|#".getBytes(StandardCharsets.UTF_8));
        assertThat(reason(zip(notForm))).isEqualTo("SCM");
        Map<String, byte[]> badBky = project();
        badBky.put("src/appinventor/ai_na/BiMat/Screen1.bky", "<xml><block></xml>".getBytes(StandardCharsets.UTF_8));
        assertThat(reason(zip(badBky))).isEqualTo("BKY");
        // Chỉ ĐỌC .scm và .bky: một .xml hay .json khác trong zip không bị đọc (kể cả khi hỏng).
        Map<String, byte[]> other = project();
        other.put("assets/data.xml", "<<<không phải xml".getBytes(StandardCharsets.UTF_8));
        assertThat(inspect(zip(other)).screens()).isEqualTo(1);
    }

    @Test
    void deeplyNestedBlocksAreRefused() {
        StringBuilder nested = new StringBuilder("<xml>");
        for (int i = 0; i < AiaInspector.MAX_DEPTH + 10; i++) {
            nested.append("<block type=\"text\">");
        }
        for (int i = 0; i < AiaInspector.MAX_DEPTH + 10; i++) {
            nested.append("</block>");
        }
        nested.append("</xml>");
        Map<String, byte[]> entries = project();
        entries.put("src/appinventor/ai_na/BiMat/Screen1.bky", nested.toString().getBytes(StandardCharsets.UTF_8));
        assertThat(reason(zip(entries))).isEqualTo("BKY_DEPTH");
    }
}
