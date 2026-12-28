package com.moovpark.moovapp.shared.pdf;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Vẽ chữ an toàn vào MỘT tài liệu PDF, dùng cho thẻ mã in và chứng chỉ (B29). Font chính là Be Vietnam Pro; ký tự nào font đó không có (chữ Hán, dấu câu toàn chiều
 * rộng) thì lấy từ Noto Sans SC (8.105 chữ thông dụng và GB2312), theo từng ký tự, nên chuỗi trộn "Trung tâm 北京" vẫn đúng. Noto chỉ nạp khi gặp ký tự thiếu;
 * PDF chỉ nhúng các glyph dùng tới. Ký tự không font nào có (emoji) thành "?", ký tự trắng và điều khiển thành dấu cách: font PDF ném lỗi với chúng, mà tên
 * người, trung tâm, khoá học do người dùng nhập.
 */
public final class PdfText {

    private static final String PRIMARY = "fonts/BeVietnamPro-";
    private static final String FALLBACK = "fonts/NotoSansSC-";
    private static final String ELLIPSIS = "...";
    /** Không được đứng đầu dòng; đi liền chữ trước. */
    private static final String CLOSING = "，。、；：？！）】》」』〉”’％·…";
    /** Không được đứng cuối dòng; đi liền chữ sau. */
    private static final String OPENING = "（【《「『〈“‘";

    /** Một độ đậm: font chính, và font dự phòng khi đã cần tới. */
    public final class Face {
        private final String weight;
        private final PDType0Font primary;
        private PDType0Font fallback;

        private Face(String weight) throws IOException {
            this.weight = weight;
            this.primary = load(PRIMARY + weight + ".ttf");
        }

        private PDType0Font fallback() throws IOException {
            if (fallback == null) {
                fallback = load(FALLBACK + weight + ".ttf");
            }
            return fallback;
        }

        /** Font vẽ được ký tự này; null nếu không font nào có. */
        private PDType0Font fontOf(int codePoint) throws IOException {
            if (hasGlyph(primary, codePoint)) {
                return primary;
            }
            return hasGlyph(fallback(), codePoint) ? fallback : null;
        }
    }

    private record Run(PDType0Font font, String text) {
    }

    /** Một đoạn không được ngắt giữa chừng; {@code spaced}: trước nó là dấu cách. */
    private record Token(String text, boolean spaced) {
    }

    private final PDDocument document;
    private final Face regular;
    private final Face bold;

    public PdfText(PDDocument document) throws IOException {
        this.document = document;
        this.regular = new Face("Regular");
        this.bold = new Face("Bold");
    }

    public Face regular() {
        return regular;
    }

    public Face bold() {
        return bold;
    }

    public void show(PDPageContentStream cs, Face face, float size, float x, float y, String value) throws IOException {
        cs.beginText();
        cs.newLineAtOffset(x, y);
        for (Run run : runs(face, clean(face, value))) {
            cs.setFont(run.font(), size);
            cs.showText(run.text());
        }
        cs.endText();
    }

    public float width(Face face, float size, String value) throws IOException {
        float units = 0;
        for (Run run : runs(face, clean(face, value))) {
            units += run.font().getStringWidth(run.text());
        }
        return units / 1000f * size;
    }

    /** Cắt bớt và thêm "..." cho vừa chiều rộng; không cắt đôi một ký tự ngoài mặt phẳng cơ bản. */
    public String fit(Face face, float size, String value, float maxWidth) throws IOException {
        String cleaned = clean(face, value);
        if (width(face, size, cleaned) <= maxWidth) {
            return cleaned;
        }
        int end = cleaned.length();
        while (end > 0 && width(face, size, cleaned.substring(0, end) + ELLIPSIS) > maxWidth) {
            end = cleaned.offsetByCodePoints(end, -1);
        }
        return cleaned.substring(0, end).stripTrailing() + ELLIPSIS;
    }

