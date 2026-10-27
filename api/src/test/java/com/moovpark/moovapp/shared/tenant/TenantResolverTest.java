package com.moovpark.moovapp.shared.tenant;

import com.moovpark.moovapp.shared.MoovAppProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class TenantResolverTest {

    private final TenantResolver resolver = new TenantResolver(new MoovAppProperties("app.moovpark.com"));

    @Test
    void rootDomainIsPlatform() {
        assertThat(resolver.resolve("app.moovpark.com")).isEqualTo(new Tenant.Platform());
    }

    @Test
    void subdomainIsCenterAndHostIsCaseInsensitive() {
        assertThat(resolver.resolve("anh-ngu-bee.app.moovpark.com")).isEqualTo(new Tenant.Center("anh-ngu-bee"));
        assertThat(resolver.resolve("Anh-Ngu-Bee.APP.moovpark.com")).isEqualTo(new Tenant.Center("anh-ngu-bee"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "localhost",                     // gọi thẳng container, không qua Caddy
            "evil.com",
            "moovpark.com",                  // cha của app domain
            "evilapp.moovpark.com",          // đuôi giống nhưng không phải subdomain
            "a.b.app.moovpark.com",          // subdomain 2 cấp
            "-bee.app.moovpark.com",         // slug bắt đầu bằng gạch
            "a.app.moovpark.com",            // slug quá ngắn (ck_centers_slug: 3–40 ký tự)
            ".app.moovpark.com",
    })
    void anythingElseIsUnknown(String host) {
        assertThat(resolver.resolve(host)).isEqualTo(new Tenant.Unknown());
    }

    @Test
    void nullHostIsUnknown() {
        assertThat(resolver.resolve(null)).isEqualTo(new Tenant.Unknown());
    }
}
