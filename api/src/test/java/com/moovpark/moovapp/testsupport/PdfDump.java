package com.moovpark.moovapp.testsupport;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Locale;

/** Chữ trong PDF kèm trang, vị trí, cỡ và tên font: để so hai bản PDF mà không so từng byte. */
public final class PdfDump {

    private PdfDump() {
    }

    public static String of(byte[] pdf) {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            StringBuilder out = new StringBuilder("pages=" + document.getNumberOfPages() + "\n");
            PDFTextStripper stripper = new PDFTextStripper() {
                @Override
                protected void writeString(String text, List<TextPosition> positions) {
                    TextPosition first = positions.get(0);
                    out.append(String.format(Locale.ROOT, "p%d x=%.2f y=%.2f s=%.2f %s | %s%n", getCurrentPageNo(), first.getXDirAdj(), first.getYDirAdj(), first.getFontSizeInPt(),
                            first.getFont().getName().replaceFirst("^[A-Z]{6}\\+", ""), text));
                }
            };
            stripper.setSortByPosition(true);
            stripper.getText(document);
            return out.toString();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
