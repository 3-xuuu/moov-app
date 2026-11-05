package com.moovpark.moovapp.content.internal.activity;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Nhận link YouTube và Vimeo, trả về dạng chính tắc; mọi thứ khác là rỗng. */
final class VideoLinks {

    private static final Set<String> YOUTUBE_HOSTS = Set.of("youtube.com", "www.youtube.com", "m.youtube.com", "youtube-nocookie.com", "www.youtube-nocookie.com");
    private static final Set<String> VIMEO_HOSTS = Set.of("vimeo.com", "www.vimeo.com", "player.vimeo.com");
    private static final Pattern YOUTUBE_ID = Pattern.compile("[A-Za-z0-9_-]{11}");
    private static final Pattern VIMEO_ID = Pattern.compile("[0-9]{1,12}");
    private static final Pattern PATH_ID = Pattern.compile("^/(?:embed/|shorts/|video/)?([^/]+)/?$");

    private VideoLinks() {
    }

    /** @return {@code https://www.youtube.com/watch?v=<id>} hoặc {@code https://vimeo.com/<id>} */
    static Optional<String> canonicalize(String raw) {
        URI uri;
        try {
            uri = new URI(raw.trim());
        } catch (URISyntaxException e) {
            return Optional.empty();
        }
        // Chỉ https: link http bị trình duyệt chặn khi nhúng vào trang https.
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null || uri.getPort() != -1) {
            return Optional.empty();
        }
        String host = uri.getHost().toLowerCase();
        String path = uri.getRawPath() == null ? "" : uri.getRawPath();
        if (host.equals("youtu.be")) {
            return id(path, YOUTUBE_ID).map(id -> "https://www.youtube.com/watch?v=" + id);
        }
        if (YOUTUBE_HOSTS.contains(host)) {
            if (path.equals("/watch")) {
                return queryParam(uri.getRawQuery(), "v").filter(id -> YOUTUBE_ID.matcher(id).matches()).map(id -> "https://www.youtube.com/watch?v=" + id);
            }
            return id(path, YOUTUBE_ID).map(id -> "https://www.youtube.com/watch?v=" + id);
        }
        if (VIMEO_HOSTS.contains(host)) {
            return id(path, VIMEO_ID).map(id -> "https://vimeo.com/" + id);
        }
        return Optional.empty();
    }

    private static Optional<String> id(String path, Pattern shape) {
        Matcher matcher = PATH_ID.matcher(path);
        return matcher.matches() && shape.matcher(matcher.group(1)).matches() ? Optional.of(matcher.group(1)) : Optional.empty();
    }

    private static Optional<String> queryParam(String query, String name) {
        if (query == null) {
            return Optional.empty();
        }
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0 && pair.substring(0, eq).equals(name)) {
                return Optional.of(pair.substring(eq + 1));
            }
        }
        return Optional.empty();
    }
}
