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
            byte[] pdf = CertificatePdf.render(new CertificatePdf.Content("Nguyễn Thị Ngọc Ánh", "Sân khấu Khối: lập trình bằng khối", "Future Education", grade, 86, Instant.parse("2026-12-10T05:00:00Z"), "MP-ABCD-EFGH-JKMN"), URL);
            assertThat(new String(pdf, 0, 4, java.nio.charset.StandardCharsets.US_ASCII)).isEqualTo("%PDF");
        }
        // Tên rất dài, emoji và chữ CJK (không có trong font): không ném lỗi, ký tự lạ thành "?".
        byte[] odd = CertificatePdf.render(new CertificatePdf.Content("Trần Văn " + "Rất Dài ".repeat(12) + "😀 日本", "Khoá " + "học ".repeat(40), "Trung tâm 😀 " + "x".repeat(200), "GOOD", 100,
                Instant.parse("2026-12-10T05:00:00Z"), "MP-ABCD-EFGH-JKMN"), URL);
        assertThat(odd.length).isGreaterThan(5_000);
        String out = System.getenv("CERTIFICATE_SAMPLE_OUT");
        if (out != null) {
            Files.write(Path.of(out), CertificatePdf.render(new CertificatePdf.Content("Nguyễn Thị Ngọc Ánh", "Sân khấu Khối: lập trình bằng khối", "Future Education", "EXCELLENT", 92,
                    Instant.parse("2026-12-10T05:00:00Z"), "MP-ABCD-EFGH-JKMN"), URL));
        }
    }
}
