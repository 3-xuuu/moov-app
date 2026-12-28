package com.moovpark.moovapp.credit.internal;

import com.moovpark.moovapp.notification.StaffInbox;
import com.moovpark.moovapp.staff.StaffNotices;
import com.fasterxml.jackson.databind.JsonNode;
import com.moovpark.moovapp.credit.CreditQuery;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.shared.AppUrls;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.text.UiTexts;
import com.moovpark.moovapp.staff.StaffMembers;
import com.moovpark.moovapp.staff.StaffMembers.OwnerContact;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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
    /** Cột của {@link CenterRow}, một chỗ cho mọi câu SELECT dùng {@link #centerRow}. */
    private static final String CENTER_COLUMNS = """
            id, slug, name, timezone, min_topup_exempt, code_issuing_blocked, code_issuing_blocked_reason, created_at,
            credit_balance""";

    record RunResult(int checked, int blocked, int unblocked, int reminded) {
    }

    record ExemptResult(boolean exempt, boolean codeIssuingBlocked) {
    }

    /** Một dòng {@code centers} với các cột job và màn Ví cần. {@code balance}: số dư credit (chỉ màn Ví dùng). */
    record CenterRow(UUID id, String slug, String name, String timezone, boolean exempt, boolean blocked,
                     String blockReason, Instant createdAt, int balance) {
    }

    /** Cờ khoá và tổng TOPUP đọc lại sau khi khoá dòng {@code centers}. */
    private record Fresh(boolean blocked, long toppedUp) {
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
     * @param nextDeadline hạn của kỳ kế tiếp sẽ tới hạn (kỳ thứ due + 1), cho màn Ví
     * @param overdueSince hạn của kỳ ĐẦU TIÊN còn thiếu (trễ lâu nhất), cho màn Ví và Moov admin khi đã quá hạn
     */
    private record Evaluation(int completed, int due, int periodCredits, long toppedUp, long required,
                              LocalDate reminderPeriodStart, LocalDate dueDeadline, LocalDate remindDeadline,
                              LocalDate nextDeadline, LocalDate overdueSince) {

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
    private final StaffNotices notices;

    MinTopupService(JdbcClient jdbc, TransactionTemplate tx, PlatformSettings settings, StaffMembers staff,
                    EmailOutbox outbox, AuditLog audit, AppUrls urls, StaffNotices notices) {
        this.notices = notices;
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
        List<CenterRow> centers = jdbc.sql("SELECT " + CENTER_COLUMNS + """
                          FROM centers
                         WHERE kind = 'CENTER' AND status = 'ACTIVE'
                         ORDER BY created_at, id""")
                .query(MinTopupService::centerRow)
                .list();
        List<UUID> centerIds = centers.stream().map(CenterRow::id).toList();
        Map<UUID, OwnerContact> owners = staff.ownerContacts(centerIds);
        Map<UUID, Long> toppedUpByCenter = topupsOfActiveCenters();

        int checked = 0;
        int blocked = 0;
        int unblocked = 0;
        int reminded = 0;
        for (CenterRow center : centers) {
            checked++;
            if (config.disabled() || center.exempt()) {
                if (unblock(center, "job")) {
                    unblocked++;
                }
                continue;
            }

            Evaluation evaluation = evaluate(center, config, now, toppedUpByCenter.getOrDefault(center.id(), 0L));
            if (evaluation.blockedNow()) {
                // Cờ và tổng đọc ở đầu job có thể đã cũ: IPN có thể vừa cộng đủ (và đã gỡ cờ) trong lúc job chạy. Khoá
                // dòng rồi đọc lại; IPN giữ khoá dòng này tới commit nên đọc sau khi khoá thấy được khoản vừa nạp.
                Fresh fresh = lockAndRead(center.id());
                if (fresh.toppedUp() >= evaluation.required()) {
                    // Đã đủ: không khoá, không gửi thư "đã khoá". Còn cờ cũ (gỡ ở lần nạp bị lỗi) thì gỡ ở đây.
                    if (fresh.blocked() && unblock(center, "job")) {
                        unblocked++;
                    }
                    continue;
                }
                if (block(center, evaluation)) {
                    blocked++;
                }
                if (!fresh.blocked()) {
                    // Kỳ vừa hết hạn: nhắc kèm thông báo đã khoá, một lần cho kỳ này.
                    if (remind(center, owners.get(center.id()), config, evaluation, true)) {
                        reminded++;
                    }
                }
            } else {
                if (unblock(center, "job")) {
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
        LocalDate nextDeadline = periodEnd(created, due + 1, config.period()).plusDays(config.graceDays()).toLocalDate();
        // Credit nạp cộng dồn trả lần lượt từng kỳ, nên kỳ thứ floor(toppedUp / credits) + 1 là kỳ đầu tiên còn thiếu.
        int paidPeriods = config.credits() > 0 ? (int) Math.min(due, toppedUp / config.credits()) : due;
        LocalDate overdueSince = periodEnd(created, Math.min(Math.max(due, 1), paidPeriods + 1), config.period())
                .plusDays(config.graceDays()).toLocalDate();
        return new Evaluation(completed, due, config.credits(), toppedUp, required, reminderStart, dueDeadline, remindDeadline,
                nextDeadline, overdueSince);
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

    /**
     * Tổng TOPUP của mọi trung tâm ACTIVE, một câu SELECT không có danh sách id (danh sách {@code IN} dài vượt giới hạn tham
     * số của Postgres khi có hàng chục nghìn trung tâm). TOPUP không thể có trước khi trung tâm tồn tại (FK), nên tổng từ
     * đầu chính là tổng từ ngày tạo.
     */
    private Map<UUID, Long> topupsOfActiveCenters() {
        Map<UUID, Long> totals = new HashMap<>();
        jdbc.sql("""
                        SELECT l.center_id, SUM(l.delta) AS total
                          FROM credit_ledger l JOIN centers c ON c.id = l.center_id
                         WHERE l.entry_type = 'TOPUP' AND c.kind = 'CENTER' AND c.status = 'ACTIVE'
                         GROUP BY l.center_id""")
                .query((rs, i) -> totals.put(rs.getObject("center_id", UUID.class), rs.getLong("total")))
                .list();
        return totals;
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

    /** Khoá dòng {@code centers} rồi đọc lại cờ khoá và tổng TOPUP. Chỉ gọi cho trung tâm job sắp khoá (hoặc đang khoá). */
    private Fresh lockAndRead(UUID centerId) {
        boolean blocked = Boolean.TRUE.equals(jdbc.sql("SELECT code_issuing_blocked FROM centers WHERE id = :id FOR UPDATE")
                .param("id", centerId).query(Boolean.class).single());
        return new Fresh(blocked, topups(List.of(centerId)).getOrDefault(centerId, 0L));
    }

    /** Chỉ gỡ cờ do job này đặt; cờ lý do khác (người vận hành) không bị đụng. */
    private boolean unblock(CenterRow center, String trigger) {
        int changed = jdbc.sql("""
                        UPDATE centers
                           SET code_issuing_blocked = false, code_issuing_blocked_reason = NULL, updated_at = now()
                         WHERE id = :id AND code_issuing_blocked AND code_issuing_blocked_reason = :reason""")
                .param("id", center.id()).param("reason", BLOCK_REASON).update();
        if (changed == 0) {
            return false;
        }
        audit.record(AuditLog.ACTOR_SYSTEM, null, center.id(), "credit.min_topup_unblock", "center", center.id().toString(),
                Map.of("reason", BLOCK_REASON, "trigger", trigger));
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
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("centerName", center.name());
        params.put("periodCredits", evaluation.periodCredits());
        params.put("requiredCredits", evaluation.emailRequired(blocked));
        params.put("toppedUpCredits", evaluation.toppedUp());
        params.put("period", config.period());
        params.put("deadline", UiTexts.of(owner.locale()).date("date.medium").format(evaluation.emailDeadline(blocked)));
        params.put("blocked", blocked);
        params.put("centerUrl", urls.center(center.slug(), "/admin"));
        outbox.enqueue(owner.email(), TEMPLATE, owner.locale(), params);
        notices.toOwner(center.id(), StaffInbox.Kind.MIN_TOPUP_DUE, Map.of("periodCredits", evaluation.periodCredits(),
                "requiredCredits", evaluation.emailRequired(blocked), "toppedUpCredits", evaluation.toppedUp(),
                "deadline", evaluation.emailDeadline(blocked).toString(), "blocked", blocked),
                "min-topup:" + config.period() + ":" + evaluation.reminderPeriodStart());
        return true;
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

    private static CenterRow centerRow(ResultSet rs, int rowNum) throws SQLException {
        return new CenterRow(rs.getObject("id", UUID.class), rs.getString("slug"), rs.getString("name"),
                rs.getString("timezone"), rs.getBoolean("min_topup_exempt"), rs.getBoolean("code_issuing_blocked"),
                rs.getString("code_issuing_blocked_reason"), rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                rs.getInt("credit_balance"));
    }

    /** Rỗng nếu không có trung tâm loại CENTER này. Màn Ví đọc dòng này một lần rồi đưa vào {@link #status(CenterRow)}. */
    Optional<CenterRow> loadCenter(UUID centerId) {
        return jdbc.sql("SELECT " + CENTER_COLUMNS + " FROM centers WHERE id = :id AND kind = 'CENTER'")
                .param("id", centerId).query(MinTopupService::centerRow).optional();
    }

    // ── Trung tâm nạp tiền và màn Ví ─────────────────────────────────────────

    /**
     * Gọi trong transaction cộng {@code TOPUP}, sau câu UPDATE số dư (dòng {@code centers} đã bị khoá tới commit): nạp đủ
     * thì gỡ khoá {@code MIN_TOPUP} ngay, không chờ job 02:15 (Figma V5-16 "nạp xong, nút Tạo mã mở lại ngay"; chủ dự án
     * chốt 15/11). Cùng luật với job. Cờ do lý do khác không bị đụng.
     */
    void afterTopup(UUID centerId) {
        Optional<CenterRow> found = loadCenter(centerId);
        if (found.isEmpty() || !found.get().blocked() || !BLOCK_REASON.equals(found.get().blockReason())) {
            return;
        }
        CenterRow center = found.get();
        Config config = config();
        boolean satisfied = config.disabled() || center.exempt()
                || !evaluate(center, config, Instant.now(), topups(List.of(centerId)).getOrDefault(centerId, 0L)).blockedNow();
        if (satisfied) {
            unblock(center, "topup");
        }
    }

    /**
     * Tình trạng mức nạp tối thiểu cho màn Ví. Chỉ đọc, không đổi cờ (việc đó của job và {@link #afterTopup}): `overdue`
     * tính tại lúc đọc, có thể đúng trước khi job (02:15) bật cờ, và job bỏ qua trung tâm không ACTIVE.
     */
    CreditQuery.MinTopup status(CenterRow center) {
        Config config = config();
        long toppedUp = config.disabled() ? 0 : topups(List.of(center.id())).getOrDefault(center.id(), 0L);
        return status(center, config, Instant.now(), toppedUp);
    }

    private CreditQuery.MinTopup status(CenterRow center, Config config, Instant now, long toppedUp) {
        if (config.disabled()) {
            return new CreditQuery.MinTopup(0, config.period(), center.exempt(), 0, 0, null, false);
        }
        if (center.exempt()) {
            return new CreditQuery.MinTopup(config.credits(), config.period(), true, toppedUp, 0, null, false);
        }
        Evaluation evaluation = evaluate(center, config, now, toppedUp);
        if (evaluation.blockedNow()) {
            return new CreditQuery.MinTopup(config.credits(), config.period(), false, toppedUp,
                    evaluation.required() - toppedUp, evaluation.overdueSince(), true);
        }
        // Chưa quá hạn: số còn thiếu cho kỳ kế tiếp sẽ tới hạn (credit nạp trước được cộng dồn).
        long nextRequired = (long) config.credits() * (evaluation.due() + 1);
        return new CreditQuery.MinTopup(config.credits(), config.period(), false, toppedUp,
                Math.max(0, nextRequired - toppedUp), evaluation.nextDeadline(), false);
    }

    /**
     * Trung tâm ACTIVE còn thiếu mức nạp tối thiểu và đã quá hạn hoặc tới hạn trong {@code withinDays} ngày, cho tổng quan
     * Moov admin (Figma V6-08). Hạn gần trước (quá hạn lâu nhất đứng đầu: hạn của kỳ đầu tiên còn thiếu). Chỉ đọc, cùng
     * luật với {@link #status}. Hai câu SELECT cho mọi trung tâm (như job), không một câu mỗi trung tâm; chi phí tăng theo
     * số trung tâm ACTIVE, chấp nhận được vì chỉ Moov admin mở (màn tổng quan giữ dữ liệu 1 phút).
     */
    CreditQuery.MinTopupWatch watch(int withinDays, int limit) {
        Config config = config();
        List<CenterRow> centers = jdbc.sql("SELECT " + CENTER_COLUMNS + " FROM centers WHERE kind = 'CENTER' AND status = 'ACTIVE'")
                .query(MinTopupService::centerRow)
                .list();
        long exempt = centers.stream().filter(CenterRow::exempt).count();
        if (config.disabled()) {
            return new CreditQuery.MinTopupWatch(List.of(), 0, exempt, config.graceDays());
        }
        List<CenterRow> bound = centers.stream().filter(center -> !center.exempt()).toList();
        Map<UUID, Long> toppedUp = topupsOfActiveCenters();
        Instant now = Instant.now();
        List<CreditQuery.MinTopupWatchItem> items = new ArrayList<>();
        for (CenterRow center : bound) {
            CreditQuery.MinTopup state = status(center, config, now, toppedUp.getOrDefault(center.id(), 0L));
            LocalDate today = LocalDate.ofInstant(now, ZoneId.of(center.timezone()));
            if (state.shortfall() <= 0 || (!state.overdue() && state.deadline().isAfter(today.plusDays(withinDays)))) {
                continue;
            }
            items.add(new CreditQuery.MinTopupWatchItem(center.id(), center.slug(), center.name(), state.shortfall(),
                    state.deadline(), ChronoUnit.DAYS.between(today, state.deadline()), state.overdue(), center.blocked()));
        }
        items.sort(Comparator.comparing(CreditQuery.MinTopupWatchItem::deadline)
                .thenComparing(CreditQuery.MinTopupWatchItem::name, String.CASE_INSENSITIVE_ORDER));
        return new CreditQuery.MinTopupWatch(List.copyOf(items.subList(0, Math.min(limit, items.size()))), items.size(),
                exempt, config.graceDays());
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
