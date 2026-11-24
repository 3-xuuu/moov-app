package com.moovpark.moovapp.ai.internal;

import com.moovpark.moovapp.shared.error.ApiException;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.net.InetAddress;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Nguồn chữ cho AI sinh bài (B19): đọc PDF, trích chữ HTML, và chặn SSRF của link. */
class StudioSourcesTest {

    private static InetAddress ip(String literal) throws Exception {
        return InetAddress.getByName(literal);
    }

    @Test
    void everyInternalAddressIsRefusedAndOnlyPublicOnesPass() throws Exception {
        for (String blocked : new String[]{"127.0.0.1", "0.0.0.0", "10.1.2.3", "172.16.0.5", "172.31.255.1", "192.168.1.1", "169.254.169.254", "100.64.0.1", "100.127.255.255",
                "224.0.0.1", "255.255.255.255", "198.18.0.1", "::1", "::", "fe80::1", "fc00::1", "fd12:3456::1", "::ffff:127.0.0.1", "::ffff:10.0.0.1"}) {
            assertThat(StudioSources.isPublic(ip(blocked))).as(blocked).isFalse();
        }
        for (String open : new String[]{"93.184.216.34", "8.8.8.8", "100.63.255.255", "100.128.0.1", "172.32.0.1", "2606:4700:4700::1111"}) {
            assertThat(StudioSources.isPublic(ip(open))).as(open).isTrue();
        }
    }

    @Test
    void onlyPlainHttpsLinksOnThePublicPortAreAccepted() {
        for (String bad : new String[]{"http://example.com/a", "ftp://example.com/a", "file:///etc/passwd", "https://user:pw@example.com/", "https://example.com:8443/", "https:///x",
                "not a url", "", "javascript:alert(1)"}) {
            assertThatThrownBy(() -> StudioSources.parse(bad)).as(bad).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("SOURCE_URL_INVALID"));
        }
        assertThat(StudioSources.parse("https://example.com/path?q=1").getHost()).isEqualTo("example.com");
        assertThat(StudioSources.parse(" https://example.com:443/x ").getPort()).isEqualTo(443);
    }

    @Test
    void aHostThatResolvesToAnInternalAddressOrNowhereIsRefusedBeforeAnyConnection() throws Exception {
        // Bộ phân giải giả: một tên trỏ vào mạng nội bộ, một tên có cả địa chỉ công khai lẫn nội bộ (DNS đa bản ghi), một tên không có bản ghi.
        StudioSources sources = new StudioSources(host -> switch (host) {
            case "internal.example.com" -> new InetAddress[]{unchecked("10.0.0.7")};
            case "mixed.example.com" -> new InetAddress[]{unchecked("93.184.216.34"), unchecked("169.254.169.254")};
            default -> new InetAddress[0];
        });
        for (String url : new String[]{"https://internal.example.com/", "https://mixed.example.com/", "https://nowhere.example.com/"}) {
            assertThatThrownBy(() -> sources.fromUrl(url, 1000)).as(url).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("SOURCE_URL_INVALID"));
        }
    }

    private static InetAddress unchecked(String literal) {
        try {
            return InetAddress.getByName(literal);
        } catch (java.net.UnknownHostException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void htmlIsReducedToReadableTextWithoutScriptsOrTags() {
        String text = StudioSources.htmlToText("<html><head><style>p{color:red}</style><script>alert('x')</script></head><body><h1>Cats &amp; dogs</h1><p>Cats <b>like</b> milk.</p>"
                + "<noscript>enable js</noscript><div>Second&nbsp;line</div></body></html>");
        assertThat(text).contains("Cats & dogs").contains("like").contains("milk.").contains("Second line").doesNotContain("alert").doesNotContain("color:red")
                .doesNotContain("<").doesNotContain("enable js");
    }

    @Test
    void aPdfYieldsItsTextCappedAtTheLimit() throws Exception {
        StudioSources sources = new StudioSources();
        byte[] pdf = pdf("Cats like milk and fish every single day.");
        assertThat(sources.fromPdf(pdf, 1000)).contains("Cats like milk");
        assertThat(sources.fromPdf(pdf, 10)).hasSize(10);
    }

    @Test
    void aBadOrEmptyPdfIsRefusedWithAClearCode() throws Exception {
        StudioSources sources = new StudioSources();
        assertThatThrownBy(() -> sources.fromPdf(new byte[0], 1000)).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("PDF_INVALID"));
        assertThatThrownBy(() -> sources.fromPdf("<html>not a pdf</html>".getBytes(), 1000)).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("PDF_INVALID"));
        assertThatThrownBy(() -> sources.fromPdf("%PDF-1.4 truncated".getBytes(), 1000)).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("PDF_INVALID"));
        // PDF không có chữ (như bản scan): báo rõ thay vì gửi chuỗi rỗng cho AI.
        assertThatThrownBy(() -> sources.fromPdf(pdf(""), 1000)).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("SOURCE_EMPTY"));
    }

    private static byte[] pdf(String text) throws Exception {
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage();
            document.addPage(page);
            if (!text.isEmpty()) {
                try (PDPageContentStream stream = new PDPageContentStream(document, page)) {
                    stream.beginText();
                    stream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                    stream.newLineAtOffset(50, 700);
                    stream.showText(text);
                    stream.endText();
                }
            }
            document.save(out);
            return out.toByteArray();
        }
    }
}
