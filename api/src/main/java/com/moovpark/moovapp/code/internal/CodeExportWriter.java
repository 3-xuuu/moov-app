package com.moovpark.moovapp.code.internal;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import com.moovpark.moovapp.shared.AppUrls;
import com.moovpark.moovapp.content.WorldPrintImages;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.dhatim.fastexcel.Workbook;
import org.dhatim.fastexcel.Worksheet;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Dựng file Excel và PDF thẻ in cho một lô mã (Câu 14). Ghi thẳng ra {@link OutputStream} của response, không qua file
 * tạm. Lô có trần (setting {@code code.max_per_batch}) nên dữ liệu nằm gọn trong RAM; việc nặng của PDF (font, QR) bị
 * {@link CodeExportController} giới hạn một bản chạy cùng lúc.
 */
@Component
class CodeExportWriter {

    /** Trung tâm đang xuất: tên in trên thẻ, slug dựng link kích hoạt, múi giờ in ngày hết hạn. */
    record Center(String name, String slug, ZoneId timezone) {
    }

    /**
     * Tuỳ chọn thẻ in (Figma V5-09). Mặc định (không gửi gì) là bản cũ: có đường cắt, không ảnh thế giới, tiếng Việt.
     *
     * @param world       in hành tinh của thế giới khoá ở góc thẻ (khoá chưa chọn thế giới thì không có gì để in)
     * @param cutLines    viền nét đứt quanh từng thẻ để cắt
     * @param english     nhãn trên thẻ bằng tiếng Anh; false là tiếng Việt
     * @param instruction dòng hướng dẫn dưới mã, null hoặc rỗng là câu mặc định của ngôn ngữ đã chọn
     */
    record PrintOptions(boolean world, boolean cutLines, boolean english, String instruction) {
        static final PrintOptions DEFAULT = new PrintOptions(false, true, false, null);
    }

    /** Chữ cố định trên thẻ theo ngôn ngữ. Chữ do trung tâm đặt (tên, khoá, dòng hướng dẫn) không đi qua đây. */
    private record Labels(String code, String linkPrefix, String instruction, String footer) {
        static Labels of(boolean english) {
            return english
                    ? new Labels("Activation code", "Scan the QR code or enter the code at", "Scan QR · sign in · tap Activate", "Page %d/%d · Batch #%04d · printed %s · moovpark.com")
                    : new Labels("Mã kích hoạt", "Quét mã QR hoặc nhập mã tại", "Quét QR · đăng nhập · bấm Kích hoạt", "Trang %d/%d · Lô #%04d · in %s · moovpark.com");
        }
    }

    /** Hành tinh in trên thẻ: bản PNG nhỏ của `web/public/site/planet-*.webp` đặt theo slug thế giới ở `resources/pdf/worlds`. */
    private static final float WORLD_SIZE = 34f;
    private static final float FOOTER_SIZE = 6.5f;
    /** Cách mép dưới khoảng 6 mm: hầu hết máy in văn phòng không in được sát 4 đến 5 mm cuối, mà số trang cần đọc được. */
    private static final float FOOTER_BASELINE = 17f;

    // A4, 2 cột x 5 hàng = 10 thẻ mỗi trang (khoảng 95 x 55 mm), cắt theo nét đứt.
    private static final float PAGE_MARGIN = 28.35f;
    private static final int COLUMNS = 2;
    private static final int ROWS = 5;
    private static final float CARD_PADDING = 12f;
    private static final float QR_SIZE = 86f;
    private static final float LINK_MAX_SIZE = 7.5f;
    private static final float LINK_MIN_SIZE = 5f;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private static final String FONT_REGULAR = "fonts/BeVietnamPro-Regular.ttf";
    private static final String FONT_BOLD = "fonts/BeVietnamPro-Bold.ttf";

    private final AppUrls urls;
    private final WorldPrintImages worlds;

