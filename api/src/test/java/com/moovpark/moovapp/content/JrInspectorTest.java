package com.moovpark.moovapp.content;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.testsupport.JrFixtures;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Kiểm file "moov-jr v1" (Sân khấu Bé): phiên bản, khoá lạ, opcode, tham số, trần số lượng, tệp đính kèm, và cách đếm facts. */
class JrInspectorTest {

    private static ObjectNode valid() {
        return JrFixtures.doc(List.of("Mèo"), Map.of("onflag", 1, "forward", 2));
    }

    private static JrInspector.Facts inspect(ObjectNode doc) {
        return JrInspector.inspect(JrFixtures.bytes(doc));
    }

    private static void rejects(ObjectNode doc, JrInspector.Reason reason) {
        rejects(JrFixtures.bytes(doc), reason);
    }

    private static void rejects(byte[] bytes, JrInspector.Reason reason) {
        assertThatThrownBy(() -> JrInspector.inspect(bytes)).isInstanceOfSatisfying(JrInspector.Invalid.class, e -> assertThat(e.reason()).isEqualTo(reason));
    }

    private static ObjectNode page(ObjectNode doc) {
        return (ObjectNode) doc.get("project").get("page 1");
    }

    private static ObjectNode sprite(ObjectNode doc, String name) {
        return (ObjectNode) page(doc).get(name);
    }

    private static ArrayNode strips(ObjectNode doc) {
        return (ArrayNode) sprite(doc, "Mèo").get("scripts");
    }

    @Test
    void aValidProjectGivesItsFacts() {
        JrInspector.Facts facts = inspect(valid());
        assertThat(facts.pages()).isEqualTo(1);
        assertThat(facts.sprites()).containsExactly("Mèo");
        assertThat(facts.opcodes()).containsEntry("onflag", 1).containsEntry("forward", 2).hasSize(2);
        assertThat(facts.blocks()).isEqualTo(3);
    }

    @Test
    void factsCountEveryBlockIncludingCaretMarkersAndSpritesOfTheBusiestPage() {
        ObjectNode doc = JrFixtures.doc(List.of("Mèo", "Chó"), Map.of("repeat", 1, "caretstart", 1, "caretend", 1, "forward", 4));
        JrFixtures.addPage(doc, "page 2");
        // Facts.sprites là nhân vật của trang đông nhất (trang 1: Mèo, Chó; trang 2 cũng hai nhân vật nên giữ trang đầu): chép "Mèo" sang trang 2 không làm tăng số nhân vật.
        ObjectNode second = (ObjectNode) doc.get("project").get("page 2");
        second.putArray("sprites").add("Mèo").add("Gà");
        for (String name : List.of("Mèo", "Gà")) {
            second.putObject(name).put("name", name).put("md5", JrFixtures.SVG).putArray("scripts").addArray().addArray().add("onclick");
        }
        JrInspector.Facts facts = inspect(doc);
        assertThat(facts.pages()).isEqualTo(2);
        assertThat(facts.sprites()).containsExactly("Mèo", "Chó");
        // 7 khối ở trang 1 (caret tính) và 2 khối "onclick" ở trang 2.
        assertThat(facts.blocks()).isEqualTo(9);
        assertThat(facts.opcodes()).containsEntry("caretstart", 1).containsEntry("caretend", 1).containsEntry("onclick", 2).containsEntry("forward", 4);
    }

    @Test
    void theDisplayNameFallsBackToTheMd5WhenThereIsNoName() {
        ObjectNode doc = valid();
        sprite(doc, "Mèo").remove("name");
        assertThat(inspect(doc).sprites()).containsExactly(JrFixtures.SVG);
        sprite(doc, "Mèo").remove("md5");
        rejects(doc, JrInspector.Reason.SPRITE);
    }

