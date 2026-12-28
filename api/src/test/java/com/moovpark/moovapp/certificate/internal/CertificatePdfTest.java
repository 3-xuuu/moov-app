package com.moovpark.moovapp.certificate.internal;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/** PDF chứng chỉ (K6): dựng được với tên có dấu, tên rất dài, ký tự không có glyph (emoji), mọi xếp loại; là hàm thuần nên không cần Spring. */
class CertificatePdfTest {

    private static final String URL = "https://app.moovpark.com/verify/MP-ABCD-EFGH-JKMN";

    @Test
    void rendersAValidPdfForEveryGradeAndForAwkwardNames() throws Exception {
        for (String grade : new String[]{"PASS", "GOOD", "EXCELLENT"}) {
            byte[] pdf = CertificatePdf.render(new CertificatePdf.Content("Nguyễn Thị Ngọc Ánh", "Sân khấu Khối: lập trình bằng khối", "Future Education", grade, 86, Instant.parse("2026-12-10T05:00:00Z"), "MP-ABCD-EFGH-JKMN"), URL, CertificatePdf.Language.VI);
            assertThat(new String(pdf, 0, 4, java.nio.charset.StandardCharsets.US_ASCII)).isEqualTo("%PDF");
        }
        // Tên rất dài, emoji và chữ CJK (không có trong font): không ném lỗi, ký tự lạ thành "?".
        byte[] odd = CertificatePdf.render(new CertificatePdf.Content("Trần Văn " + "Rất Dài ".repeat(12) + "😀 日本", "Khoá " + "học ".repeat(40), "Trung tâm 😀 " + "x".repeat(200), "GOOD", 100,
                Instant.parse("2026-12-10T05:00:00Z"), "MP-ABCD-EFGH-JKMN"), URL, CertificatePdf.Language.EN);
        assertThat(odd.length).isGreaterThan(5_000);
        // Mẫu đầy đủ: logo, chữ ký, con dấu, màu riêng, chữ dài.
        CertificateTemplate template = new CertificateTemplate("CERTIFICATE OF EXCELLENCE FOR YOUNG PROGRAMMERS", "GIẤY CHỨNG NHẬN HOÀN THÀNH KHOÁ HỌC LẬP TRÌNH", "has proudly completed the course",
                "đã hoàn thành xuất sắc khoá học", "#7a1f5c", "#1f7a6d", true, false, "Nguyễn Thị Minh Phương", "Giám đốc trung tâm", null, null, null);
        CertificatePdf.Images images = new CertificatePdf.Images(dot(java.awt.Color.ORANGE, 200, 200), dot(java.awt.Color.BLUE, 300, 90), dot(new java.awt.Color(200, 0, 0, 120), 160, 160));
        byte[] custom = CertificatePdf.render(new CertificatePdf.Content("Nguyễn Hoàng Phương Quỳnh Anh", "Lập trình Scratch cho bé: kể chuyện và làm trò chơi", "Trung tâm Anh ngữ và Lập trình Ong Vàng Đà Nẵng",
                "EXCELLENT", 96, Instant.parse("2026-12-10T05:00:00Z"), "MP-ABCD-EFGH-JKMN"), URL, template, images, CertificatePdf.Language.VI);
        assertThat(custom.length).isGreaterThan(5_000);
        String sample = System.getenv("CERTIFICATE_TEMPLATE_SAMPLE_OUT");
        if (sample != null) {
            Files.write(Path.of(sample), custom);
        }
        String out = System.getenv("CERTIFICATE_SAMPLE_OUT");
        if (out != null) {
            Files.write(Path.of(out), CertificatePdf.render(new CertificatePdf.Content("Nguyễn Thị Ngọc Ánh", "Sân khấu Khối: lập trình bằng khối", "Future Education", "EXCELLENT", 92,
                    Instant.parse("2026-12-10T05:00:00Z"), "MP-ABCD-EFGH-JKMN"), URL, CertificatePdf.Language.VI));
        }
    }

