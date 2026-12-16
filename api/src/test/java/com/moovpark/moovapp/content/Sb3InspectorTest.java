package com.moovpark.moovapp.content;

import com.fasterxml.jackson.databind.JsonNode;
import com.moovpark.moovapp.testsupport.Sb3Fixtures;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Kiểm file .sb3 (Sân khấu Khối): zip bomb, tên mục, extension, costume thiếu. */
class Sb3InspectorTest {

    private static final byte[] SVG = "<svg/>".getBytes(StandardCharsets.UTF_8);

    private static Sb3Inspector.Facts inspect(byte[] zip) {
        return Sb3Inspector.inspect(new ByteArrayInputStream(zip), zip.length);
    }

    private static void rejects(byte[] zip, String reason) {
        assertThatThrownBy(() -> inspect(zip)).isInstanceOfSatisfying(Sb3Inspector.Invalid.class, e -> assertThat(e.reason()).isEqualTo(reason));
    }

    @Test
    void readsSpritesOpcodesAndBlockCount() {
        Sb3Inspector.Facts facts = inspect(Sb3Fixtures.project(List.of("Cat", "Dog"), Map.of("event_whenflagclicked", 1, "motion_movesteps", 3)));
        assertThat(facts.sprites()).containsExactly("Cat", "Dog");
        assertThat(facts.opcodes()).containsEntry("event_whenflagclicked", 1).containsEntry("motion_movesteps", 3);
        assertThat(facts.blocks()).isEqualTo(4);
    }

    @Test
    void theBlockTreeKeepsStructureAndScrubsNamesTextNumbersAndVariables() {
        String blocks = "{\"a\":{\"opcode\":\"event_whenflagclicked\",\"next\":\"b\",\"parent\":null,\"topLevel\":true},"
                + "\"b\":{\"opcode\":\"looks_sayforsecs\",\"parent\":\"a\",\"next\":\"c\",\"inputs\":{\"MESSAGE\":[1,[10,\"Xin chào Na 0901234567\"]],\"SECS\":[1,[4,\"10\"]]}},"
                + "\"c\":{\"opcode\":\"motion_movesteps\",\"parent\":\"b\",\"next\":\"e\",\"inputs\":{\"STEPS\":[3,\"d\",[4,\"10\"]]}},"
                + "\"d\":{\"opcode\":\"operator_add\",\"parent\":\"c\",\"inputs\":{\"NUM1\":[1,[4,\"2\"]],\"NUM2\":[1,[4,\"3\"]]}},"
                + "\"e\":{\"opcode\":\"control_if\",\"parent\":\"c\",\"inputs\":{\"CONDITION\":[3,\"f\",[12,\"myVar\",\"v1\"]],\"SUBSTACK\":[2,\"g\"]}},"
                + "\"f\":{\"opcode\":\"data_variable\",\"parent\":\"e\",\"shadow\":true,\"fields\":{\"VARIABLE\":[\"myVar\",\"v1\"]}},"
                + "\"g\":{\"opcode\":\"looks_say\",\"parent\":\"e\",\"inputs\":{\"MESSAGE\":[1,[10,\"Bí mật\"]]}}}";
        String json = Sb3Fixtures.projectJson(List.of("Na"), Map.of(), "[]", "{}")
                .replace("\"isStage\":false,\"name\":\"Na\",\"blocks\":{}", "\"isStage\":false,\"name\":\"Na\",\"blocks\":" + blocks);
        Sb3Inspector.Facts facts = inspect(Sb3Fixtures.zip(json, Map.of(Sb3Fixtures.SVG, SVG)));
        JsonNode tree = facts.blockTree();
        assertThat(tree.path("format").asText()).isEqualTo("moov-block-tree-v1");
        assertThat(tree.path("truncated").asBoolean()).isFalse();
        assertThat(tree.at("/targets/0/id").asText()).isEqualTo("stage");
        assertThat(tree.at("/targets/1/id").asText()).isEqualTo("sprite_1");
        JsonNode script = tree.at("/targets/1/scripts/0");
        assertThat(script.path("opcode").asText()).isEqualTo("event_whenflagclicked");
        assertThat(script.at("/next/opcode").asText()).isEqualTo("looks_sayforsecs");
        assertThat(script.at("/next/inputs/MESSAGE/kind").asText()).isEqualTo("text");
        assertThat(script.at("/next/inputs/SECS/kind").asText()).isEqualTo("number");
        assertThat(script.at("/next/next/inputs/STEPS/opcode").asText()).isEqualTo("operator_add");
        assertThat(script.at("/next/next/next/inputs/CONDITION/kind").asText()).isEqualTo("variable");
        assertThat(script.at("/next/next/next/inputs/SUBSTACK/blocks/0/opcode").asText()).isEqualTo("looks_say");
        String all = tree.toString();
        assertThat(all).doesNotContain("Na").doesNotContain("0901234567").doesNotContain("Xin chào").doesNotContain("Bí mật").doesNotContain("myVar")
                .doesNotContain("\"10\"").doesNotContain("\"2\"");
        assertThat(new com.fasterxml.jackson.databind.ObjectMapper().valueToTree(facts).at("/block_tree/format").asText()).isEqualTo("moov-block-tree-v1");
    }

