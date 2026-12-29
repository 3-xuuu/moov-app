package com.moovpark.moovapp.payment.internal;

import com.moovpark.moovapp.notification.StaffInbox;
import com.moovpark.moovapp.staff.StaffNotices;
import com.moovpark.moovapp.payment.CourseOrderSettlement;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.promo.PromoCodes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Chốt kết quả của cổng RIÊNG của trung tâm (K10): IPN VNPAY, capture PayPal, webhook Stripe đều đi qua đây, trong MỘT transaction. Tách khỏi
 * {@link CenterGatewayPayments} vì phải gọi {@link CourseOrderSettlement} (cài ở {@code shop}, mà {@code shop} lại gọi {@code CenterGateways}): để chung sẽ thành vòng bean.
 *
 * <p>Người gọi ĐÃ kiểm chữ ký bằng khoá của đúng trung tâm trong đường dẫn, và đã đối chiếu đơn cổng thuộc trung tâm đó. Ở đây: khoá dòng đơn cổng
 * ({@code FOR UPDATE}) nên hai thông báo trùng đi lần lượt; số tiền cổng báo phải BẰNG số tiền đã chụp vào đơn; đổi sang PAID rồi gọi cửa hàng chốt đơn mua (tạo
 * MỘT mã: khoá chống trùng là id đơn mua, nên thông báo gửi lại hay hai cổng cùng báo không ra mã thứ hai). Lỗi của cửa hàng (khoá tạo mã, thiếu credit) rollback cả việc
 * chốt: đơn cổng còn PENDING và cổng gọi lại sau. Tiền đã thu thì đơn đã huỷ hay quá hạn vẫn phát mã, như cổng Moov.</p>
 */
@Service
class CenterGatewaySettlement {

    private static final Logger log = LoggerFactory.getLogger(CenterGatewaySettlement.class);
    static final String AMOUNT_MISMATCH_CODE = "AMOUNT";

    private final JdbcClient jdbc;
    private final CourseOrderSettlement courseSettlement;
    private final AuditLog audit;
    private final StaffNotices notices;

    private final PromoCodes promos;

    CenterGatewaySettlement(JdbcClient jdbc, CourseOrderSettlement courseSettlement, PromoCodes promos, AuditLog audit, StaffNotices notices) {
        this.promos = promos;
        this.notices = notices;
        this.jdbc = jdbc;
        this.courseSettlement = courseSettlement;
        this.audit = audit;
    }

    private record Locked(UUID id, UUID courseOrderId, String currency, long amountMinor, String status, String failureCode) {
    }

    @Transactional
    TopupService.Outcome settle(UUID centerId, UUID paymentId, String provider, PaymentGateway.Result result, String source) {
        if (result.kind() == PaymentGateway.Kind.INVALID) {
            return TopupService.Outcome.INVALID;
        }
        Optional<Locked> found = jdbc.sql("""
                        SELECT id, course_order_id, currency, amount_minor, status, failure_code FROM center_gateway_payments
                         WHERE id = :id AND center_id = :center AND provider = :provider FOR UPDATE""")
                .param("id", paymentId).param("center", centerId).param("provider", provider)
                .query((rs, i) -> new Locked(rs.getObject("id", UUID.class), rs.getObject("course_order_id", UUID.class), rs.getString("currency"), rs.getLong("amount_minor"),
                        rs.getString("status"), rs.getString("failure_code")))
                .optional();
        if (found.isEmpty()) {
            return TopupService.Outcome.NOT_FOUND;
        }
        Locked order = found.get();
        return switch (result.kind()) {
            case SUCCESS -> confirm(centerId, provider, order, result, source);
            case FAILED, CANCELLED, NOT_FOUND -> {
                if ("PENDING".equals(order.status()) && result.kind() != PaymentGateway.Kind.NOT_FOUND) {
                    markUnpaid(order.id(), result.kind() == PaymentGateway.Kind.CANCELLED ? "CANCELLED" : "FAILED", result.code());
                }
                yield TopupService.Outcome.RECORDED;
            }
            default -> TopupService.Outcome.UNCHANGED;
        };
    }

    /** Như {@code TopupService.holdForCapture}, cho đơn PayPal của cổng riêng: khoá đơn cổng rồi giữ lại lượt mã của đơn mua. */
    @Transactional
    TopupService.CaptureHold holdForCapture(UUID centerId, UUID paymentId) {
        record Order(UUID courseOrderId, String status, String failureCode) {
        }
        Order order = jdbc.sql("SELECT course_order_id, status, failure_code FROM center_gateway_payments WHERE id = :id AND center_id = :center FOR UPDATE")
                .param("id", paymentId).param("center", centerId)
                .query((rs, i) -> new Order(rs.getObject("course_order_id", UUID.class), rs.getString("status"), rs.getString("failure_code"))).single();
        if (TopupService.PROMO_REFUSED_CODE.equals(order.failureCode())) {
            return TopupService.CaptureHold.of(TopupService.CaptureStep.NO_ROOM);
        }
        if ("FAILED".equals(order.status()) || "CANCELLED".equals(order.status())) {
            return TopupService.CaptureHold.of(TopupService.CaptureStep.CLOSED);
        }
        return TopupService.CaptureHold.take(promos, PromoCodes.ORDER_COURSE, order.courseOrderId(),
                until -> courseSettlement.capturePromo(order.courseOrderId(), until));
    }

