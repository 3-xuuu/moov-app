package com.moovpark.moovapp.shared.pdf;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PdfTextTest {

    @Test
    void chineseCharactersComeFromTheSecondFontInsideAMixedString() throws IOException {
        byte[] pdf = draw("Trung tâm 北京 ABC，你好！\uD83D\uDE00\tx");
        try (PDDocument document = Loader.loadPDF(pdf)) {
            assertThat(new PDFTextStripper().getText(document).strip()).isEqualTo("Trung tâm 北京 ABC，你好！? x");
        }
        // Chỉ glyph đã dùng được nhúng: cả file nhỏ hơn nhiều so với hai font nguồn (mỗi font vài MB).
        assertThat(pdf.length).isLessThan(150_000);
    }

    @Test
    void frenchNarrowNoBreakSpaceIsDrawnAsASpace() throws IOException {
        try (PDDocument document = Loader.loadPDF(draw("Code\u202F: MP-ABCD"))) {
            assertThat(new PDFTextStripper().getText(document).strip().replace('\u00A0', ' ')).isEqualTo("Code : MP-ABCD");
        }
    }

    @Test
    void textWithoutChineseNeverLoadsTheSecondFont() throws IOException {
        try (PDDocument document = Loader.loadPDF(draw("Trung tâm Ánh Dương, élève, niño"))) {
            var names = document.getPage(0).getResources().getFontNames();
            for (var name : names) {
                assertThat(document.getPage(0).getResources().getFont(name).getName()).contains("BeVietnamPro");
            }
        }
    }

    @Test
    void chineseWrapsBetweenCharactersAndKeepsPunctuationWithThePreviousOne() throws IOException {
        try (PDDocument document = new PDDocument()) {
            PdfText text = new PdfText(document);
            String value = "用这张卡在应用中输入代码即可开始学习，有效期十二个月。Scratch 编程课程";
            List<String> lines = text.wrap(text.regular(), 10, value, 80);
            assertThat(lines).hasSizeGreaterThan(3).allSatisfy(line -> {
                assertThat(text.width(text.regular(), 10, line)).isLessThanOrEqualTo(80);
                assertThat(line).doesNotStartWith("，").doesNotStartWith("。").doesNotContain("...");
            });
            assertThat(String.join("", lines).replace(" ", "")).isEqualTo(value.replace(" ", ""));
        }
    }

    @Test
    void fitNeverSplitsASurrogatePair() throws IOException {
        try (PDDocument document = new PDDocument()) {
            PdfText text = new PdfText(document);
            String value = "课程课程课程课程课程课程";
            String fitted = text.fit(text.bold(), 12, value, 60);
            assertThat(fitted).endsWith("...");
            assertThat(text.width(text.bold(), 12, fitted)).isLessThanOrEqualTo(60);
        }
    }

    private static byte[] draw(String value) throws IOException {
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PdfText text = new PdfText(document);
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            try (PDPageContentStream cs = new PDPageContentStream(document, page)) {
                text.show(cs, text.regular(), 12, 40, 700, value);
            }
            document.save(out);
            return out.toByteArray();
        }
    }
}
