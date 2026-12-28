package com.moovpark.moovapp.payment.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.web.ClientIp;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Điểm vào công khai của cổng RIÊNG của trung tâm (K10): IPN VNPAY, quay về của PayPal, webhook Stripe. Mọi đường đều có mã trung tâm trong đường dẫn và đều làm
 * theo thứ tự: (1) giới hạn theo IP, (2) lấy đơn cổng bằng mã đơn VÀ đối chiếu nó thuộc đúng trung tâm trong đường dẫn, (3) giải mã khoá của CHÍNH trung tâm đó
 * và kiểm chữ ký, (4) mới chốt. KHÔNG BAO GIỜ thử khoá của trung tâm khác. Chữ ký sai, đơn không có, đơn của trung tâm khác, cổng chưa kết nối đều ra CÙNG một phản hồi,
 * nên người gọi không dò được đơn nào có thật. Khoá không bao giờ vào log.
 */
@RestController
@RequestMapping("/api/public/payments")
class CenterGatewayController {

    private static final Logger log = LoggerFactory.getLogger(CenterGatewayController.class);
    private static final int MAX_PARAMS = 40;
    private static final int MAX_VALUE = 255;
    /** Webhook Stripe là JSON nhỏ (vài KB); thân lớn hơn mức này là rác, không đọc tiếp. */
    private static final int MAX_WEBHOOK_BYTES = 262_144;

    private final GatewayAccountService accounts;
    private final CenterGatewayPayments payments;
    private final CenterGatewaySettlement settlement;
    private final CenterPaypalFactory paypal;
    private final VnPayProperties vnpay;
    private final ClientIp clientIp;
    private final RateLimiter limiter;
    private final PlatformSettings settings;
    private final IpnLog ipnLog;
    private final ObjectMapper json;

    CenterGatewayController(GatewayAccountService accounts, CenterGatewayPayments payments, CenterGatewaySettlement settlement, CenterPaypalFactory paypal,
                            VnPayProperties vnpay, ClientIp clientIp, RateLimiter limiter, PlatformSettings settings, IpnLog ipnLog, ObjectMapper json) {
        this.accounts = accounts;
        this.payments = payments;
        this.settlement = settlement;
        this.paypal = paypal;
        this.vnpay = vnpay;
        this.clientIp = clientIp;
        this.limiter = limiter;
        this.settings = settings;
        this.ipnLog = ipnLog;
        this.json = json;
    }

    // ── VNPAY ─────────────────────────────────────────────────────────────────

