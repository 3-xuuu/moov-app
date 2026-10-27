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
        assertThat(clientIp.of(request("2001:db8::1"))).isEqualTo("2001:db8::1");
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
