package com.moovpark.moovapp.ai.internal;

import com.moovpark.moovapp.shared.error.ApiException;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Đọc chữ nguồn cho AI sinh bài (B19): file (PDF, DOCX, PPTX, XLSX, TXT, MD, CSV, HTML; đọc ngay trong request, chỉ giữ chữ) hoặc link https. Link do giáo viên nhập nên có chặn SSRF: phân giải DNS
 * rồi chặn mọi địa chỉ nội bộ (loopback, riêng tư, link-local gồm metadata đám mây, CGNAT, multicast, IPv6 ULA), kiểm lại ở TỪNG lần chuyển hướng, không theo
 * chuyển hướng sang http hay cổng lạ. Trần 2MB và timeout 3 giây kết nối, 10 giây đọc.
 *
 * <p>Giới hạn đã biết: kiểm DNS và kết nối là hai lần phân giải riêng, nên máy chủ DNS độc hại có thể trả địa chỉ khác ở lần hai (DNS rebinding). Người gọi là
 * giáo viên đã đăng nhập, mỗi trung tâm bị hạn mức job theo ngày, và máy chủ không trả thân phản hồi cho người gọi (chỉ chữ thô đi tới AI), nên rủi ro còn lại là
 * dò mạng nội bộ qua việc job thành công hay không; muốn chặn hẳn thì đặt api sau proxy ra ngoài (egress) chỉ cho phép internet công cộng.</p>
 */
@Component
class StudioSources {

    static final long MAX_FILE_BYTES = 10L * 1024 * 1024;
    /** Chống zip bomb ở DOCX, PPTX, XLSX: mỗi phần tối đa 20MB, cả file tối đa 40MB sau giải nén, tối đa 3000 phần. */
    static final int MAX_ZIP_ENTRY_BYTES = 20 * 1024 * 1024;
    static final int MAX_ZIP_TOTAL_BYTES = 40 * 1024 * 1024;
    static final int MAX_ZIP_ENTRIES = 3000;
    static final int MAX_PDF_PAGES = 300;
    static final int MAX_FETCH_BYTES = 2 * 1024 * 1024;
    static final int MAX_REDIRECTS = 3;

    // Các regex HTML phải chạy tuyến tính: file HTML tải lên tới 10MB, mà `<[^>]*>` hay `.*?</script>` không có điểm dừng sẽ quét tới hết chuỗi ở MỖI dấu `<`
    // (bình phương). `[^<>]` dừng ngay ở dấu `<` kế tiếp; thẻ script, style không đóng thì ăn tới hết tài liệu (như trình duyệt) nên chỉ khớp một lần.
    private static final Pattern SCRIPTS = Pattern.compile("(?is)<(script|style|noscript|svg)[^<>]*>.*?(?:</\\1\\s*>|\\z)");
    private static final Pattern TAGS = Pattern.compile("(?s)<[^<>]*>");
    private static final Pattern LINE_TAGS = Pattern.compile("(?i)<(br|/p|/div|/li|/h[1-6]|/tr)[^<>]*>");
    private static final Pattern HTML_START = Pattern.compile("(?is)^<(!doctype\\s+html|html|head|body|\\?xml|!--|meta|title|div|p|h[1-6]|table|ul|ol|section|article|main)[\\s>/].*");
    private static final Pattern SPACES = Pattern.compile("[ \\t\\x0B\\f\\r]+");
    private static final Pattern BLANK_LINES = Pattern.compile("\\n\\s*\\n+");
    private static final Pattern CHARSET = Pattern.compile("(?i)charset=\"?([\\w-]+)");

    private final Function<String, InetAddress[]> resolver;

    @Autowired
    StudioSources() {
        this(host -> {
            try {
                return InetAddress.getAllByName(host);
            } catch (UnknownHostException e) {
                return new InetAddress[0];
            }
        });
    }

    /** Test: thay bộ phân giải DNS. */
    StudioSources(Function<String, InetAddress[]> resolver) {
        this.resolver = resolver;
    }