    /**
     * IPN VNPAY của merchant RIÊNG của trung tâm (địa chỉ này là cái chủ trung tâm đăng ký với VNPAY). Lớp 1 là IP nguồn (danh sách IP máy chủ VNPAY dùng chung cho
     * mọi merchant: {@code moovapp.vnpay.ipn-allowed-ips}), lớp 2 là chữ ký HMAC bằng HashSecret của trung tâm. {@code RspCode} theo spec VNPAY như IPN của Moov, trừ
     * một điểm: đơn không có hay không thuộc trung tâm này cũng trả {@code 97} (không phải {@code 01}), vì không có khoá của đơn nào để kiểm chữ ký thì không được
     * nói gì về đơn.
     */
    @GetMapping("/centers/{centerId}/vnpay/ipn")
    ResponseEntity<Map<String, String>> vnpayIpn(@PathVariable UUID centerId, HttpServletRequest request) {
        String ip = clientIp.exact(request);
        boolean allowed = vnpay.ipnAllowedIps().contains(ip);
        Map<String, String> params = vnpParams(request);
        String ref = params.get("vnp_TxnRef");
        if (!allowed && vnpay.ipnIpEnforce()) {
            if (limiter.tryAcquire("ipn-blocked-log", VnPayIpnController.BLOCKED_LOG_PER_HOUR, Duration.ofHours(1))) {
                ipnLog.record(ip, false, Map.of(), ref, "99", "IP not allowed");
            }
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(reply("99", "IP not allowed"));
        }
        // Theo (trung tâm, IP): IPN VNPAY của mọi trung tâm đến từ vài IP cố định của VNPAY, không dùng chung một bộ đếm.
        limiter.check(RateLimiter.key("center-webhook:ip", clientIp.of(request) + "|" + centerId), settings.getInt("payment.center_webhooks_per_minute"), Duration.ofMinutes(1));

        Optional<UUID> paymentId = CenterGatewayPayments.parseRef(ref);
        Optional<GatewayAccountService.Credentials> credentials = paymentId.isPresent() && payments.find(centerId, paymentId.get(), GatewayAccountService.VNPAY).isPresent()
                ? accounts.credentials(centerId, GatewayAccountService.VNPAY) : Optional.empty();
        PaymentGateway.Result result = credentials.isEmpty() ? PaymentGateway.Result.of(PaymentGateway.Kind.INVALID)
                : VnPayGateway.verifyIpn(params, credentials.get().publicId(), credentials.get().secret());
        if (result.kind() == PaymentGateway.Kind.INVALID) {
            ipnLog.record(ip, allowed, params, ref, "97", "Invalid signature");
            return ResponseEntity.ok(reply("97", "Invalid signature"));
        }
        TopupService.Outcome outcome;
        try {
            outcome = settlement.settle(centerId, paymentId.orElseThrow(), GatewayAccountService.VNPAY, result, "IPN");
        } catch (RuntimeException e) {
            // Chốt thất bại (trung tâm bị khoá tạo mã, thiếu credit...): transaction đã rollback, đơn còn PENDING; trả 99 để VNPAY gọi lại sau.
            log.warn("IPN cổng riêng không chốt được đơn {}: {}", ref, TopupReconciler.describe(e));
            ipnLog.record(ip, allowed, params, ref, "99", "Unknown error");
            return ResponseEntity.ok(reply("99", "Unknown error"));
        }
        Map<String, String> body = switch (outcome) {
            case CONFIRMED, RECORDED -> reply("00", "Confirm Success");
            case ALREADY_PAID -> reply("02", "Order already confirmed");
            case AMOUNT_MISMATCH -> reply("04", "Invalid amount");
            case NOT_FOUND, INVALID -> reply("97", "Invalid signature");
            case UNCHANGED -> reply("99", "Unknown error");
        };
        ipnLog.record(ip, allowed, params, ref, body.get("RspCode"), body.get("Message"));
        return ResponseEntity.ok(body);
    }

    // ── PayPal ────────────────────────────────────────────────────────────────