    @Test
    void notJsonOrTheWrongShapeIsRejected() {
        rejects("không phải json".getBytes(StandardCharsets.UTF_8), JrInspector.Reason.JSON);
        rejects("[]".getBytes(StandardCharsets.UTF_8), JrInspector.Reason.JSON);
        rejects(new byte[0], JrInspector.Reason.JSON);
        // Dữ liệu thừa sau tài liệu, khoá trùng.
        rejects((new String(JrFixtures.bytes(valid()), StandardCharsets.UTF_8) + "{}").getBytes(StandardCharsets.UTF_8), JrInspector.Reason.JSON);
        rejects("{\"v\":1,\"v\":1,\"project\":{}}".getBytes(StandardCharsets.UTF_8), JrInspector.Reason.JSON);
    }

    @Test
    void theVersionMustBeOne() {
        for (String bad : List.of("2", "0", "\"1\"", "1.5", "null")) {
            ObjectNode doc = valid();
            doc.set("v", doc.path("v").isMissingNode() ? null : parse(bad));
            rejects(doc, JrInspector.Reason.VERSION);
        }
        ObjectNode none = valid();
        none.remove("v");
        rejects(none, JrInspector.Reason.VERSION);
    }

    @Test
    void unknownTopLevelKeysAreRejected() {
        ObjectNode doc = valid();
        doc.put("extra", "x");
        rejects(doc, JrInspector.Reason.ROOT_KEY);
        // Cũng khoá lạ trong project (không phải trang) hay trong trang.
        ObjectNode inProject = valid();
        ((ObjectNode) inProject.get("project")).put("evil", 1);
        rejects(inProject, JrInspector.Reason.PAGE);
        ObjectNode inPage = valid();
        page(inPage).put("evil", 1);
        rejects(inPage, JrInspector.Reason.PAGE);
    }

    @Test
    void opcodesOutsideTheWhitelistAreRejected() {
        ObjectNode doc = valid();
        ((ArrayNode) strips(doc).get(0)).addArray().add("eval");
        rejects(doc, JrInspector.Reason.OPCODE);
        for (String opcode : JrInspector.OPCODES) {
            ObjectNode ok = JrFixtures.doc(List.of("Mèo"), Map.of(opcode, 1));
            assertThat(inspect(ok).opcodes()).containsKey(opcode);
        }
        // Khối không phải mảng, mảng rỗng, phần tử đầu không phải chuỗi.
        for (String broken : List.of("{\"opcode\":\"forward\"}", "[]", "[1]", "\"forward\"")) {
            ObjectNode bad = valid();
            ((ArrayNode) strips(bad).get(0)).add(parse(broken));
            rejects(bad, JrInspector.Reason.BLOCK);
        }
    }

    @Test
    void blockArgumentsMustBeNullNumbersOrShortStrings() {
        ObjectNode ok = valid();
        ((ArrayNode) strips(ok).get(0)).addArray().add("say").add("xin chào");
        ((ArrayNode) strips(ok).get(0)).addArray().add("forward").add(10);
        ((ArrayNode) strips(ok).get(0)).addArray().add("wait").addNull();
        assertThat(inspect(ok).blocks()).isEqualTo(6);
        for (String arg : List.of("{\"a\":1}", "[1]", "true", "\"" + "x".repeat(201) + "\"")) {
            ObjectNode bad = valid();
            ((ArrayNode) strips(bad).get(0)).addArray().add("say").add(parse(arg));
            rejects(bad, JrInspector.Reason.ARG);
        }
        ObjectNode many = valid();
        ArrayNode block = ((ArrayNode) strips(many).get(0)).addArray().add("say");
        IntStream.range(0, JrInspector.MAX_BLOCK_ELEMENTS).forEach(block::add);
        rejects(many, JrInspector.Reason.BLOCK);
    }

