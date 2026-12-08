package com.moovpark.moovapp.testsupport;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;

/** Dựng file "moov-jr v1" cho test (Sân khấu Bé): một trang, các nhân vật {@code sprites}, các khối chia vào dải của nhân vật đầu, một tệp hình đính kèm. */
public final class JrFixtures {

    public static final String SVG = "0123456789abcdef0123456789abcdef.svg";
    private static final ObjectMapper JSON = new ObjectMapper();

    private JrFixtures() {
    }

    /** Dự án hợp lệ nhỏ nhất kèm các khối: mỗi opcode {@code opcodes} (tên sang số lần) nằm trong dải của nhân vật đầu (mỗi dải tối đa 100 khối). */
    public static byte[] project(List<String> sprites, Map<String, Integer> opcodes) {
        return bytes(doc(sprites, opcodes));
    }

    /** Cây JSON để test sửa trước khi {@link #bytes}. */
    public static ObjectNode doc(List<String> sprites, Map<String, Integer> opcodes) {
        ObjectNode root = JSON.createObjectNode();
        root.put("v", 1);
        ObjectNode project = root.putObject("project");
        project.putArray("pages").add("page 1");
        project.put("currentPage", "page 1");
        ObjectNode page = project.putObject("page 1");
        ArrayNode names = page.putArray("sprites");
        page.put("num", 1);
        for (int i = 0; i < sprites.size(); i++) {
            names.add(sprites.get(i));
            ObjectNode sprite = page.putObject(sprites.get(i));
            sprite.put("name", sprites.get(i));
            sprite.put("md5", SVG);
            sprite.put("type", "sprite");
            sprite.put("xcoor", 100);
            ArrayNode scripts = sprite.putArray("scripts");
            if (i == 0) {
                ArrayNode strip = null;
                for (Map.Entry<String, Integer> e : opcodes.entrySet()) {
                    for (int n = 0; n < e.getValue(); n++) {
                        if (strip == null || strip.size() >= 100) {
                            strip = scripts.addArray();
                        }
                        ArrayNode block = strip.addArray().add(e.getKey());
                        if (e.getKey().equals("forward")) {
                            block.add(10);
                        }
                    }
                }
            }
        }
        root.putObject("files").put(SVG, Base64.getEncoder().encodeToString("<svg xmlns=\"http://www.w3.org/2000/svg\"/>".getBytes(StandardCharsets.UTF_8)));
        return root;
    }

    public static byte[] bytes(ObjectNode doc) {
        try {
            return JSON.writeValueAsBytes(doc);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Trang {@code name} thêm vào dự án: không nhân vật nào. */
    public static void addPage(ObjectNode doc, String name) {
        ObjectNode project = (ObjectNode) doc.get("project");
        ((ArrayNode) project.get("pages")).add(name);
        project.putObject(name).putArray("sprites");
    }
}
