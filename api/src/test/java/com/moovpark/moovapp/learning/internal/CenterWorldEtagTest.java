package com.moovpark.moovapp.learning.internal;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** If-None-Match theo RFC 9110: proxy và trình duyệt gửi tiền tố W/, danh sách và dấu sao. */
class CenterWorldEtagTest {

    private static final String ETAG = "\"w-3\"";

    @Test
    void matchesExactWeakListAndStar() {
        assertThat(CenterWorldController.matches("\"w-3\"", ETAG)).isTrue();
        assertThat(CenterWorldController.matches("W/\"w-3\"", ETAG)).isTrue();
        assertThat(CenterWorldController.matches("\"w-1\", W/\"w-3\" ,\"w-9\"", ETAG)).isTrue();
        assertThat(CenterWorldController.matches("*", ETAG)).isTrue();
    }

    @Test
    void doesNotMatchOtherOrMissing() {
        assertThat(CenterWorldController.matches("\"w-2\"", ETAG)).isFalse();
        assertThat(CenterWorldController.matches("W/\"w-30\", \"w-4\"", ETAG)).isFalse();
        assertThat(CenterWorldController.matches(null, ETAG)).isFalse();
        assertThat(CenterWorldController.matches("  ", ETAG)).isFalse();
    }
}
