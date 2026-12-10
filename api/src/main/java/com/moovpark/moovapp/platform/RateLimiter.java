package com.moovpark.moovapp.platform;

import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;

/**
 * Giới hạn tần suất theo cửa sổ cố định, đếm trong DB (bảng {@code rate_limits}).
 *
 * <p>Một câu {@code INSERT ... ON CONFLICT DO UPDATE ... RETURNING}: Postgres khoá dòng nên nhiều request cùng lúc
 * vẫn đếm đúng, và nhiều instance api dùng chung bộ đếm. Chạy ngoài transaction của người gọi (JdbcClient tự commit):
 * request bị từ chối hay rollback thì lượt đếm vẫn giữ.</p>
 */
@Service
public class RateLimiter {

    private final JdbcClient jdbc;

    RateLimiter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Tính một lượt. @return {@code true} nếu còn trong hạn mức, {@code false} nếu đã vượt. */
    public boolean tryAcquire(String key, int limit, Duration window) {
        Integer hits = jdbc.sql("""
                        INSERT INTO rate_limits (limit_key, hits, window_start) VALUES (:key, 1, now())
                        ON CONFLICT (limit_key) DO UPDATE SET
                            hits = CASE WHEN rate_limits.window_start <= now() - make_interval(secs => CAST(:secs AS double precision))
                                        THEN 1 ELSE rate_limits.hits + 1 END,
                            window_start = CASE WHEN rate_limits.window_start <= now() - make_interval(secs => CAST(:secs AS double precision))
                                                THEN now() ELSE rate_limits.window_start END
                        RETURNING hits""")
                .param("key", key)
                .param("secs", window.toSeconds())
                .query(Integer.class)
                .single();
        return hits <= limit;
    }

    /**
     * Đã đủ hạn mức trong cửa sổ hiện tại chưa, KHÔNG tính thêm một lượt. Dùng khi chỉ muốn đếm lượt thất bại (nhập sai mã
     * kích hoạt): hỏi trước bằng hàm này, thất bại rồi mới {@link #tryAcquire}.
     */
    public boolean isExceeded(String key, int limit, Duration window) {
        return jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM rate_limits
                                        WHERE limit_key = :key AND hits >= :limit
                                          AND window_start > now() - make_interval(secs => CAST(:secs AS double precision)))""")
                .param("key", key).param("limit", limit).param("secs", window.toSeconds())
                .query(Boolean.class).single();
    }

    /** Số lượt đã tính trong cửa sổ hiện tại (0 nếu chưa có hay cửa sổ đã qua), KHÔNG tính thêm: cho nơi chỉ hiện "còn bao nhiêu lượt hôm nay". */
    public int used(String key, Duration window) {
        return jdbc.sql("""
                        SELECT hits FROM rate_limits
                         WHERE limit_key = :key AND window_start > now() - make_interval(secs => CAST(:secs AS double precision))""")
                .param("key", key).param("secs", window.toSeconds())
                .query(Integer.class).optional().orElse(0);
    }

    /**
     * Trả lại một lượt đã giữ bằng {@link #tryAcquire}: dùng khi lượt đó hoá ra không đáng tính (kích hoạt đúng mã). Không
     * xuống dưới 0. Nếu cửa sổ đã sang kỳ mới giữa chừng thì kỳ mới bớt một lượt, sai số không đáng kể.
     */
    public void release(String key) {
        jdbc.sql("UPDATE rate_limits SET hits = GREATEST(hits - 1, 0) WHERE limit_key = :key")
                .param("key", key)
                .update();
    }

    /** Như {@link #tryAcquire} nhưng vượt hạn mức thì ném 429 {@code RATE_LIMITED}. */
    public void check(String key, int limit, Duration window) {
        if (!tryAcquire(key, limit, window)) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", "Thao tác quá nhiều lần, hãy thử lại sau.");
        }
    }

    /** Khoá có giá trị nhạy cảm (email, IP): lưu hash, không lưu bản gốc vào DB. */
    public static String key(String prefix, String sensitiveValue) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(sensitiveValue.getBytes(StandardCharsets.UTF_8));
            return prefix + ":" + HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