    /**
     * PayPal đưa khách về đây sau khi duyệt: ta capture PHÍA SERVER bằng khoá PayPal của trung tâm và đọc kết quả từ phản hồi PayPal, không tin tham số trên link.
     * Mã đơn PayPal ({@code token}) phải đúng là mã đã lưu cho đơn cổng này: khách không đem một đơn PayPal khác (rẻ hơn, hay của người khác) để chốt đơn của ta.
     * Luôn chuyển khách về trang đơn ở host trung tâm, kể cả khi lỗi (trang tự hỏi trạng thái).
     */
    @GetMapping("/centers/{centerId}/paypal/return/{paymentId}")
    ResponseEntity<Void> paypalReturn(@PathVariable UUID centerId, @PathVariable UUID paymentId, @RequestParam(name = "token", required = false) String paypalOrderId,
                                      HttpServletRequest request) {
        // Theo (trung tâm, IP): IPN VNPAY của mọi trung tâm đến từ vài IP cố định của VNPAY, không dùng chung một bộ đếm.
        limiter.check(RateLimiter.key("center-webhook:ip", clientIp.of(request) + "|" + centerId), settings.getInt("payment.center_webhooks_per_minute"), Duration.ofMinutes(1));
        Optional<CenterGatewayPayments.Row> row = payments.find(centerId, paymentId, GatewayAccountService.PAYPAL);
        if (row.isEmpty()) {
            // Đơn không có hay của trung tâm khác: không có trang nào để về, và không nói gì thêm.
            return ResponseEntity.notFound().build();
        }
        if (paypalOrderId != null && paypalOrderId.equals(row.get().providerRef())) {
            try {
                Optional<GatewayAccountService.Credentials> credentials = accounts.credentials(centerId, GatewayAccountService.PAYPAL);
                if (credentials.isPresent()) {
                    PaypalGateway gateway = paypal.create(credentials.get().publicId(), credentials.get().secret());
                    PaymentGateway.Result result;
                    // Đơn có mã giảm giá phải giữ lại được lượt mã trước khi capture. Không được thì chỉ hỏi: PayPal đã thu rồi thì chốt, chưa thu thì đóng đơn.
                    TopupService.CaptureHold hold = settlement.holdForCapture(centerId, paymentId);
                    if (hold.step() == TopupService.CaptureStep.CAPTURE) {
                        result = gateway.capture(paypalOrderId);
                        if (result.kind() == PaymentGateway.Kind.DECLINED) {
                            hold.declined().run();
                        } else if (result.kind() == PaymentGateway.Kind.INCONCLUSIVE) {
                            // Capture không trả kết quả rõ (đã capture ở lần trước mà chốt lỗi nên PayPal báo "đã capture", hay lỗi mạng): hỏi lại trạng thái đơn PayPal.
                            result = gateway.query(paypalOrderId);
                        }
                    } else {
                        result = gateway.query(paypalOrderId);
                        if (hold.step() == TopupService.CaptureStep.NO_ROOM && PaypalGateway.uncharged(result)) {
                            settlement.closeRefused(centerId, paymentId);
                        }
                    }
                    // custom_id của đơn PayPal là mã đơn cổng của ta: phải khớp, nếu không thì đây không phải đơn PayPal của đơn này.
                    if (result.kind() != PaymentGateway.Kind.INVALID && CenterGatewayPayments.ref(paymentId).equals(result.orderRef())) {
                        settlement.settle(centerId, paymentId, GatewayAccountService.PAYPAL, result, "PAYPAL_RETURN");
                    }
                }
            } catch (RuntimeException e) {
                // Tiền đã capture mà chốt lỗi: rollback, đơn còn PENDING. Khách vẫn về trang đơn (không thấy 500 thô).
                log.warn("PayPal return cổng riêng không chốt được đơn {}: {}", paymentId, TopupReconciler.describe(e));
            }
        }
        return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(payments.returnPage(row.get()))).build();
    }

    /** Khách bấm Cancel trên PayPal: không capture, đơn còn PENDING. */
    @GetMapping("/centers/{centerId}/paypal/cancel/{paymentId}")
    ResponseEntity<Void> paypalCancel(@PathVariable UUID centerId, @PathVariable UUID paymentId) {
        return payments.find(centerId, paymentId, GatewayAccountService.PAYPAL)
                .map(row -> ResponseEntity.status(HttpStatus.FOUND).location(URI.create(payments.returnPage(row))).<Void>build())
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    // ── Stripe ────────────────────────────────────────────────────────────────

    /**
     * Webhook Stripe của trung tâm (địa chỉ chủ trung tâm đăng ký ở Stripe, kèm signing secret của endpoint đó). Chữ ký kiểm trên THÂN NGUYÊN BẢN bằng signing secret
     * của trung tâm trong đường dẫn, kèm dung sai thời gian ({@code payment.stripe_webhook_tolerance_seconds}). Sai chữ ký, cổng chưa kết nối, trung tâm không có: cùng
     * 400, thân rỗng. Đúng chữ ký thì chỉ xử lý sự kiện của Checkout Session thuộc một đơn cổng CỦA trung tâm này (mã trong {@code client_reference_id} và mã session
     * phải khớp đơn đã lưu); sự kiện khác trả 200 để Stripe không gửi lại. Chốt lỗi thì 500 để Stripe gửi lại.
     */
    @PostMapping(value = "/stripe/webhook/{centerId}", consumes = "*/*")
    ResponseEntity<Void> stripeWebhook(@PathVariable UUID centerId, @RequestBody byte[] body, @RequestHeader(name = "Stripe-Signature", required = false) String signature,
                                       HttpServletRequest request) {
        // Theo (trung tâm, IP): IPN VNPAY của mọi trung tâm đến từ vài IP cố định của VNPAY, không dùng chung một bộ đếm.
        limiter.check(RateLimiter.key("center-webhook:ip", clientIp.of(request) + "|" + centerId), settings.getInt("payment.center_webhooks_per_minute"), Duration.ofMinutes(1));
        if (body.length > MAX_WEBHOOK_BYTES) {
            return ResponseEntity.badRequest().build();
        }
        Optional<GatewayAccountService.Credentials> credentials = accounts.credentials(centerId, GatewayAccountService.STRIPE);
        Duration tolerance = Duration.ofSeconds(settings.getInt("payment.stripe_webhook_tolerance_seconds"));
        if (credentials.isEmpty() || !StripeSignature.verify(body, signature, credentials.get().webhookSecret(), tolerance, Instant.now())) {
            return ResponseEntity.badRequest().build();
        }
        JsonNode event;
        try {
            event = json.readTree(body);
        } catch (java.io.IOException e) {
            return ResponseEntity.badRequest().build();
        }
        String type = event.path("type").asText("");
        JsonNode session = event.path("data").path("object");
        Optional<UUID> paymentId = CenterGatewayPayments.parseRef(session.path("client_reference_id").asText(null));
        Optional<CenterGatewayPayments.Row> row = paymentId.flatMap(id -> payments.find(centerId, id, GatewayAccountService.STRIPE));
        // Session phải đúng là session ta đã tạo cho đơn này: một session khác của cùng tài khoản Stripe (gắn mã đơn nào đó) không chốt được đơn của ta.
        if (row.isEmpty() || row.get().providerRef() == null || !row.get().providerRef().equals(session.path("id").asText(null))) {
            return ResponseEntity.ok().build();
        }
        UUID id = row.get().id();
        try {
            switch (type) {
                case "checkout.session.completed", "checkout.session.async_payment_succeeded" -> {
                    // "completed" với phương thức trả chậm chưa có tiền (payment_status = unpaid): chờ async_payment_succeeded.
                    if ("paid".equals(session.path("payment_status").asText())) {
                        boolean usd = "usd".equalsIgnoreCase(session.path("currency").asText());
                        Long amount = usd && session.path("amount_total").canConvertToLong() ? session.path("amount_total").asLong() : null;
                        settlement.settle(centerId, id, GatewayAccountService.STRIPE,
                                new PaymentGateway.Result(PaymentGateway.Kind.SUCCESS, CenterGatewayPayments.ref(id), session.path("payment_intent").asText(session.path("id").asText()), amount, "paid"),
                                "STRIPE_WEBHOOK");
                    }
                }
                case "checkout.session.async_payment_failed" -> settlement.settle(centerId, id, GatewayAccountService.STRIPE,
                        new PaymentGateway.Result(PaymentGateway.Kind.FAILED, CenterGatewayPayments.ref(id), null, null, "async_failed"), "STRIPE_WEBHOOK");
                case "checkout.session.expired" -> settlement.expire(centerId, id, GatewayAccountService.STRIPE);
                default -> {
                    // Sự kiện khác (charge.*, payment_intent.*...): không liên quan, nhận để Stripe không gửi lại.
                }
            }
        } catch (RuntimeException e) {
            log.warn("Webhook Stripe cổng riêng không chốt được đơn {}: {}", id, TopupReconciler.describe(e));
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
        return ResponseEntity.ok().build();
    }

    // ── Trợ giúp ──────────────────────────────────────────────────────────────

    private static Map<String, String> vnpParams(HttpServletRequest request) {
        Map<String, String> params = new HashMap<>();
        for (Map.Entry<String, String[]> entry : request.getParameterMap().entrySet()) {
            String name = entry.getKey();
            String[] values = entry.getValue();
            if (name.startsWith("vnp_") && values.length > 0 && values[0] != null && params.size() < MAX_PARAMS) {
                params.put(name, values[0].length() > MAX_VALUE ? values[0].substring(0, MAX_VALUE) : values[0]);
            }
        }
        return params;
    }

    private static Map<String, String> reply(String code, String message) {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("RspCode", code);
        body.put("Message", message);
        return body;
    }
}
