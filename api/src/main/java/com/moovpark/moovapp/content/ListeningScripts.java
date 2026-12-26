package com.moovpark.moovapp.content;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Lời băng của bài nghe ({@code LISTENING}): chữ thuần, số ký tự và băm. MỘT chỗ cho cả bộ kiểm bài ({@code ActivityCodec}), đường tạo âm thanh (module {@code ai}) và bản dịch.
 * Web tính lại đúng băm này để biết âm thanh còn khớp lời băng không: đổi cách băm thì đổi cả web.
 */
public final class ListeningScripts {

    /** Trần chữ của một lời băng (trùng trần của ai-service và {@code lines} của {@code /tts}). */
    public static final int MAX_CHARS = 1_500;
    public static final int MAX_LINES = 20;
    public static final String TYPE = "LISTENING";

    private static final Pattern SPACES = Pattern.compile("[\\p{Z}\\s\\uFEFF]+");

    /** Một dòng gửi máy đọc: giọng {@code female} hay {@code male} và chữ. */
    public record Line(String voice, String text) {
    }

    private ListeningScripts() {
    }

    /** NFKC, gộp khoảng trắng, strip. */
    public static String normalize(String text) {
        return SPACES.matcher(Normalizer.normalize(text, Normalizer.Form.NFKC)).replaceAll(" ").strip();
    }

    /** Số ký tự máy đọc phải đọc (và trung tâm phải trả). */
    public static int chars(List<Line> lines) {
        return lines.stream().mapToInt(line -> normalize(line.text()).length()).sum();
    }

    /** SHA-256 hex của các dòng {@code giọng|chữ} nối bằng xuống dòng. */
    public static String hash(List<Line> lines) {
        String joined = lines.stream().map(line -> line.voice() + "|" + normalize(line.text())).collect(Collectors.joining("\n"));
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(joined.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Âm thanh của một bản dịch bài nghe phải đúng lời băng của nó: lời băng y như bài gốc mà bản dịch bỏ trống file thì dùng file của bài gốc (AI dịch luôn trả null); lời băng đã đổi mà còn
     * trỏ file của bài gốc thì bỏ file (đọc sai chữ). Sửa thẳng trên {@code variant}; không phải bài nghe thì không đổi gì.
     */
    public static void alignAudio(JsonNode base, JsonNode variant) {
        if (!base.has("maxPlays") || !(variant instanceof ObjectNode out)) {
            return;
        }
        if (sameScript(base.path("script"), variant.path("script"))) {
            if (!variant.path("audioMediaId").isTextual()) {
                out.set("audioMediaId", base.path("audioMediaId").deepCopy());
                out.set("audioScriptHash", base.path("audioScriptHash").deepCopy());
            }
        } else if (variant.path("audioMediaId").equals(base.path("audioMediaId"))) {
            out.putNull("audioMediaId");
            out.putNull("audioScriptHash");
        }
    }

    private static boolean sameScript(JsonNode a, JsonNode b) {
        if (a.size() != b.size()) {
            return false;
        }
        for (int i = 0; i < a.size(); i++) {
            if (!a.get(i).path("voice").asText().equals(b.get(i).path("voice").asText())
                    || !normalize(a.get(i).path("text").asText()).equals(normalize(b.get(i).path("text").asText()))) {
                return false;
            }
        }
        return true;
    }
}
