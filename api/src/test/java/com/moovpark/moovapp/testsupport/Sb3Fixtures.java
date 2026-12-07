package com.moovpark.moovapp.testsupport;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Dựng file {@code .sb3} cho test (Sân khấu Khối): zip có {@code project.json} và các tệp hình. */
public final class Sb3Fixtures {

    public static final String SVG = "0123456789abcdef0123456789abcdef.svg";

    private Sb3Fixtures() {
    }

    /** Một sân khấu và các sprite {@code sprites}; {@code opcodes} chia đều cho sprite đầu (mỗi opcode một số lần). */
    public static byte[] project(List<String> sprites, Map<String, Integer> opcodes) {
        return zip(projectJson(sprites, opcodes, "[]", "{}"), Map.of(SVG, "<svg xmlns=\"http://www.w3.org/2000/svg\"/>".getBytes(StandardCharsets.UTF_8)));
    }

    public static String projectJson(List<String> sprites, Map<String, Integer> opcodes, String extensions, String extensionUrls) {
        StringBuilder blocks = new StringBuilder("{");
        int n = 0;
        for (Map.Entry<String, Integer> e : opcodes.entrySet()) {
            for (int i = 0; i < e.getValue(); i++) {
                blocks.append(n++ == 0 ? "" : ",").append("\"b").append(n).append("\":{\"opcode\":\"").append(e.getKey()).append("\"}");
            }
        }
        blocks.append("}");
        String costume = "\"costumes\":[{\"assetId\":\"0123456789abcdef0123456789abcdef\",\"name\":\"c\",\"md5ext\":\"" + SVG + "\",\"dataFormat\":\"svg\"}],\"sounds\":[]";
        StringBuilder targets = new StringBuilder("{\"isStage\":true,\"name\":\"Stage\",\"blocks\":{}," + costume + "}");
        for (int i = 0; i < sprites.size(); i++) {
            targets.append(",{\"isStage\":false,\"name\":\"").append(sprites.get(i)).append("\",\"blocks\":").append(i == 0 ? blocks : "{}").append(",").append(costume).append("}");
        }
        return "{\"targets\":[" + targets + "],\"extensions\":" + extensions + ",\"extensionURLs\":" + extensionUrls + ",\"meta\":{\"semver\":\"3.0.0\"}}";
    }

    public static byte[] zip(String projectJson, Map<String, byte[]> files) {
        Map<String, byte[]> all = new LinkedHashMap<>();
        if (projectJson != null) {
            all.put("project.json", projectJson.getBytes(StandardCharsets.UTF_8));
        }
        all.putAll(files);
        return rawZip(all);
    }

    public static byte[] rawZip(Map<String, byte[]> entries) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            for (Map.Entry<String, byte[]> e : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(e.getKey()));
                zip.write(e.getValue());
                zip.closeEntry();
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out.toByteArray();
    }
}
