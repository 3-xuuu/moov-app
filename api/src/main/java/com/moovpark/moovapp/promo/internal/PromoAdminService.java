package com.moovpark.moovapp.promo.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.promo.PromoCodes;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Tạo, sửa, xoá mã giảm giá. {@code centerId} null là mã của Moov; khác null là mã của trung tâm đó (controller lấy từ host). Mã của chủ khác
 * là 404 như không tồn tại.
 */
@Service
class PromoAdminService {

    /** Trần kỹ thuật để phép nhân tính tiền không tràn số; không phải giá nghiệp vụ. */
    private static final long MAX_MONEY = 1_000_000_000_000L;
    private static final int MAX_TARGETS = 50;
    private static final int MAX_NAME = 120;
    private static final ObjectReader IDS = new ObjectMapper().readerForListOf(UUID.class);

    /** Thân tạo mã. Là class chứ không phải record để phân biệt được "không gửi" (một lượt mỗi người) và gửi null (không giới hạn). */
    static final class PromoCreateRequest {
        public String scope;
        public String code;
        public String name;
        public String discountType;
        public Integer percent;
        public Long maxDiscountVnd;
        public Long maxDiscountUsdCents;
        public Long amountVnd;
        public Long amountUsdCents;
        public Long minOrderVnd;
        public Long minOrderUsdCents;
        public List<UUID> targetIds;
        public Instant startsAt;
        public Instant endsAt;
        public Integer maxUses;
        public Integer maxUsesPerBuyer = 1;
        public boolean active = true;
    }

    /** PATCH: trường không gửi thì giữ nguyên, gửi null thì bỏ giới hạn. Mức giảm và phạm vi không có ở đây: không sửa được. */
    static final class PromoUpdateRequest {
        private final Set<String> sent = new HashSet<>();
        private String name;
        private Boolean active;
        private Instant startsAt;
        private Instant endsAt;
        private Integer maxUses;
        private Integer maxUsesPerBuyer;

        public void setName(String name) {
            this.name = name;
            sent.add("name");
        }

        public void setActive(Boolean active) {
            this.active = active;
        }

        public void setStartsAt(Instant startsAt) {
            this.startsAt = startsAt;
            sent.add("startsAt");
        }

        public void setEndsAt(Instant endsAt) {
            this.endsAt = endsAt;
            sent.add("endsAt");
        }

        public void setMaxUses(Integer maxUses) {
            this.maxUses = maxUses;
            sent.add("maxUses");
        }

        public void setMaxUsesPerBuyer(Integer maxUsesPerBuyer) {
            this.maxUsesPerBuyer = maxUsesPerBuyer;
            sent.add("maxUsesPerBuyer");
        }
    }

    /** @param usedCount lượt đang tính là đã dùng (đã trả, hay đang giữ cho đơn chờ trả) */
    record PromoView(UUID id, String scope, String code, String name, String discountType, Integer percent, Long maxDiscountVnd,
                     Long maxDiscountUsdCents, Long amountVnd, Long amountUsdCents, Long minOrderVnd, Long minOrderUsdCents, List<UUID> targetIds,
                     Instant startsAt, Instant endsAt, Integer maxUses, Integer maxUsesPerBuyer, boolean active, long usedCount, Instant createdAt) {
    }

    /** Không có thông tin người mua. @param status PAID, HELD (đang giữ cho đơn chờ trả) hay RELEASED (đã trả lại lượt) */
    record PromoRedemptionView(String orderKind, UUID orderId, String currency, long discountMinor, String status, Instant createdAt, Instant paidAt) {
    }

    private static final String COLUMNS = "id, scope, code, name, discount_type, percent, max_discount_vnd, max_discount_usd_cents, amount_vnd,"
            + " amount_usd_cents, min_order_vnd, min_order_usd_cents, target_ids, starts_at, ends_at, max_uses, max_uses_per_buyer, active, created_at";
    private static final String OWNED = " center_id IS NOT DISTINCT FROM CAST(:center AS uuid)";

    private final JdbcClient jdbc;
    private final PromoCodes promos;
    private final PlatformSettings settings;
    private final AuditLog audit;
    private final ObjectMapper json;

    PromoAdminService(JdbcClient jdbc, PromoCodes promos, PlatformSettings settings, AuditLog audit, ObjectMapper json) {
        this.jdbc = jdbc;
        this.promos = promos;
        this.settings = settings;
        this.audit = audit;
        this.json = json;
    }

