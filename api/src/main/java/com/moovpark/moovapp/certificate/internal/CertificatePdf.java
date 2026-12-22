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
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.springframework.core.io.ClassPathResource;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;

/**
 * Chứng chỉ PDF (Nhóm 11, K6): A4 ngang, mỗi chứng chỉ có HAI bản riêng, một thuần tiếng Việt và một thuần tiếng Anh (chủ dự án chốt 22/12), cùng mã xác thực; font Be Vietnam Pro nhúng (có dấu), QR trỏ trang xác thực. Dựng theo mockup {@code docs/design/v6/41-thi-va-chung-chi.html}.
 * Hàm thuần: không đọc DB. Chữ do người dùng nhập (tên người nhận, tên khoá, tên trung tâm) đi qua {@link #clean} trước khi vẽ hay đo: font PDF ném lỗi với ký tự không có glyph.
 */
final class CertificatePdf {

    /** @param grade {@code PASS}, {@code GOOD} hoặc {@code EXCELLENT} */
    record Content(String holderName, String courseTitle, String centerName, String grade, int score, Instant issuedAt, String publicCode) {
    }

    /** Ảnh đã tải từ storage; null là không in ô đó. */
    record Images(byte[] logo, byte[] signature, byte[] stamp) {
        static final Images NONE = new Images(null, null, null);
    }

    private static final float MIN_SIZE = 8;
    private static final String FONT_REGULAR = "fonts/BeVietnamPro-Regular.ttf";
    private static final String FONT_BOLD = "fonts/BeVietnamPro-Bold.ttf";
    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    /** Chữ cố định của một bản. Tiêu đề và lời chứng nhận là mặc định, mẫu của trung tâm ghi đè được. */
    enum Language {
        VI("CHỨNG CHỈ HOÀN THÀNH KHOÁ HỌC", "Chứng nhận", "đã hoàn thành khoá học", "Ngày cấp: ", "Đơn vị cấp: ", "Mã: ", "Xác thực",
                DateTimeFormatter.ofPattern("dd/MM/yyyy"), Map.of("PASS", "Đạt", "GOOD", "Giỏi", "EXCELLENT", "Xuất sắc")),
        EN("CERTIFICATE OF ACHIEVEMENT", "This is to certify that", "has completed the course", "Issued: ", "Issued by: ", "Code: ", "Verify",
                DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH), Map.of("PASS", "Pass", "GOOD", "Merit", "EXCELLENT", "Distinction"));

        private final String title;
        private final String certify;
        private final String completed;
        private final String issued;
        private final String issuer;
        private final String code;
        private final String verify;
        private final DateTimeFormatter date;
        private final Map<String, String> grades;

        Language(String title, String certify, String completed, String issued, String issuer, String code, String verify, DateTimeFormatter date, Map<String, String> grades) {
            this.title = title;
            this.certify = certify;
            this.completed = completed;
            this.issued = issued;
            this.issuer = issuer;
            this.code = code;
            this.verify = verify;
            this.date = date;
            this.grades = grades;
        }

        /** {@code en} là bản tiếng Anh; còn lại (kể cả null) là bản tiếng Việt. */
        static Language of(String value) {
            return "en".equalsIgnoreCase(value) ? EN : VI;
        }

        String suffix() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    private CertificatePdf() {
    }

    /** @param verifyUrl địa chỉ đầy đủ của trang xác thực của chứng chỉ này (đưa vào QR) */
    static byte[] render(Content content, String verifyUrl, Language language) {
        return render(content, verifyUrl, CertificateTemplate.DEFAULT, Images.NONE, language);
    }

