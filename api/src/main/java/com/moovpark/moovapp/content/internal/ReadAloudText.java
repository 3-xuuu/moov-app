package com.moovpark.moovapp.content.internal;

import com.fasterxml.jackson.databind.JsonNode;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Chữ đọc to (K8): MỘT nơi quyết định khối chữ nào được đọc, chữ thuần gửi cho TTS là gì và khoá tra audio của nó. Dùng chung cho job dựng audio (đọc snapshot) và cho
 * {@link ActivityDelivery} (gắn audio vào bài phát cho em), nên hai bên luôn khớp nhau: lệch một ký tự là em không nghe thấy audio đã dựng.
 *
 * <p>Khối chữ nào: các khối {@code TEXT} của {@code prompt} (đề bài, câu hỏi: mọi loại bài), và của {@code blocks} ở bài đọc ({@code CONTENT}, {@code PASSAGE}). Với Xưởng App
 * {@code blocks} là chương trình khối của dự án, không phải đề bài, nên KHÔNG đọc. Không đọc đáp án, lựa chọn, hay chữ nào khác: chỉ chữ em vốn đã thấy ngay trong đề.</p>
 */
public final class ReadAloudText {

    /** Loại bài có đề dạng {@code blocks} thay cho {@code prompt}. */
    private static final Set<String> BLOCKS_TYPES = Set.of("CONTENT", "PASSAGE");

    private static final Pattern MATH = Pattern.compile("\\$\\$.*?\\$\\$", Pattern.DOTALL);
    private static final Pattern IMAGE = Pattern.compile("!\\[([^\\]]*)]\\([^)]*\\)");
    private static final Pattern LINK = Pattern.compile("\\[([^\\]]*)]\\([^)]*\\)");
    private static final Pattern LIST_MARKER = Pattern.compile("(?m)^\\s*(?:[-+*]|\\d+\\.)\\s+");
    /** Ký hiệu nhấn mạnh bám vào chữ: bỏ hẳn (không để lại khoảng trắng trước dấu câu: "bạn*!" thành "bạn!"). */
    private static final Pattern EMPHASIS = Pattern.compile("[*_`~\\\\]");
    /** Ký hiệu đứng riêng (tiêu đề, trích, bảng): thay bằng khoảng trắng. */
    private static final Pattern FORMAT = Pattern.compile("[#>|]");
    private static final Pattern SPACES = Pattern.compile("\\s+");
    /** Mã ngôn ngữ của khoá (vi, en, fr, ja, ko, zh-Hans...): vào khoá tra media nên phải gọn và đoán được. */
    private static final Pattern LANGUAGE = Pattern.compile("[a-z]{2,3}(-[A-Za-z]{2,4})?");

    private ReadAloudText() {
    }

    /** Các khối {@code TEXT} được đọc trong nội dung một bài (đã bỏ đáp án hay chưa đều được: chỉ đọc {@code prompt} và {@code blocks}), theo thứ tự hiện. */
    public static List<JsonNode> textBlocks(String activityType, JsonNode content) {
        List<JsonNode> out = new ArrayList<>();
        collect(content.path("prompt"), out);
        if (BLOCKS_TYPES.contains(activityType)) {
            collect(content.path("blocks"), out);
        }
        return out;
    }

    /** Markdown của {@link #textBlocks}. */
    public static List<String> markdowns(String activityType, JsonNode content) {
        return textBlocks(activityType, content).stream().map(block -> block.path("markdown").asText()).toList();
    }

    private static void collect(JsonNode blocks, List<JsonNode> out) {
        if (!blocks.isArray()) {
            return;
        }
        for (JsonNode block : blocks) {
            if ("TEXT".equals(block.path("type").asText()) && block.path("markdown").isTextual()) {
                out.add(block);
            }
        }
    }

    /**
     * Chữ thuần để đọc: bỏ công thức {@code $$..$$} (không đọc được thành lời), giữ chữ của liên kết và chú thích ảnh, bỏ ký hiệu định dạng, chuẩn hoá NFKC và khoảng trắng.
     *
     * @return rỗng nếu không còn chữ hay số nào để đọc
     */
    public static String plain(String markdown) {
        if (markdown == null) {
            return "";
        }
        String text = Normalizer.normalize(markdown, Normalizer.Form.NFKC);
        text = MATH.matcher(text).replaceAll(" ");
        text = IMAGE.matcher(text).replaceAll("$1");
        text = LINK.matcher(text).replaceAll("$1");
        text = LIST_MARKER.matcher(text).replaceAll("");
        text = EMPHASIS.matcher(text).replaceAll("");
        text = FORMAT.matcher(text).replaceAll(" ");
        text = SPACES.matcher(text).replaceAll(" ").strip();
        return text.codePoints().anyMatch(Character::isLetterOrDigit) ? text : "";
    }

    /** SHA-256 (base64url, không đệm, 43 ký tự) của chữ thuần: khoá của audio, không phụ thuộc id bài hay bản xuất bản nên dùng lại được khi xuất bản lại. */
    public static String hash(String plain) {
        try {
            return Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(plain.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Giá trị {@code media_assets.source_ref} của audio chữ {@code hash} ở ngôn ngữ {@code language} (tối đa 64 ký tự). */
    public static String sourceRef(String language, String hash) {
        if (language == null || !LANGUAGE.matcher(language).matches()) {
            throw new IllegalArgumentException("Mã ngôn ngữ không hợp lệ");
        }
        return language + ":" + hash;
    }

    public static boolean validLanguage(String language) {
        return language != null && LANGUAGE.matcher(language).matches();
    }
}