    @Test
    void eachCertificateHasAPureVietnameseAndAPureEnglishVersion() throws Exception {
        CertificatePdf.Content content = new CertificatePdf.Content("Nguyễn Thị Ngọc Ánh", "Story & Motion", "Future Education", "EXCELLENT", 99, Instant.parse("2026-12-22T05:00:00Z"), "MP-ABCD-EFGH-JKMN");

        String vi = text(CertificatePdf.render(content, URL, CertificatePdf.Language.VI));
        assertThat(vi).contains("CHỨNG CHỈ HOÀN THÀNH KHOÁ HỌC", "Chứng nhận", "đã hoàn thành khoá học", "Xuất sắc", "Ngày cấp: 22/12/2026", "Đơn vị cấp: Future Education", "Mã: MP-ABCD-EFGH-JKMN", "Xác thực")
                .doesNotContain("CERTIFICATE", "certify", "completed", "Distinction", "Issued", "Verify");

        String en = text(CertificatePdf.render(content, URL, CertificatePdf.Language.EN));
        assertThat(en).contains("CERTIFICATE OF ACHIEVEMENT", "This is to certify that", "has completed the course", "Distinction", "Issued: 22 December 2026", "Issued by: Future Education", "Code: MP-ABCD-EFGH-JKMN", "Verify")
                .doesNotContain("CHỨNG CHỈ", "Chứng nhận", "hoàn thành", "Xuất sắc", "Ngày cấp", "Xác thực");
        // Tên người nhận và tên khoá giữ nguyên ở cả hai bản.
        assertThat(vi).contains("Nguyễn Thị Ngọc Ánh", "Story & Motion");
        assertThat(en).contains("Nguyễn Thị Ngọc Ánh", "Story & Motion");
    }

    /** B29: đủ sáu tiếng; tên người, khoá, trung tâm bằng chữ Hán vẫn in được (font dự phòng), ở mọi tiếng của chứng chỉ. */
    @Test
    void everyLanguageRendersAndChineseNamesSurvive() throws Exception {
        CertificatePdf.Content content = new CertificatePdf.Content("王小明", "Scratch 编程入门：讲故事和做游戏", "Trung tâm 北京 ABC", "GOOD", 88, Instant.parse("2026-12-22T05:00:00Z"), "MP-ABCD-EFGH-JKMN");
        for (String language : com.moovpark.moovapp.shared.text.UiLanguages.SUPPORTED) {
            assertThat(CertificatePdf.Language.of(language).suffix()).isEqualTo(language);
            byte[] pdf = CertificatePdf.render(content, URL, CertificatePdf.Language.of(language));
            assertThat(text(pdf)).as(language).contains("王小明", "Scratch 编程入门：讲故事和做游戏", "北京 ABC", "MP-ABCD-EFGH-JKMN").doesNotContain("?");
            assertThat(pdf.length).as(language).isLessThan(300_000);
        }
        assertThat(CertificatePdf.Language.of(null)).isEqualTo(CertificatePdf.Language.VI);
        assertThat(CertificatePdf.Language.of("ZH")).isEqualTo(CertificatePdf.Language.ZH);
    }

    private static String text(byte[] pdf) throws Exception {
        try (org.apache.pdfbox.pdmodel.PDDocument document = org.apache.pdfbox.Loader.loadPDF(pdf)) {
            return new org.apache.pdfbox.text.PDFTextStripper().getText(document);
        }
    }

    private static byte[] dot(java.awt.Color color, int width, int height) throws Exception {
        java.awt.image.BufferedImage image = new java.awt.image.BufferedImage(width, height, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        var g = image.createGraphics();
        g.setColor(color);
        g.fillOval(4, 4, width - 8, height - 8);
        g.dispose();
        var out = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(image, "png", out);
        return out.toByteArray();
    }
}
