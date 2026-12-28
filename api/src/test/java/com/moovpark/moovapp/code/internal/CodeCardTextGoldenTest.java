package com.moovpark.moovapp.code.internal;

import com.moovpark.moovapp.shared.AppUrls;
import com.moovpark.moovapp.testsupport.Golden;
import com.moovpark.moovapp.testsupport.PdfDump;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Thẻ mã in tiếng Việt và Anh giữ đúng chữ, vị trí và cỡ chữ như trước khi có thêm tiếng (B29). */
class CodeCardTextGoldenTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    @Test
    void cards() throws IOException {
        AppUrls urls = Mockito.mock(AppUrls.class);
        Mockito.when(urls.student(Mockito.anyString(), Mockito.anyString())).thenAnswer(i -> "https://" + i.getArgument(0) + ".app.moovpark.com" + i.getArgument(1));
        CodeExportWriter writer = new CodeExportWriter(urls, slug -> java.util.Optional.empty());
        for (String lang : new String[]{"vi", "en"}) {
            StringBuilder out = new StringBuilder();
            for (int[] variant : new int[][]{{1, 0}, {3, 0}, {12, 0}, {3, 1}}) {
                int months = variant[0];
                Instant expiresAt = variant[1] == 1 ? Instant.parse("2027-03-31T10:00:00Z") : null;
                for (String instruction : new String[]{null, "  ", "Dòng hướng dẫn riêng của trung tâm 😀 rất dài " + "x".repeat(60)}) {
                    ByteArrayOutputStream pdf = new ByteArrayOutputStream();
                    writer.writePdf(data(months, expiresAt), new CodeExportWriter.Center("Trung tâm Ngoại ngữ Ngôi Sao Phương Nam chi nhánh Bình Thạnh 😀", "abc", ZONE),
                            options(lang, instruction), pdf);
                    out.append("== months=").append(months).append(" expires=").append(expiresAt).append(" instruction=").append(instruction).append('\n')
                            .append(PdfDump.of(pdf.toByteArray()).replace(DateTimeFormatter.ofPattern("dd/MM/yyyy").format(Instant.now().atZone(ZONE)), "<today>"));
                }
            }
            Golden.check("i18n/code-cards-" + lang + ".txt", out.toString());
        }
    }

    private static CodeExportWriter.PrintOptions options(String lang, String instruction) {
        return new CodeExportWriter.PrintOptions(false, true, lang, instruction);
    }

    private static CodeBatchService.ExportData data(int months, Instant expiresAt) {
        List<CodeBatchService.ExportCode> codes = new ArrayList<>();
        for (int i = 1; i <= 12; i++) {
            codes.add(new CodeBatchService.ExportCode(i, "ABCD-EFGH-JKLM-NP" + String.format("%02d", i), "AVAILABLE"));
        }
        CodeBatchService.BatchView batch = new CodeBatchService.BatchView(new UUID(0, 1), 7, "Cô Lan", new UUID(0, 2), "Lập trình Scratch cho bé: khoá nâng cao rất dài tên đầy đủ", null,
                null, 12, months, "ACTIVATION", expiresAt, 1, 12, Instant.parse("2026-12-01T00:00:00Z"), null, null);
        return new CodeBatchService.ExportData(batch, codes);
    }
}