    /** Ngắt dòng theo từ; chữ Hán không có dấu cách nên ngắt được giữa hai chữ. Đoạn dài hơn một dòng thì bị cắt bớt. */
    public List<String> wrap(Face face, float size, String value, float maxWidth) throws IOException {
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (Token token : tokens(clean(face, value))) {
            String candidate = line.isEmpty() ? token.text() : line + (token.spaced() ? " " : "") + token.text();
            if (width(face, size, candidate) <= maxWidth) {
                line = new StringBuilder(candidate);
                continue;
            }
            if (!line.isEmpty()) {
                lines.add(line.toString());
            }
            line = new StringBuilder(fit(face, size, token.text(), maxWidth));
        }
        if (!line.isEmpty()) {
            lines.add(line.toString());
        }
        return lines;
    }

    private static List<Token> tokens(String text) {
        List<Token> tokens = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean spaced = false;
        boolean afterCjk = false;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            if (cp == ' ') {
                if (!current.isEmpty()) {
                    tokens.add(new Token(current.toString(), spaced));
                    current.setLength(0);
                }
                spaced = true;
                afterCjk = false;
                continue;
            }
            boolean cjk = Character.isIdeographic(cp) || OPENING.indexOf(cp) >= 0 && cp > 0x2FFF;
            boolean glued = CLOSING.indexOf(cp) >= 0 || !current.isEmpty() && OPENING.indexOf(current.codePointBefore(current.length())) >= 0;
            if (!current.isEmpty() && !glued && (cjk || afterCjk)) {
                tokens.add(new Token(current.toString(), spaced));
                current.setLength(0);
                spaced = false;
            }
            current.appendCodePoint(cp);
            afterCjk = cjk || glued && afterCjk;
        }
        if (!current.isEmpty()) {
            tokens.add(new Token(current.toString(), spaced));
        }
        return tokens;
    }

    /** Chia chuỗi ĐÃ {@link #clean} thành các đoạn cùng font. */
    private static List<Run> runs(Face face, String cleaned) throws IOException {
        List<Run> runs = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        PDType0Font font = face.primary;
        for (int i = 0; i < cleaned.length(); ) {
            int cp = cleaned.codePointAt(i);
            i += Character.charCount(cp);
            PDType0Font next = face.fontOf(cp);
            if (next != font && !current.isEmpty()) {
                runs.add(new Run(font, current.toString()));
                current.setLength(0);
            }
            font = next;
            current.appendCodePoint(cp);
        }
        runs.add(new Run(font, current.toString()));
        return runs;
    }

    private static String clean(Face face, String value) throws IOException {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < value.length(); ) {
            int cp = value.codePointAt(i);
            i += Character.charCount(cp);
            if (Character.isWhitespace(cp) || Character.isISOControl(cp)) {
                sb.append(' ');
            } else if (face.fontOf(cp) != null) {
                sb.appendCodePoint(cp);
            } else if (Character.isSpaceChar(cp)) {
                // Tiếng Pháp đặt dấu cách hẹp không ngắt (U+202F) trước ":"; font thiếu nó thì dùng dấu cách không ngắt thường.
                sb.append(face.fontOf(0xA0) != null ? '\u00A0' : ' ');
            } else {
                sb.append('?');
            }
        }
        return sb.toString().replaceAll(" {2,}", " ").strip();
    }

    /**
     * Hỏi bằng {@code encode}, không dùng {@code PDType0Font.hasGlyph}: bản 3.0.4 của nó trả false với chữ Việt có dấu nặng và mũ (U+1EA0..U+1EF9) dù font có glyph
     * và {@code encode} mã hoá được.
     */
    private static boolean hasGlyph(PDType0Font font, int codePoint) throws IOException {
        try {
            font.encode(new String(Character.toChars(codePoint)));
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private PDType0Font load(String path) throws IOException {
        try (InputStream in = new ClassPathResource(path).getInputStream()) {
            // Mặc định chỉ nhúng các glyph dùng tới (subset).
            return PDType0Font.load(document, in);
        }
    }
}
