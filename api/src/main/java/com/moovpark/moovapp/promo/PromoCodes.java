package com.moovpark.moovapp.promo;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Áp mã giảm giá cho đơn hàng. {@code payment} và {@code shop} gọi vào đây; module này không gọi ngược.
 *
 * <p>Một lượt được giữ cùng transaction với câu INSERT đơn ({@link #reserve}), chốt cùng transaction nhận tiền ({@link #confirm}) và trả lại
 * khi đơn bị huỷ ({@link #release}). Đơn đã hết giữ hay đã trả lại lượt mà còn muốn nhận tiền thì phải giữ lại được trước ({@link #reclaim}; riêng
 * capture PayPal là {@link #capture}, ghi vào {@code capture_until}). Lượt còn giữ hay đã trả tính lúc đọc, không có job (AGENTS.md, quy tắc 9).</p>
 */
@Service
public class PromoCodes {

    /** Phạm vi của mã: trung tâm nạp code, phụ huynh mua Kim cương (mã của Moov), phụ huynh mua khoá (mã của trung tâm). */
    public static final String CENTER_CREDIT = "CENTER_CREDIT";
    public static final String STUDENT_AI = "STUDENT_AI";
    public static final String COURSE = "COURSE";

    /** Bảng đơn của lượt dùng: {@code topup_orders} hay {@code course_orders}. */
    public static final String ORDER_TOPUP = "TOPUP";
    public static final String ORDER_COURSE = "COURSE";

    public static final Pattern CODE = Pattern.compile("^[A-Z0-9-]{4,24}$");

    /** Lượt của đơn chưa trả còn chiếm chỗ: chưa trả lại và còn giữ, hoặc đang có một lần capture. */
    public static final String HELD = "(released_at IS NULL AND held_until > now() OR capture_until > now())";
    /** Lượt tính là đã dùng: đã trả tiền, hoặc {@link #HELD}. */
    private static final String USED = "(paid_at IS NOT NULL OR " + HELD + ")";
    /** Lượt còn giữ thì giữ tới lúc nào: hạn muộn hơn của hạn đơn và hạn capture ({@code GREATEST} bỏ qua NULL). */
    private static final String HELD_END = "CASE WHEN released_at IS NULL THEN GREATEST(held_until, capture_until) ELSE COALESCE(capture_until, held_until) END";
    private static final ObjectReader IDS = new ObjectMapper().readerForListOf(UUID.class);

    /**
     * Một lần muốn dùng mã.
     *
     * @param centerId  chủ của mã: trung tâm với {@link #COURSE}, null với mã của Moov
     * @param targetId  thứ được mua để so với đối tượng của mã: id sản phẩm ({@code COURSE}), id trung tâm ({@code CENTER_CREDIT}), null ({@code STUDENT_AI})
     * @param listMinor giá trước giảm
     * @param buyerKey  id trung tâm, id học sinh hay blind index email; null (báo giá chưa biết người mua) thì bỏ qua giới hạn theo người mua
     */
    public record Use(String scope, UUID centerId, UUID targetId, String code, String currency, long listMinor, String buyerKey) {
    }

    public record Applied(UUID promoId, String code, long listMinor, long discountMinor, long payableMinor) {

        public PromoQuote quoteIn(String currency) {
            return new PromoQuote(code, currency, listMinor, discountMinor, payableMinor);
        }
    }

    /** Báo giá trả cho trang mua: không có id mã hay ghi chú nội bộ. */
    public record PromoQuote(String code, String currency, long listMinor, long discountMinor, long payableMinor) {
    }

    private record Promo(UUID id, String scope, boolean active, Instant startsAt, Instant endsAt, List<UUID> targetIds, Integer percent,
                         Long maxDiscountVnd, Long maxDiscountUsdCents, Long amountVnd, Long amountUsdCents, Long minOrderVnd,
                         Long minOrderUsdCents, Integer maxUses, Integer maxUsesPerBuyer) {
    }

    private static final String COLUMNS = "id, scope, active, starts_at, ends_at, target_ids, percent, max_discount_vnd, max_discount_usd_cents,"
            + " amount_vnd, amount_usd_cents, min_order_vnd, min_order_usd_cents, max_uses, max_uses_per_buyer";

    private final JdbcClient jdbc;
    private final PlatformSettings settings;
    private final RateLimiter limiter;

    PromoCodes(JdbcClient jdbc, PlatformSettings settings, RateLimiter limiter) {
        this.jdbc = jdbc;
        this.settings = settings;
        this.limiter = limiter;
    }

    /** Chữ người mua gõ: bỏ khoảng trắng hai đầu, viết hoa; trống là không dùng mã (null). */
    public static String normalize(String code) {
        return code == null || code.isBlank() ? null : code.trim().toUpperCase(Locale.ROOT);
    }

    /**
     * Một lượt thử mã, cho cả báo giá lẫn tạo đơn kèm mã (không thì tạo đơn thành đường dò mã). Chạy ngoài transaction của người gọi: lượt
     * thử sai làm đơn rollback vẫn phải bị đếm.
     *
     * @param dimension {@code ip} (trang công khai), {@code center} hay {@code student}
     * @throws ApiException 429 {@code RATE_LIMITED}
     */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void checkLimit(String dimension, String who) {
        limiter.check(RateLimiter.key("promo-check:" + dimension, who), settings.getInt("promo.checks_per_minute"), Duration.ofMinutes(1));
    }

    /**
     * Kiểm mã và tính giá, không ghi gì.
     *
     * @throws ApiException 404 {@code PROMO_NOT_FOUND}; 409 {@code PROMO_NOT_STARTED}, {@code PROMO_EXPIRED}, {@code PROMO_USED_UP},
     *                      {@code PROMO_ALREADY_USED}, {@code PROMO_HELD} (nạp code, Kim cương: lượt của người mua đang giữ cho đơn chưa trả), {@code PROMO_MIN_ORDER},
     *                      {@code PROMO_NOT_APPLICABLE}
     */
    @Transactional(readOnly = true)
    public Applied quote(Use use) {
        return apply(find(use), use);
    }

    /** Khoá dòng mã, kiểm lại mọi điều kiện rồi ghi một lượt giữ tới {@code heldUntil}: hai người giành lượt cuối thì đúng một người được. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Applied reserve(Use use, String orderKind, UUID orderId, Instant heldUntil) {
        // Tìm và xét phạm vi TRƯỚC khi khoá: gõ mã Kim cương ở màn nạp code không được khoá dòng mã của luồng khác (tránh deadlock).
        UUID id = find(use).id();
        Applied applied = apply(lock(id), use);
        jdbc.sql("""
                        INSERT INTO promo_redemptions (promo_id, order_kind, order_id, buyer_key, currency, discount_minor, held_until)
                        VALUES (:promo, :kind, :order, :buyer, :currency, :discount, :held)""")
                .param("promo", id).param("kind", orderKind).param("order", orderId).param("buyer", use.buyerKey())
                .param("currency", use.currency()).param("discount", applied.discountMinor())
                .param("held", OffsetDateTime.ofInstant(heldUntil, ZoneOffset.UTC)).update();
        return applied;
    }

    /**
     * Tiền đã về. Không ném lỗi, gọi lặp không sao, đơn không có mã thì không làm gì. Tiền về sau khi hết giữ chỗ (hay đơn đã huỷ) vẫn tính,
     * có thể vượt {@code max_uses} vài lượt: tiền đã thu thì phải giao hàng.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void confirm(String orderKind, UUID orderId) {
        jdbc.sql("UPDATE promo_redemptions SET paid_at = now() WHERE order_kind = :kind AND order_id = :order AND paid_at IS NULL")
                .param("kind", orderKind).param("order", orderId).update();
    }

    /** Đơn bị huỷ: trả lại lượt. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void release(String orderKind, UUID orderId) {
        jdbc.sql("UPDATE promo_redemptions SET released_at = now() WHERE order_kind = :kind AND order_id = :order AND paid_at IS NULL AND released_at IS NULL")
                .param("kind", orderKind).param("order", orderId).update();
    }

    /**
     * Giữ lại lượt mã của một đơn trước khi để đơn đó nhận thêm tiền (link cổng mới, chuyển khoản tự khớp): đơn giảm giá không được trả thêm khi lượt
     * đã sang người khác. Chỉ xét lại hai giới hạn số lượt; ngày, công tắc và đơn tối thiểu đã chốt lúc tạo đơn. Người gọi đang giữ khoá dòng đơn
     * (thứ tự khoá: đơn rồi mới tới mã). Tiền không từ chối được nữa (IPN, webhook, đối soát) thì đi thẳng {@link #confirm}. Capture PayPal dùng
     * {@link #capture}.
     *
     * @return false khi lượt không còn giữ mà mã đã hết chỗ: người gọi không được thu tiền
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean reclaim(String orderKind, UUID orderId, Instant heldUntil) {
        Optional<Standing> mine = standing(orderKind, orderId);
        if (mine.isEmpty()) {
            return true;
        }
        if (!mine.get().room()) {
            return false;
        }
        // Đang giữ thì chỉ kéo dài, không rút ngắn: link cũ hơn của đơn còn trả được tới hạn cũ.
        jdbc.sql("UPDATE promo_redemptions SET released_at = NULL, held_until = CASE WHEN :stillHeld THEN GREATEST(held_until, :held) ELSE :held END"
                        + " WHERE order_kind = :kind AND order_id = :order")
                .param("stillHeld", mine.get().held()).param("held", OffsetDateTime.ofInstant(heldUntil, ZoneOffset.UTC))
                .param("kind", orderKind).param("order", orderId).update();
        return true;
    }

    /**
     * Như {@link #reclaim} cho một lần capture PayPal (khoá và điều kiện còn chỗ y hệt), nhưng chỉ ghi {@code capture_until}: hạn giữ của đơn không
     * đổi, nên lần capture hỏng chỉ việc bỏ phần của nó ({@link #captureDeclined}). Đơn không có mã hay đã trả thì luôn được và không ghi gì.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean capture(String orderKind, UUID orderId, Instant until) {
        Optional<Standing> mine = standing(orderKind, orderId);
        if (mine.isEmpty()) {
            return true;
        }
        if (!mine.get().room()) {
            return false;
        }
        jdbc.sql("UPDATE promo_redemptions SET capture_until = :until WHERE order_kind = :kind AND order_id = :order")
                .param("until", micros(until)).param("kind", orderKind).param("order", orderId).update();
        return true;
    }

    /**
     * Lần capture đã {@link #capture} với đúng {@code until} này chắc chắn không thu được tiền. Lần capture sau đã ghi giá trị khác thì để nguyên phần
     * của nó. Chưa rõ kết quả (lỗi mạng, hết giờ) thì KHÔNG gọi: giá trị tự hết hạn.
     */
    @Transactional
    public void captureDeclined(String orderKind, UUID orderId, Instant until) {
        jdbc.sql("UPDATE promo_redemptions SET capture_until = NULL WHERE order_kind = :kind AND order_id = :order AND paid_at IS NULL AND capture_until = :until")
                .param("until", micros(until)).param("kind", orderKind).param("order", orderId).update();
    }

    /** Postgres giữ tới micro giây: cắt trước khi ghi và khi so, không thì giá trị đọc lại khác giá trị đã ghi. */
    private static OffsetDateTime micros(Instant instant) {
        return OffsetDateTime.ofInstant(instant.truncatedTo(ChronoUnit.MICROS), ZoneOffset.UTC);
    }

    /** @param held lượt của đơn này đang chiếm chỗ; @param room đơn này được thu tiền (đang giữ, hoặc mã còn chỗ) */
    private record Standing(boolean held, boolean room) {
    }

    /** Khoá dòng mã rồi xét lượt chưa trả của đơn; rỗng khi đơn không có mã hay đã trả. */
    private Optional<Standing> standing(String orderKind, UUID orderId) {
        Optional<UUID> promoId = jdbc.sql("SELECT promo_id FROM promo_redemptions WHERE order_kind = :kind AND order_id = :order AND paid_at IS NULL")
                .param("kind", orderKind).param("order", orderId).query(UUID.class).optional();
        if (promoId.isEmpty()) {
            return Optional.empty();
        }
        // Khoá dòng mã cả khi lượt còn giữ: lượt hết hạn đúng lúc người khác giành (reserve) thì hai bên phải đi lần lượt.
        Promo promo = lock(promoId.get());
        record Redemption(String buyerKey, boolean held) {
        }
        // statement_timestamp: transaction này có thể đã chờ khoá, "còn giữ" phải tính ở lúc đọc chứ không phải lúc bắt đầu.
        Redemption mine = jdbc.sql("SELECT buyer_key, " + HELD.replace("now()", "statement_timestamp()") + " AS held FROM promo_redemptions"
                        + " WHERE order_kind = :kind AND order_id = :order")
                .param("kind", orderKind).param("order", orderId)
                .query((rs, i) -> new Redemption(rs.getString("buyer_key"), rs.getBoolean("held"))).single();
        if (mine.held()) {
            return Optional.of(new Standing(true, true));
        }
        record Others(long total, long sameBuyer) {
        }
        Others others = jdbc.sql("SELECT count(*) AS total, count(*) FILTER (WHERE buyer_key = :buyer) AS same_buyer FROM promo_redemptions"
                        + " WHERE promo_id = :id AND NOT (order_kind = :kind AND order_id = :order) AND " + USED)
                .param("id", promo.id()).param("buyer", mine.buyerKey()).param("kind", orderKind).param("order", orderId)
                .query((rs, i) -> new Others(rs.getLong("total"), rs.getLong("same_buyer"))).single();
        boolean full = (promo.maxUses() != null && others.total() >= promo.maxUses())
                || (promo.maxUsesPerBuyer() != null && others.sameBuyer() >= promo.maxUsesPerBuyer());
        return Optional.of(new Standing(false, !full));
    }

    /** @param until hạn giữ lượt (muộn hơn trong hạn đơn và hạn capture); @param held lượt còn đang giữ */
    public record Hold(Instant until, boolean held) {
    }

    /**
     * Lượt giữ của một đơn chưa trả; rỗng khi đơn không có mã hay đã trả. Chỉ ĐỌC, không bao giờ kéo dài hạn: trang đơn hỏi lại liên tục, đọc mà kéo
     * dài thì một trang để mở giữ mã mãi.
     */
    public Optional<Hold> hold(String orderKind, UUID orderId) {
        return jdbc.sql("SELECT " + HELD_END + " AS until, " + HELD + " AS held FROM promo_redemptions"
                        + " WHERE order_kind = :kind AND order_id = :order AND paid_at IS NULL")
                .param("kind", orderKind).param("order", orderId)
                .query((rs, i) -> new Hold(rs.getObject("until", OffsetDateTime.class).toInstant(), rs.getBoolean("held"))).optional();
    }

    /** Số lượt đang tính là đã dùng của nhiều mã (một câu SELECT cho cả trang quản trị); mã chưa ai dùng không có trong map. */
    public Map<UUID, Long> usedCounts(Collection<UUID> promoIds) {
        if (promoIds.isEmpty()) {
            return Map.of();
        }
        record Count(UUID id, long used) {
        }
        return jdbc.sql("SELECT promo_id, count(*) AS used FROM promo_redemptions WHERE promo_id IN (:ids) AND " + USED + " GROUP BY promo_id")
                .param("ids", promoIds)
                .query((rs, i) -> new Count(rs.getObject("promo_id", UUID.class), rs.getLong("used"))).list()
                .stream().collect(Collectors.toMap(Count::id, Count::used));
    }

    private Promo lock(UUID id) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM promo_codes WHERE id = :id FOR UPDATE").param("id", id)
                .query(PromoCodes::map).optional().orElseThrow(PromoCodes::notFound);
    }

    /** Mã của đúng chủ (trung tâm hay Moov). Không có, đang tắt hay của trung tâm khác là cùng một lỗi. */
    private Promo find(Use use) {
        String code = normalize(use.code());
        Optional<Promo> found = Optional.empty();
        if (code != null && CODE.matcher(code).matches()) {
            found = jdbc.sql("SELECT " + COLUMNS + " FROM promo_codes WHERE code = :code AND center_id IS NOT DISTINCT FROM CAST(:center AS uuid)")
                    .param("code", code).param("center", use.centerId()).query(PromoCodes::map).optional();
        }
        Promo promo = found.filter(Promo::active).orElseThrow(PromoCodes::notFound);
        if (!promo.scope().equals(use.scope())) {
            throw notApplicable();
        }
        return promo;
    }

    private Applied apply(Promo promo, Use use) {
        if (!promo.active()) {
            throw notFound();
        }
        Instant now = Instant.now();
        if (promo.startsAt() != null && now.isBefore(promo.startsAt())) {
            throw new ApiException(HttpStatus.CONFLICT, "PROMO_NOT_STARTED", "Mã giảm giá chưa tới ngày dùng.");
        }
        if (promo.endsAt() != null && !now.isBefore(promo.endsAt())) {
            throw new ApiException(HttpStatus.CONFLICT, "PROMO_EXPIRED", "Mã giảm giá đã hết hạn.");
        }
        if (!promo.targetIds().isEmpty() && !promo.targetIds().contains(use.targetId())) {
            throw notApplicable();
        }
        boolean vnd = "VND".equals(use.currency());
        Long amount = vnd ? minor(promo.amountVnd()) : promo.amountUsdCents();
        if (promo.percent() == null && amount == null) {
            throw notApplicable();
        }
        Long min = vnd ? minor(promo.minOrderVnd()) : promo.minOrderUsdCents();
        if (min != null && use.listMinor() < min) {
            throw new ApiException(HttpStatus.CONFLICT, "PROMO_MIN_ORDER", "Đơn chưa đạt giá trị tối thiểu của mã giảm giá.",
                    Map.of("minMinor", min, "currency", use.currency()));
        }
        // myHeldUntil: lượt chỉ đang GIỮ của người này (đã lọc USED nên paid_at NULL nghĩa là còn giữ), sớm nhất hết giữ trước; mỗi lượt tính hạn muộn hơn.
        record Uses(long total, long mine, OffsetDateTime myHeldUntil) {
        }
        Uses uses = jdbc.sql("SELECT count(*) AS total, count(*) FILTER (WHERE buyer_key = :buyer) AS mine,"
                        + " min(" + HELD_END + ") FILTER (WHERE buyer_key = :buyer AND paid_at IS NULL) AS my_held_until"
                        + " FROM promo_redemptions WHERE promo_id = :id AND " + USED)
                .param("id", promo.id()).param("buyer", use.buyerKey() == null ? "" : use.buyerKey())
                .query((rs, i) -> new Uses(rs.getLong("total"), rs.getLong("mine"), rs.getObject("my_held_until", OffsetDateTime.class))).single();
        if (use.buyerKey() != null && promo.maxUsesPerBuyer() != null && uses.mine() >= promo.maxUsesPerBuyer()) {
            // Đơn nạp code và Kim cương chỉ giữ 15 phút và chỉ chính người mua thấy được: báo tới khi nào thì thử lại được. Đơn mua khoá thì không, vì
            // người gõ email của người khác sẽ biết email đó đang có đơn.
            if (!COURSE.equals(use.scope()) && uses.myHeldUntil() != null) {
                throw new ApiException(HttpStatus.CONFLICT, "PROMO_HELD", "Mã đang được giữ cho một đơn chưa thanh toán của bạn.",
                        Map.of("until", uses.myHeldUntil().toInstant().toString()));
            }
            throw new ApiException(HttpStatus.CONFLICT, "PROMO_ALREADY_USED",
                    "Bạn đã dùng hết lượt của mã giảm giá này, hoặc đang có đơn chưa thanh toán giữ mã.");
        }
        if (promo.maxUses() != null && uses.total() >= promo.maxUses()) {
            throw new ApiException(HttpStatus.CONFLICT, "PROMO_USED_UP", "Mã giảm giá đã hết lượt.");
        }
        long minPayable = vnd ? settings.getInt("promo.min_payable_vnd") * 100L : settings.getInt("promo.min_payable_usd_cents");
        long discount = PromoMoney.discountMinor(use.listMinor(), promo.percent(), amount, vnd ? minor(promo.maxDiscountVnd()) : promo.maxDiscountUsdCents(),
                minPayable, use.currency());
        if (discount <= 0) {
            throw notApplicable();
        }
        return new Applied(promo.id(), normalize(use.code()), use.listMinor(), discount, use.listMinor() - discount);
    }

    private static Long minor(Long vnd) {
        return vnd == null ? null : vnd * 100;
    }

    private static Promo map(ResultSet rs, int i) throws SQLException {
        OffsetDateTime starts = rs.getObject("starts_at", OffsetDateTime.class);
        OffsetDateTime ends = rs.getObject("ends_at", OffsetDateTime.class);
        Number percent = (Number) rs.getObject("percent");
        try {
            return new Promo(rs.getObject("id", UUID.class), rs.getString("scope"), rs.getBoolean("active"), starts == null ? null : starts.toInstant(),
                    ends == null ? null : ends.toInstant(), IDS.readValue(rs.getString("target_ids")), percent == null ? null : percent.intValue(),
                    (Long) rs.getObject("max_discount_vnd"), (Long) rs.getObject("max_discount_usd_cents"), (Long) rs.getObject("amount_vnd"),
                    (Long) rs.getObject("amount_usd_cents"), (Long) rs.getObject("min_order_vnd"), (Long) rs.getObject("min_order_usd_cents"),
                    (Integer) rs.getObject("max_uses"), (Integer) rs.getObject("max_uses_per_buyer"));
        } catch (JsonProcessingException e) {
            throw new SQLException("target_ids hỏng", e);
        }
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "PROMO_NOT_FOUND", "Không tìm thấy mã giảm giá.");
    }

    private static ApiException notApplicable() {
        return new ApiException(HttpStatus.CONFLICT, "PROMO_NOT_APPLICABLE", "Mã giảm giá không áp dụng được cho đơn này.");
    }
}