    @Test
    void variablesDroppedOnTheWorkspaceAreNotBlocks() {
        String json = Sb3Fixtures.projectJson(List.of("Cat"), Map.of(), "[]", "{}").replaceFirst("\"blocks\":\\{\\},\"costumes\"", "\"blocks\":{\"v\":[12,\"x\",1,1],\"b\":{\"opcode\":\"motion_movesteps\"}},\"costumes\"");
        assertThat(inspect(Sb3Fixtures.zip(json, Map.of(Sb3Fixtures.SVG, SVG))).blocks()).isEqualTo(1);
    }

    @Test
    void notAZipOrWithoutProjectJsonIsRejected() {
        rejects("hello".getBytes(StandardCharsets.UTF_8), "NO_PROJECT");
        rejects(Sb3Fixtures.zip(null, Map.of(Sb3Fixtures.SVG, SVG)), "NO_PROJECT");
        rejects(Sb3Fixtures.zip("{not json", Map.of()), "PROJECT_JSON");
        rejects(Sb3Fixtures.zip("[]", Map.of()), "PROJECT_JSON");
    }

    @Test
    void onlyProjectJsonAndHashedAssetNamesAreAccepted() {
        String json = Sb3Fixtures.projectJson(List.of("Cat"), Map.of(), "[]", "{}");
        for (String name : List.of("../evil.png", "/abs.png", "dir/0123456789abcdef0123456789abcdef.svg", "readme.txt", "0123456789ABCDEF0123456789ABCDEF.svg", "0123456789abcdef.svg", "x.html",
                "0123456789abcdef0123456789abcdef.svg.exe", "0123456789abcdef0123456789abcdef.gif")) {
            Map<String, byte[]> files = new LinkedHashMap<>();
            files.put(Sb3Fixtures.SVG, SVG);
            files.put(name, SVG);
            rejects(Sb3Fixtures.zip(json, files), "ENTRY_NAME");
        }
    }

    @Test
    void duplicateEntryNamesAreRejected() {
        String a = "a".repeat(32) + ".png";
        String b = "b".repeat(32) + ".png";
        Map<String, byte[]> files = new LinkedHashMap<>();
        files.put(Sb3Fixtures.SVG, SVG);
        files.put(a, SVG);
        files.put(b, SVG);
        byte[] zip = Sb3Fixtures.zip(Sb3Fixtures.projectJson(List.of("Cat"), Map.of(), "[]", "{}"), files);
        // Đổi tên mục thứ ba thành tên mục thứ hai (cùng độ dài) trong cả tiêu đề cục bộ lẫn thư mục trung tâm: ZipOutputStream không cho tạo trùng.
        String patched = new String(zip, StandardCharsets.ISO_8859_1).replace(b, a);
        rejects(patched.getBytes(StandardCharsets.ISO_8859_1), "ENTRY_DUPLICATE");
    }

    @Test
    void tooManyEntriesAreRejected() {
        Map<String, byte[]> files = new LinkedHashMap<>();
        files.put(Sb3Fixtures.SVG, SVG);
        for (int i = 0; i < Sb3Inspector.MAX_ENTRIES; i++) {
            files.put(String.format("%032x.png", i), SVG);
        }
        rejects(Sb3Fixtures.zip(Sb3Fixtures.projectJson(List.of("Cat"), Map.of(), "[]", "{}"), files), "ENTRIES");
    }