    @Transactional(readOnly = true)
    PageResponse<PromoView> list(UUID centerId, Paging paging) {
        long total = jdbc.sql("SELECT count(*) FROM promo_codes WHERE" + OWNED).param("center", centerId).query(Long.class).single();
        List<PromoView> items = jdbc.sql("SELECT " + COLUMNS + " FROM promo_codes WHERE" + OWNED + " ORDER BY created_at DESC, id LIMIT :limit OFFSET :offset")
                .param("center", centerId).param("limit", paging.size()).param("offset", paging.offset())
                .query((rs, i) -> map(rs)).list();
        Map<UUID, Long> used = promos.usedCounts(items.stream().map(PromoView::id).toList());
        return new PageResponse<>(items.stream().map(p -> withUsed(p, used.getOrDefault(p.id(), 0L))).toList(), paging.page(), paging.size(), total);
    }

    /**
     * @throws ApiException 400 {@code PROMO_INVALID} (kèm {@code details.field}); 409 {@code PROMO_CODE_TAKEN}, {@code PROMO_LIMIT}
     */
    @Transactional
    PromoView create(UUID centerId, UUID staffId, PromoCreateRequest request) {
        String scope = centerId != null ? PromoCodes.COURSE : request.scope;
        if (centerId == null ? !PromoCodes.CENTER_CREDIT.equals(scope) && !PromoCodes.STUDENT_AI.equals(scope)
                : request.scope != null && !PromoCodes.COURSE.equals(request.scope)) {
            throw invalid("scope");
        }
        String code = PromoCodes.normalize(request.code);
        if (code == null || !PromoCodes.CODE.matcher(code).matches()) {
            throw invalid("code");
        }
        String name = name(request.name);
        requireDiscount(request);
        positive("minOrderVnd", request.minOrderVnd);
        positive("minOrderUsdCents", request.minOrderUsdCents);
        List<UUID> targets = request.targetIds == null ? List.of() : request.targetIds.stream().filter(Objects::nonNull).distinct().toList();
        if (targets.size() > MAX_TARGETS || (PromoCodes.STUDENT_AI.equals(scope) && !targets.isEmpty())) {
            throw invalid("targetIds");
        }
        requireWindow(request.startsAt, request.endsAt, request.maxUses, request.maxUsesPerBuyer);
        if (centerId != null) {
            // Hai lần tạo song song không cùng vượt trần.
            jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(:key, 0))").param("key", "promo-create:" + centerId).query(Object.class).single();
            long count = jdbc.sql("SELECT count(*) FROM promo_codes WHERE center_id = :center").param("center", centerId).query(Long.class).single();
            if (count >= settings.getInt("promo.max_codes_per_center")) {
                throw new ApiException(HttpStatus.CONFLICT, "PROMO_LIMIT", "Trung tâm đã có tối đa số mã giảm giá.");
            }
        }
        UUID id = UUID.randomUUID();
        try {
            jdbc.sql("""
                            INSERT INTO promo_codes (id, center_id, scope, code, name, discount_type, percent, max_discount_vnd, max_discount_usd_cents,
                                                     amount_vnd, amount_usd_cents, min_order_vnd, min_order_usd_cents, target_ids, starts_at, ends_at,
                                                     max_uses, max_uses_per_buyer, active, created_by)
                            VALUES (:id, :center, :scope, :code, :name, :type, :percent, :maxVnd, :maxUsd, :amountVnd, :amountUsd, :minVnd, :minUsd,
                                    CAST(:targets AS jsonb), :starts, :ends, :maxUses, :perBuyer, :active, :staff)""")
                    .param("id", id).param("center", centerId).param("scope", scope).param("code", code).param("name", name)
                    .param("type", request.discountType).param("percent", request.percent).param("maxVnd", request.maxDiscountVnd)
                    .param("maxUsd", request.maxDiscountUsdCents).param("amountVnd", request.amountVnd).param("amountUsd", request.amountUsdCents)
                    .param("minVnd", request.minOrderVnd).param("minUsd", request.minOrderUsdCents).param("targets", write(targets))
                    .param("starts", time(request.startsAt)).param("ends", time(request.endsAt)).param("maxUses", request.maxUses)
                    .param("perBuyer", request.maxUsesPerBuyer).param("active", request.active).param("staff", staffId).update();
        } catch (DuplicateKeyException e) {
            throw new ApiException(HttpStatus.CONFLICT, "PROMO_CODE_TAKEN", "Đã có mã giảm giá này.");
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("code", code);
        payload.put("scope", scope);
        payload.put("discountType", request.discountType);
        payload.put("percent", request.percent);
        payload.put("amountVnd", request.amountVnd);
        payload.put("amountUsdCents", request.amountUsdCents);
        audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "promo.create", "promo_code", id.toString(), payload);
        return get(centerId, id);
    }

    @Transactional
    PromoView update(UUID centerId, UUID staffId, UUID id, PromoUpdateRequest request) {
        PromoView current = lock(centerId, id);
        String name = request.sent.contains("name") ? name(request.name) : current.name();
        boolean active = request.active == null ? current.active() : request.active;
        Instant startsAt = request.sent.contains("startsAt") ? request.startsAt : current.startsAt();
        Instant endsAt = request.sent.contains("endsAt") ? request.endsAt : current.endsAt();
        Integer maxUses = request.sent.contains("maxUses") ? request.maxUses : current.maxUses();
        Integer perBuyer = request.sent.contains("maxUsesPerBuyer") ? request.maxUsesPerBuyer : current.maxUsesPerBuyer();
        requireWindow(startsAt, endsAt, maxUses, perBuyer);
        jdbc.sql("""
                        UPDATE promo_codes SET name = :name, active = :active, starts_at = :starts, ends_at = :ends, max_uses = :maxUses,
                               max_uses_per_buyer = :perBuyer, updated_at = now() WHERE id = :id""")
                .param("name", name).param("active", active).param("starts", time(startsAt)).param("ends", time(endsAt))
                .param("maxUses", maxUses).param("perBuyer", perBuyer).param("id", id).update();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("code", current.code());
        payload.put("active", active);
        payload.put("startsAt", startsAt == null ? null : startsAt.toString());
        payload.put("endsAt", endsAt == null ? null : endsAt.toString());
        payload.put("maxUses", maxUses);
        payload.put("maxUsesPerBuyer", perBuyer);
        audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "promo.update", "promo_code", id.toString(), payload);
        return get(centerId, id);
    }

    /** Mã chưa ai dùng mới xoá được: lượt đã trả lại hay hết giữ chỗ vẫn tính, vì tiền về trễ còn chốt vào đó. */
    @Transactional
    void delete(UUID centerId, UUID staffId, UUID id) {
        // Khoá dòng mã trước khi xét: lượt giữ đang tạo song song đi trước hay sau lệnh xoá, không chen giữa.
        PromoView current = lock(centerId, id);
        boolean used = jdbc.sql("SELECT EXISTS (SELECT 1 FROM promo_redemptions WHERE promo_id = :id)").param("id", id).query(Boolean.class).single();
        if (used) {
            throw new ApiException(HttpStatus.CONFLICT, "PROMO_IN_USE", "Mã đã có người dùng nên không xoá được, hãy tắt mã.");
        }
        jdbc.sql("DELETE FROM promo_codes WHERE id = :id").param("id", id).update();
        audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "promo.delete", "promo_code", id.toString(), Map.of("code", current.code()));
    }

    @Transactional(readOnly = true)
    PageResponse<PromoRedemptionView> redemptions(UUID centerId, UUID id, Paging paging) {
        get(centerId, id);
        long total = jdbc.sql("SELECT count(*) FROM promo_redemptions WHERE promo_id = :id").param("id", id).query(Long.class).single();
        List<PromoRedemptionView> items = jdbc.sql("""
                        SELECT order_kind, order_id, currency, discount_minor, created_at, paid_at,
                               CASE WHEN paid_at IS NOT NULL THEN 'PAID' WHEN released_at IS NULL AND held_until > now() THEN 'HELD' ELSE 'RELEASED' END AS status
                          FROM promo_redemptions WHERE promo_id = :id ORDER BY created_at DESC, id DESC LIMIT :limit OFFSET :offset""")
                .param("id", id).param("limit", paging.size()).param("offset", paging.offset())
                .query((rs, i) -> new PromoRedemptionView(rs.getString("order_kind"), rs.getObject("order_id", UUID.class), rs.getString("currency"),
                        rs.getLong("discount_minor"), rs.getString("status"), instant(rs, "created_at"), instant(rs, "paid_at")))
                .list();
        return new PageResponse<>(items, paging.page(), paging.size(), total);
    }

    private PromoView get(UUID centerId, UUID id) {
        PromoView view = jdbc.sql("SELECT " + COLUMNS + " FROM promo_codes WHERE id = :id AND" + OWNED)
                .param("id", id).param("center", centerId).query((rs, i) -> map(rs)).optional().orElseThrow(PromoAdminService::notFound);
        return withUsed(view, promos.usedCounts(List.of(id)).getOrDefault(id, 0L));
    }

    private PromoView lock(UUID centerId, UUID id) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM promo_codes WHERE id = :id AND" + OWNED + " FOR UPDATE")
                .param("id", id).param("center", centerId).query((rs, i) -> map(rs)).optional().orElseThrow(PromoAdminService::notFound);
    }

    private void requireDiscount(PromoCreateRequest r) {
        if ("PERCENT".equals(r.discountType)) {
            if (r.percent == null || r.percent < 1 || r.percent > settings.getInt("promo.max_percent")) {
                throw invalid("percent");
            }
            if (r.amountVnd != null || r.amountUsdCents != null) {
                throw invalid("discountType");
            }
            positive("maxDiscountVnd", r.maxDiscountVnd);
            positive("maxDiscountUsdCents", r.maxDiscountUsdCents);
        } else if ("AMOUNT".equals(r.discountType)) {
            if (r.percent != null || r.maxDiscountVnd != null || r.maxDiscountUsdCents != null) {
                throw invalid("discountType");
            }
            if (r.amountVnd == null && r.amountUsdCents == null) {
                throw invalid("amountVnd");
            }
            positive("amountVnd", r.amountVnd);
            positive("amountUsdCents", r.amountUsdCents);
        } else {
            throw invalid("discountType");
        }
    }

    private static void requireWindow(Instant startsAt, Instant endsAt, Integer maxUses, Integer maxUsesPerBuyer) {
        if (startsAt != null && endsAt != null && !endsAt.isAfter(startsAt)) {
            throw invalid("endsAt");
        }
        if (maxUses != null && maxUses < 1) {
            throw invalid("maxUses");
        }
        if (maxUsesPerBuyer != null && maxUsesPerBuyer < 1) {
            throw invalid("maxUsesPerBuyer");
        }
    }

    private static void positive(String field, Long value) {
        if (value != null && (value < 1 || value > MAX_MONEY)) {
            throw invalid(field);
        }
    }

    private static String name(String raw) {
        String name = raw == null ? "" : raw.trim();
        if (name.length() > MAX_NAME) {
            throw invalid("name");
        }
        return name;
    }

    private String write(List<UUID> ids) {
        try {
            return json.writeValueAsString(ids);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static PromoView map(ResultSet rs) throws SQLException {
        Number percent = (Number) rs.getObject("percent");
        try {
            return new PromoView(rs.getObject("id", UUID.class), rs.getString("scope"), rs.getString("code"), rs.getString("name"),
                    rs.getString("discount_type"), percent == null ? null : percent.intValue(), (Long) rs.getObject("max_discount_vnd"),
                    (Long) rs.getObject("max_discount_usd_cents"), (Long) rs.getObject("amount_vnd"), (Long) rs.getObject("amount_usd_cents"),
                    (Long) rs.getObject("min_order_vnd"), (Long) rs.getObject("min_order_usd_cents"), IDS.readValue(rs.getString("target_ids")),
                    instant(rs, "starts_at"), instant(rs, "ends_at"), (Integer) rs.getObject("max_uses"), (Integer) rs.getObject("max_uses_per_buyer"),
                    rs.getBoolean("active"), 0, instant(rs, "created_at"));
        } catch (JsonProcessingException e) {
            throw new SQLException("target_ids hỏng", e);
        }
    }

    private static PromoView withUsed(PromoView p, long used) {
        return new PromoView(p.id(), p.scope(), p.code(), p.name(), p.discountType(), p.percent(), p.maxDiscountVnd(), p.maxDiscountUsdCents(),
                p.amountVnd(), p.amountUsdCents(), p.minOrderVnd(), p.minOrderUsdCents(), p.targetIds(), p.startsAt(), p.endsAt(), p.maxUses(),
                p.maxUsesPerBuyer(), p.active(), used, p.createdAt());
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static OffsetDateTime time(Instant value) {
        return value == null ? null : OffsetDateTime.ofInstant(value, ZoneOffset.UTC);
    }

    private static ApiException invalid(String field) {
        return new ApiException(HttpStatus.BAD_REQUEST, "PROMO_INVALID", "Thông tin mã giảm giá chưa hợp lệ.", Map.of("field", field));
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "PROMO_NOT_FOUND", "Không tìm thấy mã giảm giá.");
    }
}