    CodeExportWriter(AppUrls urls, WorldPrintImages worlds) {
        this.urls = urls;
        this.worlds = worlds;
    }

    // ── Excel ─────────────────────────────────────────────────────────────────

    /** Mọi mã của lô kèm trạng thái, để trung tâm đối chiếu và gửi cho phụ huynh. */
    void writeExcel(CodeBatchService.ExportData data, Center center, OutputStream out) throws IOException {
        CodeBatchService.BatchView batch = data.batch();
        try (Workbook workbook = new Workbook(out, "Moov App", "1.0")) {
            Worksheet sheet = workbook.newWorksheet("Mã kích hoạt");
            String[] headers = {"STT", "Mã kích hoạt", "Link kích hoạt", "Trạng thái", "Khoá học", "Thời hạn (tháng)", "Ghi chú lô"};
            for (int c = 0; c < headers.length; c++) {
                sheet.value(0, c, headers[c]);
                sheet.style(0, c).bold().set();
            }
            int[] widths = {6, 26, 62, 14, 32, 16, 24};
            for (int c = 0; c < widths.length; c++) {
                sheet.width(c, widths[c]);
            }
            // Ô nào cũng ghi là chuỗi/số, không bao giờ là công thức: tên khoá và ghi chú do người dùng nhập, có thể bắt đầu bằng "=".
            int row = 1;
            for (CodeBatchService.ExportCode code : data.codes()) {
                sheet.value(row, 0, code.seq());
                sheet.value(row, 1, code.code());
                sheet.value(row, 2, activationLink(center, code.code()));
                sheet.value(row, 3, code.status());
                sheet.value(row, 4, batch.courseTitle());
                sheet.value(row, 5, batch.durationMonths());
                sheet.value(row, 6, batch.label() == null ? "" : batch.label());
                row++;
            }
        }
    }

    // ── PDF ───────────────────────────────────────────────────────────────────

    /** Mã còn dùng được: ACTIVATED, CANCELLED, EXPIRED không in thành thẻ. */
    static List<CodeBatchService.ExportCode> printable(CodeBatchService.ExportData data) {
        return data.codes().stream().filter(c -> CodeBatchService.STATUS_AVAILABLE.equals(c.status())).toList();
    }

    void writePdf(CodeBatchService.ExportData data, Center center, OutputStream out) throws IOException {
        writePdf(data, center, PrintOptions.DEFAULT, out);
    }

    void writePdf(CodeBatchService.ExportData data, Center center, PrintOptions options, OutputStream out) throws IOException {
        List<CodeBatchService.ExportCode> codes = printable(data);
        Labels labels = Labels.of(options.english());
        try (PDDocument document = new PDDocument()) {
            PDType0Font regular = loadFont(document, FONT_REGULAR);
            PDType0Font bold = loadFont(document, FONT_BOLD);
            Text text = new Text(regular, bold);

            String shortLink = activationLink(center, null).replaceFirst("^https?://", "");
            PDImageXObject world = options.world() ? worldImage(document, data.batch().courseWorld()) : null;
            // Có ảnh thế giới thì tên trung tâm nhường chỗ cho ảnh ở góc phải.
            float nameWidth = cardWidth() - 2 * CARD_PADDING - (world == null ? 0 : WORLD_SIZE + 6);
            String centerName = text.fit(bold, 10.5f, center.name(), nameWidth);
            // Cùng bề rộng với tên trung tâm: ảnh thế giới ở góc phải cao tới dòng tên khoá, nên tên khoá dài không được chạy đè lên ảnh.
            String courseTitle = text.fit(regular, 9f, data.batch().courseTitle(), nameWidth);
            String validity = validityText(data.batch(), center, options.english());
            String instruction = text.fit(regular, 7f, options.instruction() == null || options.instruction().isBlank() ? labels.instruction() : options.instruction(),
                    cardWidth() - 2 * CARD_PADDING);
            String printedOn = DATE.format(Instant.now().atZone(center.timezone()));

            int perPage = COLUMNS * ROWS;
            int pages = Math.max(1, (codes.size() + perPage - 1) / perPage);
            for (int start = 0; start < codes.size(); start += perPage) {
                PDPage page = new PDPage(PDRectangle.A4);
                document.addPage(page);
                try (PDPageContentStream cs = new PDPageContentStream(document, page)) {
                    for (int i = 0; i < perPage && start + i < codes.size(); i++) {
                        float left = PAGE_MARGIN + (i % COLUMNS) * cardWidth();
                        float top = page.getMediaBox().getHeight() - PAGE_MARGIN - (i / COLUMNS) * cardHeight();
                        drawCard(cs, text, labels, options, world, left, top, centerName, courseTitle, validity, instruction, shortLink, codes.get(start + i).code(), center);
                    }
                    // Chân trang nằm trong lề dưới, ngoài vùng thẻ và trong vùng máy in in được: số trang giúp xếp lại tập thẻ đã cắt nhầm thứ tự.
                    cs.setNonStrokingColor(0.55f);
                    text.show(cs, text.regular, FOOTER_SIZE, PAGE_MARGIN, FOOTER_BASELINE,
                            labels.footer().formatted(start / perPage + 1, pages, data.batch().number(), printedOn));
                }
            }
            document.save(out);
        }
    }