    @Test
    void pagesSpritesStripsAndBlocksAreCapped() {
        // Trang.
        ObjectNode pages = valid();
        for (int i = 2; i <= JrInspector.MAX_PAGES; i++) {
            JrFixtures.addPage(pages, "page " + i);
        }
        assertThat(inspect(pages).pages()).isEqualTo(JrInspector.MAX_PAGES);
        JrFixtures.addPage(pages, "page 9");
        rejects(pages, JrInspector.Reason.PAGES);
        ObjectNode noPage = valid();
        ((ObjectNode) noPage.get("project")).putArray("pages");
        rejects(noPage, JrInspector.Reason.PAGES);
        // Trang trùng tên, trang hiện tại không có, trang thiếu đối tượng.
        ObjectNode dup = valid();
        ((ArrayNode) dup.get("project").get("pages")).add("page 1");
        rejects(dup, JrInspector.Reason.PAGES);
        ObjectNode current = valid();
        ((ObjectNode) current.get("project")).put("currentPage", "page 7");
        rejects(current, JrInspector.Reason.PAGES);
        ObjectNode missing = valid();
        ((ObjectNode) missing.get("project")).remove("page 1");
        rejects(missing, JrInspector.Reason.PAGE);
        // Nhân vật.
        ObjectNode sprites = JrFixtures.doc(IntStream.range(0, JrInspector.MAX_SPRITES).mapToObj(i -> "S" + i).toList(), Map.of());
        assertThat(inspect(sprites).sprites()).hasSize(JrInspector.MAX_SPRITES);
        ObjectNode tooMany = JrFixtures.doc(IntStream.range(0, JrInspector.MAX_SPRITES + 1).mapToObj(i -> "S" + i).toList(), Map.of());
        rejects(tooMany, JrInspector.Reason.SPRITES);
        ObjectNode ghost = valid();
        ((ArrayNode) page(ghost).get("sprites")).add("Ma");
        rejects(ghost, JrInspector.Reason.SPRITE);
        // Dải.
        ObjectNode stripsOk = valid();
        while (strips(stripsOk).size() < JrInspector.MAX_STRIPS) {
            strips(stripsOk).addArray();
        }
        assertThat(inspect(stripsOk).pages()).isEqualTo(1);
        strips(stripsOk).addArray();
        rejects(stripsOk, JrInspector.Reason.SCRIPTS);
        // Khối trong một dải.
        ObjectNode blocksOk = valid();
        ArrayNode strip = strips(blocksOk).addArray();
        IntStream.range(0, JrInspector.MAX_BLOCKS_PER_STRIP).forEach(i -> strip.addArray().add("hide"));
        assertThat(inspect(blocksOk).blocks()).isEqualTo(3 + JrInspector.MAX_BLOCKS_PER_STRIP);
        strip.addArray().add("hide");
        rejects(blocksOk, JrInspector.Reason.STRIP);
    }

    @Test
    void userAssetsMustExistInFilesAndBuiltInLibraryNamesAreIgnored() {
        ObjectNode missing = valid();
        sprite(missing, "Mèo").put("md5", "f".repeat(32) + ".png");
        rejects(missing, JrInspector.Reason.ASSET);
        // Âm thanh và nền cũng phải có.
        ObjectNode sound = valid();
        sprite(sound, "Mèo").putArray("sounds").add("e".repeat(32) + ".wav");
        rejects(sound, JrInspector.Reason.ASSET);
        ObjectNode background = valid();
        page(background).put("bkg", "e".repeat(32) + ".png");
        rejects(background, JrInspector.Reason.ASSET);
        // Tên thư viện dựng sẵn (như Star.svg, không có đường dẫn) bỏ qua; tên có đường dẫn bị từ chối; tệp đính kèm có mặt thì qua.
        ObjectNode builtIn = valid();
        sprite(builtIn, "Mèo").put("md5", "Cat.svg");
        page(builtIn).put("bkg", "Beach.svg");
        sprite(builtIn, "Mèo").putArray("sounds").add("Pop.wav");
        assertThat(inspect(builtIn).sprites()).containsExactly("Mèo");
        ObjectNode path = valid();
        sprite(path, "Mèo").put("md5", "characters/Cat.svg");
        rejects(path, JrInspector.Reason.ASSET);
        ObjectNode withFile = valid();
        ((ObjectNode) withFile.get("files")).put("e".repeat(32) + ".wav", Base64.getEncoder().encodeToString(new byte[]{1, 2, 3}));
        sprite(withFile, "Mèo").putArray("sounds").add("e".repeat(32) + ".wav");
        assertThat(inspect(withFile).blocks()).isEqualTo(3);
    }

