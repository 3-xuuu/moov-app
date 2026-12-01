package com.moovpark.moovapp.center.internal;

import com.moovpark.moovapp.shared.tenant.CustomHosts;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Tra tên miền riêng đã xác minh (C5) cho {@code TenantResolver} và {@code AppUrls}, chạy ở MỌI request nên có cache hết hạn ngắn, cả kết quả có lẫn không (host lạ không biến mỗi request thành một câu
 * SELECT). Trần số mục: vượt thì xoá hết (host lạ gửi tới Caddy không làm RAM phình). Đổi tên miền, gỡ, xác minh, trung tâm bị khoá: {@link #evict()} xoá cache của chính tiến trình này, tiến trình khác
 * (nếu có) hết hạn sau {@link #TTL}. Chỉ trả tên miền {@code VERIFIED} của trung tâm {@code ACTIVE}, loại {@code CENTER}.
 */
@Component
class CustomHostIndex implements CustomHosts {

    static final Duration TTL = Duration.ofSeconds(30);
    private static final int MAX_ENTRIES = 5_000;
    /** Dạng host hợp lệ: nhãn chữ thường, số, gạch ngang, ít nhất hai nhãn. Khác dạng này thì không bao giờ là tên miền riêng, khỏi hỏi DB. */
    private static final Pattern HOST = Pattern.compile("^([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$");

    private record Entry(Optional<String> value, long expiresAt) {
    }

    private final JdbcClient jdbc;
    private final ConcurrentHashMap<String, Entry> byHost = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Entry> bySlug = new ConcurrentHashMap<>();

    CustomHostIndex(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<String> slugOf(String host) {
        if (host == null || host.length() > 253) {
            return Optional.empty();
        }
        String h = host.toLowerCase(Locale.ROOT);
        if (!HOST.matcher(h).matches()) {
            return Optional.empty();
        }
        return cached(byHost, h, () -> jdbc.sql("""
                        SELECT c.slug FROM center_domains d JOIN centers c ON c.id = d.center_id
                         WHERE d.host = :host AND d.status = 'VERIFIED' AND c.status = 'ACTIVE' AND c.kind = 'CENTER'""")
                .param("host", h).query(String.class).optional());
    }

    @Override
    public Optional<String> hostOf(String slug) {
        if (slug == null) {
            return Optional.empty();
        }
        return cached(bySlug, slug, () -> jdbc.sql("""
                        SELECT d.host FROM center_domains d JOIN centers c ON c.id = d.center_id
                         WHERE c.slug = :slug AND d.status = 'VERIFIED' AND c.status = 'ACTIVE' AND c.kind = 'CENTER'""")
                .param("slug", slug).query(String.class).optional());
    }

    /**
     * Câu hỏi của Caddy ({@code ask}): có nên xin chứng chỉ cho host này không. KHÔNG qua cache: cấp chứng chỉ là việc hiếm và quyết định phải đúng ngay (tên miền vừa bị gỡ hay trung tâm vừa bị khoá
     * thì không cấp nữa).
     */
    boolean isServed(String host) {
        if (host == null || host.length() > 253) {
            return false;
        }
        String h = host.toLowerCase(Locale.ROOT);
        return HOST.matcher(h).matches() && jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM center_domains d JOIN centers c ON c.id = d.center_id
                                        WHERE d.host = :host AND d.status = 'VERIFIED' AND c.status = 'ACTIVE' AND c.kind = 'CENTER')""")
                .param("host", h).query(Boolean.class).single();
    }

    void evict() {
        byHost.clear();
        bySlug.clear();
    }

    private static Optional<String> cached(ConcurrentHashMap<String, Entry> cache, String key, java.util.function.Supplier<Optional<String>> load) {
        long now = System.nanoTime();
        Entry entry = cache.get(key);
        if (entry != null && entry.expiresAt() > now) {
            return entry.value();
        }
        Optional<String> value = load.get();
        if (cache.size() >= MAX_ENTRIES) {
            cache.clear();
        }
        cache.put(key, new Entry(value, now + TTL.toNanos()));
        return value;
    }
}
