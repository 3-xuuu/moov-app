package com.moovpark.moovapp.shared;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Nền dùng chung chạy trong stack thật (filter Spring, Forwarded header, advice), không mock từng lớp.
 * MockMvc thay vì TestRestTemplate: HttpURLConnection chặn việc đặt header Origin.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class SharedWebIT {

    private static final String OWN_ORIGIN = "https://app.moovpark.com";

    @Autowired
    MockMvc mvc;

    // ── Origin ────────────────────────────────────────────────────────────────

    @Test
    void postWithoutOriginIs403() throws Exception {
        mvc.perform(post("/api/test/boom"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("ORIGIN_NOT_ALLOWED"));
    }

    @Test
    void postWithForeignOriginIs403() throws Exception {
        mvc.perform(post("/api/test/boom").header("Origin", "https://evil.com"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ORIGIN_NOT_ALLOWED"));
    }

    @Test
    void getNeedsNoOrigin() throws Exception {
        mvc.perform(get("/api/health")).andExpect(status().isOk());
    }

    // ── Trung tâm từ host ─────────────────────────────────────────────────────

    @Test
    void centerSlugComesFromForwardedHostWithoutPort() throws Exception {
        mvc.perform(get("/api/test/tenant").header("X-Forwarded-Host", "abc.app.moovpark.com:3000"))
                .andExpect(status().isOk())
                .andExpect(content().string("abc"));
    }

    @Test
    void unknownPlatformOrMissingHostIs404() throws Exception {
        for (MockHttpServletRequestBuilder request : new MockHttpServletRequestBuilder[]{
                get("/api/test/tenant").header("X-Forwarded-Host", "evil.com"),
                get("/api/test/tenant").header("X-Forwarded-Host", "app.moovpark.com"),
                get("/api/test/tenant"),
        }) {
            mvc.perform(request)
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("CENTER_NOT_FOUND"));
        }
    }

    // ── Định dạng lỗi ─────────────────────────────────────────────────────────

    @Test
    void apiExceptionKeepsStatusAndCode() throws Exception {
        mvc.perform(get("/api/test/conflict"))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("OTHER_DEVICE_ACTIVE"))
                .andExpect(jsonPath("$.status").value(409));
    }

    @Test
    void validationErrorListsFields() throws Exception {
        mvc.perform(post("/api/test/validate").header("Origin", OWN_ORIGIN)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fields[0].field").value("name"));
    }

    @Test
    void unexpectedErrorIs500WithoutLeakingDetails() throws Exception {
        mvc.perform(get("/api/test/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("secret-detail"))));
    }

    @Test
    void unexpectedErrorCarriesASupportRefThatIsInTheSameLogLine(CapturedOutput output) throws Exception {
        String body = mvc.perform(get("/api/test/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.ref", org.hamcrest.Matchers.matchesPattern("[2-9A-HJKMNP-Z]{8}")))
                .andReturn().getResponse().getContentAsString();
        String ref = com.jayway.jsonpath.JsonPath.read(body, "$.ref");

        assertThat(output.getOut().lines().filter(line -> line.contains(ref)))
                .singleElement()
                .satisfies(line -> assertThat(line).contains("ERROR").contains("Unhandled exception ref=" + ref));
        // Stack trace đứng ngay dưới dòng đó; lỗi nghiệp vụ thì không có mã hỗ trợ.
        assertThat(output.getOut().substring(output.getOut().indexOf(ref))).contains("IllegalStateException: secret-detail");
        mvc.perform(get("/api/test/conflict")).andExpect(jsonPath("$.ref").doesNotExist());
    }

    @Test
    void springMvcErrorsGetACodeToo() throws Exception {
        mvc.perform(get("/api/public/does-not-exist"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("HTTP_404"));
        mvc.perform(post("/api/health").header("Origin", OWN_ORIGIN))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value("HTTP_405"));
    }
}