    @Test
    void fileNamesBase64SizesAndCountAreChecked() {
        for (String name : List.of("../evil.png", "x.html", "ABCDEF0123456789ABCDEF0123456789.svg", "0123456789abcdef.svg", "0123456789abcdef0123456789abcdef.gif",
                "dir/0123456789abcdef0123456789abcdef.svg", "0123456789abcdef0123456789abcdef.svg.exe")) {
            ObjectNode doc = valid();
            ((ObjectNode) doc.get("files")).put(name, Base64.getEncoder().encodeToString(new byte[]{1}));
            rejects(doc, JrInspector.Reason.FILE_NAME);
        }
        for (String value : List.of("không phải base64!", "AQID=x", "====")) {
            ObjectNode doc = valid();
            ((ObjectNode) doc.get("files")).put("a".repeat(32) + ".png", value);
            rejects(doc, JrInspector.Reason.FILE_BASE64);
        }
        ObjectNode notText = valid();
        ((ObjectNode) notText.get("files")).put("a".repeat(32) + ".png", 5);
        rejects(notText, JrInspector.Reason.FILE_BASE64);
        // Đúng trần 2 MiB thì qua, thêm một byte thì không.
        ObjectNode big = valid();
        ((ObjectNode) big.get("files")).put("b".repeat(32) + ".wav", Base64.getEncoder().encodeToString(new byte[JrInspector.MAX_FILE_BYTES]));
        assertThat(inspect(big).pages()).isEqualTo(1);
        ((ObjectNode) big.get("files")).put("b".repeat(32) + ".wav", Base64.getEncoder().encodeToString(new byte[JrInspector.MAX_FILE_BYTES + 1]));
        rejects(big, JrInspector.Reason.FILE_SIZE);
        // Số tệp.
        ObjectNode count = valid();
        ObjectNode files = (ObjectNode) count.get("files");
        IntStream.range(0, JrInspector.MAX_FILES - 1).forEach(i -> files.put(String.format("%032x.png", i + 1), "AQ=="));
        assertThat(inspect(count).pages()).isEqualTo(1);
        files.put(String.format("%032x.png", 999), "AQ==");
        rejects(count, JrInspector.Reason.FILES);
    }

    @Test
    void theWholeFileIsCapped() {
        rejects(new byte[JrInspector.MAX_BYTES + 1], JrInspector.Reason.TOO_LARGE);
        // Chuỗi dài hơn mọi tệp hợp lệ bị chặn bởi StreamReadConstraints (JSON), không đọc vào bộ nhớ.
        ObjectNode doc = valid();
        sprite(doc, "Mèo").put("note", "x".repeat(4 * 1024 * 1024));
        rejects(doc, JrInspector.Reason.JSON);
    }

    @Test
    void spritePropertiesMustBeScalarsAndShortStrings() {
        ObjectNode nested = valid();
        sprite(nested, "Mèo").putObject("evil").put("a", 1);
        rejects(nested, JrInspector.Reason.SPRITE);
        ObjectNode longText = valid();
        sprite(longText, "Mèo").put("note", "x".repeat(201));
        rejects(longText, JrInspector.Reason.SPRITE);
    }

