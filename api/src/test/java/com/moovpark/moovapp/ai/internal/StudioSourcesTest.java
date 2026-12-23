package com.moovpark.moovapp.ai.internal;

import com.moovpark.moovapp.shared.error.ApiException;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Nguồn chữ từ link cho AI sinh bài (B19): trích chữ HTML và chặn SSRF. Đọc file giáo án do ai-service làm (xem StudioIT, HttpAiGatewayTest). */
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
            assertThatThrownBy(() -> sources.fromUrl(url)).as(url).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("SOURCE_URL_INVALID"));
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
    void aPageTooBigToDownloadWholeSaysSo() throws Exception {
        StudioSources.Body whole = StudioSources.readLimited(new java.io.ByteArrayInputStream(new byte[2 * 1024 * 1024]));
        StudioSources.Body cut = StudioSources.readLimited(new java.io.ByteArrayInputStream(new byte[2 * 1024 * 1024 + 1]));
        assertThat(whole.cut()).isFalse();
        assertThat(cut.cut()).isTrue();
        assertThat(cut.bytes()).hasSize(2 * 1024 * 1024);
    }

    @Test
    void htmlIsReducedToReadableTextWithoutScriptsOrTags() {
        String text = StudioSources.htmlToText("<html><head><style>p{color:red}</style><script>alert('x')</script></head><body><h1>Cats &amp; dogs</h1><p>Cats <b>like</b> milk.</p>"
                + "<noscript>enable js</noscript><div>Second&nbsp;line</div></body></html>");
        assertThat(text).contains("Cats & dogs").contains("like").contains("milk.").contains("Second line").doesNotContain("alert").doesNotContain("color:red")
                .doesNotContain("<").doesNotContain("enable js");
    }
}