    /**
     * Chữ của một file giáo viên tải lên, nhận dạng theo NỘI DUNG (không tin tên file hay loại gửi lên): PDF, DOCX, PPTX, XLSX (zip chứa XML, đọc bằng StAX đã tắt DTD
     * và thực thể ngoài), còn lại là văn bản UTF-8 (TXT, MD, CSV, HTML).
     *
     * @throws ApiException 400 {@code FILE_INVALID} (hỏng, có mật khẩu, quá lớn), {@code FILE_TYPE_UNSUPPORTED} (ảnh, .doc, .ppt, .xls cũ, loại lạ) hoặc {@code SOURCE_EMPTY}
     */
    String fromFile(byte[] file, int maxChars) {
        if (file.length == 0 || file.length > MAX_FILE_BYTES) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "FILE_INVALID", "File phải có dung lượng từ 1 byte tới 10MB.");
        }
        if (startsWith(file, "%PDF-")) {
            return requireText(clean(pdfText(file)), maxChars);
        }
        if (startsWith(file, "PK\u0003\u0004")) {
            return requireText(clean(officeText(file)), maxChars);
        }
        // OLE (.doc, .ppt, .xls cũ), ảnh, nén và các nhị phân khác: không đọc được chữ.
        if (startsWith(file, "\u00D0\u00CF\u0011\u00E0") || startsWith(file, "\u0089PNG") || startsWith(file, "\u00FF\u00D8\u00FF") || startsWith(file, "GIF8") || startsWith(file, "RIFF")
                || startsWith(file, "7z¼¯'\u001C") || startsWith(file, "Rar!") || startsWith(file, "\u001F\u008B")) {
            throw unsupported();
        }
        String text = decodeText(file);
        if (text == null) {
            throw unsupported();
        }
        String head = text.stripLeading();
        // Chỉ xét phần đầu cho việc nhận dạng HTML (khớp trên cả file 10MB không cần thiết).
        boolean html = HTML_START.matcher(head.substring(0, Math.min(head.length(), 200))).matches();
        // HTML cắt ở trần như link (2MB): chữ nguồn vốn đã bị cắt theo trần ký tự, không cần dựng hết 10MB thẻ.
        return requireText(clean(html ? htmlToText(text.length() > MAX_FETCH_BYTES ? text.substring(0, MAX_FETCH_BYTES) : text) : text), maxChars);
    }

    private static ApiException unsupported() {
        return new ApiException(HttpStatus.BAD_REQUEST, "FILE_TYPE_UNSUPPORTED", "Chưa đọc được loại file này. Dùng PDF, DOCX, PPTX, XLSX, TXT, MD, CSV hoặc HTML (ảnh và Word, PowerPoint cũ thì lưu lại thành PDF hay DOCX).");
    }

    private static boolean startsWith(byte[] data, String prefix) {
        if (data.length < prefix.length()) {
            return false;
        }
        for (int i = 0; i < prefix.length(); i++) {
            if ((data[i] & 0xFF) != prefix.charAt(i)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Văn bản của file chữ: UTF-16 có BOM (Excel "Unicode Text"), UTF-8 (BOM đầu file được bỏ), hoặc bảng mã Windows cũ (CSV Excel tiếng Việt lưu mặc định là Windows-1258,
     * Tây Âu là 1252). Null nếu là nhị phân (có byte NUL ngoài UTF-16). Bảng mã Windows giải mã được mọi chuỗi byte nên chỉ dùng sau khi UTF-8 không hợp lệ và các
     * chữ ký nhị phân đã bị loại ở {@link #fromFile}.
     */
    private static String decodeText(byte[] data) {
        if (data.length >= 2 && (data[0] & 0xFF) == 0xFE && (data[1] & 0xFF) == 0xFF) {
            return new String(data, 2, data.length - 2, StandardCharsets.UTF_16BE);
        }
        if (data.length >= 2 && (data[0] & 0xFF) == 0xFF && (data[1] & 0xFF) == 0xFE) {
            return new String(data, 2, data.length - 2, StandardCharsets.UTF_16LE);
        }
        for (byte b : data) {
            if (b == 0) {
                return null;
            }
        }
        try {
            String text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(data)).toString();
            return text.startsWith("\uFEFF") ? text.substring(1) : text;
        } catch (CharacterCodingException e) {
            return new String(data, Charset.isSupported("windows-1258") ? Charset.forName("windows-1258") : Charset.forName("windows-1252"));
        }
    }

    private static String pdfText(byte[] pdf) {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            if (document.isEncrypted() || document.getNumberOfPages() > MAX_PDF_PAGES) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "FILE_INVALID", "PDF có mật khẩu hoặc quá " + MAX_PDF_PAGES + " trang.");
            }
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setEndPage(document.getNumberOfPages());
            return stripper.getText(document);
        } catch (IOException | RuntimeException e) {
            if (e instanceof ApiException api) {
                throw api;
            }
            throw new ApiException(HttpStatus.BAD_REQUEST, "FILE_INVALID", "Không đọc được file PDF.");
        }
    }

    /** DOCX ({@code word/document.xml}), PPTX ({@code ppt/slides/slideN.xml} theo thứ tự slide), XLSX ({@code xl/sharedStrings.xml}). Zip khác thì không hỗ trợ. */
    private static String officeText(byte[] zip) {
        TreeMap<Integer, String> slides = new TreeMap<>();
        String document = null;
        String shared = null;
        boolean xlsx = false;
        int entries = 0;
        long total = 0;
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
            ZipEntry entry;
            while ((entry = in.getNextEntry()) != null) {
                if (++entries > MAX_ZIP_ENTRIES) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "FILE_INVALID", "File có quá nhiều phần.");
                }
                String name = entry.getName();
                if (name.startsWith("xl/")) {
                    xlsx = true;
                }
                boolean wanted = name.equals("word/document.xml") || name.equals("xl/sharedStrings.xml") || name.matches("ppt/slides/slide\\d{1,4}\\.xml");
                // Phần không đọc (ảnh, media) vẫn bị giải nén khi bỏ qua: tính cả vào trần tổng, nếu không một phần nén 1000:1 làm tốn CPU không giới hạn.
                if (!wanted) {
                    total += drain(in, MAX_ZIP_TOTAL_BYTES - total);
                    continue;
                }
                byte[] xml = readEntry(in);
                total += xml.length;
                if (total > MAX_ZIP_TOTAL_BYTES) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "FILE_INVALID", "File giải nén quá lớn.");
                }
                if (name.equals("word/document.xml")) {
                    document = xmlText(xml, "t", "p");
                } else if (name.equals("xl/sharedStrings.xml")) {
                    shared = xmlText(xml, "t", "si");
                } else {
                    slides.put(Integer.parseInt(name.replaceAll("\\D", "")), xmlText(xml, "t", "p"));
                }
            }
        } catch (IOException | RuntimeException e) {
            if (e instanceof ApiException api) {
                throw api;
            }
            throw new ApiException(HttpStatus.BAD_REQUEST, "FILE_INVALID", "Không đọc được file.");
        }
        if (document != null) {
            return document;
        }
        if (!slides.isEmpty()) {
            return String.join("\n\n", slides.values());
        }
        if (shared != null) {
            return shared;
        }
        // Bảng tính chỉ có số hay chuỗi nhúng trong ô (không có sharedStrings): đúng loại file, nhưng không có chữ để đọc.
        if (xlsx) {
            return "";
        }
        throw unsupported();
    }

    /** Giải nén bỏ một phần không cần đọc, dừng ở {@code limit} byte còn lại của trần tổng. Trả số byte đã giải nén. */
    private static long drain(ZipInputStream in, long limit) throws IOException {
        byte[] buffer = new byte[8192];
        long read = 0;
        int n;
        while ((n = in.read(buffer)) != -1) {
            read += n;
            if (read > limit) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "FILE_INVALID", "File giải nén quá lớn.");
            }
        }
        return read;
    }

    /** Đọc một phần của zip, dừng ở trần: một phần giải nén ra khổng lồ (zip bomb) bị từ chối thay vì làm hết RAM. */
    private static byte[] readEntry(ZipInputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        while ((read = in.read(buffer)) != -1) {
            if (out.size() + read > MAX_ZIP_ENTRY_BYTES) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "FILE_INVALID", "File giải nén quá lớn.");
            }
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }

    /** Chữ trong các phần tử {@code textTag} (w:t, a:t, t), xuống dòng khi hết {@code blockTag} (đoạn, slide, ô). DTD và thực thể ngoài tắt (XXE). */
    static String xmlText(byte[] xml, String textTag, String blockTag) {
        XMLInputFactory factory = XMLInputFactory.newFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        StringBuilder out = new StringBuilder();
        boolean inText = false;
        try {
            XMLStreamReader reader = factory.createXMLStreamReader(new ByteArrayInputStream(xml));
            while (reader.hasNext()) {
                int event = reader.next();
                if (event == XMLStreamConstants.START_ELEMENT) {
                    inText = reader.getLocalName().equals(textTag);
                } else if (event == XMLStreamConstants.CHARACTERS && inText) {
                    out.append(reader.getText());
                } else if (event == XMLStreamConstants.END_ELEMENT) {
                    inText = false;
                    if (reader.getLocalName().equals(blockTag)) {
                        out.append('\n');
                    }
                }
            }
            reader.close();
        } catch (XMLStreamException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "FILE_INVALID", "Không đọc được nội dung file.");
        }
        return out.toString();
    }

    /**
     * @throws ApiException 400 {@code SOURCE_URL_INVALID} (không phải https công khai) hoặc {@code SOURCE_EMPTY}; 502 {@code SOURCE_FETCH_FAILED}
     */
    String fromUrl(String url, int maxChars) {
        URI uri = parse(url);
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            checkPublic(uri);
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection) uri.toURL().openConnection();
                connection.setInstanceFollowRedirects(false);
                connection.setConnectTimeout(3_000);
                connection.setReadTimeout(10_000);
                connection.setRequestProperty("Accept", "text/html,text/plain;q=0.9");
                connection.setRequestProperty("User-Agent", "MoovApp-Studio/1.0");
                int status = connection.getResponseCode();
                if (status >= 300 && status < 400) {
                    String location = connection.getHeaderField("Location");
                    if (location == null || hop == MAX_REDIRECTS) {
                        throw fetchFailed();
                    }
                    uri = parse(uri.resolve(location).toString());
                    continue;
                }
                if (status != 200) {
                    throw fetchFailed();
                }
                String type = connection.getContentType() == null ? "" : connection.getContentType().toLowerCase(Locale.ROOT);
                if (!type.startsWith("text/html") && !type.startsWith("text/plain") && !type.startsWith("application/xhtml")) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "SOURCE_URL_INVALID", "Link phải là trang web hoặc văn bản (PDF thì tải lên).");
                }
                byte[] body = readLimited(connection.getInputStream());
                String text = new String(body, charset(type));
                return requireText(clean(type.startsWith("text/plain") ? text : htmlToText(text)), maxChars);
            } catch (IOException e) {
                throw fetchFailed();
            } finally {
                if (connection != null) {
                    connection.disconnect();
                }
            }
        }
        throw fetchFailed();
    }

    /** Trích chữ từ HTML: bỏ script, style và thẻ, giải mã vài thực thể phổ biến. Không cần chính xác tuyệt đối: chữ này chỉ làm nguồn cho AI đọc. */
    static String htmlToText(String html) {
        String text = SCRIPTS.matcher(html).replaceAll(" ");
        text = LINE_TAGS.matcher(text).replaceAll("\n");
        text = TAGS.matcher(text).replaceAll(" ");
        return text.replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'");
    }

    private static String clean(String text) {
        String t = SPACES.matcher(text.replace(' ', ' ')).replaceAll(" ");
        return BLANK_LINES.matcher(t).replaceAll("\n\n").strip();
    }

    private static String requireText(String text, int maxChars) {
        if (text.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "SOURCE_EMPTY", "Không tìm thấy chữ trong nguồn (PDF scan thành ảnh không đọc được).");
        }
        return text.length() > maxChars ? text.substring(0, maxChars) : text;
    }

    private static byte[] readLimited(InputStream in) throws IOException {
        try (in; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                if (out.size() + read > MAX_FETCH_BYTES) {
                    // Trang quá 2MB: lấy phần đầu thay vì từ chối, chữ nguồn vốn đã bị cắt theo trần ký tự.
                    out.write(buffer, 0, MAX_FETCH_BYTES - out.size());
                    break;
                }
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        }
    }

    private static Charset charset(String contentType) {
        var matcher = CHARSET.matcher(contentType);
        if (matcher.find()) {
            try {
                return Charset.forName(matcher.group(1));
            } catch (IllegalArgumentException e) {
                return StandardCharsets.UTF_8;
            }
        }
        return StandardCharsets.UTF_8;
    }

    private static ApiException fetchFailed() {
        return new ApiException(HttpStatus.BAD_GATEWAY, "SOURCE_FETCH_FAILED", "Không tải được trang từ link này.");
    }

    private static ApiException invalidUrl() {
        return new ApiException(HttpStatus.BAD_REQUEST, "SOURCE_URL_INVALID", "Link phải là địa chỉ https công khai.");
    }

    /** https, có tên máy, không có tài khoản trong link, cổng 443 (mặc định). */
    static URI parse(String url) {
        try {
            URI uri = new URI(url == null ? "" : url.strip());
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null || (uri.getPort() != -1 && uri.getPort() != 443)) {
                throw invalidUrl();
            }
            return uri;
        } catch (URISyntaxException e) {
            throw invalidUrl();
        }
    }

    private void checkPublic(URI uri) {
        InetAddress[] addresses = resolver.apply(uri.getHost());
        if (addresses.length == 0) {
            throw invalidUrl();
        }
        for (InetAddress address : addresses) {
            if (!isPublic(address)) {
                throw invalidUrl();
            }
        }
    }

    /** Địa chỉ internet công khai. Từ chối mọi thứ còn lại, kể cả IPv4 viết dạng nhúng trong IPv6. */
    static boolean isPublic(InetAddress address) {
        if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress() || address.isSiteLocalAddress() || address.isMulticastAddress()) {
            return false;
        }
        byte[] b = address.getAddress();
        if (b.length == 4) {
            int a = b[0] & 0xFF;
            int c = b[1] & 0xFF;
            return a != 0 && !(a == 100 && c >= 64 && c <= 127) && !(a == 192 && c == 0 && (b[2] & 0xFF) == 0) && !(a == 198 && (c == 18 || c == 19)) && a < 240;
        }
        // IPv6: ULA fc00::/7; IPv4-mapped/compatible (::ffff:a.b.c.d) đã được Java đổi về Inet4Address, còn lại thì chỉ nhận địa chỉ unicast toàn cầu 2000::/3.
        return (b[0] & 0xE0) == 0x20;
    }
}