    /** Ảnh hành tinh của thế giới; null nếu khoá chưa chọn thế giới hoặc không có file (thế giới mới chưa thêm ảnh): thẻ vẫn in được. */
    private PDImageXObject worldImage(PDDocument document, String world) throws IOException {
        if (world == null || !world.matches("[a-z][a-z0-9-]{1,19}")) {
            return null;
        }
        var uploaded = worlds.printImage(world);
        if (uploaded.isPresent()) {
            return PDImageXObject.createFromByteArray(document, uploaded.get(), world);
        }
        ClassPathResource resource = new ClassPathResource("pdf/worlds/" + world + ".png");
        if (!resource.exists()) {
            return null;
        }
        try (InputStream in = resource.getInputStream()) {
            return PDImageXObject.createFromByteArray(document, in.readAllBytes(), world);
        }
    }

    private void drawCard(PDPageContentStream cs, Text text, Labels labels, PrintOptions options, PDImageXObject world, float left, float top,
                          String centerName, String courseTitle, String validity, String instruction, String shortLink, String code,
                          Center center) throws IOException {
        if (options.cutLines()) {
            // Viền nét đứt để cắt.
            cs.setStrokingColor(0.72f);
            cs.setLineWidth(0.5f);
            cs.setLineDashPattern(new float[]{3f, 3f}, 0f);
            cs.addRect(left, top - cardHeight(), cardWidth(), cardHeight());
            cs.stroke();
            cs.setLineDashPattern(new float[]{}, 0f);
        }
        if (world != null) {
            // Giữ tỉ lệ ảnh, nằm gọn trong ô WORLD_SIZE ở góc trên phải.
            float scale = WORLD_SIZE / Math.max(world.getWidth(), world.getHeight());
            float w = world.getWidth() * scale;
            float h = world.getHeight() * scale;
            cs.drawImage(world, left + cardWidth() - CARD_PADDING - w, top - 8 - h, w, h);
        }

        float x = left + CARD_PADDING;
        float innerWidth = cardWidth() - 2 * CARD_PADDING;
        cs.setNonStrokingColor(0.1f);
        text.show(cs, text.bold, 10.5f, x, top - 20, centerName);
        cs.setNonStrokingColor(0.4f);
        text.show(cs, text.regular, 9f, x, top - 32, courseTitle);

        float qrTop = top - 40;
        drawQr(cs, activationLink(center, code), x, qrTop - QR_SIZE, QR_SIZE);

        float rx = x + QR_SIZE + 14;
        float rightWidth = left + cardWidth() - CARD_PADDING - rx;
        cs.setNonStrokingColor(0.4f);
        text.show(cs, text.regular, 7.5f, rx, qrTop - 8, labels.code());
        // Hai dòng 4+4 ký tự, dễ đọc và dễ gõ hơn một dòng 19 ký tự.
        cs.setNonStrokingColor(0.1f);
        text.show(cs, text.bold, 14f, rx, qrTop - 25, code.substring(0, 9));
        text.show(cs, text.bold, 14f, rx, qrTop - 42, code.substring(10));

        float y = qrTop - 58;
        cs.setNonStrokingColor(0.4f);
        for (String line : text.wrap(text.regular, 7.5f, validity, rightWidth)) {
            text.show(cs, text.regular, 7.5f, rx, y, line);
            y -= 9.5f;
        }

        // Link kích hoạt nằm ngang cả bề rộng thẻ, vì slug dài tới 40 ký tự không vừa cột phải. Học sinh gõ tay khi
        // không quét được QR, nên chữ co cho vừa chứ không cắt bớt (cắt thì link sai).
        String prefix = labels.linkPrefix();
        float size = LINK_MAX_SIZE;
        while (size > LINK_MIN_SIZE && text.width(text.regular, size, prefix) + size * 0.3f + text.width(text.bold, size, shortLink) > innerWidth) {
            size -= 0.25f;
        }
        float baseline = top - cardHeight() + 7;
        // Dòng hướng dẫn (trung tâm sửa được) nằm ngay trên dòng link.
        cs.setNonStrokingColor(0.4f);
        text.show(cs, text.regular, 7f, x, baseline + 11, instruction);
        cs.setNonStrokingColor(0.3f);
        text.show(cs, text.regular, size, x, baseline, prefix);
        cs.setNonStrokingColor(0.1f);
        // clean() cắt dấu cách cuối của prefix, nên chừa khoảng trống bằng tay.
        text.show(cs, text.bold, size, x + text.width(text.regular, size, prefix) + size * 0.3f, baseline, shortLink);
    }

