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

    /** Tên miền riêng (C5): chỉ host do {@link CustomHosts} trả, không bao giờ host dưới tên miền Moov, và host lạ vẫn Unknown. */
    @Test
    void aVerifiedCustomHostIsTheCenterButNeverAHostUnderMoovsDomain() {
        CustomHosts hosts = new CustomHosts() {
            @Override
            public java.util.Optional<String> slugOf(String host) {
                // Cố tình trả slug cho cả host dưới tên miền của Moov: resolver không được hỏi tới.
                return java.util.Set.of("hocvien.bee.vn", "x.app.moovpark.com", "evil.com").contains(host) ? java.util.Optional.of("bee") : java.util.Optional.empty();
            }

            @Override
            public java.util.Optional<String> hostOf(String slug) {
                return java.util.Optional.empty();
            }
        };
        org.springframework.beans.factory.support.DefaultListableBeanFactory beans = new org.springframework.beans.factory.support.DefaultListableBeanFactory();
        beans.registerSingleton("customHosts", hosts);
        TenantResolver custom = new TenantResolver(new MoovAppProperties("app.moovpark.com"), beans.getBeanProvider(CustomHosts.class));

        assertThat(custom.resolve("hocvien.bee.vn")).isEqualTo(new Tenant.Center("bee"));
        assertThat(custom.resolve("HOCVIEN.bee.vn")).isEqualTo(new Tenant.Center("bee"));
        assertThat(custom.resolve("x.app.moovpark.com")).as("dưới tên miền Moov chỉ theo slug").isEqualTo(new Tenant.Unknown());
        assertThat(custom.resolve("khac.bee.vn")).isEqualTo(new Tenant.Unknown());
        assertThat(custom.resolve("app.moovpark.com")).isEqualTo(new Tenant.Platform());
        assertThat(custom.resolve("anh-ngu-bee.app.moovpark.com")).isEqualTo(new Tenant.Center("anh-ngu-bee"));
    }

    @Test
    void nullHostIsUnknown() {
        assertThat(resolver.resolve(null)).isEqualTo(new Tenant.Unknown());
    }
}
