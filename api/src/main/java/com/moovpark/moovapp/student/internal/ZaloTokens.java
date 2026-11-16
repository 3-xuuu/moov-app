package com.moovpark.moovapp.student.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.moovpark.moovapp.shared.crypto.PiiCipher;
import com.moovpark.moovapp.shared.web.OutboundHttp;
import com.moovpark.moovapp.student.OtpSender.DeliveryException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Access token Zalo OA cho {@link ZnsOtpSender} (V32 {@code zalo_oa_tokens}).
 *
 * <p>Refresh token của Zalo dùng MỘT lần: làm mới là nhận cặp mới, cặp cũ chết. Nên:</p>
 * <ul>
 *   <li>Token chỉ sống ở DB, không giữ trong RAM (AGENTS.md mục Hiệu năng): instance nào cũng đọc cùng một cặp. Mỗi lần gửi
 *   OTP là một câu SELECT nhỏ.</li>
 *   <li>Chỉ một instance làm mới mỗi lúc: đặt lease bằng một câu UPDATE có điều kiện, gọi Zalo NGOÀI transaction (AGENTS.md
 *   mục Transaction), ghi cặp mới. Instance khác thấy lease thì chờ rồi đọc lại.</li>
 *   <li>Zalo từ chối refresh token: nếu DB vẫn giữ đúng token vừa dùng thì chuỗi gãy thật ({@code refused_at}, báo lỗi ngay ở
 *   các lần sau, không gọi Zalo lại); nếu DB đã có token khác thì instance khác vừa xoay, đọc lại.</li>
 *   <li>Nối lại chuỗi: đặt {@code ZALO_OA_REFRESH_TOKEN} mới rồi khởi động lại api ({@link #init}, so {@code seed_hash}).</li>
 * </ul>
 */
@Component
@ConditionalOnProperty(name = "moovapp.otp.sender", havingValue = "zns")
class ZaloTokens {

    private static final Logger log = LoggerFactory.getLogger(ZaloTokens.class);
    private static final String ACCESS = "zalo_oa_tokens.access_token";
    private static final String REFRESH = "zalo_oa_tokens.refresh_token";
    // Làm mới sớm 5 phút: không gửi một token sắp hết hạn trong lúc ZNS còn đang xử lý.
    private static final Duration EARLY = Duration.ofMinutes(5);
    // Dài hơn hẳn một lần gọi Zalo (3 + 10 giây). Lease có quá hạn giữa chừng cũng không làm mất token (xem refresh).
    private static final Duration LEASE = Duration.ofSeconds(60);
    private static final Duration WAIT_STEP = Duration.ofMillis(250);
    private static final Duration WAIT_MAX = Duration.ofSeconds(15);
    private static final int SAVE_ATTEMPTS = 3;

    /** Access token kèm hash để {@link #invalidate} chỉ đụng đúng token này. */
    record Access(String token, byte[] hash) {
    }

    private record State(byte[] accessEnc, boolean accessFresh, boolean refused) {
    }

    private record Lease(UUID id, String refreshToken, byte[] refreshHash) {
    }

    private final JdbcClient jdbc;
    private final PiiCipher cipher;
    private final ZnsProperties properties;
    private final RestClient oauth;

    ZaloTokens(JdbcClient jdbc, PiiCipher cipher, ZnsProperties properties) {
        this.jdbc = jdbc;
        this.cipher = cipher;
        this.properties = properties;
        this.oauth = RestClient.builder().baseUrl(properties.oauthUrl()).requestFactory(OutboundHttp.requestFactory()).build();
    }

    /**
     * Lúc khởi động (sau Flyway): {@code ZALO_OA_REFRESH_TOKEN} khác token đã khởi tạo chuỗi hiện tại (hoặc chưa có dòng) thì
     * bắt đầu chuỗi mới từ nó. Không có dòng mà cũng không có biến thì api không khởi động: lỗi cấu hình phải lộ ngay, không
     * đợi tới lần học sinh đầu tiên xin OTP. Hai instance khởi động cùng lúc ghi cùng giá trị nên không hại gì.
     */
    @EventListener(ApplicationReadyEvent.class)
    void init() {
        String seed = properties.bootstrapRefreshToken() == null ? "" : properties.bootstrapRefreshToken().strip();
        if (seed.isEmpty()) {
            if (jdbc.sql("SELECT count(*) FROM zalo_oa_tokens").query(Long.class).single() == 0) {
                throw new IllegalStateException("Chưa có token Zalo OA: đặt ZALO_OA_REFRESH_TOKEN (infra/README.md)");
            }
            return;
        }
        byte[] hash = sha256(seed);
        int seeded = jdbc.sql("""
                        INSERT INTO zalo_oa_tokens (id, refresh_token_enc, refresh_token_hash, seed_hash) VALUES (1, :enc, :hash, :hash)
                        ON CONFLICT (id) DO UPDATE
                           SET refresh_token_enc = EXCLUDED.refresh_token_enc, refresh_token_hash = EXCLUDED.refresh_token_hash,
                               seed_hash = EXCLUDED.seed_hash, access_token_enc = NULL, access_token_hash = NULL,
                               access_expires_at = NULL, refused_at = NULL, lease_id = NULL, lease_until = NULL, updated_at = now()
                         WHERE zalo_oa_tokens.seed_hash <> EXCLUDED.seed_hash""")
                .param("enc", cipher.encrypt(REFRESH, seed)).param("hash", hash).update();
        if (seeded > 0) {
            log.info("Bắt đầu chuỗi token Zalo OA từ ZALO_OA_REFRESH_TOKEN");
        }
    }

    /** Access token còn hạn: đọc từ DB, hoặc làm mới với Zalo (một instance mỗi lúc). */
    Access accessToken() throws DeliveryException {
        Instant giveUp = Instant.now().plus(WAIT_MAX);
        while (true) {
            State state = readState().orElseThrow(() -> new DeliveryException("Chưa có token Zalo OA: đặt ZALO_OA_REFRESH_TOKEN"));
            if (state.accessFresh()) {
                String token = cipher.decrypt(ACCESS, state.accessEnc());
                return new Access(token, sha256(token));
            }
            if (state.refused()) {
                throw new DeliveryException("Zalo đã từ chối refresh token OA (chuỗi token gãy): đặt ZALO_OA_REFRESH_TOKEN mới rồi khởi động lại api");
            }
            Optional<Lease> lease = lease();
            if (lease.isPresent()) {
                Optional<Access> refreshed = refresh(lease.get());
                if (refreshed.isPresent()) {
                    return refreshed.get();
                }
                // Instance khác vừa xoay token: đọc lại.
            } else if (Instant.now().isAfter(giveUp)) {
                throw new DeliveryException("Chờ instance khác làm mới token Zalo OA quá lâu");
            } else {
                sleep();
            }
        }
    }

    /**
     * ZNS báo {@code rejected} sai hay hết hạn: cho nó hết hạn để lần đọc sau làm mới. Chỉ khi DB vẫn giữ đúng token đó: lời
     * báo trễ của một luồng khác không giết token mới vừa làm mới (mỗi lần làm mới tốn một refresh token dùng một lần).
     */
    void invalidate(Access rejected) {
        jdbc.sql("UPDATE zalo_oa_tokens SET access_expires_at = now() WHERE id = 1 AND access_token_hash = :hash")
                .param("hash", rejected.hash()).update();
    }

    /** @return rỗng khi Zalo từ chối mà DB đã có token khác (instance khác vừa xoay): người gọi đọc lại */
    private Optional<Access> refresh(Lease lease) throws DeliveryException {
        JsonNode body;
        try {
            LinkedMultiValueMap<String, String> form = new LinkedMultiValueMap<>();
            form.add("app_id", properties.appId());
            form.add("grant_type", "refresh_token");
            form.add("refresh_token", lease.refreshToken());
            body = oauth.post().header("secret_key", properties.appSecret()).contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form).retrieve().body(JsonNode.class);
        } catch (RestClientException e) {
            // Lỗi mạng hay HTTP: chưa biết Zalo đã nhận refresh token chưa. Bỏ lease để lần sau thử lại với token đang có.
            releaseLease(lease.id());
            throw new DeliveryException("Làm mới token Zalo OA lỗi: " + describe(e));
        }
        String access = text(body, "access_token");
        String refresh = text(body, "refresh_token");
        if (access == null || refresh == null) {
            releaseLease(lease.id());
            return refused(lease, body);
        }
        long seconds = parseSeconds(body.path("expires_in").asText(""));
        save(access, refresh, seconds);
        return Optional.of(new Access(access, sha256(access)));
    }

    /**
     * Zalo trả lỗi trong body (HTTP 200) khi refresh token sai hay đã dùng. Chỉ đánh dấu gãy nếu DB vẫn giữ đúng token vừa
     * dùng: nếu không, một instance khác (lease của mình đã quá hạn) đã dùng nó trước và ghi cặp mới.
     */
    private Optional<Access> refused(Lease lease, JsonNode body) throws DeliveryException {
        int marked = jdbc.sql("UPDATE zalo_oa_tokens SET refused_at = now() WHERE id = 1 AND refresh_token_hash = :hash AND refused_at IS NULL")
                .param("hash", lease.refreshHash()).update();
        if (marked == 0 && readState().map(s -> !s.refused()).orElse(false)) {
            return Optional.empty();
        }
        // Không ghi body (có thể chứa token), chỉ mã lỗi.
        String code = body == null ? "?" : body.path("error").asText("?");
        log.error("Zalo từ chối refresh token OA (mã {}): chuỗi token gãy. Lấy refresh token mới, đặt ZALO_OA_REFRESH_TOKEN rồi "
                + "khởi động lại api (infra/README.md)", code);
        throw new DeliveryException("Zalo từ chối refresh token OA (mã " + code + ")");
    }

    /**
     * Ghi cặp mới, KHÔNG kèm điều kiện lease: Zalo đã dùng refresh token cũ, nên cặp này là cặp sống duy nhất dù lease của
     * mình có quá hạn. Ghi lỗi (DB chập chờn) thì thử lại; vẫn lỗi thì token mới mất, chuỗi sẽ gãy khi access token này hết
     * hạn: log ERROR để người vận hành biết ngay, lần gửi này vẫn dùng được access token.
     */
    private void save(String access, String refresh, long seconds) {
        for (int attempt = 1; ; attempt++) {
            try {
                jdbc.sql("""
                                UPDATE zalo_oa_tokens
                                   SET access_token_enc = :access, access_token_hash = :accessHash,
                                       access_expires_at = now() + make_interval(secs => :secs),
                                       refresh_token_enc = :refresh, refresh_token_hash = :refreshHash,
                                       refused_at = NULL, lease_id = NULL, lease_until = NULL, updated_at = now()
                                 WHERE id = 1""")
                        .param("access", cipher.encrypt(ACCESS, access)).param("accessHash", sha256(access)).param("secs", seconds)
                        .param("refresh", cipher.encrypt(REFRESH, refresh)).param("refreshHash", sha256(refresh))
                        .update();
                return;
            } catch (RuntimeException e) {
                if (attempt >= SAVE_ATTEMPTS) {
                    log.error("Đã nhận cặp token Zalo OA mới nhưng không ghi được vào DB ({}): chuỗi token sẽ gãy khi access token "
                            + "hiện tại hết hạn. Lấy refresh token mới theo infra/README.md", e.getClass().getSimpleName());
                    return;
                }
                sleep();
            }
        }
    }

    private Optional<State> readState() {
        return jdbc.sql("""
                        SELECT access_token_enc,
                               access_token_enc IS NOT NULL AND access_expires_at >= now() + make_interval(secs => :early) AS fresh,
                               refused_at IS NOT NULL AS refused
                          FROM zalo_oa_tokens WHERE id = 1""")
                .param("early", EARLY.toSeconds())
                .query((rs, i) -> new State(rs.getBytes("access_token_enc"), rs.getBoolean("fresh"), rs.getBoolean("refused")))
                .optional();
    }

    /** Một câu UPDATE: chỉ một instance đặt được lease, và chỉ khi token thật sự cần làm mới và chuỗi chưa gãy. */
    private Optional<Lease> lease() {
        UUID id = UUID.randomUUID();
        return jdbc.sql("""
                        UPDATE zalo_oa_tokens SET lease_id = :id, lease_until = now() + make_interval(secs => :lease)
                         WHERE id = 1 AND refused_at IS NULL
                           AND (lease_until IS NULL OR lease_until < now())
                           AND (access_expires_at IS NULL OR access_expires_at < now() + make_interval(secs => :early))
                        RETURNING refresh_token_enc, refresh_token_hash""")
                .param("id", id).param("lease", LEASE.toSeconds()).param("early", EARLY.toSeconds())
                .query((rs, i) -> new Lease(id, cipher.decrypt(REFRESH, rs.getBytes("refresh_token_enc")), rs.getBytes("refresh_token_hash")))
                .optional();
    }

    /** Chỉ bỏ lease của chính mình: lease quá hạn đã thuộc instance khác thì để yên. */
    private void releaseLease(UUID leaseId) {
        jdbc.sql("UPDATE zalo_oa_tokens SET lease_id = NULL, lease_until = NULL WHERE id = 1 AND lease_id = :id")
                .param("id", leaseId).update();
    }

    /** Lý do lỗi HTTP để ghi log: mã trạng thái hoặc loại lỗi, không bao giờ body (có thể chứa token). */
    static String describe(RestClientException e) {
        return e instanceof RestClientResponseException response ? "HTTP " + response.getStatusCode().value() : e.getClass().getSimpleName();
    }

    private static String text(JsonNode body, String field) {
        String value = body == null ? null : body.path(field).asText(null);
        return value == null || value.isBlank() ? null : value;
    }

    /** {@code expires_in} của Zalo là chuỗi số giây. Không đọc được thì coi như một giờ (làm mới sớm, không hỏng). */
    private static long parseSeconds(String value) {
        try {
            long seconds = Long.parseLong(value.strip());
            return seconds > 0 ? seconds : 3600;
        } catch (NumberFormatException e) {
            return 3600;
        }
    }

    static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void sleep() {
        try {
            Thread.sleep(WAIT_STEP);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Bị ngắt khi chờ token Zalo OA", e);
        }
    }
}
