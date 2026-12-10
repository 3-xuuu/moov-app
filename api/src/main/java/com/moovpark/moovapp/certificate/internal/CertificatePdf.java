package com.moovpark.moovapp.certificate.internal;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.springframework.core.io.ClassPathResource;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Map;

/**
 * Chứng chỉ PDF (Nhóm 11, K6): A4 ngang, song ngữ Anh và Việt, font Be Vietnam Pro nhúng (có dấu), QR trỏ trang xác thực. Dựng theo mockup {@code docs/design/v6/41-thi-va-chung-chi.html}.
 * Hàm thuần: không đọc DB. Chữ do người dùng nhập (tên người nhận, tên khoá, tên trung tâm) đi qua {@link #clean} trước khi vẽ hay đo: font PDF ném lỗi với ký tự không có glyph.
 */
final class CertificatePdf {

    /** @param grade {@code PASS}, {@code GOOD} hoặc {@code EXCELLENT} */
    record Content(String holderName, String courseTitle, String centerName, String grade, int score, Instant issuedAt, String publicCode) {
    }

    private static final String FONT_REGULAR = "fonts/BeVietnamPro-Regular.ttf";
    private static final String FONT_BOLD = "fonts/BeVietnamPro-Bold.ttf";
    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final Map<String, String[]> GRADES = Map.of(
            "PASS", new String[]{"Pass", "Đạt"},
            "GOOD", new String[]{"Merit", "Giỏi"},
            "EXCELLENT", new String[]{"Distinction", "Xuất sắc"});

    private CertificatePdf() {
    }

