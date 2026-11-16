package com.moovpark.moovapp.student.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.student.OtpSender;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link ZnsOtpSender} và {@link ZaloTokens} với một máy chủ Zalo giả trong JVM. Bản giả giữ luật quan trọng nhất của Zalo:
 * refresh token chỉ dùng được MỘT lần, nên hai lần làm mới song song là chuỗi token gãy.
 */
@SpringBootTest(properties = {
        "moovapp.otp.sender=zns",
        "moovapp.otp.zns.app-id=app-1",
        "moovapp.otp.zns.app-secret=secret-1",
        "moovapp.otp.zns.otp-template-id=tpl-otp",
        "moovapp.otp.zns.bootstrap-refresh-token=refresh-0"})
class ZnsOtpSenderIT {

    private static final FakeZalo ZALO = FakeZalo.start();

    @DynamicPropertySource
    static void zaloUrls(DynamicPropertyRegistry registry) {
        registry.add("moovapp.otp.zns.api-url", () -> ZALO.url("/message/template"));
        registry.add("moovapp.otp.zns.oauth-url", () -> ZALO.url("/v4/oa/access_token"));
    }

    @AfterAll
    static void stop() {
        ZALO.server.stop(0);
        ZALO.executor.shutdownNow();
    }

    @Autowired
    OtpSender sender;
    @Autowired
    ZaloTokens tokens;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    org.springframework.jdbc.core.simple.JdbcClient jdbcClient;
    @Autowired
    com.moovpark.moovapp.shared.crypto.PiiCipher cipher;
    @Autowired
    ZnsProperties properties;

    @BeforeEach
    void reset() {
        jdbc.update("DELETE FROM zalo_oa_tokens");
        tokens.init();
        ZALO.reset();
    }

    @Test
    void theFirstSendBootstrapsTheTokenAndSendsTheOtpTemplate() throws Exception {
        sender.sendToPhone("+84987654321", "123456", "vi");

        assertThat(ZALO.refreshCalls.get()).isEqualTo(1);
        assertThat(ZALO.messages).hasSize(1);
        FakeZalo.Message message = ZALO.messages.getFirst();
        assertThat(message.accessToken()).isEqualTo("access-1");
        assertThat(message.body().path("phone").asText()).isEqualTo("84987654321");
        assertThat(message.body().path("template_id").asText()).isEqualTo("tpl-otp");
        assertThat(message.body().path("template_data").path("otp").asText()).isEqualTo("123456");
        assertThat(message.body().path("tracking_id").asText()).hasSize(32);
        assertThat(message.body().has("mode")).isFalse();
        // Token lưu mã hoá: không có bản rõ trong DB.
        byte[] refresh = jdbc.queryForObject("SELECT refresh_token_enc FROM zalo_oa_tokens WHERE id = 1", byte[].class);
        byte[] access = jdbc.queryForObject("SELECT access_token_enc FROM zalo_oa_tokens WHERE id = 1", byte[].class);
        assertThat(new String(refresh, StandardCharsets.ISO_8859_1)).doesNotContain("refresh-1");
        assertThat(new String(access, StandardCharsets.ISO_8859_1)).doesNotContain("access-1");
    }

    @Test
    void aValidAccessTokenIsReusedWithoutRefreshing() throws Exception {
        sender.sendToPhone("+84987654321", "111111", "vi");
        sender.sendToPhone("+84912345678", "222222", "en");

        assertThat(ZALO.refreshCalls.get()).isEqualTo(1);
        assertThat(ZALO.messages).extracting(FakeZalo.Message::accessToken).containsExactly("access-1", "access-1");
    }

    @Test
    void anExpiredAccessTokenIsRefreshedWithTheRotatedRefreshToken() throws Exception {
        sender.sendToPhone("+84987654321", "111111", "vi");
        expireAccessToken();

        sender.sendToPhone("+84987654321", "222222", "vi");

        assertThat(ZALO.usedRefreshTokens).containsExactly("refresh-0", "refresh-1");
        assertThat(ZALO.messages.getLast().accessToken()).isEqualTo("access-2");
    }

    @Test
    void aRejectedAccessTokenIsRefreshedOnceAndTheOtpResent() throws Exception {
        sender.sendToPhone("+84987654321", "111111", "vi");
        ZALO.revokedAccessTokens.add("access-1");

        sender.sendToPhone("+84987654321", "222222", "vi");

        assertThat(ZALO.messages).extracting(FakeZalo.Message::accessToken).containsExactly("access-1", "access-1", "access-2");
        assertThat(ZALO.messages.getLast().body().path("template_data").path("otp").asText()).isEqualTo("222222");
    }

    @Test
    void anyOtherZnsErrorFailsWithoutLeakingThePhoneOrCode() {
        ZALO.nextError.set(-108);

        assertThatThrownBy(() -> sender.sendToPhone("+84987654321", "123456", "vi"))
                .isInstanceOf(OtpSender.DeliveryException.class)
                .hasMessageContaining("-108").hasMessageNotContaining("987654321").hasMessageNotContaining("123456");
        assertThat(ZALO.messages).hasSize(1);
    }

