package com.moovpark.moovapp.content.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Pixabay thật ({@code moovapp.stock.mode=http}, C3). An toàn là mục tiêu chính vì mọi byte ở đây là dữ liệu từ ngoài:
 * <ul>
 *   <li>Khoá API chỉ ở server (query của lời gọi tới Pixabay), không bao giờ ghi log, trả về hay đưa vào thông báo lỗi.</li>
 *   <li>Mọi URL do Pixabay trả về (ảnh xem trước, ảnh tải về, trang gốc) phải là {@code https} tới {@code pixabay.com} hoặc {@code cdn.pixabay.com}, không userinfo,
 *       không cổng lạ (chống SSRF qua JSON bị đổi hay Pixabay bị chiếm).</li>
 *   <li>Tải ảnh KHÔNG theo chuyển hướng (3xx là lỗi): một redirect ra host khác không vượt được kiểm tra host ở trên.</li>
 *   <li>Đọc tối đa {@code maxBytes + 1} byte rồi dừng: không đọc hết thân phản hồi khổng lồ vào RAM.</li>
 *   <li>Kết quả tìm cache 24 giờ theo điều khoản Pixabay (bộ nhớ, có trần số mục).</li>
 * </ul>
 * Loại file và điểm ảnh do {@link MediaService} kiểm sau khi tải (không tin Content-Type của Pixabay).
 */
@Component
@ConditionalOnProperty(name = "moovapp.stock.mode", havingValue = "http")
class PixabayStockPhotos implements StockPhotos {

