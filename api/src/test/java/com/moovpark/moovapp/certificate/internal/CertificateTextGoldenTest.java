package com.moovpark.moovapp.certificate.internal;

import com.moovpark.moovapp.testsupport.Golden;
import com.moovpark.moovapp.testsupport.PdfDump;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Instant;

/** Chứng chỉ tiếng Việt và Anh giữ đúng chữ, vị trí và cỡ chữ như trước khi có thêm tiếng (B29). */
class CertificateTextGoldenTest {

    private static final String URL = "https://abc.app.moovpark.com/verify/MV-AB12-CD34";
    private static final Instant ISSUED = Instant.parse("2026-12-05T20:00:00Z"); // đã sang ngày 6 theo giờ Việt Nam
    private static final String LONG = "Trung tâm Ngoại ngữ và Tin học Ngôi Sao Phương Nam chi nhánh quận Bình Thạnh Thành phố Hồ Chí Minh cơ sở hai";

    @Test
    void certificates() throws IOException {
        for (String lang : new String[]{"vi", "en"}) {
            StringBuilder out = new StringBuilder();
            for (String grade : new String[]{"PASS", "GOOD", "EXCELLENT", "OTHER"}) {
                out.append("== grade ").append(grade).append('\n').append(dump(content("Nguyễn Văn An", "Lập trình Scratch", "Trung tâm ABC", grade), CertificateTemplate.DEFAULT,
                        CertificatePdf.Images.NONE, lang));
            }
            out.append("== long and odd characters\n").append(dump(content("Nguyễn Thị Phương Thảo Đặng Hoàng Bảo Ngọc Quỳnh Anh Tường Vi Minh Châu", LONG + " " + LONG,
                    LONG, "PASS"), CertificateTemplate.DEFAULT, CertificatePdf.Images.NONE, lang));
            out.append("== emoji\n").append(dump(content("An 😀\tBình\n{x}", "Khoá <b>&", "ABC", "PASS"), CertificateTemplate.DEFAULT, CertificatePdf.Images.NONE, lang));
            CertificateTemplate custom = new CertificateTemplate("Custom title EN", "Tiêu đề riêng", "statement EN", "lời chứng nhận riêng", "#112233", "#445566", true, false,
                    "Trần Thị Giám Đốc", "Giám đốc trung tâm", null, null, null);
            out.append("== custom signed\n").append(dump(content("Nguyễn Văn An", "Lập trình Scratch", LONG, "GOOD"), custom,
                    new CertificatePdf.Images(png(), png(), png()), lang));
            out.append("== signature image only\n").append(dump(content("Nguyễn Văn An", "Lập trình Scratch", "ABC", "PASS"), CertificateTemplate.DEFAULT,
                    new CertificatePdf.Images(null, png(), null), lang));
            Golden.check("i18n/certificate-" + lang + ".txt", out.toString());
        }
    }

    private static String dump(CertificatePdf.Content content, CertificateTemplate template, CertificatePdf.Images images, String lang) {
        return PdfDump.of(CertificatePdf.render(content, URL, template, images, CertificatePdf.Language.of(lang)));
    }

    private static CertificatePdf.Content content(String holder, String course, String center, String grade) {
        return new CertificatePdf.Content(holder, course, center, grade, 87, ISSUED, "MV-AB12-CD34");
    }

    private static byte[] png() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(40, 20, BufferedImage.TYPE_INT_ARGB), "png", out);
        return out.toByteArray();
    }
}