    /** QR vẽ bằng hình chữ nhật (vector): in sắc nét ở mọi cỡ, không phải nhúng ảnh. Các ô đen liền nhau gộp thành một hình. */
    private static void drawQr(PDPageContentStream cs, String content, float x, float y, float size) throws IOException {
        BitMatrix matrix;
        try {
            matrix = new QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 0, 0,
                    Map.of(EncodeHintType.MARGIN, 0, EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M));
        } catch (WriterException e) {
            throw new IllegalStateException("Không dựng được QR", e);
        }
        int n = matrix.getWidth();
        float module = size / n;
        cs.setNonStrokingColor(0f);
        for (int row = 0; row < n; row++) {
            int col = 0;
            while (col < n) {
                if (!matrix.get(col, row)) {
                    col++;
                    continue;
                }
                int runStart = col;
                while (col < n && matrix.get(col, row)) {
                    col++;
                }
                // Dòng 0 của ma trận nằm trên cùng, còn trục y của PDF đi lên.
                cs.addRect(x + runStart * module, y + size - (row + 1) * module, (col - runStart) * module, module);
            }
        }
        cs.fill();
    }

    private String validityText(CodeBatchService.BatchView batch, Center center, boolean english) {
        if (batch.expiresAt() != null) {
            String date = DATE.format(batch.expiresAt().atZone(center.timezone()));
            return english ? "Valid until the end of " + date + "." : "Dùng được đến hết ngày " + date + ".";
        }
        return english
                ? "Valid for " + batch.durationMonths() + (batch.durationMonths() == 1 ? " month" : " months") + " from activation."
                : "Hạn dùng " + batch.durationMonths() + " tháng kể từ khi kích hoạt.";
    }

    /** {@code code} null thì chỉ trả trang kích hoạt (không kèm mã). */
    private String activationLink(Center center, String code) {
        return urls.student(center.slug(), code == null ? "/activate" : "/activate?code=" + code);
    }

    private static float cardWidth() {
        return (PDRectangle.A4.getWidth() - 2 * PAGE_MARGIN) / COLUMNS;
    }

    private static float cardHeight() {
        return (PDRectangle.A4.getHeight() - 2 * PAGE_MARGIN) / ROWS;
    }

    private static PDType0Font loadFont(PDDocument document, String path) throws IOException {
        try (InputStream in = new ClassPathResource(path).getInputStream()) {
            // Chỉ nhúng các glyph dùng tới (subset): thẻ chỉ cần vài chục ký tự.
            return PDType0Font.load(document, in);
        }
    }

    /**
     * Vẽ chữ an toàn. Font PDF ném lỗi với ký tự không có glyph (emoji, chữ CJK trong tên trung tâm) hoặc xuống dòng, mà
     * tên trung tâm và khoá học do người dùng nhập, nên mọi chuỗi đi qua {@link #clean} trước khi vẽ hay đo.
     */
    private static final class Text {

        final PDType0Font regular;
        final PDType0Font bold;

        Text(PDType0Font regular, PDType0Font bold) {
            this.regular = regular;
            this.bold = bold;
        }

        void show(PDPageContentStream cs, PDType0Font font, float size, float x, float y, String value) throws IOException {
            cs.beginText();
            cs.setFont(font, size);
            cs.newLineAtOffset(x, y);
            cs.showText(clean(font, value));
            cs.endText();
        }

        float width(PDType0Font font, float size, String value) throws IOException {
            return font.getStringWidth(clean(font, value)) / 1000f * size;
        }

        /** Cắt bớt và thêm "…" cho vừa chiều rộng. */
        String fit(PDType0Font font, float size, String value, float maxWidth) throws IOException {
            String cleaned = clean(font, value);
            if (width(font, size, cleaned) <= maxWidth) {
                return cleaned;
            }
            String ellipsis = "...";
            int end = cleaned.length();
            while (end > 0 && width(font, size, cleaned.substring(0, end) + ellipsis) > maxWidth) {
                end--;
            }
            return cleaned.substring(0, end).stripTrailing() + ellipsis;
        }

        /** Ngắt dòng theo từ. Từ dài hơn một dòng thì bị cắt bớt. */
        List<String> wrap(PDType0Font font, float size, String value, float maxWidth) throws IOException {
            List<String> lines = new ArrayList<>();
            StringBuilder line = new StringBuilder();
            for (String word : clean(font, value).split(" ")) {
                String candidate = line.isEmpty() ? word : line + " " + word;
                if (width(font, size, candidate) <= maxWidth) {
                    line = new StringBuilder(candidate);
                    continue;
                }
                if (!line.isEmpty()) {
                    lines.add(line.toString());
                }
                line = new StringBuilder(fit(font, size, word, maxWidth));
            }
            if (!line.isEmpty()) {
                lines.add(line.toString());
            }
            return lines;
        }

        /**
         * Hỏi bằng {@code encode}, không dùng {@code PDType0Font.hasGlyph}: bản 3.0.4 của nó trả false với chữ Việt có dấu
         * nặng và mũ (U+1EA0..U+1EF9) dù font có glyph và {@code encode} mã hoá được.
         */
        private static boolean hasGlyph(PDType0Font font, int codePoint) throws IOException {
            try {
                font.encode(new String(Character.toChars(codePoint)));
                return true;
            } catch (IllegalArgumentException e) {
                return false;
            }
        }

        private static String clean(PDType0Font font, String value) throws IOException {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < value.length(); ) {
                int cp = value.codePointAt(i);
                i += Character.charCount(cp);
                if (Character.isWhitespace(cp) || Character.isISOControl(cp)) {
                    sb.append(' ');
                } else if (hasGlyph(font, cp)) {
                    sb.appendCodePoint(cp);
                } else {
                    sb.append('?');
                }
            }
            return sb.toString().replaceAll(" {2,}", " ").strip();
        }
    }
}
