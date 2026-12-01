package com.moovpark.moovapp.center.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.MoovAppProperties;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.net.IDN;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Tên miền riêng của trung tâm (C5): thêm, xác minh bằng DNS, gỡ, và kiểm lại định kỳ. Mỗi trung tâm một tên miền; chủ trung tâm đặt bản ghi TXT {@code _moov-verify.<host>} bằng đúng token và trỏ tên
 * miền về VM (CNAME tới {@code domains.app.moovpark.com} hay bản ghi A). Xác minh CHỈ bằng DNS ({@link DnsLookup}): không bao giờ kết nối tới host người dùng nhập (chống SSRF).
 *
 * <p>Chống chiếm tên miền: dòng chưa xác minh không giữ chỗ (ai thêm trước cũng không chặn được chủ thật); chỉ tên miền ĐÃ xác minh mới chặn trung tâm khác. Kiểm lại cũng đòi bản ghi TXT còn đó, nên
 * tên miền đổi chủ (chủ mới xoá TXT cũ) tự ngừng phục vụ trung tâm cũ sau hai lượt kiểm.</p>
 */
@Service
class CustomDomainService {

    /** Số lần kiểm lại liên tiếp thất bại thì tên miền chuyển LAPSED. */
    static final int FAILURES_TO_LAPSE = 2;
    static final String TXT_PREFIX = "_moov-verify.";
    private static final Pattern HOST = Pattern.compile("^([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$");
    private static final SecureRandom RANDOM = new SecureRandom();

    /**
     * @param status PENDING, VERIFIED hoặc LAPSED
     * @param txtName tên bản ghi TXT cần đặt; {@code txtValue} là token (giữ bí mật không cần: nó chỉ chứng minh quyền điều khiển DNS)
     * @param apex tên miền gốc (hai nhãn, ví dụ bee.vn): CNAME không đặt được ở gốc nên dùng bản ghi A tới {@code ips}
     */
    record DomainView(String host, String status, String txtName, String txtValue, String cnameTarget, List<String> ips, boolean apex, Instant verifiedAt, Instant lastCheckedAt) {
    }

    /** Kết quả một lần "Kiểm tra": tên miền sau khi cập nhật và từng bước đúng hay sai (để màn hình nói rõ bước nào còn thiếu). */
    record CheckResult(DomainView domain, boolean txtOk, boolean pointsOk) {
    }

    private record Row(UUID id, UUID centerId, String host, String token, String status, Instant verifiedAt, Instant lastCheckedAt, int failures) {
    }

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final AuditLog audit;
    private final DnsLookup dns;
    private final DomainProperties properties;
    private final CustomHostIndex index;
    private final RateLimiter limiter;
    private final PlatformSettings settings;
    private final String appDomain;
    private final String moovRoot;