    static final String API = "https://pixabay.com/api/";
    static final Set<String> HOSTS = Set.of("pixabay.com", "cdn.pixabay.com");
    static final Duration CACHE_TTL = Duration.ofHours(24);
    private static final int CACHE_MAX = 500;
    private static final int PER_PAGE = 24;
    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    // `HttpRequest.timeout` chỉ chặn việc chờ phần đầu phản hồi. Đọc thân (tìm hay tải ảnh) phải có hạn TỔNG, nếu không một nguồn nhỏ giọt từng byte giữ luồng request (và khoá cache của từ khoá) mãi.
    static final Duration BODY_DEADLINE = Duration.ofSeconds(20);
    private static final java.util.concurrent.ScheduledExecutorService WATCHDOG = java.util.concurrent.Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "pixabay-watchdog");
        thread.setDaemon(true);
        return thread;
    });
    // Pixabay tính hạn mức (khoảng 100 yêu cầu mỗi phút) theo KHOÁ, dùng chung mọi trung tâm, còn hạn mức theo trung tâm (setting) chỉ chặn từng trung tâm. Chặn chung ở phía mình,
    // dưới ngưỡng của Pixabay một chút: vượt thì báo bận ngay (STOCK_BUSY) thay vì để mọi trung tâm cùng ăn lỗi 429 tới hết phút.
    private static final int API_CALLS_PER_MINUTE = 80;
    private static final int STRIPES = 32;

    private final String key;
    private final String apiUrl;
    private final Set<String> hosts;
    private final boolean httpsOnly;
    private final Duration bodyDeadline;
    private final HttpClient http;
    private final ObjectMapper json = new ObjectMapper();
    private final Deque<Instant> recentCalls = new ArrayDeque<>();
    // Mỗi từ khoá (theo băm) một khoá riêng: nhiều người tìm CÙNG từ khoá lúc cache trống thì chỉ một lượt gọi Pixabay, các lượt còn lại chờ rồi đọc cache.
    private final Object[] searchLocks = java.util.stream.Stream.generate(Object::new).limit(STRIPES).toArray();
    // Truy cập gần nhất xếp cuối; mục cũ nhất bị bỏ khi quá trần. Cache theo (ngôn ngữ, trang, từ khoá): không có dữ liệu cá nhân.
    private final Map<String, Cached> cache = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Cached> eldest) {
            return size() > CACHE_MAX;
        }
    };

    private record Cached(Instant at, Results results) {
    }

    @Autowired
    PixabayStockPhotos(StockProperties properties) {
        this(properties.pixabayKey(), API, HOSTS, true);
    }

    /** Cho test: cấu hình thật (chỉ host Pixabay, https) với một khoá. */
    PixabayStockPhotos(String key) {
        this(key, API, HOSTS, true);
    }

    /** Cho test: máy chủ giả trên localhost ({@code httpsOnly = false}, host cho phép là {@code localhost}). */
    PixabayStockPhotos(String key, String apiUrl, Set<String> hosts, boolean httpsOnly) {
        this(key, apiUrl, hosts, httpsOnly, BODY_DEADLINE);
    }

    /** Cho test: hạn tổng đọc thân phản hồi ngắn hơn mặc định. */
    PixabayStockPhotos(String key, String apiUrl, Set<String> hosts, boolean httpsOnly, Duration bodyDeadline) {
        this.bodyDeadline = bodyDeadline;
        this.key = key;
        this.apiUrl = apiUrl;
        this.hosts = hosts;
        this.httpsOnly = httpsOnly;
        this.http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).connectTimeout(Duration.ofSeconds(3)).build();
    }

    @Override
    public boolean available() {
        return !key.isEmpty();
    }

    @Override
    public Results search(String query, String lang, int page) {
        requireKey();
        String term = query == null ? "" : query.trim();
        String cacheKey = lang + "|" + page + "|" + term.toLowerCase(java.util.Locale.ROOT);
        Results cached = cached(cacheKey);
        if (cached != null) {
            return cached;
        }
        synchronized (searchLocks[Math.floorMod(cacheKey.hashCode(), STRIPES)]) {
            Results again = cached(cacheKey);
            return again != null ? again : fetchPage(cacheKey, term, lang, page);
        }
    }

    private Results cached(String cacheKey) {
        synchronized (cache) {
            Cached cached = cache.get(cacheKey);
            return cached != null && cached.at().plus(CACHE_TTL).isAfter(Instant.now()) ? cached.results() : null;
        }
    }

    private Results fetchPage(String cacheKey, String query, String lang, int page) {
        String url = apiUrl + "?key=" + encode(key) + "&lang=" + encode(lang) + "&image_type=all&safesearch=true&order=popular&per_page=" + PER_PAGE + "&page=" + page;
        if (!query.isEmpty()) {
            url += "&q=" + encode(query);
        }
        JsonNode body = getJson(url);
        List<Hit> hits = new ArrayList<>();
        for (JsonNode hit : body.path("hits")) {
            String preview = allowed(hit.path("previewURL").asText(null));
            long id = hit.path("id").asLong(0);
            if (id <= 0 || preview == null) {
                continue;
            }
            String pageUrl = allowed(hit.path("pageURL").asText(null));
            hits.add(new Hit(id, preview, hit.path("imageWidth").asInt(0), hit.path("imageHeight").asInt(0), clip(hit.path("tags").asText(""), 200), clip(hit.path("user").asText(""), 60),
                    pageUrl == null ? "https://pixabay.com/" : pageUrl));
        }
        Results results = new Results(hits, body.path("totalHits").asLong(hits.size()));
        synchronized (cache) {
            cache.put(cacheKey, new Cached(Instant.now(), results));
        }
        return results;
    }

    @Override
    public Photo fetch(long id, long maxBytes) {
        requireKey();
        JsonNode body = getJson(apiUrl + "?key=" + encode(key) + "&id=" + id);
        JsonNode hit = body.path("hits").path(0);
        if (hit.isMissingNode() || hit.path("id").asLong(0) != id) {
            return null;
        }
        String source = allowed(hit.path("largeImageURL").asText(null));
        if (source == null) {
            throw new StockException("STOCK_UNAVAILABLE", "Pixabay trả địa chỉ ảnh không hợp lệ.");
        }
        byte[] bytes = download(source, maxBytes);
        String pageUrl = allowed(hit.path("pageURL").asText(null));
        return new Photo(bytes, clip(hit.path("tags").asText(""), 200), clip(hit.path("user").asText(""), 60), pageUrl == null ? "https://pixabay.com/" : pageUrl);
    }

    /** Chỉ chấp nhận URL https tới host cho phép, không userinfo, cổng mặc định (hay bất kỳ khi test với máy chủ giả); còn lại null. */
    String allowed(String url) {
        if (url == null || url.isBlank()) {
            return null;
        }
        try {
            URI uri = URI.create(url.trim());
            String scheme = uri.getScheme();
            boolean schemeOk = "https".equalsIgnoreCase(scheme) || (!httpsOnly && "http".equalsIgnoreCase(scheme));
            String host = uri.getHost();
            if (!schemeOk || host == null || !hosts.contains(host.toLowerCase(java.util.Locale.ROOT)) || uri.getUserInfo() != null || (httpsOnly && uri.getPort() != -1)) {
                return null;
            }
            return uri.toString();
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * GET thử lại MỘT lần khi đứt kết nối (nguồn đóng kết nối giữ sẵn, mạng chập). Hết hạn chờ thì không thử lại: người dùng đã đợi đủ lâu.
     */
    private HttpResponse<InputStream> send(HttpRequest request) throws IOException, InterruptedException {
        try {
            return http.send(request, HttpResponse.BodyHandlers.ofInputStream());
        } catch (java.net.http.HttpTimeoutException e) {
            throw e;
        } catch (IOException e) {
            return http.send(request, HttpResponse.BodyHandlers.ofInputStream());
        }
    }

    private byte[] download(String url, long maxBytes) {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(TIMEOUT).GET().build();
        try {
            HttpResponse<InputStream> response = send(request);
            try (InputStream stream = response.body()) {
                if (response.statusCode() != 200) {
                    // Gồm cả 3xx: không theo chuyển hướng (có thể trỏ ra host lạ).
                    throw new StockException("STOCK_UNAVAILABLE", "Pixabay không trả ảnh (mã " + response.statusCode() + ").");
                }
                long declared = response.headers().firstValueAsLong("content-length").orElse(-1);
                if (declared > maxBytes) {
                    throw new StockException("MEDIA_TOO_LARGE", "Ảnh quá lớn.");
                }
                byte[] bytes = readWithDeadline(stream, (int) Math.min(maxBytes + 1, Integer.MAX_VALUE));
                if (bytes.length > maxBytes) {
                    throw new StockException("MEDIA_TOO_LARGE", "Ảnh quá lớn.");
                }
                return bytes;
            }
        } catch (IOException e) {
            throw new StockException("STOCK_UNAVAILABLE", "Không tải được ảnh từ Pixabay.", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new StockException("STOCK_UNAVAILABLE", "Không tải được ảnh từ Pixabay.", e);
        }
    }

    /** Một lượt gọi Pixabay (tìm hay tra ảnh). Vượt {@link #API_CALLS_PER_MINUTE} trong 60 giây gần nhất thì báo bận, chưa gọi. */
    private void acquireCall() {
        Instant now = Instant.now();
        synchronized (recentCalls) {
            while (!recentCalls.isEmpty() && recentCalls.peekFirst().isBefore(now.minusSeconds(60))) {
                recentCalls.removeFirst();
            }
            if (recentCalls.size() >= API_CALLS_PER_MINUTE) {
                throw new StockException("STOCK_BUSY", "Kho ảnh Pixabay đang bận.");
            }
            recentCalls.addLast(now);
        }
    }

    private JsonNode getJson(String url) {
        acquireCall();
        HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(TIMEOUT).header("Accept", "application/json").GET().build();
        try {
            HttpResponse<InputStream> response = send(request);
            try (InputStream stream = response.body()) {
                if (response.statusCode() == 429) {
                    throw new StockException("STOCK_BUSY", "Kho ảnh Pixabay đang bận.");
                }
                if (response.statusCode() != 200) {
                    // KHÔNG đưa url (chứa khoá) vào thông báo.
                    throw new StockException("STOCK_UNAVAILABLE", "Pixabay trả mã " + response.statusCode() + ".");
                }
                // Phản hồi JSON tìm kiếm vài chục KB: trần 2 MB phòng nguồn trả thân khổng lồ.
                byte[] body = readWithDeadline(stream, 2 * 1024 * 1024);
                return json.readTree(new String(body, StandardCharsets.UTF_8));
            }
        } catch (IOException e) {
            throw new StockException("STOCK_UNAVAILABLE", "Không gọi được Pixabay.", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new StockException("STOCK_UNAVAILABLE", "Không gọi được Pixabay.", e);
        }
    }

    /** Đọc tối đa {@code max} byte trong {@link #BODY_DEADLINE}: hết hạn thì đóng luồng (đọc đang chờ ném IOException, thành STOCK_UNAVAILABLE). */
    private byte[] readWithDeadline(InputStream stream, int max) throws IOException {
        java.util.concurrent.ScheduledFuture<?> timer = WATCHDOG.schedule(() -> {
            try {
                stream.close();
            } catch (IOException ignored) {
                // đã đóng
            }
        }, bodyDeadline.toMillis(), java.util.concurrent.TimeUnit.MILLISECONDS);
        try {
            return stream.readNBytes(max);
        } finally {
            timer.cancel(false);
        }
    }

    private void requireKey() {
        if (key.isEmpty()) {
            throw new StockException("STOCK_OFF", "Kho ảnh Pixabay đang tắt.");
        }
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static String clip(String text, int max) {
        String clean = text.replaceAll("[\\p{Cntrl}\\p{Cf}]", "").strip();
        return clean.length() > max ? clean.substring(0, max) : clean;
    }
}