    /** Không capture vì mã đã hết lượt và PayPal chưa thu gì: đóng đơn cổng hẳn. */
    @Transactional
    void closeRefused(UUID centerId, UUID paymentId) {
        jdbc.sql("UPDATE center_gateway_payments SET status = 'EXPIRED', failure_code = :code WHERE id = :id AND center_id = :center AND status <> 'PAID'")
                .param("code", TopupService.PROMO_REFUSED_CODE).param("id", paymentId).param("center", centerId).update();
        log.info("Không capture đơn PayPal của cổng riêng {}: mã giảm giá đã hết lượt", paymentId);
    }

    /** Link của cổng hết hạn mà khách không trả (Stripe {@code checkout.session.expired}): đóng đơn cổng đang chờ. Không đụng đơn đã trả. */
    @Transactional
    void expire(UUID centerId, UUID paymentId, String provider) {
        jdbc.sql("UPDATE center_gateway_payments SET status = 'EXPIRED' WHERE id = :id AND center_id = :center AND provider = :provider AND status = 'PENDING'")
                .param("id", paymentId).param("center", centerId).param("provider", provider).update();
    }

    private TopupService.Outcome confirm(UUID centerId, String provider, Locked order, PaymentGateway.Result result, String source) {
        if (result.amountMinor() == null || result.amountMinor() != order.amountMinor()) {
            // Chữ ký đúng mà số tiền lệch: không phát mã. Ghi nhật ký MỘT lần (đơn thành FAILED/AMOUNT, nên lần báo lệch sau không ghi lại); thanh toán đúng về sau vẫn nhận.
            if (!"PAID".equals(order.status())) {
                if (!AMOUNT_MISMATCH_CODE.equals(order.failureCode())) {
                    Map<String, Object> payload = new LinkedHashMap<>();
                    payload.put("source", source);
                    payload.put("provider", provider);
                    payload.put("expectedMinor", order.amountMinor());
                    payload.put("gatewayMinor", result.amountMinor());
                    audit.record(AuditLog.ACTOR_SYSTEM, null, centerId, "payment.amount_mismatch", "center_gateway_payment", order.id().toString(), payload);
                    log.warn("Đơn cổng riêng {} báo thành công nhưng lệch số tiền", order.id());
                    // Tiền về tài khoản của chính trung tâm nên báo chủ trung tâm, không báo Moov.
                    Map<String, Object> notice = new LinkedHashMap<>();
                    notice.put("paymentId", order.id());
                    notice.put("courseOrderId", order.courseOrderId());
                    notice.put("provider", provider);
                    notice.put("currency", order.currency());
                    notice.put("expectedMinor", order.amountMinor());
                    notice.put("gatewayMinor", result.amountMinor());
                    notices.toOwner(centerId, StaffInbox.Kind.PAYMENT_MISMATCH, notice, "mismatch:" + order.id());
                }
                jdbc.sql("UPDATE center_gateway_payments SET status = 'FAILED', failure_code = :code WHERE id = :id AND status <> 'PAID'")
                        .param("code", AMOUNT_MISMATCH_CODE).param("id", order.id()).update();
            }
            return TopupService.Outcome.AMOUNT_MISMATCH;
        }
        if ("PAID".equals(order.status())) {
            return TopupService.Outcome.ALREADY_PAID;
        }
        jdbc.sql("""
                        UPDATE center_gateway_payments SET status = 'PAID', paid_at = now(), transaction_no = :txn, failure_code = NULL
                         WHERE id = :id AND status <> 'PAID'""")
                .param("txn", truncate(result.transactionNo(), 64)).param("id", order.id()).update();
        // Cửa hàng tạo mã và gửi email trong cùng transaction; lỗi rollback cả đơn cổng (còn PENDING, cổng gọi lại).
        courseSettlement.markPaid(order.courseOrderId(), centerId, order.currency(), order.amountMinor(), source);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("source", source);
        payload.put("provider", provider);
        payload.put("currency", order.currency());
        payload.put("amountMinor", order.amountMinor());
        payload.put("wasStatus", order.status());
        audit.record(AuditLog.ACTOR_SYSTEM, null, centerId, "shop.payment", "center_gateway_payment", order.id().toString(), payload);
        return TopupService.Outcome.CONFIRMED;
    }

    private void markUnpaid(UUID id, String status, String code) {
        jdbc.sql("UPDATE center_gateway_payments SET status = :status, failure_code = :code WHERE id = :id AND status = 'PENDING'")
                .param("status", status).param("code", truncate(code, 16)).param("id", id).update();
    }

    private static String truncate(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }
}
