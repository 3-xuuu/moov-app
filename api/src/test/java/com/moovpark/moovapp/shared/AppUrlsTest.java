package com.moovpark.moovapp.shared;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AppUrlsTest {

    @Test
    void prodLinksUseHttpsWithoutPort() {
        AppUrls urls = new AppUrls(new AppUrlProperties("https", null), new MoovAppProperties("app.moovpark.com"));

        assertThat(urls.platform("/set-password?token=x")).isEqualTo("https://app.moovpark.com/set-password?token=x");
        assertThat(urls.center("bee", "/admin")).isEqualTo("https://bee.app.moovpark.com/admin");
    }

    @Test
    void devLinksUseHttpAndThePortOfNextDev() {
        AppUrls urls = new AppUrls(new AppUrlProperties("http", 3000), new MoovAppProperties("app.localhost"));

        assertThat(urls.platform("/x")).isEqualTo("http://app.localhost:3000/x");
        assertThat(urls.center("bee", "/admin")).isEqualTo("http://bee.app.localhost:3000/admin");
    }
}
