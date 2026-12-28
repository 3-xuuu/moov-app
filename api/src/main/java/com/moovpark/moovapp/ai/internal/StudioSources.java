package com.moovpark.moovapp.ai.internal;

import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Đọc chữ nguồn từ link https cho AI sinh bài (B19). Chữ của file giáo án do ai-service đọc ({@code AiGateway.extractText}), không đọc ở đây. Link do giáo viên nhập nên có chặn SSRF: phân giải DNS
 * rồi chặn mọi địa chỉ nội bộ (loopback, riêng tư, link-local gồm metadata đám mây, CGNAT, multicast, IPv6 ULA), kiểm lại ở TỪNG lần chuyển hướng, không theo
 * chuyển hướng sang http hay cổng lạ. Trần 2MB và timeout 3 giây kết nối, 10 giây đọc.
 *
 * <p>Giới hạn đã biết: kiểm DNS và kết nối là hai lần phân giải riêng, nên máy chủ DNS độc hại có thể trả địa chỉ khác ở lần hai (DNS rebinding). Người gọi là
 * giáo viên đã đăng nhập, mỗi trung tâm bị hạn mức job theo ngày, và máy chủ không trả thân phản hồi cho người gọi (chỉ chữ thô đi tới AI), nên rủi ro còn lại là
 * dò mạng nội bộ qua việc job thành công hay không; muốn chặn hẳn thì đặt api sau proxy ra ngoài (egress) chỉ cho phép internet công cộng.</p>
 */
@Component
class StudioSources {

    /** Tổng dung lượng file giáo án một lượt (chủ dự án chốt 28/12); khớp trần multipart của api, của Caddy và của ai-service. */
    static final long MAX_FILE_BYTES = 400L * 1024 * 1024;
    static final int MAX_FETCH_BYTES = 2 * 1024 * 1024;
    static final int MAX_REDIRECTS = 3;

    // Các regex HTML phải chạy tuyến tính: trang HTML tải về tới 2MB, mà `<[^>]*>` hay `.*?</script>` không có điểm dừng sẽ quét tới hết chuỗi ở MỖI dấu `<`
    // (bình phương). `[^<>]` dừng ngay ở dấu `<` kế tiếp; thẻ script, style không đóng thì ăn tới hết tài liệu (như trình duyệt) nên chỉ khớp một lần.
    private static final Pattern SCRIPTS = Pattern.compile("(?is)<(script|style|noscript|svg)[^<>]*>.*?(?:</\\1\\s*>|\\z)");
    private static final Pattern TAGS = Pattern.compile("(?s)<[^<>]*>");
    private static final Pattern LINE_TAGS = Pattern.compile("(?i)<(br|/p|/div|/li|/h[1-6]|/tr)[^<>]*>");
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

    /** Chữ của một trang. {@code partial}: trang lớn hơn {@code MAX_FETCH_BYTES} nên phần cuối không được tải. */
    record Page(String text, boolean partial) {
    }

    record Body(byte[] bytes, boolean cut) {
    }

    /**
     * @throws ApiException 400 {@code SOURCE_URL_INVALID} (không phải https công khai) hoặc {@code SOURCE_EMPTY}; 502 {@code SOURCE_FETCH_FAILED}
     */
    Page fromUrl(String url) {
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
                Body body = readLimited(connection.getInputStream());
                String text = new String(body.bytes(), charset(type));
                return new Page(requireText(clean(type.startsWith("text/plain") ? text : htmlToText(text))), body.cut());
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

    private static String requireText(String text) {
        if (text.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "SOURCE_EMPTY", "Không tìm thấy chữ trong nguồn (PDF scan thành ảnh không đọc được).");
        }
        return text;
    }

    static Body readLimited(InputStream in) throws IOException {
        try (in; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int read;
            boolean cut = false;
            while ((read = in.read(buffer)) != -1) {
                if (out.size() + read > MAX_FETCH_BYTES) {
                    // Trang quá 2MB: lấy phần đầu thay vì từ chối, và báo giáo viên là trang chưa được tải hết.
                    out.write(buffer, 0, MAX_FETCH_BYTES - out.size());
                    cut = true;
                    break;
                }
                out.write(buffer, 0, read);
            }
            return new Body(out.toByteArray(), cut);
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