    CustomDomainService(JdbcClient jdbc, TransactionTemplate tx, AuditLog audit, DnsLookup dns, DomainProperties properties, CustomHostIndex index, RateLimiter limiter,
                        PlatformSettings settings, MoovAppProperties app) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.audit = audit;
        this.dns = dns;
        this.properties = properties;
        this.index = index;
        this.limiter = limiter;
        this.settings = settings;
        this.appDomain = app.appDomain().toLowerCase(Locale.ROOT);
        String[] labels = appDomain.split("\\.");
        // "app.moovpark.com" thì gốc là "moovpark.com": mọi tên miền của Moov (kể cả domains.app.moovpark.com) đều không nhận.
        this.moovRoot = labels.length <= 2 ? appDomain : labels[labels.length - 2] + "." + labels[labels.length - 1];
    }

    boolean enabled() {
        return properties.enabled();
    }

    Optional<DomainView> get(UUID centerId) {
        return find(centerId).map(this::view);
    }

    /**
     * Đặt (hay đổi) tên miền riêng của trung tâm: bỏ tên miền cũ, tạo dòng PENDING với token mới. Đặt lại đúng tên miền hiện có thì giữ nguyên (không đổi token, không mất trạng thái).
     *
     * @throws ApiException 503 {@code DOMAIN_OFF}, 400 {@code DOMAIN_INVALID}, 409 {@code DOMAIN_TAKEN} (đã xác minh cho trung tâm khác), 429 {@code RATE_LIMITED}
     */
    DomainView set(CenterAccess.Context center, String rawHost) {
        requireEnabled();
        String host = normalize(rawHost);
        Optional<Row> current = find(center.centerId());
        if (current.isPresent() && current.get().host().equals(host)) {
            return view(current.get());
        }
        limiter.check(RateLimiter.key("domain-change:center", center.centerId().toString()), settings.getInt("domain.changes_per_day"), Duration.ofDays(1));
        String token = newToken();
        try {
            tx.executeWithoutResult(status -> {
                // Khoá dòng trung tâm trước: bấm đúp hay thử lại cùng lúc thì lượt sau chờ, rồi thấy tên miền đã đặt (không đụng ux_center_domains_center rồi báo nhầm "tên miền đã có người dùng").
                jdbc.sql("SELECT id FROM centers WHERE id = :id FOR UPDATE").param("id", center.centerId()).query(UUID.class).single();
                Optional<Row> now = find(center.centerId());
                if (now.isPresent() && now.get().host().equals(host)) {
                    return;
                }
                // Dòng chưa xác minh (PENDING, LAPSED) của trung tâm khác không giữ chỗ: không để ai thêm trước mà chặn chủ tên miền thật.
                jdbc.sql("DELETE FROM center_domains WHERE host = :host AND center_id <> :center AND status <> 'VERIFIED'").param("host", host).param("center", center.centerId()).update();
                jdbc.sql("DELETE FROM center_domains WHERE center_id = :center").param("center", center.centerId()).update();
                jdbc.sql("INSERT INTO center_domains (center_id, host, verify_token) VALUES (:center, :host, :token)").param("center", center.centerId()).param("host", host).param("token", token).update();
                audit.record(AuditLog.ACTOR_STAFF, center.staffId(), center.centerId(), "center.domain_set", "center", center.centerId().toString(), Map.of("host", host));
            });
        } catch (DuplicateKeyException e) {
            // Với dòng trung tâm đã khoá, chỉ còn ux_center_domains_host: tên miền ĐÃ xác minh của trung tâm khác. Không nói trung tâm nào.
            throw new ApiException(HttpStatus.CONFLICT, "DOMAIN_TAKEN", "Tên miền này đã được một trung tâm khác dùng.");
        }
        index.evict();
        return get(center.centerId()).orElseThrow();
    }

    /**
     * Kiểm DNS ngay (nút "Kiểm tra"): đủ TXT và IP thì VERIFIED. Đã VERIFIED thì kiểm lại như job.
     *
     * @throws ApiException 503 {@code DOMAIN_OFF}, 404 {@code DOMAIN_NOT_FOUND}, 429 {@code RATE_LIMITED}
     */
    CheckResult check(CenterAccess.Context center) {
        requireEnabled();
        Row row = find(center.centerId()).orElseThrow(CustomDomainService::notFound);
        limiter.check(RateLimiter.key("domain-check:center", center.centerId().toString()), settings.getInt("domain.checks_per_hour"), Duration.ofHours(1));
        boolean txtOk;
        boolean pointsOk;
        try {
            txtOk = txtOk(row);
            pointsOk = pointsToVm(row.host());
        } catch (DnsLookup.UnavailableException e) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "DNS_UNAVAILABLE", "Chưa tra được DNS lúc này. Thử lại sau ít phút.");
        }
        boolean ok = txtOk && pointsOk;
        String before = row.status();
        tx.executeWithoutResult(status -> {
            if (ok) {
                jdbc.sql("""
                                UPDATE center_domains SET status = 'VERIFIED', verified_at = COALESCE(verified_at, now()), last_checked_at = now(), check_failures = 0
                                 WHERE id = :id""").param("id", row.id()).update();
            } else {
                // Bấm tay không đếm vào hai lần kiểm lại thất bại (chỉ job đếm): người dùng đang sửa DNS dở không bị ngừng dịch vụ vì bấm sớm.
                jdbc.sql("UPDATE center_domains SET last_checked_at = now() WHERE id = :id").param("id", row.id()).update();
            }
            if (ok && !"VERIFIED".equals(before)) {
                audit.record(AuditLog.ACTOR_STAFF, center.staffId(), center.centerId(), "center.domain_verified", "center", center.centerId().toString(), Map.of("host", row.host()));
            }
        });
        index.evict();
        return new CheckResult(get(center.centerId()).orElseThrow(), txtOk, pointsOk);
    }

    void remove(CenterAccess.Context center) {
        limiter.check(RateLimiter.key("domain-change:center", center.centerId().toString()), settings.getInt("domain.changes_per_day"), Duration.ofDays(1));
        tx.executeWithoutResult(status -> {
            Optional<Row> row = find(center.centerId());
            if (row.isEmpty()) {
                return;
            }
            jdbc.sql("DELETE FROM center_domains WHERE id = :id").param("id", row.get().id()).update();
            audit.record(AuditLog.ACTOR_STAFF, center.staffId(), center.centerId(), "center.domain_remove", "center", center.centerId().toString(), Map.of("host", row.get().host()));
        });
        index.evict();
    }

    /**
     * Job 6 giờ một lần: kiểm lại mọi tên miền VERIFIED và LAPSED. Cần cả TXT lẫn IP. Thất bại hai lượt liên tiếp thì LAPSED (ngừng phục vụ và ngừng cấp chứng chỉ); LAPSED đúng lại thì VERIFIED.
     * Từng tên miền một, lỗi một tên miền không làm hỏng cả lượt.
     *
     * @return số tên miền đổi trạng thái
     */
    int recheckAll() {
        if (!enabled()) {
            return 0;
        }
        List<Row> rows = jdbc.sql("SELECT id, center_id, host, verify_token, status, verified_at, last_checked_at, check_failures FROM center_domains WHERE status IN ('VERIFIED', 'LAPSED')")
                .query((rs, i) -> new Row(rs.getObject("id", UUID.class), rs.getObject("center_id", UUID.class), rs.getString("host"), rs.getString("verify_token"), rs.getString("status"),
                        rs.getTimestamp("verified_at") == null ? null : rs.getTimestamp("verified_at").toInstant(),
                        rs.getTimestamp("last_checked_at") == null ? null : rs.getTimestamp("last_checked_at").toInstant(), rs.getInt("check_failures"))).list();
        int changed = 0;
        for (Row row : rows) {
            try {
                boolean ok = txtOk(row) && pointsToVm(row.host());
                String next = ok ? "VERIFIED" : row.failures() + 1 >= FAILURES_TO_LAPSE ? "LAPSED" : row.status();
                jdbc.sql("UPDATE center_domains SET status = :status, last_checked_at = now(), check_failures = :failures WHERE id = :id")
                        .param("status", next).param("failures", ok ? 0 : Math.min(row.failures() + 1, 100)).param("id", row.id()).update();
                if (!next.equals(row.status())) {
                    changed++;
                }
            } catch (RuntimeException e) {
                // Một tên miền lỗi (DNS treo, DB) không chặn các tên miền còn lại; lượt sau kiểm lại.
            }
        }
        if (changed > 0) {
            index.evict();
        }
        return changed;
    }

    // ── DNS ───────────────────────────────────────────────────────────────────

    private boolean txtOk(Row row) {
        return properties.skipDnsCheck() || dns.txt(TXT_PREFIX + row.host()).stream().anyMatch(value -> value.trim().equals(row.token()));
    }

    private boolean pointsToVm(String host) {
        return properties.skipDnsCheck() || dns.addresses(host).stream().map(DomainProperties::normalizeQuiet).anyMatch(properties.normalizedIps()::contains);
    }

    // ── helpers ───────────────────────────────────────────────────────────────

    private Optional<Row> find(UUID centerId) {
        return jdbc.sql("SELECT id, center_id, host, verify_token, status, verified_at, last_checked_at, check_failures FROM center_domains WHERE center_id = :center").param("center", centerId)
                .query((rs, i) -> new Row(rs.getObject("id", UUID.class), rs.getObject("center_id", UUID.class), rs.getString("host"), rs.getString("verify_token"), rs.getString("status"),
                        rs.getTimestamp("verified_at") == null ? null : rs.getTimestamp("verified_at").toInstant(),
                        rs.getTimestamp("last_checked_at") == null ? null : rs.getTimestamp("last_checked_at").toInstant(), rs.getInt("check_failures"))).optional();
    }

    private DomainView view(Row row) {
        boolean apex = row.host().indexOf('.') == row.host().lastIndexOf('.');
        return new DomainView(row.host(), row.status(), TXT_PREFIX + row.host(), row.token(), properties.cnameTarget(), properties.publicIps(), apex, row.verifiedAt(), row.lastCheckedAt());
    }

    private void requireEnabled() {
        if (!enabled()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "DOMAIN_OFF", "Tên miền riêng chưa được bật.");
        }
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "DOMAIN_NOT_FOUND", "Trung tâm chưa đặt tên miền riêng.");
    }

    private static String newToken() {
        byte[] bytes = new byte[24];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /**
     * Chuẩn hoá tên miền người dùng nhập: bỏ khoảng trắng và dấu chấm cuối, chữ thường, đổi tên miền có dấu sang punycode. Chỉ nhận tên host thuần (không giao thức, đường dẫn, cổng, thông tin đăng nhập, IP),
     * ít nhất hai nhãn, và KHÔNG nhận tên miền của Moov ({@code app.moovpark.com} và mọi thứ dưới {@code moovpark.com}): cho phép sẽ để một trung tâm tự nhận host của trang Moov hay của trung tâm khác.
     */
    String normalize(String raw) {
        if (raw == null || raw.isBlank()) {
            throw invalid();
        }
        String h = raw.trim().toLowerCase(Locale.ROOT);
        if (h.endsWith(".")) {
            h = h.substring(0, h.length() - 1);
        }
        if (h.isEmpty() || h.length() > 253 || h.chars().anyMatch(c -> c <= ' ' || "/:?#@\\%*_".indexOf(c) >= 0)) {
            throw invalid();
        }
        try {
            h = IDN.toASCII(h, IDN.USE_STD3_ASCII_RULES).toLowerCase(Locale.ROOT);
        } catch (IllegalArgumentException e) {
            throw invalid();
        }
        String last = h.substring(h.lastIndexOf('.') + 1);
        // Nhãn cuối toàn số là địa chỉ IP (1.2.3.4), không phải tên miền.
        if (h.length() > 253 || !HOST.matcher(h).matches() || last.chars().allMatch(Character::isDigit)) {
            throw invalid();
        }
        if (h.equals(appDomain) || h.endsWith("." + appDomain) || h.equals(moovRoot) || h.endsWith("." + moovRoot) || h.equals(properties.cnameTarget().toLowerCase(Locale.ROOT))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "DOMAIN_INVALID", "Không dùng được tên miền của Moov.");
        }
        return h;
    }

    private static ApiException invalid() {
        return new ApiException(HttpStatus.BAD_REQUEST, "DOMAIN_INVALID", "Tên miền không hợp lệ. Nhập dạng hocvien.trungtam.vn, không kèm https:// hay đường dẫn.");
    }
}
