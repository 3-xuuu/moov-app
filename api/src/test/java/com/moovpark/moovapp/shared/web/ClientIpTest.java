package com.moovpark.moovapp.shared.web;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;

class ClientIpTest {

    private final ClientIp clientIp = new ClientIp();

    private static MockHttpServletRequest request(String header) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("172.18.0.5");
        if (header != null) {
            request.addHeader("X-Client-IP", header);
        }
        return request;
    }

    @Test
    void usesTheHeaderCaddySets() {
        assertThat(clientIp.of(request("203.0.113.7"))).isEqualTo("203.0.113.7");
        assertThat(clientIp.exact(request("2001:db8::1"))).isEqualTo("2001:db8::1");
    }

    /** Một /64 là của một người: đổi địa chỉ mỗi request không được cho bộ đếm mới (dò mật khẩu, gửi OTP hàng loạt). */
    @Test
    void rateLimitKeysCollapseAnIpv6AddressToItsSlash64() {
        assertThat(clientIp.of(request("2001:db8:aaaa:bbbb:1:2:3:4"))).isEqualTo("2001:0db8:aaaa:bbbb::/64");
        assertThat(clientIp.of(request("2001:db8:aaaa:bbbb:ffff:eeee:dddd:cccc"))).isEqualTo(clientIp.of(request("2001:db8:aaaa:bbbb::9")));
        assertThat(clientIp.of(request("2001:db8:aaaa:bbbc::1"))).as("/64 khác").isNotEqualTo(clientIp.of(request("2001:db8:aaaa:bbbb::1")));
        assertThat(clientIp.of(request("::1"))).isEqualTo("0000:0000:0000:0000::/64");
        assertThat(clientIp.of(request("::ffff:203.0.113.7"))).as("IPv4 ánh xạ").isEqualTo("203.0.113.7");
    }

    /**
     * Giá trị lọt qua IP_LIKE nhưng không phải địa chỉ hợp lệ giữ nguyên và KHÔNG bao giờ tra DNS (InetAddress.getByName tra DNS
     * với chuỗi như "a:b" hay ".a:b": mỗi request bị giới hạn sẽ chặn một luồng Tomcat). Phải nhanh, không chờ bộ phân giải.
     */
    @ParameterizedTest
    @ValueSource(strings = {".a:b", "a:b", "abc:def", "1:2:3", "1::2::3", "12345::1", ":::", "1.2.3.4:5", "::ffff:1.2.3", "::ffff:1.2.3.256", "a.b.c.d:e", "1:2:3:4:5:6:7:8:9"})
    void anInvalidAddressIsKeptAsIsWithoutADnsLookup(String value) {
        long started = System.nanoTime();

        assertThat(clientIp.of(request(value))).isEqualTo(value);

        assertThat((System.nanoTime() - started) / 1_000_000).as("không chờ DNS").isLessThan(500);
    }

    @Test
    void compressedAndFullAddressesOfTheSameSlash64Match() {
        assertThat(clientIp.of(request("2001:db8::1"))).isEqualTo("2001:0db8:0000:0000::/64");
        assertThat(clientIp.of(request("2001:0db8:0000:0000:0000:0000:0000:0001"))).isEqualTo("2001:0db8:0000:0000::/64");
        assertThat(clientIp.of(request("2001:DB8:0:0:ffff::9"))).isEqualTo("2001:0db8:0000:0000::/64");
        assertThat(clientIp.of(request("fe80::1:2:3:4"))).isEqualTo("fe80:0000:0000:0000::/64");
        assertThat(clientIp.of(request("::2"))).isEqualTo("0000:0000:0000:0000::/64");
    }

    @Test
    void theExactAddressIsKeptForAuditAllowlistsAndPaymentUrls() {
        assertThat(clientIp.exact(request("2001:db8:aaaa:bbbb:1:2:3:4"))).isEqualTo("2001:db8:aaaa:bbbb:1:2:3:4");
        assertThat(clientIp.exact(request("203.0.113.7"))).isEqualTo("203.0.113.7");
    }

    @Test
    void fallsBackToTheSocketAddress() {
        assertThat(clientIp.of(request(null))).isEqualTo("172.18.0.5");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "  ", "not an ip", "1.2.3.4, 5.6.7.8", "<script>", "11111111111111111111111111111111111111111111111111111111111"})
    void ignoresAHeaderThatIsNotAnIp(String header) {
        assertThat(clientIp.of(request(header))).isEqualTo("172.18.0.5");
    }
}
