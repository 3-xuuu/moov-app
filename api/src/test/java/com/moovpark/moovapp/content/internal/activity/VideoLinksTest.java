package com.moovpark.moovapp.content.internal.activity;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class VideoLinksTest {

    private static String canon(String url) {
        return VideoLinks.canonicalize(url).orElse(null);
    }

    @Test
    void everyYoutubeFormIsNormalisedToTheWatchLink() {
        String expected = "https://www.youtube.com/watch?v=dQw4w9WgXcQ";
        for (String url : List.of(
                "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
                "https://youtube.com/watch?v=dQw4w9WgXcQ&t=42s&list=abc",
                "https://m.youtube.com/watch?feature=share&v=dQw4w9WgXcQ",
                "https://youtu.be/dQw4w9WgXcQ?si=xyz",
                "https://www.youtube.com/embed/dQw4w9WgXcQ",
                "https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ",
                "https://www.youtube.com/shorts/dQw4w9WgXcQ",
                "  https://youtu.be/dQw4w9WgXcQ  ")) {
            assertThat(canon(url)).as(url).isEqualTo(expected);
        }
    }

    @Test
    void everyVimeoFormIsNormalisedToTheCanonicalLink() {
        for (String url : List.of("https://vimeo.com/76979871", "https://www.vimeo.com/76979871", "https://player.vimeo.com/video/76979871?h=abc")) {
            assertThat(canon(url)).as(url).isEqualTo("https://vimeo.com/76979871");
        }
    }

    @Test
    void anythingElseIsRefused() {
        for (String url : List.of(
                "http://www.youtube.com/watch?v=dQw4w9WgXcQ",           // không phải https
                "https://evil.com/watch?v=dQw4w9WgXcQ",                  // host lạ
                "https://youtube.com.evil.com/watch?v=dQw4w9WgXcQ",      // host chứa youtube.com nhưng không phải
                "https://evil.com/https://youtube.com/watch?v=dQw4w9WgXcQ",
                "https://youtube.com@evil.com/watch?v=dQw4w9WgXcQ",      // userinfo đánh lừa
                "https://www.youtube.com:8443/watch?v=dQw4w9WgXcQ",      // cổng lạ
                "https://www.youtube.com/watch?v=short",                 // mã không đủ 11 ký tự
                "https://www.youtube.com/watch?v=dQw4w9WgXcQ%22%3E",     // mã có ký tự lạ
                "https://www.youtube.com/watch",                         // thiếu mã
                "https://www.youtube.com/",
                "https://vimeo.com/abc",                                 // mã Vimeo không phải số
                "https://vimeo.com/channels/staffpicks/76979871",
                "javascript:alert(1)", "file:///etc/passwd", "data:text/html,<script>", "ftp://youtube.com/x", "not a url", "", "https://")) {
            assertThat(canon(url)).as(url).isNull();
        }
    }
}
