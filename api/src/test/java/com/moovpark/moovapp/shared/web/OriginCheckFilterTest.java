package com.moovpark.moovapp.shared.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.shared.MoovAppProperties;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;

class OriginCheckFilterTest {

    private final OriginCheckFilter filter =
            new OriginCheckFilter(new MoovAppProperties("app.moovpark.com"), new ProblemResponseWriter(new ObjectMapper()));

    @ParameterizedTest
    @ValueSource(strings = {
            "https://app.moovpark.com",
            "https://abc.app.moovpark.com",
            "http://abc.app.moovpark.com:3000",
    })
    void postFromOwnDomainPasses(String origin) throws Exception {
        Result r = run("POST", origin);

        assertThat(r.chain.getRequest()).isNotNull();
        assertThat(r.response.getStatus()).isEqualTo(200);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            "https://evil.com",
            "https://app.moovpark.com.evil.com",   // chứa tên miền ở đầu nhưng là host khác
            "https://evilapp.moovpark.com",
            "https://moovpark.com",
            "null",                                // Origin của iframe sandbox, file://
            "not a url",
    })
    void postFromOtherOriginIsRejected(String origin) throws Exception {
        Result r = run("POST", origin);

        assertThat(r.chain.getRequest()).isNull();
        assertThat(r.response.getStatus()).isEqualTo(403);
        assertThat(r.response.getContentAsString()).contains("\"code\":\"ORIGIN_NOT_ALLOWED\"");
    }

    @ParameterizedTest
    @ValueSource(strings = {"PUT", "PATCH", "DELETE"})
    void everyUnsafeMethodIsChecked(String method) throws Exception {
        assertThat(run(method, "https://evil.com").response.getStatus()).isEqualTo(403);
    }

    @ParameterizedTest
    @ValueSource(strings = {"GET", "HEAD", "OPTIONS"})
    void safeMethodsAreNotChecked(String method) throws Exception {
        Result r = run(method, "https://evil.com");

        assertThat(r.chain.getRequest()).isNotNull();
    }

    private Result run(String method, String origin) throws ServletException, IOException {
        MockHttpServletRequest request = new MockHttpServletRequest(method, "/api/anything");
        if (origin != null) {
            request.addHeader("Origin", origin);
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(request, response, chain);
        return new Result(response, chain);
    }

    private record Result(MockHttpServletResponse response, MockFilterChain chain) {
    }
}
