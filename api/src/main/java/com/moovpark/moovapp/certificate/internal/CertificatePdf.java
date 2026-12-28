package com.moovpark.moovapp.certificate.internal;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import com.moovpark.moovapp.shared.pdf.PdfText;
import com.moovpark.moovapp.shared.text.UiLanguages;
import com.moovpark.moovapp.shared.text.UiTexts;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Chứng chỉ PDF (Nhóm 11, K6): A4 ngang, mỗi chứng chỉ có một bản riêng cho từng ngôn ngữ giao diện (chủ dự án chốt 28/12, trước đó chỉ Việt và Anh), cùng mã xác thực; font Be Vietnam Pro nhúng (có dấu), chữ Hán lấy Noto Sans SC ({@link PdfText}), QR trỏ trang xác thực. Dựng theo mockup {@code docs/design/v6/41-thi-va-chung-chi.html}.
 * Hàm thuần: không đọc DB. Mọi chữ vẽ qua {@link PdfText}: chữ do người dùng nhập (tên người nhận, tên khoá, tên trung tâm) có thể có ký tự không font nào có.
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
    private static final Set<String> GRADES = Set.of("PASS", "GOOD", "EXCELLENT");
    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    /**
     * Tiếng của một bản: đủ mọi ngôn ngữ giao diện (chủ dự án chốt 28/12). Chữ cố định ở {@code i18n/ui_<tiếng>.properties} ({@code cert.*}); tiêu đề và lời chứng nhận
     * là mặc định, mẫu của trung tâm ghi đè được.
     */
    enum Language {
        VI, EN, ZH, FR, ES, ID;

        /** Ngôn ngữ giao diện, không phân biệt hoa thường; null hay lạ là bản tiếng Việt. */
        static Language of(String value) {
            String code = UiLanguages.normalize(value == null ? null : value.toLowerCase(Locale.ROOT));
            return valueOf(code.toUpperCase(Locale.ROOT));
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
        UiTexts texts = UiTexts.of(language.suffix());
        // Chữ trung tâm tự đặt trong mẫu chỉ có hai bản vi và en: tiếng khác dùng bản en, chưa đặt thì câu mặc định của chính tiếng đó.
        boolean english = UiLanguages.EN.equals(UiLanguages.viOrEn(language.suffix()));
        float[] primary = rgb(template.primaryColor(), 0.07f, 0.13f, 0.30f);
        float[] border = rgb(template.accentColor(), 0.98f, 0.60f, 0.10f);
        float[] gradeColor = rgb(template.accentColor(), 0.85f, 0.45f, 0.05f);
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDRectangle size = new PDRectangle(PDRectangle.A4.getHeight(), PDRectangle.A4.getWidth());
            PDPage page = new PDPage(size);
            document.addPage(page);
            PdfText text = new PdfText(document);
            PdfText.Face regular = text.regular();
            PdfText.Face bold = text.bold();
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
                // Chừa hai bên cho logo: tiêu đề trung tâm tự đặt, hay bản dịch, có thể dài.
                centerFit(text, cs, bold, 30, w, h - 112, w - 300, orDefault(english ? template.titleEn() : template.titleVi(), texts.get("cert.title")), primary);
                centerFit(text, cs, regular, 13, w, h - 168, w - 160, texts.get("cert.certify"), gray(0.35f));

                centerFit(text, cs, bold, 40, w, h - 220, w - 160, content.holderName(), primary);
                cs.setStrokingColor(0.8f, 0.8f, 0.8f);
                cs.setLineWidth(0.8f);
                cs.moveTo(w / 2 - 190, h - 232);
                cs.lineTo(w / 2 + 190, h - 232);
                cs.stroke();

                String statement = orDefault(english ? template.statementEn() : template.statementVi(), texts.get("cert.completed"));
                float statementSize = Math.max(MIN_SIZE, fitSize(text, regular, statement, 13, w - 160));
                center(text, cs, regular, statementSize, w, h - 262, text.fit(regular, statementSize, statement, w - 160), gray(0.35f));
                centerFit(text, cs, bold, 24, w, h - 298, w - 160, content.courseTitle(), primary);

                String grade = texts.get("cert.grade." + (GRADES.contains(content.grade()) ? content.grade() : "PASS"));
                centerFit(text, cs, bold, 18, w, h - 340, w - 160, grade + (template.showScore() ? "  ·  " + content.score() + "/100" : ""), gradeColor);
                boolean signed = signature(document, cs, text, template, images);

                // Có khối người ký thì cả dòng (nhãn lẫn tên) phải dừng trước nó: thu nhỏ rồi mới cắt.
                float issuerWidth = signed ? 340 : 500;
                String issued = texts.get("cert.issued", "date", texts.date("date.certificate").format(content.issuedAt().atZone(ZONE)));
                line(text, cs, regular, 11, 64, 96, issuerWidth, issued, 0.25f);
                line(text, cs, regular, 11, 64, 78, issuerWidth, texts.get("cert.issuer", "center", content.centerName()), 0.25f);
                cs.setNonStrokingColor(0.1f);
                text.show(cs, bold, 11, 64, 56, texts.get("cert.code", "code", content.publicCode()));

                float qr = 96;
                drawQr(cs, verifyUrl, w - 64 - qr, 60, qr);
                String note = texts.get("cert.verify");
                cs.setNonStrokingColor(0.3f);
                text.show(cs, regular, 9, w - 64 - qr + (qr - text.width(regular, 9, note)) / 2, 46, note);
            }
            document.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("Không dựng được chứng chỉ PDF", e);
        }
    }

    /** Ô người ký, giữa khối chữ bên trái và QR: ảnh chữ ký, vạch, tên, chức danh; con dấu đè lên. Trả false khi mẫu không có gì để in ở đó. */
    private static boolean signature(PDDocument document, PDPageContentStream cs, PdfText text, CertificateTemplate template, Images images) throws IOException {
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
            String name = text.fit(text.bold(), 11, template.signerName(), 170);
            cs.setNonStrokingColor(0.1f);
            text.show(cs, text.bold(), 11, middle - text.width(text.bold(), 11, name) / 2, 72, name);
        }
        if (template.signerTitle() != null) {
            String title = text.fit(text.regular(), 9, template.signerTitle(), 170);
            cs.setNonStrokingColor(0.3f);
            text.show(cs, text.regular(), 9, middle - text.width(text.regular(), 9, title) / 2, 58, title);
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

    private static float[] gray(float value) {
        return new float[]{value, value, value};
    }

    /** Một dòng canh giữa: thu nhỏ cho vừa (tên người nhận, tên khoá, câu dịch có thể dài), vẫn dài thì cắt. */
    private static void centerFit(PdfText text, PDPageContentStream cs, PdfText.Face face, float maxSize, float pageWidth, float y, float maxWidth, String value, float[] color)
            throws IOException {
        float size = fitSize(text, face, value, maxSize, maxWidth);
        center(text, cs, face, size, pageWidth, y, text.fit(face, size, value, maxWidth), color);
    }

    private static void center(PdfText text, PDPageContentStream cs, PdfText.Face face, float size, float pageWidth, float y, String value, float[] color) throws IOException {
        cs.setNonStrokingColor(color[0], color[1], color[2]);
        text.show(cs, face, size, (pageWidth - text.width(face, size, value)) / 2, y, value);
    }

    /** Một dòng canh trái, không nhỏ hơn {@link #MIN_SIZE}. */
    private static void line(PdfText text, PDPageContentStream cs, PdfText.Face face, float maxSize, float x, float y, float maxWidth, String value, float gray) throws IOException {
        float size = Math.max(MIN_SIZE, fitSize(text, face, value, maxSize, maxWidth));
        cs.setNonStrokingColor(gray);
        text.show(cs, face, size, x, y, text.fit(face, size, value, maxWidth));
    }

    /** Thu nhỏ chữ cho vừa chiều rộng, không nhỏ hơn 40% cỡ gốc; còn dài thì {@link PdfText#fit} cắt ở chỗ gọi. */
    private static float fitSize(PdfText text, PdfText.Face face, String value, float maxSize, float maxWidth) throws IOException {
        float size = maxSize;
        while (size > maxSize * 0.4f && text.width(face, size, value) > maxWidth) {
            size -= 1f;
        }
        return size;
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
}
