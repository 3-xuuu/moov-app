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
 * <p>Khối chữ nào: các khối {@code TEXT}, {@code SAY}, {@code STEP} của {@code prompt} (đề bài, câu hỏi: mọi loại bài), và của {@code blocks} ở bài đọc ({@code CONTENT}, {@code PASSAGE}). Với Xưởng App
 * {@code blocks} là chương trình khối của dự án, không phải đề bài, nên KHÔNG đọc. Không đọc đáp án, lựa chọn, hay chữ nào khác: chỉ chữ em vốn đã thấy ngay trong đề.</p>
 *
 * <p>Riêng câu đọc to của bài {@code SPEAKING} chỉ cần audio làm giọng mẫu ({@link #sentences}): không nằm trong {@link #speakables} nên không bao giờ mang {@code speak}, {@code lang}, {@code autoplay}.</p>
 */
public final class ReadAloudText {

    /** Câu của bài luyện nói luôn là tiếng Anh (ai-service chỉ chấm phát âm tiếng Anh), dù khoá dạy bằng ngôn ngữ nào. */
    public static final String SENTENCE_LANGUAGE = "en";

    /** Loại bài có đề dạng {@code blocks} thay cho {@code prompt}. */
    private static final Set<String> BLOCKS_TYPES = Set.of("CONTENT", "PASSAGE");

    /** Khối mã trong ba dấu ``` (khoá lập trình): đọc mã thành tiếng không giúp gì cho em. Thiếu dấu đóng thì bỏ tới hết, như cách màn hình vẽ. */
    private static final Pattern CODE_FENCE = Pattern.compile("```.*?(?:```|\\z)", Pattern.DOTALL);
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

    /**
     * Một đoạn chữ được đọc to: {@code node} là nơi gắn cờ {@code speak}, {@code lang}, {@code audioUrl} (null nếu chữ nằm trong dữ liệu gốc không có chỗ gắn, như gợi ý là chuỗi trong snapshot),
     * {@code text} là chữ (markdown với khối TEXT, chữ thuần với SAY, STEP, Bí kíp, lời mở đầu).
     */
    public record Speakable(JsonNode node, String text) {
    }

    /**
     * Các đoạn chữ được đọc trong nội dung một bài (đã bỏ đáp án hay chưa đều được), theo thứ tự hiện: khối {@code TEXT}, {@code SAY}, {@code STEP} của {@code prompt} (và của {@code blocks} ở bài đọc),
     * rồi chữ của Bí kíp ({@code guide.say}, từng gợi ý; Nhóm 13). Bí kíp ở bản phát cho em có gợi ý dạng {@code {text}} để gắn cờ; ở snapshot gợi ý là chuỗi.
     */
    public static List<Speakable> speakables(String activityType, JsonNode content) {
        List<Speakable> out = new ArrayList<>();
        collect(content.path("prompt"), out);
        if (BLOCKS_TYPES.contains(activityType)) {
            collect(content.path("blocks"), out);
        }
        JsonNode guide = content.path("guide");
        if (guide.isObject()) {
            if (guide.path("say").isTextual()) {
                out.add(new Speakable(guide, guide.path("say").asText()));
            }
            for (JsonNode hint : guide.path("hints")) {
                if (hint.isTextual()) {
                    out.add(new Speakable(null, hint.asText()));
                } else if (hint.path("text").isTextual()) {
                    out.add(new Speakable(hint, hint.path("text").asText()));
                }
            }
        }
        return out;
    }

    /** Chữ của {@link #speakables}. */
    public static List<String> texts(String activityType, JsonNode content) {
        return speakables(activityType, content).stream().map(Speakable::text).toList();
    }

    /** Câu của bài {@code SPEAKING} cần giọng AI: câu KHÔNG có file giáo viên ({@code audioMediaId}), theo thứ tự câu. Bài loại khác không có câu nào. */
    public static List<String> sentences(String activityType, JsonNode content) {
        if (!"SPEAKING".equals(activityType)) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (JsonNode sentence : content.path("sentences")) {
            if (sentence.path("audioMediaId").asText("").isEmpty() && sentence.path("text").isTextual()) {
                out.add(sentence.path("text").asText());
            }
        }
        return out;
    }

    /** Chữ của lời mở đầu khoá (mảng khung {@code {say}}), theo thứ tự khung. */
    public static List<String> introTexts(JsonNode intro) {
        List<String> out = new ArrayList<>();
        if (intro != null && intro.isArray()) {
            intro.forEach(frame -> {
                if (frame.path("say").isTextual()) {
                    out.add(frame.path("say").asText());
                }
            });
        }
        return out;
    }

    private static void collect(JsonNode blocks, List<Speakable> out) {
        if (!blocks.isArray()) {
            return;
        }
        for (JsonNode block : blocks) {
            String type = block.path("type").asText();
            if ("TEXT".equals(type) && block.path("markdown").isTextual()) {
                out.add(new Speakable(block, block.path("markdown").asText()));
            } else if (("SAY".equals(type) || "STEP".equals(type)) && block.path("text").isTextual()) {
                out.add(new Speakable(block, block.path("text").asText()));
            }
        }
    }

    /**
     * Chữ thuần để đọc: bỏ khối mã trong ba dấu ``` và công thức {@code $$..$$} (không đọc được thành lời), giữ chữ của liên kết và chú thích ảnh, bỏ ký hiệu định dạng, chuẩn hoá NFKC và khoảng trắng.
     *
     * @return rỗng nếu không còn chữ hay số nào để đọc
     */
    public static String plain(String markdown) {
        if (markdown == null) {
            return "";
        }
        String text = Normalizer.normalize(markdown, Normalizer.Form.NFKC);
        text = CODE_FENCE.matcher(text).replaceAll(" ");
        text = MATH.matcher(text).replaceAll(" ");
        text = IMAGE.matcher(text).replaceAll("$1");
        text = LINK.matcher(text).replaceAll("$1");
        text = LIST_MARKER.matcher(text).replaceAll("");
        text = EMPHASIS.matcher(text).replaceAll("");
        text = FORMAT.matcher(text).replaceAll(" ");
        text = SPACES.matcher(text).replaceAll(" ").strip();
        return text.codePoints().anyMatch(Character::isLetterOrDigit) ? text : "";
    }

    /**
     * Chữ có mã tên khối {@code {{block:opcode}}}: tên khối theo ngôn ngữ chỉ có ở danh mục của web, nên không dựng audio (TTS sẽ đọc nguyên mã) và không tính tiền: chữ này không có nút nghe.
     */
    public static boolean deviceOnly(String markdown) {
        return markdown != null && markdown.contains("{{block:");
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
