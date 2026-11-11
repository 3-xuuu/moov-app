package com.moovpark.moovapp.credit.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.shared.AppUrls;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.staff.StaffMembers;
import com.moovpark.moovapp.staff.StaffMembers.OwnerContact;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Mức nạp tối thiểu (B9, plan mục 4.10 "Mức nạp tối thiểu").
 *
 * <p>Mô hình: trung tâm cam kết nạp ít nhất {@code min_topup.credits} credit mỗi kỳ (tháng hoặc năm). Kỳ đầu tính từ
 * {@code centers.created_at}; các kỳ sau nối tiếp. Credit đã nạp được cộng dồn (mua trước được dùng cho kỳ sau). Một kỳ
 * chỉ bị tính là thiếu sau khi kỳ đó kết thúc thêm {@code min_topup.grace_days} ngày: job chạy hằng ngày, nhắc một lần
 * trong thời gian chờ, rồi bật {@code code_issuing_blocked} khi hết hạn. Trung tâm nạp đủ số credit đã đến hạn thì job
 * tự gỡ cờ. Học sinh vẫn học bình thường (chỉ chặn tạo mã).
 *
 * <p>Chỉ {@code TOPUP} (tiền thật qua cổng) được tính; Moov admin cộng tay không thay cho nghĩa vụ nạp. Chỉ job này đặt
 * và gỡ cờ với lý do {@code MIN_TOPUP}; cờ do người vận hành đặt với lý do khác không bị gỡ nhầm.</p>
 *
 * <p>Job dùng {@code pg_try_advisory_xact_lock} trong MỘT transaction: hai instance chạy cùng lúc thì một bên bỏ qua, và
 * instance chết giữa chừng không giữ khoá. Toàn bộ việc đọc/ghi/đặt email nằm trong transaction nên không có trạng thái
 * nửa vời.</p>
 */
@Service
class MinTopupService {

    private static final Logger log = LoggerFactory.getLogger(MinTopupService.class);

    /** Khoá advisory của job (chữ "MINT"). Mỗi job dùng một khoá riêng. */
    static final long LOCK_KEY = 0x4D494E54L;
    /** Lý do khoá do job này đặt. Cờ do lý do khác không bị job gỡ. */
    static final String BLOCK_REASON = "MIN_TOPUP";
    static final String TEMPLATE = "min-topup-reminder";

    record RunResult(int checked, int blocked, int unblocked, int reminded) {
    }

    record ExemptResult(boolean exempt, boolean codeIssuingBlocked) {
    }

    private record CenterRow(UUID id, String slug, String name, String timezone, boolean exempt, boolean blocked,
                             String blockReason, Instant createdAt) {
    }

    private record Config(String period, int credits, int graceDays) {

        boolean disabled() {
            return credits <= 0;
        }
    }

    /**
     * @param due          số kỳ đã quá hạn (kết thúc thêm grace ngày)
     * @param required     credits * due, số credit phải có để không bị khoá
     * @param dueDeadline  hạn của kỳ gần nhất đã quá hạn (hoặc hạn sắp tới khi due = 0)
     * @param remindDeadline hạn của kỳ vừa kết thúc, dùng cho email nhắc
     */
    private record Evaluation(int completed, int due, int periodCredits, long toppedUp, long required,
                              LocalDate reminderPeriodStart, LocalDate dueDeadline, LocalDate remindDeadline) {

        boolean blockedNow() {
            return due > 0 && toppedUp < required;
        }

        boolean reminderNeeded() {
            return completed > 0 && toppedUp < (long) completed * periodCredits;
        }

        long emailRequired(boolean blocked) {
            return (long) periodCredits * (blocked ? due : completed);
        }

        LocalDate emailDeadline(boolean blocked) {
            return blocked ? dueDeadline : remindDeadline;
        }
    }

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final PlatformSettings settings;
    private final StaffMembers staff;
    private final EmailOutbox outbox;
    private final AuditLog audit;
    private final AppUrls urls;

