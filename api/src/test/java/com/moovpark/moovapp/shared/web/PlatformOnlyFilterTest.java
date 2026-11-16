package com.moovpark.moovapp.shared.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.shared.MoovAppProperties;
import com.moovpark.moovapp.shared.tenant.TenantResolver;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

class PlatformOnlyFilterTest {

    private final PlatformOnlyFilter filter = new PlatformOnlyFilter(
            new TenantResolver(new MoovAppProperties("app.moovpark.com")), new ProblemResponseWriter(new ObjectMapper()));

    @Test
    void moovAdminIsNotServedFromACenterSubdomainEvenForReads() throws Exception {
        for (String method : new String[] {"GET", "POST"}) {
            Result r = run(method, "/api/moov-admin/centers", "evil.app.moovpark.com");

            assertThat(r.chain.getRequest()).as(method).isNull();
            assertThat(r.response.getStatus()).as(method).isEqualTo(404);
        }
    }

    /**
     * Servlet container giải mã đường dẫn cho định tuyến và cho luật phân quyền, còn getRequestURI() giữ nguyên bản mã hoá:
     * "/api/moov%2Dadmin/..." tới đúng controller của Moov admin mà bộ chặn so chuỗi thô sẽ bỏ qua. Đã tái hiện trên Tomcat thật.
     */
    @Test
    void aPercentEncodedPathDoesNotSlipPastTheHostCheck() throws Exception {
        for (String path : new String[] {"/api/moov%2Dadmin/centers", "/api/moov%2dadmin/centers", "/api/%6Doov-admin/centers", "/api/moov%2Dadmin"}) {
            Result r = run("GET", path, "evil.app.moovpark.com");

            assertThat(r.chain.getRequest()).as(path).isNull();
            assertThat(r.response.getStatus()).as(path).isEqualTo(404);
        }
    }

    /** X-Forwarded-Prefix đổi getRequestURI() và getContextPath() (Spring ForwardedHeaderFilter), và ";" là tham số đường dẫn. */
    @Test
    void aForwardedPrefixOrPathParametersDoNotSlipPastTheHostCheck() throws Exception {
        MockHttpServletRequest prefixed = new MockHttpServletRequest("GET", "/foo/api/moov-admin/centers");
        prefixed.setContextPath("/foo");
        prefixed.setServerName("evil.app.moovpark.com");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(prefixed, response, chain);
        assertThat(chain.getRequest()).as("tiền tố chuyển tiếp").isNull();
        assertThat(response.getStatus()).isEqualTo(404);

        for (String path : new String[] {"/api/moov-admin;a=b/centers", "/api/moov-admin/;x/centers", "/api/moov-admin;"}) {
            Result r = run("GET", path, "evil.app.moovpark.com");
            assertThat(r.chain.getRequest()).as(path).isNull();
            assertThat(r.response.getStatus()).as(path).isEqualTo(404);
        }
    }

    @Test
    void moovAdminWorksOnThePlatformHost() throws Exception {
        assertThat(run("GET", "/api/moov-admin/centers", "app.moovpark.com").chain.getRequest()).isNotNull();
    }

    @Test
    void otherPathsAreNotAffected() throws Exception {
        assertThat(run("GET", "/api/admin/branding", "abc.app.moovpark.com").chain.getRequest()).isNotNull();
    }

    private Result run(String method, String path, String host) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest(method, path);
        request.setServerName(host);
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(request, response, chain);
        return new Result(response, chain);
    }

    private record Result(MockHttpServletResponse response, MockFilterChain chain) {
    }
}
