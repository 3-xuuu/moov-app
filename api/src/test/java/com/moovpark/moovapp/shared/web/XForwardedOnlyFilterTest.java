package com.moovpark.moovapp.shared.web;

import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

class XForwardedOnlyFilterTest {

    private final XForwardedOnlyFilter filter = new XForwardedOnlyFilter();

    @Test
    void xForwardedHostIsHonoured() throws Exception {
        MockHttpServletRequest request = request();
        request.addHeader("X-Forwarded-Host", "abc.app.moovpark.com");
        request.addHeader("X-Forwarded-Proto", "https");

        HttpServletRequest seen = run(request);

        assertThat(seen.getServerName()).isEqualTo("abc.app.moovpark.com");
        assertThat(seen.getScheme()).isEqualTo("https");
    }

    /** Đã tái hiện trên Tomcat thật: Forwarded thắng X-Forwarded-Host và đưa request tenant thành request của trang Moov. */
    @Test
    void aClientForwardedHeaderCannotOverrideTheHost() throws Exception {
        MockHttpServletRequest request = request();
        request.addHeader("X-Forwarded-Host", "evil.app.moovpark.com");
        request.addHeader("Forwarded", "host=app.moovpark.com;proto=https");

        HttpServletRequest seen = run(request);

        assertThat(seen.getServerName()).isEqualTo("evil.app.moovpark.com");
        assertThat(seen.getScheme()).as("proto của Forwarded cũng bị bỏ").isEqualTo("http");
    }

    @Test
    void forwardedAloneChangesNothing() throws Exception {
        MockHttpServletRequest request = request();
        request.addHeader("Forwarded", "host=app.moovpark.com");

        HttpServletRequest seen = run(request);

        assertThat(seen.getServerName()).isEqualTo("internal");
    }

    private static MockHttpServletRequest request() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/moov-admin/centers");
        request.setServerName("internal");
        return request;
    }

    private HttpServletRequest run(MockHttpServletRequest request) throws Exception {
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(request, new MockHttpServletResponse(), chain);
        return (HttpServletRequest) chain.getRequest();
    }
}