    MinTopupService(JdbcClient jdbc, TransactionTemplate tx, PlatformSettings settings, StaffMembers staff,
                    EmailOutbox outbox, AuditLog audit, AppUrls urls) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.settings = settings;
        this.staff = staff;
        this.outbox = outbox;
        this.audit = audit;
        this.urls = urls;
    }

    RunResult runOnce() {
        return tx.execute(status -> {
            boolean locked = Boolean.TRUE.equals(jdbc.sql("SELECT pg_try_advisory_xact_lock(:key)")
                    .param("key", LOCK_KEY).query(Boolean.class).single());
            if (!locked) {
                log.info("Instance khác đang chạy job mức nạp tối thiểu, bỏ qua.");
                return new RunResult(0, 0, 0, 0);
            }
            return runLocked(Instant.now());
        });
    }

    private RunResult runLocked(Instant now) {
        Config config = config();
        List<CenterRow> centers = jdbc.sql("""
                        SELECT id, slug, name, timezone, min_topup_exempt, code_issuing_blocked,
                               code_issuing_blocked_reason, created_at
                          FROM centers
                         WHERE kind = 'CENTER' AND status = 'ACTIVE'
                         ORDER BY created_at, id""")
                .query((rs, i) -> new CenterRow(rs.getObject("id", UUID.class), rs.getString("slug"), rs.getString("name"),
                        rs.getString("timezone"), rs.getBoolean("min_topup_exempt"), rs.getBoolean("code_issuing_blocked"),
                        rs.getString("code_issuing_blocked_reason"),
                        rs.getObject("created_at", OffsetDateTime.class).toInstant()))
                .list();
        List<UUID> centerIds = centers.stream().map(CenterRow::id).toList();
        Map<UUID, OwnerContact> owners = staff.ownerContacts(centerIds);
        // Một câu SELECT cho cả danh sách. TOPUP không thể có trước khi trung tâm tồn tại (FK), nên tổng từ đầu
        // chính là tổng từ ngày tạo.
        Map<UUID, Long> toppedUpByCenter = topups(centerIds);

        int checked = 0;
        int blocked = 0;
        int unblocked = 0;
        int reminded = 0;
        for (CenterRow center : centers) {
            checked++;
            if (config.disabled() || center.exempt()) {
                if (unblock(center)) {
                    unblocked++;
                }
                continue;
            }

            Evaluation evaluation = evaluate(center, config, now, toppedUpByCenter.getOrDefault(center.id(), 0L));
            if (evaluation.blockedNow()) {
                if (block(center, evaluation)) {
                    blocked++;
                }
                if (!center.blocked()) {
                    // Kỳ vừa hết hạn: nhắc kèm thông báo đã khoá, một lần cho kỳ này.
                    if (remind(center, owners.get(center.id()), config, evaluation, true)) {
                        reminded++;
                    }
                }
            } else {
                if (unblock(center)) {
                    unblocked++;
                }
                // Chỉ nhắc khi chưa bị khoá vì bất kỳ lý do gì: trung tâm đã biết tình trạng của mình.
                if (!center.blocked() && evaluation.reminderNeeded()
                        && remind(center, owners.get(center.id()), config, evaluation, false)) {
                    reminded++;
                }
            }
        }
        if (blocked > 0 || unblocked > 0) {
            log.info("Mức nạp tối thiểu: {} trung tâm, khoá {}, gỡ {}, nhắc {}.", checked, blocked, unblocked, reminded);
        }
        return new RunResult(checked, blocked, unblocked, reminded);
    }

    private Config config() {
        JsonNode value = settings.get("min_topup");
        String period = value.path("period").asText("MONTH");
        return new Config("YEAR".equals(period) ? "YEAR" : "MONTH",
                value.path("credits").asInt(0), value.path("grace_days").asInt(30));
    }

    /**
     * Kỳ của trung tâm tính từ ngày tạo (không phải đầu tháng/dương lịch), để trung tâm mới không bị ngắn kỳ đầu.
     * {@code completed} = số kỳ đã kết thúc; {@code due} = số kỳ đã quá hạn (kết thúc thêm grace ngày).
     */
    private Evaluation evaluate(CenterRow center, Config config, Instant now, long toppedUp) {
        ZoneId zone = ZoneId.of(center.timezone());
        // Kỳ tính từ 00:00 ngày tạo theo múi giờ trung tâm, không theo giờ tạo: deadline luôn rơi vào nửa đêm và job
        // chạy buổi sáng thấy đúng ngày, không bị lệch một ngày vì giờ tạo trong ngày.
        ZonedDateTime created = center.createdAt().atZone(zone).toLocalDate().atStartOfDay(zone);
        ZonedDateTime nowZ = now.atZone(zone);
        int completed = (int) Math.max(0, periodsBetween(created, nowZ, config.period()));
        int due = completed;
        while (due > 0 && periodEnd(created, due, config.period()).plusDays(config.graceDays()).isAfter(nowZ)) {
            due--;
        }
        long required = (long) config.credits() * due;
        LocalDate reminderStart = completed > 0
                ? periodEnd(created, completed - 1, config.period()).toLocalDate() : null;
        // Hạn đã qua của kỳ gần nhất đến hạn; due = 0 thì là hạn sắp tới của kỳ đầu tiên.
        LocalDate dueDeadline = periodEnd(created, Math.max(due, 1), config.period())
                .plusDays(config.graceDays()).toLocalDate();
        LocalDate remindDeadline = periodEnd(created, Math.max(completed, 1), config.period())
                .plusDays(config.graceDays()).toLocalDate();
        return new Evaluation(completed, due, config.credits(), toppedUp, required, reminderStart, dueDeadline, remindDeadline);
    }

    private static long periodsBetween(ZonedDateTime created, ZonedDateTime now, String period) {
        if ("YEAR".equals(period)) {
            return ChronoUnit.YEARS.between(created.toLocalDate(), now.toLocalDate());
        }
        return ChronoUnit.MONTHS.between(created.toLocalDate(), now.toLocalDate());
    }

    private static ZonedDateTime periodEnd(ZonedDateTime created, int periods, String kind) {
        return "YEAR".equals(kind) ? created.plusYears(periods) : created.plusMonths(periods);
    }

    private Map<UUID, Long> topups(Collection<UUID> centerIds) {
        if (centerIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, Long> totals = new HashMap<>();
        jdbc.sql("""
                        SELECT center_id, COALESCE(SUM(delta), 0) AS total
                          FROM credit_ledger
                         WHERE entry_type = 'TOPUP' AND center_id IN (:ids)
                         GROUP BY center_id""")
                .param("ids", centerIds)
                .query((rs, i) -> Map.entry(rs.getObject("center_id", UUID.class), rs.getLong("total")))
                .list()
                .forEach(entry -> totals.put(entry.getKey(), entry.getValue()));
        return totals;
    }

    /** Bật cờ nếu chưa bị khoá. Cờ do lý do khác thì giữ nguyên, không đổi lý do. */
    private boolean block(CenterRow center, Evaluation evaluation) {
        int changed = jdbc.sql("""
                        UPDATE centers
                           SET code_issuing_blocked = true, code_issuing_blocked_reason = :reason, updated_at = now()
                         WHERE id = :id AND NOT code_issuing_blocked""")
                .param("id", center.id()).param("reason", BLOCK_REASON).update();
        if (changed == 0) {
            return false;
        }
        audit.record(AuditLog.ACTOR_SYSTEM, null, center.id(), "credit.min_topup_block", "center", center.id().toString(),
                payload(evaluation));
        return true;
    }

    /** Chỉ gỡ cờ do job này đặt; cờ lý do khác (người vận hành) không bị đụng. */
    private boolean unblock(CenterRow center) {
        int changed = jdbc.sql("""
                        UPDATE centers
                           SET code_issuing_blocked = false, code_issuing_blocked_reason = NULL, updated_at = now()
                         WHERE id = :id AND code_issuing_blocked AND code_issuing_blocked_reason = :reason""")
                .param("id", center.id()).param("reason", BLOCK_REASON).update();
        if (changed == 0) {
            return false;
        }
        audit.record(AuditLog.ACTOR_SYSTEM, null, center.id(), "credit.min_topup_unblock", "center", center.id().toString(),
                Map.of("reason", BLOCK_REASON));
        return true;
    }

    /** Một email cho mỗi kỳ. Email đi vào outbox trong cùng transaction với dấu đã nhắc. */
    private boolean remind(CenterRow center, OwnerContact owner, Config config, Evaluation evaluation, boolean blocked) {
        if (owner == null || evaluation.reminderPeriodStart() == null) {
            return false;
        }
        int inserted = jdbc.sql("""
                        INSERT INTO min_topup_reminders (center_id, period_kind, period_start)
                        VALUES (:center, :period, :start)
                        ON CONFLICT (center_id, period_kind, period_start) DO NOTHING""")
                .param("center", center.id()).param("period", config.period()).param("start", evaluation.reminderPeriodStart())
                .update();
        if (inserted == 0) {
            return false;
        }
        boolean en = "en".equals(owner.locale());
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("centerName", center.name());
        params.put("periodCredits", evaluation.periodCredits());
        params.put("requiredCredits", evaluation.emailRequired(blocked));
        params.put("toppedUpCredits", evaluation.toppedUp());
        params.put("period", config.period());
        params.put("deadline", formatDeadline(evaluation.emailDeadline(blocked), en));
        params.put("blocked", blocked);
        params.put("centerUrl", urls.center(center.slug(), "/admin"));
        outbox.enqueue(owner.email(), TEMPLATE, owner.locale(), params);
        return true;
    }

    private static String formatDeadline(LocalDate deadline, boolean en) {
        return deadline.format(DateTimeFormatter.ofPattern(en ? "MMM d, yyyy" : "dd/MM/yyyy",
                en ? Locale.ENGLISH : Locale.forLanguageTag("vi")));
    }

    private static Map<String, Object> payload(Evaluation evaluation) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("completedPeriods", evaluation.completed());
        payload.put("duePeriods", evaluation.due());
        payload.put("toppedUpCredits", evaluation.toppedUp());
        payload.put("requiredCredits", evaluation.required());
        payload.put("deadline", evaluation.dueDeadline().toString());
        return payload;
    }

    // ── Moov admin miễn trung tâm ─────────────────────────────────────────────

    /** Miễn hoặc bỏ miễn mức nạp tối thiểu. Miễn thì gỡ khoá do job đặt ngay, không chờ job hôm sau. */
    @Transactional
    ExemptResult setExempt(UUID centerId, boolean exempt, String reason, UUID actorStaffId) {
        record Row(boolean exempt, boolean blocked, String blockReason) {
        }
        Row row = jdbc.sql("""
                        SELECT min_topup_exempt, code_issuing_blocked, code_issuing_blocked_reason
                          FROM centers WHERE id = :id AND kind = 'CENTER' FOR UPDATE""")
                .param("id", centerId)
                .query((rs, i) -> new Row(rs.getBoolean("min_topup_exempt"), rs.getBoolean("code_issuing_blocked"),
                        rs.getString("code_issuing_blocked_reason")))
                .optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không tìm thấy trung tâm."));

        boolean blocked = row.blocked();
        boolean changed = row.exempt() != exempt;
        if (changed) {
            jdbc.sql("UPDATE centers SET min_topup_exempt = :exempt, updated_at = now() WHERE id = :id")
                    .param("exempt", exempt).param("id", centerId).update();
        }
        if (exempt && blocked && BLOCK_REASON.equals(row.blockReason())) {
            jdbc.sql("""
                            UPDATE centers SET code_issuing_blocked = false, code_issuing_blocked_reason = NULL, updated_at = now()
                             WHERE id = :id""")
                    .param("id", centerId).update();
            blocked = false;
            changed = true;
        }
        if (changed) {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("from", row.exempt());
            payload.put("to", exempt);
            payload.put("reason", reason);
            payload.put("codeIssuingBlocked", blocked);
            audit.record(AuditLog.ACTOR_STAFF, actorStaffId, centerId, "credit.min_topup_exempt", "center",
                    centerId.toString(), payload);
        }
        return new ExemptResult(exempt, blocked);
    }
}
