package com.moovpark.moovapp.content.internal;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Pixabay thật qua máy chủ giả trên localhost (C3): host lạ, chuyển hướng, quá cỡ, cache 24 giờ, khoá không lộ. Máy chủ giả đóng vai cả API lẫn CDN ảnh; host cho phép của bản
 * thử là {@code localhost} (bản thật chỉ {@code pixabay.com} và {@code cdn.pixabay.com}, https).
 */
class PixabayStockTest {

    private HttpServer server;
    private String base;
    private final AtomicInteger apiCalls = new AtomicInteger();
    private volatile String lastQuery = "";
    private volatile String largeImageUrl;
    private volatile int apiStatus = 200;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        base = "http://localhost:" + server.getAddress().getPort();
        server.createContext("/api/", exchange -> {
            apiCalls.incrementAndGet();
            if (apiStatus != 200) {
                send(exchange, apiStatus, "text/plain", "x".getBytes(StandardCharsets.UTF_8));
                return;
            }
            lastQuery = exchange.getRequestURI().getRawQuery();
            String json = lastQuery.contains("id=") ? """
                    {"total":1,"totalHits":1,"hits":[{"id":42,"pageURL":"%s/photo/42","tags":"cat, pet","user":"alice","previewURL":"%s/p.jpg","largeImageURL":"%s"}]}"""
                    .formatted(base, base, largeImageUrl) : """
                    {"total":2,"totalHits":2,"hits":[
                      {"id":1,"pageURL":"%s/photo/1","tags":"cat, pet","user":"alice","previewURL":"%s/p1.jpg","imageWidth":1280,"imageHeight":853},
                      {"id":2,"pageURL":"https://evil.example/x","tags":"dog","user":"bob","previewURL":"https://evil.example/p2.jpg","imageWidth":10,"imageHeight":10},
                      {"id":3,"pageURL":"%s/photo/3","tags":"bird","user":"carol","previewURL":"http://user:pw@localhost/p3.jpg"}]}"""
                    .formatted(base, base, base);
            send(exchange, 200, "application/json", json.getBytes(StandardCharsets.UTF_8));
        });
        server.createContext("/img/ok.jpg", exchange -> send(exchange, 200, "image/jpeg", new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 1, 2, 3}));
        server.createContext("/img/big.jpg", exchange -> {
            byte[] big = new byte[10_000];
            Arrays.fill(big, (byte) 7);
            send(exchange, 200, "image/jpeg", big);
        });
        server.createContext("/img/redirect.jpg", exchange -> {
            exchange.getResponseHeaders().add("Location", "https://evil.example/stolen.jpg");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        // Nguồn nhỏ giọt: gửi đủ phần đầu rồi nhả từng byte thật chậm (không bao giờ xong).
        server.createContext("/img/drip.jpg", exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "image/jpeg");
            exchange.sendResponseHeaders(200, 1000);
            try (OutputStream out = exchange.getResponseBody()) {
                for (int i = 0; i < 1000; i++) {
                    out.write(1);
                    out.flush();
                    Thread.sleep(100);
                }
            } catch (IOException | InterruptedException ignored) {
                // máy khách đã đóng
            }
        });
        server.createContext("/img/error.jpg", exchange -> send(exchange, 500, "text/plain", "boom".getBytes(StandardCharsets.UTF_8)));
        server.start();
        largeImageUrl = base + "/img/ok.jpg";
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private static void send(com.sun.net.httpserver.HttpExchange exchange, int status, String type, byte[] body) throws IOException {
        exchange.getResponseHeaders().add("Content-Type", type);
        exchange.sendResponseHeaders(status, body.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
    }

    private PixabayStockPhotos pixabay() {
        return new PixabayStockPhotos("secret-key-123", base + "/api/", Set.of("localhost"), false);
    }

    @Test
    void searchKeepsOnlyHitsWhoseUrlsAreOnAnAllowedHostAndSendsSafeSearch() {
        StockPhotos.Results results = pixabay().search("cat", "vi", 1);

        // Mục 2 (host lạ) và mục 3 (URL có userinfo) bị bỏ: URL do Pixabay trả vẫn là dữ liệu từ ngoài.
        assertThat(results.hits()).extracting(StockPhotos.Hit::id).containsExactly(1L);
        assertThat(results.hits().get(0).pageUrl()).isEqualTo(base + "/photo/1");
        assertThat(lastQuery).contains("safesearch=true").contains("lang=vi").contains("q=cat").contains("order=popular").contains("page=1").contains("key=secret-key-123");
    }

    @Test
    void anEmptyQueryAsksForPopularImagesWithoutASearchTerm() {
        StockPhotos.Results results = pixabay().search("", "vi", 1);

        assertThat(results.hits()).isNotEmpty();
        assertThat(lastQuery).contains("order=popular").doesNotContain("q=");
    }

    @Test
    void searchResultsAreCachedPerQueryLanguageAndPage() {
        PixabayStockPhotos pixabay = pixabay();
        pixabay.search("Cat", "vi", 1);
        pixabay.search("cat", "vi", 1);
        pixabay.search("cat", "vi", 1);
        assertThat(apiCalls).hasValue(1);
        pixabay.search("cat", "en", 1);
        pixabay.search("cat", "vi", 2);
        pixabay.search("dog", "vi", 1);
        assertThat(apiCalls).hasValue(4);
    }

    /** Pixabay tính hạn mức theo khoá (dùng chung mọi trung tâm): 429 của Pixabay và vượt trần chung ở phía mình đều báo "bận", không phải "lỗi". */
    @Test
    void pixabayRateLimitAndTheSharedPerMinuteCapBothReportBusy() {
        apiStatus = 429;
        assertThatThrownBy(() -> pixabay().search("cat", "vi", 1)).isInstanceOf(StockPhotos.StockException.class).extracting("code").isEqualTo("STOCK_BUSY");
        apiStatus = 200;

        PixabayStockPhotos pixabay = pixabay();
        for (int i = 0; i < 80; i++) {
            pixabay.search("word" + i, "vi", 1);
        }
        int before = apiCalls.get();
        assertThatThrownBy(() -> pixabay.search("one-too-many", "vi", 1)).isInstanceOf(StockPhotos.StockException.class).extracting("code").isEqualTo("STOCK_BUSY");
        assertThat(apiCalls).as("vượt trần thì chưa gọi Pixabay").hasValue(before);
        // Kết quả đã cache vẫn trả được khi đang bận.
        assertThat(pixabay.search("word1", "vi", 1).hits()).isNotEmpty();
    }

    @Test
    void manyCentersSearchingTheSameWordAtOnceCostOnePixabayCall() throws Exception {
        PixabayStockPhotos pixabay = pixabay();
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(8);
        try {
            java.util.List<java.util.concurrent.Future<StockPhotos.Results>> all = new java.util.ArrayList<>();
            for (int i = 0; i < 8; i++) {
                all.add(pool.submit(() -> pixabay.search("kitten", "vi", 1)));
            }
            for (java.util.concurrent.Future<StockPhotos.Results> f : all) {
                assertThat(f.get().hits()).isNotEmpty();
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(apiCalls).hasValue(1);
    }

    /** `HttpRequest.timeout` chỉ chặn phần đầu: thân nhỏ giọt phải bị cắt bởi hạn tổng, không giữ luồng mãi. */
    @Test
    void aSlowDrippingBodyIsCutOffByTheTotalDeadline() {
        largeImageUrl = base + "/img/drip.jpg";
        PixabayStockPhotos slow = new PixabayStockPhotos("k", base + "/api/", Set.of("localhost"), false, java.time.Duration.ofMillis(800));
        long start = System.nanoTime();

        assertThatThrownBy(() -> slow.fetch(42, 1_000_000)).isInstanceOf(StockPhotos.StockException.class).extracting("code").isEqualTo("STOCK_UNAVAILABLE");
        assertThat(java.time.Duration.ofNanos(System.nanoTime() - start)).isLessThan(java.time.Duration.ofSeconds(5));
    }

    /** Kết nối bị đóng ngang lúc tải ảnh: thử lại một lần thay vì báo lỗi cho giáo viên. */
    @Test
    void aDroppedConnectionIsRetriedOnce() {
        java.util.concurrent.atomic.AtomicInteger tries = new java.util.concurrent.atomic.AtomicInteger();
        server.createContext("/img/flaky.jpg", exchange -> {
            if (tries.incrementAndGet() == 1) {
                exchange.close();
                return;
            }
            send(exchange, 200, "image/jpeg", new byte[]{1, 2, 3});
        });
        largeImageUrl = base + "/img/flaky.jpg";

        assertThat(pixabay().fetch(42, 1_000_000).bytes()).containsExactly(1, 2, 3);
        assertThat(tries).hasValue(2);
    }

    @Test
    void fetchDownloadsTheLargeImageAndReturnsTheAttribution() {
        StockPhotos.Photo photo = pixabay().fetch(42, 1_000_000);

        assertThat(photo.bytes()).containsExactly(0xFF - 256, 0xD8 - 256, 0xFF - 256, 1, 2, 3);
        assertThat(photo.user()).isEqualTo("alice");
        assertThat(photo.pageUrl()).isEqualTo(base + "/photo/42");
        assertThat(lastQuery).contains("id=42");
    }

    @Test
    void anImageFromAnUnexpectedHostIsNeverDownloaded() {
        largeImageUrl = "https://evil.example/steal.jpg";
        assertThatThrownBy(() -> pixabay().fetch(42, 1_000_000)).isInstanceOf(StockPhotos.StockException.class).extracting("code").isEqualTo("STOCK_UNAVAILABLE");
        // Gốc khác có cùng host nhưng http khi chỉ cho https (cấu hình thật).
        PixabayStockPhotos strict = new PixabayStockPhotos("k", base + "/api/", Set.of("localhost"), true);
        assertThat(strict.allowed(base + "/img/ok.jpg")).as("http bị từ chối khi httpsOnly").isNull();
        assertThat(strict.allowed("https://localhost/x.jpg")).isEqualTo("https://localhost/x.jpg");
        assertThat(strict.allowed("https://localhost:8443/x.jpg")).as("cổng lạ").isNull();
        assertThat(strict.allowed("https://localhost.evil.example/x.jpg")).isNull();
        assertThat(strict.allowed("https://user:pw@localhost/x.jpg")).isNull();
        assertThat(strict.allowed("file:///etc/passwd")).isNull();
        assertThat(strict.allowed("not a url")).isNull();
    }

    @Test
    void theRealHostsAreExactlyPixabayAndItsCdn() {
        PixabayStockPhotos real = new PixabayStockPhotos("k");
        assertThat(real.allowed("https://pixabay.com/photos/x/")).isNotNull();
        assertThat(real.allowed("https://cdn.pixabay.com/photo/a.jpg")).isNotNull();
        assertThat(real.allowed("https://pixabay.com.evil.example/a.jpg")).isNull();
        assertThat(real.allowed("https://evilpixabay.com/a.jpg")).isNull();
        assertThat(real.allowed("https://169.254.169.254/latest/meta-data")).isNull();
        assertThat(real.allowed("http://cdn.pixabay.com/a.jpg")).as("chỉ https").isNull();
    }

    @Test
    void aRedirectIsNotFollowed() {
        largeImageUrl = base + "/img/redirect.jpg";
        assertThatThrownBy(() -> pixabay().fetch(42, 1_000_000)).isInstanceOf(StockPhotos.StockException.class).extracting("code").isEqualTo("STOCK_UNAVAILABLE");
    }

    @Test
    void anImageOverTheLimitIsRefusedWithoutReadingItAll() {
        largeImageUrl = base + "/img/big.jpg";
        assertThatThrownBy(() -> pixabay().fetch(42, 5_000)).isInstanceOf(StockPhotos.StockException.class).extracting("code").isEqualTo("MEDIA_TOO_LARGE");
        assertThat(pixabay().fetch(42, 10_000).bytes()).hasSize(10_000);
    }

    @Test
    void anUpstreamErrorAndAnUnknownIdAreReportedWithoutTheKey() {
        largeImageUrl = base + "/img/error.jpg";
        assertThatThrownBy(() -> pixabay().fetch(42, 1_000_000)).isInstanceOf(StockPhotos.StockException.class).extracting("code").isEqualTo("STOCK_UNAVAILABLE");
        // Id khác với id trong phản hồi (Pixabay không có ảnh đó): null, không phải lỗi.
        assertThat(pixabay().fetch(43, 1_000_000)).isNull();
        // Pixabay không tới được: lỗi không chứa khoá.
        PixabayStockPhotos down = new PixabayStockPhotos("secret-key-123", "http://localhost:1/api/", Set.of("localhost"), false);
        assertThatThrownBy(() -> down.search("cat", "vi", 1)).isInstanceOf(StockPhotos.StockException.class).hasMessageNotContaining("secret-key-123");
    }

    @Test
    void withoutAKeyNothingIsAvailable() {
        PixabayStockPhotos off = new PixabayStockPhotos("", base + "/api/", Set.of("localhost"), false);
        assertThat(off.available()).isFalse();
        assertThatThrownBy(() -> off.search("cat", "vi", 1)).isInstanceOf(StockPhotos.StockException.class).extracting("code").isEqualTo("STOCK_OFF");
        assertThat(apiCalls).hasValue(0);
    }
}