    @Test
    void aForeignNumberIsRefusedWithoutCallingZalo() {
        assertThatThrownBy(() -> sender.sendToPhone("+12025550123", "123456", "en")).isInstanceOf(OtpSender.DeliveryException.class);

        assertThat(ZALO.refreshCalls.get()).isZero();
        assertThat(ZALO.messages).isEmpty();
    }

    @Test
    void concurrentSendsRefreshOnlyOnceSoTheSingleUseRefreshTokenIsNotBurnt() throws Exception {
        ZALO.refreshDelayMillis = 300;
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Callable<Void>> sends = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                String code = "%06d".formatted(i);
                sends.add(() -> {
                    sender.sendToPhone("+84987654321", code, "vi");
                    return null;
                });
            }
            for (Future<Void> result : pool.invokeAll(sends)) {
                result.get();
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(ZALO.refreshCalls.get()).isEqualTo(1);
        assertThat(ZALO.messages).hasSize(8).allSatisfy(m -> assertThat(m.accessToken()).isEqualTo("access-1"));
    }

    @Test
    void aRefusedRefreshTokenMarksTheChainBrokenAndLaterSendsFailFastWithoutCallingZalo() {
        ZALO.usedRefreshTokens.add("refresh-0");

        assertThatThrownBy(() -> sender.sendToPhone("+84987654321", "123456", "vi"))
                .isInstanceOf(OtpSender.DeliveryException.class).hasMessageContaining("-14014");
        assertThat(jdbc.queryForObject("SELECT refused_at IS NOT NULL FROM zalo_oa_tokens WHERE id = 1", Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject("SELECT lease_id FROM zalo_oa_tokens WHERE id = 1", Object.class)).isNull();

        assertThatThrownBy(() -> sender.sendToPhone("+84987654321", "123456", "vi"))
                .isInstanceOf(OtpSender.DeliveryException.class).hasMessageContaining("ZALO_OA_REFRESH_TOKEN");
        assertThat(ZALO.refreshCalls.get()).as("không gọi lại Zalo với token đã chết").isEqualTo(1);
        assertThat(ZALO.messages).isEmpty();
    }

    @Test
    void aNewBootstrapTokenAtRestartStartsANewChain() throws Exception {
        ZALO.usedRefreshTokens.add("refresh-0");
        assertThatThrownBy(() -> sender.sendToPhone("+84987654321", "1", "vi")).isInstanceOf(OtpSender.DeliveryException.class);

        // Người vận hành đặt ZALO_OA_REFRESH_TOKEN mới rồi khởi động lại api.
        ZALO.validRefreshToken = "refresh-new";
        restartedWith("refresh-new").init();

        sender.sendToPhone("+84987654321", "222222", "vi");
        assertThat(ZALO.usedRefreshTokens).contains("refresh-new");
        assertThat(ZALO.messages).hasSize(1);
    }

    @Test
    void restartingWithTheSameBootstrapTokenKeepsTheRotatedChain() throws Exception {
        sender.sendToPhone("+84987654321", "111111", "vi");

        restartedWith("refresh-0").init();
        expireAccessToken();
        sender.sendToPhone("+84987654321", "222222", "vi");

        assertThat(ZALO.usedRefreshTokens).containsExactly("refresh-0", "refresh-1");
    }

    @Test
    void theApiDoesNotStartWithoutAnyToken() {
        jdbc.update("DELETE FROM zalo_oa_tokens");

        assertThatThrownBy(() -> restartedWith(null).init()).isInstanceOf(IllegalStateException.class).hasMessageContaining("ZALO_OA_REFRESH_TOKEN");
    }

    @Test
    void aLateInvalidateOfAnOldTokenDoesNotKillTheNewOne() throws Exception {
        sender.sendToPhone("+84987654321", "111111", "vi");
        ZaloTokens.Access old = tokens.accessToken();
        expireAccessToken();
        sender.sendToPhone("+84987654321", "222222", "vi");

        // Một luồng khác báo trễ rằng token CŨ bị từ chối.
        tokens.invalidate(old);

        sender.sendToPhone("+84987654321", "333333", "vi");
        assertThat(ZALO.refreshCalls.get()).as("không làm mới thừa").isEqualTo(2);
        assertThat(ZALO.messages.getLast().accessToken()).isEqualTo("access-2");
    }

    private ZaloTokens restartedWith(String bootstrap) {
        return new ZaloTokens(jdbcClient, cipher, new ZnsProperties(properties.appId(), properties.appSecret(), properties.otpTemplateId(),
                properties.otpParam(), bootstrap, properties.apiUrl(), properties.oauthUrl(), false));
    }

    private void expireAccessToken() {
        jdbc.update("UPDATE zalo_oa_tokens SET access_expires_at = now()");
    }

    @Test
    void developmentModeIsSentOnlyWhenConfigured() throws Exception {
        ZnsProperties dev = new ZnsProperties("app-1", "secret-1", "tpl-otp", "otp", null, ZALO.url("/message/template"), ZALO.url("/v4/oa/access_token"), true);

        new ZnsOtpSender(tokens, dev).sendToPhone("+84987654321", "123456", "vi");

        assertThat(ZALO.messages.getFirst().body().path("mode").asText()).isEqualTo("development");
    }

    @Test
    void missingConfigurationFailsAtStartup() {
        assertThatThrownBy(() -> new ZnsOtpSender(tokens, new ZnsProperties("", "secret-1", "tpl-otp", "otp", null, "http://x", "http://x", false)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("app-id");
        assertThatThrownBy(() -> new ZnsOtpSender(tokens, new ZnsProperties("app-1", "secret-1", " ", "otp", null, "http://x", "http://x", false)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("otp-template-id");
        assertThatThrownBy(() -> new ZnsOtpSender(tokens, new ZnsProperties("app-1", "secret-1", "tpl", "", null, "http://x", "http://x", false)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("otp-param");
    }

    /** Máy chủ Zalo giả: OAuth v4 (refresh token dùng một lần, xoay vòng) và API gửi mẫu ZNS. */
    static final class FakeZalo {

        record Message(String accessToken, JsonNode body) {
        }

        private static final ObjectMapper JSON = new ObjectMapper();

        final HttpServer server;
        final ExecutorService executor = Executors.newFixedThreadPool(8);
        final AtomicInteger refreshCalls = new AtomicInteger();
        final AtomicInteger issued = new AtomicInteger();
        final Set<String> usedRefreshTokens = Collections.synchronizedSet(new java.util.LinkedHashSet<>());
        final Set<String> revokedAccessTokens = Collections.synchronizedSet(new HashSet<>());
        final List<Message> messages = Collections.synchronizedList(new ArrayList<>());
        final AtomicInteger nextError = new AtomicInteger();
        volatile String validRefreshToken = "refresh-0";
        volatile long refreshDelayMillis;

        private FakeZalo(HttpServer server) {
            this.server = server;
        }

        static FakeZalo start() {
            try {
                HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
                FakeZalo zalo = new FakeZalo(server);
                server.createContext("/v4/oa/access_token", zalo::oauth);
                server.createContext("/message/template", zalo::template);
                server.setExecutor(zalo.executor);
                server.start();
                return zalo;
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        String url(String path) {
            return "http://127.0.0.1:" + server.getAddress().getPort() + path;
        }

        void reset() {
            refreshCalls.set(0);
            issued.set(0);
            usedRefreshTokens.clear();
            revokedAccessTokens.clear();
            messages.clear();
            nextError.set(0);
            validRefreshToken = "refresh-0";
            refreshDelayMillis = 0;
        }

        private synchronized void oauth(HttpExchange exchange) throws IOException {
            refreshCalls.incrementAndGet();
            Map<String, String> form = form(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            sleep(refreshDelayMillis);
            String presented = form.get("refresh_token");
            boolean ok = "secret-1".equals(exchange.getRequestHeaders().getFirst("secret_key"))
                    && "app-1".equals(form.get("app_id")) && "refresh_token".equals(form.get("grant_type"))
                    && presented != null && presented.equals(validRefreshToken) && !usedRefreshTokens.contains(presented);
            if (presented != null) {
                usedRefreshTokens.add(presented);
            }
            if (!ok) {
                // Zalo trả lỗi trong body với HTTP 200.
                reply(exchange, Map.of("error", -14014, "error_name", "Invalid refresh token"));
                return;
            }
            int n = issued.incrementAndGet();
            validRefreshToken = "refresh-" + n;
            reply(exchange, Map.of("access_token", "access-" + n, "refresh_token", "refresh-" + n, "expires_in", "90000"));
        }

        private void template(HttpExchange exchange) throws IOException {
            String token = exchange.getRequestHeaders().getFirst("access_token");
            JsonNode body = JSON.readTree(exchange.getRequestBody());
            messages.add(new Message(token, body));
            int error = nextError.getAndSet(0);
            if (error == 0 && revokedAccessTokens.contains(token)) {
                error = -124;
            }
            reply(exchange, error == 0 ? Map.of("error", 0, "message", "Success", "data", Map.of("msg_id", "m-" + messages.size()))
                    : Map.of("error", error, "message", "error"));
        }

        private static void reply(HttpExchange exchange, Map<String, ?> body) throws IOException {
            byte[] bytes = JSON.writeValueAsBytes(body);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        }

        private static Map<String, String> form(String raw) {
            Map<String, String> values = new HashMap<>();
            for (String pair : raw.split("&")) {
                int eq = pair.indexOf('=');
                if (eq > 0) {
                    values.put(URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8), URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8));
                }
            }
            return values;
        }

        private static void sleep(long millis) {
            try {
                Thread.sleep(millis);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