    private static JsonNode parse(String text) {
        try {
            return new com.fasterxml.jackson.databind.ObjectMapper().readTree(text);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    // ── Hình dạng dự án ScratchJr THẬT ────────────────────────────────────────

    /** Mẫu "Star" nguyên văn từ ScratchJr (editions/free/src/samples/Star.txt, BSD-3): tên thư viện (Star.svg, Farm.svg, pop.mp3), khoá trang textstartat, lastSprite, layers. */
    @Test
    void theRealScratchJrSampleProjectIsAccepted() throws Exception {
        byte[] bytes = getClass().getResourceAsStream("/jr/star-sample.json").readAllBytes();
        JrInspector.Facts facts = JrInspector.inspect(bytes);
        assertThat(facts.pages()).isEqualTo(1);
        assertThat(facts.sprites()).as("hai nhân vật cùng hình vẫn là hai nhân vật").hasSize(2);
        assertThat(facts.opcodes()).containsEntry("onflag", 2).containsEntry("forever", 2).containsEntry("right", 1).containsEntry("left", 1);
        assertThat(facts.blocks()).isEqualTo(6);
    }

    @Test
    void aRepeatBlockCarriesItsBodyAsANestedStripWhichIsCheckedAndCounted() throws Exception {
        String body = "[[\"repeat\",3,10,10,[[\"forward\",1,0,0],[\"hop\",2,0,0]]]]";
        byte[] ok = ("{\"v\":1,\"files\":{},\"project\":{\"pages\":[\"p\"],\"currentPage\":\"p\",\"p\":{\"sprites\":[\"S\"],\"S\":{\"type\":\"sprite\",\"name\":\"S\",\"md5\":\"Star.svg\",\"scripts\":[" + body + "]}}}}")
                .getBytes(StandardCharsets.UTF_8);
        JrInspector.Facts facts = JrInspector.inspect(ok);
        assertThat(facts.opcodes()).containsEntry("repeat", 1).containsEntry("forward", 1).containsEntry("hop", 1);
        assertThat(facts.blocks()).isEqualTo(3);
        // Khối không được phép giấu trong thân vòng lặp vẫn bị từ chối.
        rejects(new String(ok, StandardCharsets.UTF_8).replace("\"hop\"", "\"evil\"").getBytes(StandardCharsets.UTF_8), JrInspector.Reason.OPCODE);
        // Lồng quá sâu bị từ chối.
        String deep = "[\"forward\",1,0,0]";
        for (int i = 0; i <= JrInspector.MAX_NESTING; i++) {
            deep = "[\"repeat\",2,0,0,[" + deep + "]]";
        }
        rejects(new String(ok, StandardCharsets.UTF_8).replace("[[\"forward\",1,0,0],[\"hop\",2,0,0]]", "[" + deep + "]").getBytes(StandardCharsets.UTF_8), JrInspector.Reason.BLOCK);
    }

    @Test
    void aTextBoxIsNotACharacterAndAssetNamesWithPathsAreRejected() throws Exception {
        String base = "{\"v\":1,\"files\":{},\"project\":{\"pages\":[\"p\"],\"currentPage\":\"p\",\"p\":{\"sprites\":[\"S\",\"T\"],"
                + "\"S\":{\"type\":\"sprite\",\"name\":\"S\",\"md5\":\"Star.svg\",\"scripts\":[]},"
                + "\"T\":{\"type\":\"text\",\"id\":\"T\",\"str\":\"xin chào\",\"color\":\"#ff0000\",\"fontsize\":24,\"shown\":true}}}}";
        assertThat(JrInspector.inspect(base.getBytes(StandardCharsets.UTF_8)).sprites()).containsExactly("S");
        rejects(base.replace("Star.svg", "../Star.svg").getBytes(StandardCharsets.UTF_8), JrInspector.Reason.ASSET);
        rejects(base.replace("Star.svg", "samples/star.png").getBytes(StandardCharsets.UTF_8), JrInspector.Reason.ASSET);
    }
}