    /** @param verifyUrl địa chỉ đầy đủ của trang xác thực của chứng chỉ này (đưa vào QR) */
    static byte[] render(Content content, String verifyUrl) {
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDRectangle size = new PDRectangle(PDRectangle.A4.getHeight(), PDRectangle.A4.getWidth());
            PDPage page = new PDPage(size);
            document.addPage(page);
            PDType0Font regular = load(document, FONT_REGULAR);
            PDType0Font bold = load(document, FONT_BOLD);
            float w = size.getWidth();
            float h = size.getHeight();
            try (PDPageContentStream cs = new PDPageContentStream(document, page)) {
                // Khung đôi viền navy và cam.
                cs.setStrokingColor(0.07f, 0.13f, 0.30f);
                cs.setLineWidth(3f);
                cs.addRect(24, 24, w - 48, h - 48);
                cs.stroke();
                cs.setStrokingColor(0.98f, 0.60f, 0.10f);
                cs.setLineWidth(1f);
                cs.addRect(32, 32, w - 64, h - 64);
                cs.stroke();

                center(cs, bold, 30, w, h - 96, "CERTIFICATE OF ACHIEVEMENT", 0.07f, 0.13f, 0.30f);
                center(cs, regular, 18, w, h - 124, "CHỨNG CHỈ HOÀN THÀNH KHOÁ HỌC", 0.35f, 0.35f, 0.35f);
                center(cs, regular, 13, w, h - 168, "This is to certify that / Chứng nhận", 0.35f, 0.35f, 0.35f);

                String name = clean(bold, content.holderName());
                float nameSize = fitSize(bold, name, 40f, w - 160);
                name = fit(bold, nameSize, name, w - 160);
                center(cs, bold, nameSize, w, h - 220, name, 0.07f, 0.13f, 0.30f);
                cs.setStrokingColor(0.8f, 0.8f, 0.8f);
                cs.setLineWidth(0.8f);
                cs.moveTo(w / 2 - 190, h - 232);
                cs.lineTo(w / 2 + 190, h - 232);
                cs.stroke();

                center(cs, regular, 13, w, h - 262, "has completed the course / đã hoàn thành khoá học", 0.35f, 0.35f, 0.35f);
                String course = clean(bold, content.courseTitle());
                float courseSize = fitSize(bold, course, 24f, w - 160);
                course = fit(bold, courseSize, course, w - 160);
                center(cs, bold, courseSize, w, h - 298, course, 0.07f, 0.13f, 0.30f);

                String[] grade = GRADES.getOrDefault(content.grade(), GRADES.get("PASS"));
                center(cs, bold, 18, w, h - 340, grade[0] + " / " + grade[1] + "  ·  " + content.score() + "/100", 0.85f, 0.45f, 0.05f);

                text(cs, regular, 11, 64, 96, "Ngày cấp / Issued: " + DATE.format(content.issuedAt().atZone(ZONE)), 0.25f);
                text(cs, regular, 11, 64, 78, "Đơn vị cấp / Issued by: " + fit(regular, 11, content.centerName(), 360), 0.25f);
                text(cs, bold, 11, 64, 56, "Mã / Code: " + content.publicCode(), 0.1f);

                float qr = 96;
                drawQr(cs, verifyUrl, w - 64 - qr, 60, qr);
                String note = "Xác thực / Verify";
                text(cs, regular, 9, w - 64 - qr + (qr - width(regular, 9, note)) / 2, 46, note, 0.3f);
            }
            document.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("Không dựng được chứng chỉ PDF", e);
        }
    }

    private static PDType0Font load(PDDocument document, String path) throws IOException {
        try (InputStream in = new ClassPathResource(path).getInputStream()) {
            return PDType0Font.load(document, in);
        }
    }

    private static void center(PDPageContentStream cs, PDType0Font font, float size, float pageWidth, float y, String value, float r, float g, float b) throws IOException {
        cs.setNonStrokingColor(r, g, b);
        float x = (pageWidth - width(font, size, value)) / 2;
        cs.beginText();
        cs.setFont(font, size);
        cs.newLineAtOffset(x, y);
        cs.showText(clean(font, value));
        cs.endText();
    }

    private static void text(PDPageContentStream cs, PDType0Font font, float size, float x, float y, String value, float gray) throws IOException {
        cs.setNonStrokingColor(gray);
        cs.beginText();
        cs.setFont(font, size);
        cs.newLineAtOffset(x, y);
        cs.showText(clean(font, value));
        cs.endText();
    }

    private static float width(PDType0Font font, float size, String value) throws IOException {
        return font.getStringWidth(clean(font, value)) / 1000f * size;
    }

    /** Thu nhỏ chữ cho vừa chiều rộng (tên người nhận và tên khoá có thể dài), không nhỏ hơn 40% cỡ gốc; còn dài thì {@link #fit} cắt ở chỗ gọi. */
    private static float fitSize(PDType0Font font, String value, float maxSize, float maxWidth) throws IOException {
        float size = maxSize;
        while (size > maxSize * 0.4f && width(font, size, value) > maxWidth) {
            size -= 1f;
        }
        return size;
    }

    private static String fit(PDType0Font font, float size, String value, float maxWidth) throws IOException {
        String cleaned = clean(font, value);
        if (width(font, size, cleaned) <= maxWidth) {
            return cleaned;
        }
        int end = cleaned.length();
        while (end > 0 && width(font, size, cleaned.substring(0, end) + "...") > maxWidth) {
            end--;
        }
        return cleaned.substring(0, end).stripTrailing() + "...";
    }

    /** QR vẽ bằng hình chữ nhật (vector): sắc nét ở mọi cỡ, không nhúng ảnh. */
    private static void drawQr(PDPageContentStream cs, String content, float x, float y, float size) throws IOException {
        BitMatrix matrix;
        try {
            matrix = new QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 0, 0, Map.of(EncodeHintType.MARGIN, 0, EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M));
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
                int start = col;
                while (col < n && matrix.get(col, row)) {
                    col++;
                }
                cs.addRect(x + start * module, y + size - (row + 1) * module, (col - start) * module, module);
            }
        }
        cs.fill();
    }

    private static boolean hasGlyph(PDType0Font font, int codePoint) throws IOException {
        try {
            font.encode(new String(Character.toChars(codePoint)));
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /** Ký tự không có glyph (emoji, chữ CJK) thành "?", ký tự trắng và điều khiển thành dấu cách: font PDF ném lỗi với chúng. */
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
