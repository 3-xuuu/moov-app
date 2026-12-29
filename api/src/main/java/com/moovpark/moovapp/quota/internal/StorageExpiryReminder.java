package com.moovpark.moovapp.quota.internal;

import com.moovpark.moovapp.notification.StaffInbox;
import com.moovpark.moovapp.staff.StaffNotices;
import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.quota.CenterQuotas;
import com.moovpark.moovapp.shared.AppUrls;
import com.moovpark.moovapp.shared.text.UiTexts;
import com.moovpark.moovapp.staff.StaffMembers;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.text.NumberFormat;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Nhắc chủ trung tâm gói dung lượng sắp hết hạn, ở hai mốc {@code quota.storage_reminder_first_days} và {@code quota.storage_reminder_last_days}. Các gói của một trung tâm cùng tới mốc trong một
 * lượt đi chung MỘT thư. Đánh dấu và xếp thư cùng transaction nên không mất thư, không gửi hai lần.
 */
@Component
class StorageExpiryReminder {

    private static final Logger log = LoggerFactory.getLogger(StorageExpiryReminder.class);

    /** Khoá advisory của job (chữ "QEXP"). Mỗi job dùng một khoá riêng. */
    private static final long LOCK_KEY = 0x51455850L;
    static final String TEMPLATE = "storage-pack-expiring";

    private record Due(UUID id, UUID centerId, long bytes, Instant expiresAt, int milestone) {
    }

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final PlatformSettings settings;
    private final CenterQuotas quotas;
    private final CenterLookup centers;
    private final StaffMembers staff;
    private final EmailOutbox outbox;
    private final AppUrls urls;
    private final StaffNotices notices;

    StorageExpiryReminder(JdbcClient jdbc, TransactionTemplate tx, PlatformSettings settings, CenterQuotas quotas, CenterLookup centers, StaffMembers staff, StaffNotices notices,
                          EmailOutbox outbox, AppUrls urls) {
        this.notices = notices;
        this.jdbc = jdbc;
        this.tx = tx;
        this.settings = settings;
        this.quotas = quotas;
        this.centers = centers;
        this.staff = staff;
        this.outbox = outbox;
        this.urls = urls;
    }

    @Scheduled(cron = "0 10 9 * * *", zone = "Asia/Ho_Chi_Minh")
    void scheduled() {
        try {
            int sent = runOnce();
            if (sent > 0) {
                log.info("Đã nhắc {} trung tâm có gói dung lượng sắp hết hạn", sent);
            }
        } catch (RuntimeException e) {
            // Transaction đã rollback, ngày mai chạy lại: gói vẫn nằm trong cửa sổ của mốc.
            log.warn("Nhắc gói dung lượng sắp hết hạn lỗi", e);
        }
    }

    /** @return số thư đã xếp vào hàng đợi (mỗi trung tâm tối đa một) */
    int runOnce() {
        Integer sent = tx.execute(status -> {
            boolean locked = Boolean.TRUE.equals(jdbc.sql("SELECT pg_try_advisory_xact_lock(:key)").param("key", LOCK_KEY).query(Boolean.class).single());
            return locked ? remindAll() : 0;
        });
        return sent == null ? 0 : sent;
    }

    private int remindAll() {
        int a = settings.getInt("quota.storage_reminder_first_days");
        int b = settings.getInt("quota.storage_reminder_last_days");
        // Mốc của gói là mốc gần nhất nó đã bước vào. Gói bán theo tháng ngắn thì bỏ mốc xa: không nhắc "sắp hết hạn" khi gói mới dùng chưa được nửa thời gian.
        Map<UUID, List<Due>> byCenter = jdbc.sql("""
                        SELECT id, center_id, storage_bytes, expires_at, milestone
                          FROM (SELECT p.*, CASE WHEN p.expires_at <= now() + make_interval(days => :last) THEN :last ELSE :first END AS milestone
                                  FROM quota_purchases p
                                 WHERE p.kind = 'STORAGE' AND p.expires_at > now() AND p.expires_at <= now() + make_interval(days => :first)) d
                         WHERE (expiry_reminded_days IS NULL OR expiry_reminded_days > milestone)
                           AND expires_at - created_at > make_interval(days => 2 * milestone)
                         ORDER BY expires_at, id""")
                .param("first", Math.max(a, b)).param("last", Math.min(a, b))
                .query((rs, i) -> new Due(rs.getObject("id", UUID.class), rs.getObject("center_id", UUID.class), rs.getLong("storage_bytes"), rs.getTimestamp("expires_at").toInstant(),
                        rs.getInt("milestone")))
                .list().stream().collect(Collectors.groupingBy(Due::centerId, LinkedHashMap::new, Collectors.toList()));
        if (byCenter.isEmpty()) {
            return 0;
        }
        Map<UUID, StaffMembers.OwnerContact> owners = staff.ownerContacts(byCenter.keySet());
        int sent = 0;
        for (Map.Entry<UUID, List<Due>> entry : byCenter.entrySet()) {
            CenterLookup.CenterRef center = centers.findById(entry.getKey()).filter(CenterLookup.CenterRef::active).orElse(null);
            StaffMembers.OwnerContact owner = owners.get(entry.getKey());
            // Trung tâm đang bị khoá hay chưa có chủ: chưa đánh dấu, mở lại trước hạn thì vẫn được nhắc.
            if (center == null || owner == null) {
                continue;
            }
            for (Due pack : entry.getValue()) {
                jdbc.sql("UPDATE quota_purchases SET expiry_reminded_days = :days WHERE id = :id").param("days", pack.milestone()).param("id", pack.id()).update();
            }
            outbox.enqueue(owner.email(), TEMPLATE, owner.locale(), params(center, UiTexts.of(owner.locale()), entry.getValue()));
            Due first = entry.getValue().getFirst();
            notices.toOwner(center.id(), StaffInbox.Kind.STORAGE_EXPIRING, Map.of("bytes", entry.getValue().stream().mapToLong(Due::bytes).sum(),
                    "expiresAt", first.expiresAt().toString(), "packs", entry.getValue().size()), "storage:" + first.id() + ":" + first.milestone());
            sent++;
        }
        return sent;
    }

    private Map<String, Object> params(CenterLookup.CenterRef center, UiTexts texts, List<Due> packs) {
        Locale locale = texts.locale();
        ZoneId zone = centers.learningSettings(center.id()).map(CenterLookup.LearningSettings::zone).orElse(ZoneId.of("Asia/Ho_Chi_Minh"));
        DateTimeFormatter date = texts.date("date.medium").withZone(zone);
        long limit = settings.get("storage.quota_bytes").asLong() + quotas.extraStorageBytes(center.id());
        long expiring = packs.stream().mapToLong(Due::bytes).sum();
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("centerName", center.name());
        params.put("packs", packs.stream().map(pack -> size(pack.bytes(), locale) + " (" + date.format(pack.expiresAt()) + ")").collect(Collectors.joining(", ")));
        params.put("limitNow", size(limit, locale));
        params.put("limitAfter", size(limit - expiring, locale));
        params.put("walletUrl", urls.center(center.slug(), "/admin/wallet"));
        return params;
    }

    /** Cùng cách đọc với màn Ví (1 GB = 1024 MB, một chữ số lẻ). */
    static String size(long bytes, Locale locale) {
        NumberFormat number = NumberFormat.getNumberInstance(locale);
        number.setMaximumFractionDigits(1);
        return bytes >= 1L << 30 ? number.format(bytes / (double) (1L << 30)) + " GB" : number.format(bytes / (double) (1L << 20)) + " MB";
    }
}