    static byte[] render(Content content, String verifyUrl, CertificateTemplate template, Images images, Language language) {
        boolean english = language == Language.EN;
        float[] primary = rgb(template.primaryColor(), 0.07f, 0.13f, 0.30f);
        float[] border = rgb(template.accentColor(), 0.98f, 0.60f, 0.10f);
        float[] gradeColor = rgb(template.accentColor(), 0.85f, 0.45f, 0.05f);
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
                cs.setStrokingColor(primary[0], primary[1], primary[2]);
                cs.setLineWidth(3f);
                cs.addRect(24, 24, w - 48, h - 48);
                cs.stroke();
                cs.setStrokingColor(border[0], border[1], border[2]);
                cs.setLineWidth(1f);
                cs.addRect(32, 32, w - 64, h - 64);
                cs.stroke();

                if (images.logo() != null) {
                    image(document, cs, images.logo(), 52, h - 116, 80, 64);
                }
                // Chừa hai bên cho logo: tiêu đề trung tâm tự đặt có thể dài.
                title(cs, bold, 30, w, h - 112, orDefault(english ? template.titleEn() : template.titleVi(), language.title), primary);
                center(cs, regular, 13, w, h - 168, language.certify, 0.35f, 0.35f, 0.35f);

                String name = clean(bold, content.holderName());
                float nameSize = fitSize(bold, name, 40f, w - 160);
                name = fit(bold, nameSize, name, w - 160);
                center(cs, bold, nameSize, w, h - 220, name, primary[0], primary[1], primary[2]);
                cs.setStrokingColor(0.8f, 0.8f, 0.8f);
                cs.setLineWidth(0.8f);
                cs.moveTo(w / 2 - 190, h - 232);
                cs.lineTo(w / 2 + 190, h - 232);
                cs.stroke();

                String statement = orDefault(english ? template.statementEn() : template.statementVi(), language.completed);
                float statementSize = Math.max(MIN_SIZE, fitSize(regular, statement, 13, w - 160));
                center(cs, regular, statementSize, w, h - 262, fit(regular, statementSize, statement, w - 160), 0.35f, 0.35f, 0.35f);
                String course = clean(bold, content.courseTitle());
                float courseSize = fitSize(bold, course, 24f, w - 160);
                course = fit(bold, courseSize, course, w - 160);
                center(cs, bold, courseSize, w, h - 298, course, primary[0], primary[1], primary[2]);

                String grade = language.grades.getOrDefault(content.grade(), language.grades.get("PASS"));
                center(cs, bold, 18, w, h - 340, grade + (template.showScore() ? "  ·  " + content.score() + "/100" : ""), gradeColor[0], gradeColor[1], gradeColor[2]);
                boolean signed = signature(document, cs, regular, bold, template, images);

                text(cs, regular, 11, 64, 96, language.issued + language.date.format(content.issuedAt().atZone(ZONE)), 0.25f);
                // Có khối người ký thì cả dòng (nhãn lẫn tên) phải dừng trước nó: thu nhỏ rồi mới cắt.
                String issuer = language.issuer + content.centerName();
                float issuerWidth = signed ? 340 : 500;
                float issuerSize = Math.max(MIN_SIZE, fitSize(regular, issuer, 11, issuerWidth));
                text(cs, regular, issuerSize, 64, 78, fit(regular, issuerSize, issuer, issuerWidth), 0.25f);
                text(cs, bold, 11, 64, 56, language.code + content.publicCode(), 0.1f);

                float qr = 96;
                drawQr(cs, verifyUrl, w - 64 - qr, 60, qr);
                String note = language.verify;
                text(cs, regular, 9, w - 64 - qr + (qr - width(regular, 9, note)) / 2, 46, note, 0.3f);
            }
            document.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("Không dựng được chứng chỉ PDF", e);
        }
    }

    /** Ô người ký, giữa khối chữ bên trái và QR: ảnh chữ ký, vạch, tên, chức danh; con dấu đè lên. Trả false khi mẫu không có gì để in ở đó. */
    private static boolean signature(PDDocument document, PDPageContentStream cs, PDType0Font regular, PDType0Font bold, CertificateTemplate template, Images images) throws IOException {
        if (images.signature() == null && images.stamp() == null && template.signerName() == null && template.signerTitle() == null) {
            return false;
        }
        float middle = 500;
        if (images.signature() != null) {
            image(document, cs, images.signature(), middle - 75, 92, 150, 50);
        }
        cs.setStrokingColor(0.8f, 0.8f, 0.8f);
        cs.setLineWidth(0.8f);
        cs.moveTo(middle - 85, 88);
        cs.lineTo(middle + 85, 88);
        cs.stroke();
        if (template.signerName() != null) {
            String name = fit(bold, 11, template.signerName(), 170);
            text(cs, bold, 11, middle - width(bold, 11, name) / 2, 72, name, 0.1f);
        }
        if (template.signerTitle() != null) {
            String title = fit(regular, 9, template.signerTitle(), 170);
            text(cs, regular, 9, middle - width(regular, 9, title) / 2, 58, title, 0.3f);
        }
        if (images.stamp() != null) {
            image(document, cs, images.stamp(), middle + 28, 70, 84, 84);
        }
        return true;
    }

    /** Vẽ ảnh vừa khít trong ô, giữ tỉ lệ, canh giữa; nền trong của PNG được giữ. */
    private static void image(PDDocument document, PDPageContentStream cs, byte[] bytes, float x, float y, float boxWidth, float boxHeight) throws IOException {
        BufferedImage source = ImageIO.read(new ByteArrayInputStream(bytes));
        if (source == null) {
            return;
        }
        float scale = Math.min(boxWidth / source.getWidth(), boxHeight / source.getHeight());
        float width = source.getWidth() * scale;
        float height = source.getHeight() * scale;
        cs.drawImage(LosslessFactory.createFromImage(document, source), x + (boxWidth - width) / 2, y + (boxHeight - height) / 2, width, height);
    }

    private static void title(PDPageContentStream cs, PDType0Font font, float maxSize, float pageWidth, float y, String value, float[] color) throws IOException {
        float maxWidth = pageWidth - 300;
        float size = fitSize(font, value, maxSize, maxWidth);
        center(cs, font, size, pageWidth, y, fit(font, size, value, maxWidth), color[0], color[1], color[2]);
    }

    private static String orDefault(String value, String fallback) {
        return value == null ? fallback : value;
    }

    private static float[] rgb(String hex, float r, float g, float b) {
        if (hex == null) {
            return new float[]{r, g, b};
        }
        int value = Integer.parseInt(hex.substring(1), 16);
        return new float[]{(value >> 16 & 0xff) / 255f, (value >> 8 & 0xff) / 255f, (value & 0xff) / 255f};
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