    @Test
    void decompressionBombsAreStoppedByTheRealByteCount() {
        String json = Sb3Fixtures.projectJson(List.of("Cat"), Map.of(), "[]", "{}");
        // Một tệp 11MB toàn số 0 nén còn vài chục KB: vượt trần 10MB mỗi tệp (đếm byte thật, không tin tiêu đề).
        rejects(Sb3Fixtures.zip(json, Map.of(Sb3Fixtures.SVG, SVG, "c".repeat(32) + ".wav", new byte[11 * 1024 * 1024])), "ENTRY_SIZE");
        // Sáu tệp 9MB (dữ liệu ngẫu nhiên, không nén được nên không dính trần tỉ lệ): mỗi tệp dưới trần nhưng tổng 54MB vượt 50MB.
        Map<String, byte[]> many = new LinkedHashMap<>();
        many.put(Sb3Fixtures.SVG, SVG);
        java.util.Random random = new java.util.Random(7);
        for (int i = 0; i < 6; i++) {
            byte[] noise = new byte[9 * 1024 * 1024];
            random.nextBytes(noise);
            many.put(String.format("%032x.wav", i + 100), noise);
        }
        rejects(Sb3Fixtures.zip(json, many), "TOTAL_SIZE");
        // Tỉ lệ nén: 5MB số 0 (dưới mọi trần cỡ) nén gần 1000 lần.
        rejects(Sb3Fixtures.zip(json, Map.of(Sb3Fixtures.SVG, SVG, "d".repeat(32) + ".wav", new byte[5 * 1024 * 1024])), "RATIO");
        // project.json quá 5MB.
        String huge = json.substring(0, json.length() - 1) + ",\"pad\":\"" + " ".repeat(6 * 1024 * 1024) + "\"}";
        rejects(Sb3Fixtures.zip(huge, Map.of(Sb3Fixtures.SVG, SVG)), "ENTRY_SIZE");
    }

    @Test
    void extensionsOutsideTheAllowListOrFromAUrlAreRejected() {
        Map<String, byte[]> files = Map.of(Sb3Fixtures.SVG, SVG);
        assertThat(inspect(Sb3Fixtures.zip(Sb3Fixtures.projectJson(List.of("Cat"), Map.of(), "[\"pen\",\"music\"]", "{}"), files)).sprites()).containsExactly("Cat");
        // K9: text2speech và translate đi qua cầu nối AI của Moov, không gọi máy chủ Scratch.
        assertThat(inspect(Sb3Fixtures.zip(Sb3Fixtures.projectJson(List.of("Cat"), Map.of(), "[\"text2speech\",\"translate\"]", "{}"), files)).sprites()).containsExactly("Cat");
        // Extension cục bộ của bản build: Makey Makey (bàn phím), khối TurboWarp (chuột/phím), khối báo cáo tự tạo.
        assertThat(inspect(Sb3Fixtures.zip(Sb3Fixtures.projectJson(List.of("Cat"), Map.of(), "[\"makeymakey\",\"tw\",\"procedures_enable_return\"]", "{}"), files)).sprites()).containsExactly("Cat");
        rejects(Sb3Fixtures.zip(Sb3Fixtures.projectJson(List.of("Cat"), Map.of(), "[\"videoSensing\"]", "{}"), files), "EXTENSION");
        rejects(Sb3Fixtures.zip(Sb3Fixtures.projectJson(List.of("Cat"), Map.of(), "[\"pen\"]", "{\"evil\":\"https://evil.example/x.js\"}"), files), "EXTENSION_URL");
        rejects(Sb3Fixtures.zip(Sb3Fixtures.projectJson(List.of("Cat"), Map.of(), "[\"pen\"]", "[\"https://evil.example/x.js\"]"), files), "EXTENSION_URL");
    }

    @Test
    void costumesAndSoundsMustPointToFilesInTheZip() {
        String json = Sb3Fixtures.projectJson(List.of("Cat"), Map.of(), "[]", "{}");
        rejects(Sb3Fixtures.zip(json, Map.of()), "ASSET");
        String sound = json.replace("\"sounds\":[]", "\"sounds\":[{\"assetId\":\"" + "e".repeat(32) + "\",\"md5ext\":\"" + "e".repeat(32) + ".wav\",\"dataFormat\":\"wav\"}]");
        rejects(Sb3Fixtures.zip(sound, Map.of(Sb3Fixtures.SVG, SVG)), "ASSET");
    }

    @Test
    void aProjectWithoutAStageOrWithTooManyTargetsIsRejected() {
        String json = Sb3Fixtures.projectJson(List.of("Cat"), Map.of(), "[]", "{}").replace("\"isStage\":true", "\"isStage\":false");
        rejects(Sb3Fixtures.zip(json, Map.of(Sb3Fixtures.SVG, SVG)), "NO_STAGE");
        rejects(Sb3Fixtures.zip(Sb3Fixtures.projectJson(java.util.stream.IntStream.range(0, Sb3Inspector.MAX_TARGETS).mapToObj(i -> "S" + i).toList(), Map.of(), "[]", "{}"),
                Map.of(Sb3Fixtures.SVG, SVG)), "TARGETS");
    }
}
