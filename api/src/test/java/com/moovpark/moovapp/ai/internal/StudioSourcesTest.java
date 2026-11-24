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
        assertThat(sources.fromFile(pdf, 1000)).contains("Cats like milk");
        assertThat(sources.fromFile(pdf, 10)).hasSize(10);
    }

    @Test
    void aBadOrEmptyFileIsRefusedWithAClearCode() throws Exception {
        StudioSources sources = new StudioSources();
        assertThatThrownBy(() -> sources.fromFile(new byte[0], 1000)).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("FILE_INVALID"));
        assertThatThrownBy(() -> sources.fromFile("%PDF-1.4 truncated".getBytes(), 1000)).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("FILE_INVALID"));
        // PDF không có chữ (như bản scan): báo rõ thay vì gửi chuỗi rỗng cho AI.
        assertThatThrownBy(() -> sources.fromFile(pdf(""), 1000)).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("SOURCE_EMPTY"));
    }

    private static byte[] zip(String... namesAndContents) throws Exception {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream(); java.util.zip.ZipOutputStream zip = new java.util.zip.ZipOutputStream(out)) {
            for (int i = 0; i < namesAndContents.length; i += 2) {
                zip.putNextEntry(new java.util.zip.ZipEntry(namesAndContents[i]));
                zip.write(namesAndContents[i + 1].getBytes(java.nio.charset.StandardCharsets.UTF_8));
                zip.closeEntry();
            }
            zip.finish();
            return out.toByteArray();
        }
    }

    @Test
    void docxPptxAndXlsxYieldTheirTextInReadingOrder() throws Exception {
        StudioSources sources = new StudioSources();
        String w = "xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"";
        byte[] docx = zip("[Content_Types].xml", "<Types/>", "word/document.xml",
                "<w:document " + w + "><w:body><w:p><w:r><w:t>Cats like milk.</w:t></w:r></w:p><w:p><w:r><w:t>Dogs like bones.</w:t></w:r></w:p></w:body></w:document>");
        assertThat(sources.fromFile(docx, 1000)).isEqualTo("Cats like milk.\nDogs like bones.");
        String a = "xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\"";
        // Slide 2 đứng trước slide 10 theo THỨ TỰ SỐ (không theo thứ tự chữ).
        byte[] pptx = zip("ppt/slides/slide10.xml", "<p " + a + "><a:p><a:t>Ten</a:t></a:p></p>", "ppt/slides/slide2.xml", "<p " + a + "><a:p><a:t>Two</a:t></a:p></p>");
        assertThat(sources.fromFile(pptx, 1000)).isEqualTo("Two\n\nTen");
        byte[] xlsx = zip("xl/sharedStrings.xml", "<sst><si><t>bread</t></si><si><t>rice</t></si></sst>");
        assertThat(sources.fromFile(xlsx, 1000)).isEqualTo("bread\nrice");
    }

    @Test
    void plainTextMarkdownCsvAndHtmlAreRead() {
        StudioSources sources = new StudioSources();
        assertThat(sources.fromFile("\uFEFF# Food\nbread, rice".getBytes(java.nio.charset.StandardCharsets.UTF_8), 1000)).isEqualTo("# Food\nbread, rice");
        assertThat(sources.fromFile("Tiếng Việt có dấu".getBytes(java.nio.charset.StandardCharsets.UTF_8), 1000)).isEqualTo("Tiếng Việt có dấu");
        assertThat(sources.fromFile("<!DOCTYPE html><html><body><script>x()</script><p>Cats <b>like</b> milk.</p></body></html>".getBytes(), 1000)).contains("Cats").contains("milk.").doesNotContain("x()");
    }

    @Test
    void legacyEncodingsAndUtf16AreDecodedAndAnXlsxWithoutStringsIsEmptyNotUnsupported() throws Exception {
        StudioSources sources = new StudioSources();
        // CSV Excel tiếng Việt lưu mặc định bằng Windows-1258; "Cà phê" có dấu thanh tách rời hoặc chữ à (0xE0) tuỳ bảng mã, nên chỉ kiểm phần ASCII và chữ à.
        byte[] cp1258 = "Ca phe, ph\u00E0".getBytes(java.nio.charset.Charset.forName("windows-1258"));
        assertThat(sources.fromFile(cp1258, 1000)).startsWith("Ca phe, ph");
        // getBytes(UTF_16LE) của chuỗi bắt đầu bằng U+FEFF đã mở đầu bằng BOM FF FE.
        byte[] withBom = "\uFEFFhello world".getBytes(java.nio.charset.StandardCharsets.UTF_16LE);
        assertThat(sources.fromFile(withBom, 1000)).isEqualTo("hello world");
        // "7zip tips" là văn bản thường, không phải file nén 7z.
        assertThat(sources.fromFile("7zip tips".getBytes(), 1000)).isEqualTo("7zip tips");
        assertThatThrownBy(() -> sources.fromFile(zip("xl/workbook.xml", "<workbook/>"), 1000)).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("SOURCE_EMPTY"));
    }

    @Test
    void unreadableOrUnsafeFilesAreRefusedWithClearCodes() throws Exception {
        StudioSources sources = new StudioSources();
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10};
        byte[] ole = {(byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0, (byte) 0xA1, (byte) 0xB1, 0x1A, (byte) 0xE1};
        byte[] binary = {1, 2, 0, 3, 4};
                for (byte[] file : new byte[][]{png, ole, binary, zip("other.txt", "hi")}) {
            assertThatThrownBy(() -> sources.fromFile(file, 1000)).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("FILE_TYPE_UNSUPPORTED"));
        }
        assertThatThrownBy(() -> sources.fromFile("   \n ".getBytes(), 1000)).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("SOURCE_EMPTY"));
        assertThatThrownBy(() -> sources.fromFile(new byte[21 * 1024 * 1024], 1000)).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("FILE_INVALID"));
    }

    @Test
    void aZipBombAndAnXxeAreNotFollowed() throws Exception {
        StudioSources sources = new StudioSources();
        // Một phần giải nén ra hơn 20MB (nén được vài chục KB): bị từ chối, không đọc hết vào RAM.
        String huge = "<w:document xmlns:w=\"x\"><w:p><w:t>" + "a".repeat(21 * 1024 * 1024) + "</w:t></w:p></w:document>";
        assertThatThrownBy(() -> sources.fromFile(zip("word/document.xml", huge), 1000)).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("FILE_INVALID"));
        // Thực thể ngoài (đọc file máy chủ): DTD tắt nên XML bị từ chối, nội dung /etc/passwd không bao giờ vào kết quả.
        String xxe = "<?xml version=\"1.0\"?><!DOCTYPE d [<!ENTITY x SYSTEM \"file:///etc/passwd\">]><w:document xmlns:w=\"x\"><w:p><w:t>&x;</w:t></w:p></w:document>";
        try {
            String text = sources.fromFile(zip("word/document.xml", xxe), 1000);
            assertThat(text).doesNotContain("root:");
        } catch (ApiException e) {
            assertThat(e.code()).isIn("FILE_INVALID", "SOURCE_EMPTY");
        }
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
