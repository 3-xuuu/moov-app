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
