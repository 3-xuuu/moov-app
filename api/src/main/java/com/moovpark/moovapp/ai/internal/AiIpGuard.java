package com.moovpark.moovapp.ai.internal;

import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.crypto.PiiCipher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.time.Duration;

/**
 * Bước 3 của trình tự AI: chặn IP bất thường (một máy dựng nhiều tài khoản để vắt AI). Mỗi lượt đã qua bước 1 và 2 tính vào bộ đếm của IP; vượt
 * {@code ai.ip_max_per_minute} lượt trong một phút thì IP bị khoá {@code ai.ip_block_minutes} phút ({@code ai_ip_blocks}), lượt đang chờ cũng bị chặn. DB chỉ lưu HMAC
 * của IP (khoá của server; địa chỉ IP là dữ liệu cá nhân, AGENTS.md mục Giới hạn tần suất).
 */
@Service
class AiIpGuard {

    private final JdbcClient jdbc;
    private final RateLimiter limiter;
    private final PlatformSettings settings;
    private final PiiCipher pii;

    AiIpGuard(JdbcClient jdbc, RateLimiter limiter, PlatformSettings settings, PiiCipher pii) {
        this.jdbc = jdbc;
        this.limiter = limiter;
        this.settings = settings;
        this.pii = pii;
    }

    /** @return false nếu IP đang bị khoá hoặc lượt này làm nó vượt hạn mức (và nó bị khoá từ giờ) */
    boolean allow(String ip) {
        // HMAC có khoá của server (không phải SHA-256 trần): không gian IPv4 chỉ 2^32 nên SHA-256 không muối dò ngược được từ một bản sao DB.
        // Dùng chung cho cả khoá hạn mức lẫn cột ip_hash (64 ký tự hex).
        String hash = pii.blindIndex("ai-ip", ip);
        String key = "ai-ip:" + hash;
        boolean blocked = jdbc.sql("SELECT EXISTS (SELECT 1 FROM ai_ip_blocks WHERE ip_hash = :hash AND blocked_until > now())").param("hash", hash).query(Boolean.class).single();
        if (blocked) {
            return false;
        }
        if (limiter.tryAcquire(key, settings.getInt("ai.ip_max_per_minute"), Duration.ofMinutes(1))) {
            return true;
        }
        jdbc.sql("""
                        INSERT INTO ai_ip_blocks (ip_hash, blocked_until) VALUES (:hash, now() + make_interval(mins => :minutes))
                        ON CONFLICT (ip_hash) DO UPDATE SET blocked_until = GREATEST(ai_ip_blocks.blocked_until, EXCLUDED.blocked_until)""")
                .param("hash", hash).param("minutes", settings.getInt("ai.ip_block_minutes")).update();
        return false;
    }
}
