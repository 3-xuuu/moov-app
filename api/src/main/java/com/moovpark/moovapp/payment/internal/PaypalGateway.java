package com.moovpark.moovapp.payment.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.moovpark.moovapp.shared.web.OutboundHttp;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** PayPal Orders v2. Mọi dữ liệu thanh toán đều đọc lại từ phản hồi PayPal, không tin query của trình duyệt. */
@Component
class PaypalGateway {

    private static final Logger log = LoggerFactory.getLogger(PaypalGateway.class);

    record Checkout(String providerRef, String approvalUrl) {
    }

    private final PaypalProperties props;
    private final RestClient client;

    @Autowired
    PaypalGateway(PaypalProperties props) {
        this(props, RestClient.builder().requestFactory(OutboundHttp.requestFactory()).build());
    }

    PaypalGateway(PaypalProperties props, RestClient client) {
        this.props = props;
        this.client = client;
        if (!props.configured()) {
            log.warn("PayPal chưa cấu hình: nạp USD tắt.");
        }
    }

    boolean configured() {
        return props.configured();
    }

    Checkout create(PaymentGateway.Checkout checkout) {
        if (!configured() || !"USD".equals(checkout.currency())) {
            throw new IllegalStateException("PayPal chưa cấu hình hoặc tiền tệ không hợp lệ");
        }
        Map<String, Object> amount = Map.of("currency_code", "USD", "value", usd(checkout.amountMinor()));
        Map<String, Object> unit = new LinkedHashMap<>();
        unit.put("reference_id", checkout.orderRef());
        unit.put("custom_id", checkout.orderRef());
        unit.put("description", checkout.description());
        unit.put("amount", amount);
        Map<String, Object> body = Map.of(
                "intent", "CAPTURE",
                "purchase_units", List.of(unit),
                "application_context", Map.of("return_url", checkout.returnUrl(), "cancel_url", cancelUrl(checkout.returnUrl())));
        // PayPal-Request-Id = mã đơn của ta: bấm đúp hay gửi lại tạo cùng MỘT đơn PayPal, không để lại đơn mồ côi mang custom_id trùng.
        JsonNode response = client.post().uri(props.baseUrl() + "/v2/checkout/orders").header(HttpHeaders.AUTHORIZATION, bearer())
                .header("PayPal-Request-Id", checkout.orderRef())
                .contentType(MediaType.APPLICATION_JSON).body(body).retrieve().body(JsonNode.class);
        String id = text(response, "id");
        String approval = link(response, "approve");
        if (id == null || approval == null) {
            throw new IllegalStateException("PayPal không trả order hoặc approval link");
        }
        return new Checkout(id, approval);
    }

    PaymentGateway.Result capture(String paypalOrderId) {
        if (!configured() || !validOrderId(paypalOrderId)) {
            return PaymentGateway.Result.of(PaymentGateway.Kind.INVALID);
        }
        try {
            JsonNode response = client.post().uri(props.baseUrl() + "/v2/checkout/orders/{id}/capture", paypalOrderId).header(HttpHeaders.AUTHORIZATION, bearer())
                    .contentType(MediaType.APPLICATION_JSON).body(Map.of()).retrieve().body(JsonNode.class);
            return result(response, paypalOrderId);
        } catch (HttpClientErrorException.UnprocessableEntity e) {
            // Chỉ INSTRUMENT_DECLINED là chắc chắn chưa thu và còn trả lại được; 422 khác (ORDER_ALREADY_CAPTURED...) thì phải hỏi lại mới biết.
            if (instrumentDeclined(e)) {
                return new PaymentGateway.Result(PaymentGateway.Kind.DECLINED, null, null, null, INSTRUMENT_DECLINED);
            }
            log.warn("PayPal capture lỗi: {}", e.getClass().getSimpleName());
            return PaymentGateway.Result.of(PaymentGateway.Kind.INCONCLUSIVE);
        } catch (RuntimeException e) {
            log.warn("PayPal capture lỗi: {}", e.getClass().getSimpleName());
            return PaymentGateway.Result.of(PaymentGateway.Kind.INCONCLUSIVE);
        }
    }

    private static final String INSTRUMENT_DECLINED = "INSTRUMENT_DECLINED";

    /** Thân lỗi Orders v2: {@code {"name":"UNPROCESSABLE_ENTITY","details":[{"issue":"INSTRUMENT_DECLINED"}]}}. Không đọc được thì coi là chưa rõ. */
    private static boolean instrumentDeclined(HttpClientErrorException error) {
        try {
            JsonNode body = error.getResponseBodyAs(JsonNode.class);
            if (body != null) {
                for (JsonNode detail : body.path("details")) {
                    if (INSTRUMENT_DECLINED.equals(detail.path("issue").asText())) {
                        return true;
                    }
                }
            }
        } catch (RuntimeException e) {
            log.warn("PayPal capture: không đọc được thân lỗi ({})", e.getClass().getSimpleName());
        }
        return false;
    }

    PaymentGateway.Result query(String paypalOrderId) {
        if (!configured() || !validOrderId(paypalOrderId)) {
            return PaymentGateway.Result.of(PaymentGateway.Kind.INCONCLUSIVE);
        }
        try {
            JsonNode response = client.get().uri(props.baseUrl() + "/v2/checkout/orders/{id}", paypalOrderId).header(HttpHeaders.AUTHORIZATION, bearer())
                    .retrieve().body(JsonNode.class);
            return result(response, paypalOrderId);
        } catch (RuntimeException e) {
            log.warn("PayPal query lỗi: {}", e.getClass().getSimpleName());
            return PaymentGateway.Result.of(PaymentGateway.Kind.INCONCLUSIVE);
        }
    }

    /** PayPal trả lời rõ là chưa thu đồng nào của đơn (chưa capture, hay capture hỏng). Hỏi không ra hay tiền đang xử lý thì KHÔNG tính. */
    static boolean uncharged(PaymentGateway.Result state) {
        return state.kind() == PaymentGateway.Kind.CANCELLED || state.kind() == PaymentGateway.Kind.FAILED || state.kind() == PaymentGateway.Kind.DECLINED
                || (state.code() != null && UNCHARGED_STATES.contains(state.code()));
    }

    private static final java.util.Set<String> UNCHARGED_STATES = java.util.Set.of("CREATED", "SAVED", "APPROVED", "PAYER_ACTION_REQUIRED");

    boolean verifyWebhook(Map<String, String> headers, JsonNode event) {
        if (!configured() || event == null) {
            return false;
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("auth_algo", headers.get("paypal-auth-algo"));
        body.put("cert_url", headers.get("paypal-cert-url"));
        body.put("transmission_id", headers.get("paypal-transmission-id"));
        body.put("transmission_sig", headers.get("paypal-transmission-sig"));
        body.put("transmission_time", headers.get("paypal-transmission-time"));
        body.put("webhook_id", props.webhookId());
        body.put("webhook_event", event);
        if (body.values().stream().anyMatch(value -> value == null || (value instanceof String s && s.isBlank()))) {
            return false;
        }
        if (!paypalCertUrl(headers.get("paypal-cert-url"))) {
            // Chặn sớm giả mạo thô: không tốn lời gọi sang PayPal. PayPal vẫn là bên kiểm chữ ký thật.
            return false;
        }
        try {
            JsonNode response = client.post().uri(props.baseUrl() + "/v1/notifications/verify-webhook-signature").header(HttpHeaders.AUTHORIZATION, bearer())
                    .contentType(MediaType.APPLICATION_JSON).body(body).retrieve().body(JsonNode.class);
            return "SUCCESS".equals(text(response, "verification_status"));
        } catch (RuntimeException e) {
            log.warn("PayPal webhook verify lỗi: {}", e.getClass().getSimpleName());
            return false;
        }
    }

    private static boolean paypalCertUrl(String url) {
        try {
            java.net.URI uri = java.net.URI.create(url);
            String host = uri.getHost();
            return "https".equals(uri.getScheme()) && host != null && (host.equals("paypal.com") || host.endsWith(".paypal.com"));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /** Khách bấm Cancel trên PayPal: về trang kết quả, KHÔNG capture (đơn chưa được duyệt). Dựng từ return URL cho khỏi đổi Checkout. */
    static String cancelUrl(String returnUrl) {
        return returnUrl.replace("/paypal/return/", "/paypal/cancel/");
    }

    private volatile String cachedToken;
    private volatile Instant tokenExpiresAt = Instant.EPOCH;

    /** Token OAuth dùng lại tới sát hạn (trừ 60 giây): mỗi lời gọi trước đây tốn thêm một vòng mạng, nhân đôi độ trễ webhook và đối soát. */
    private String bearer() {
        String token = cachedToken;
        if (token != null && Instant.now().isBefore(tokenExpiresAt)) {
            return "Bearer " + token;
        }
        synchronized (this) {
            if (cachedToken != null && Instant.now().isBefore(tokenExpiresAt)) {
                return "Bearer " + cachedToken;
            }
            JsonNode response = client.post().uri(props.baseUrl() + "/v1/oauth2/token")
                    .headers(headers -> headers.setBasicAuth(props.clientId(), props.clientSecret()))
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED).body(grant()).retrieve().body(JsonNode.class);
            String fresh = text(response, "access_token");
            if (fresh == null) {
                throw new IllegalStateException("PayPal không trả access token");
            }
            long expiresIn = response.path("expires_in").asLong(0);
            cachedToken = fresh;
            tokenExpiresAt = Instant.now().plusSeconds(Math.max(0, expiresIn - 60));
            return "Bearer " + fresh;
        }
    }

    private MultiValueMap<String, String> grant() {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "client_credentials");
        return form;
    }

    private PaymentGateway.Result result(JsonNode response, String paypalOrderId) {
        String ref = response == null ? null : response.path("purchase_units").path(0).path("custom_id").asText(null);
        if (ref == null) {
            return PaymentGateway.Result.of(PaymentGateway.Kind.INVALID);
        }
        JsonNode capture = response.path("purchase_units").path(0).path("payments").path("captures").path(0);
        String status = capture.path("status").asText(response.path("status").asText(""));
        Long amount = cents(capture.path("amount"));
        String transaction = capture.path("id").asText(paypalOrderId);
        PaymentGateway.Kind kind = switch (status) {
            case "COMPLETED" -> PaymentGateway.Kind.SUCCESS;
            case "VOIDED", "CANCELLED" -> PaymentGateway.Kind.CANCELLED;
            case "DECLINED", "FAILED" -> PaymentGateway.Kind.FAILED;
            default -> PaymentGateway.Kind.INCONCLUSIVE;
        };
        return new PaymentGateway.Result(kind, ref, transaction, amount, status);
    }

    private static Long cents(JsonNode amount) {
        if (amount == null || !"USD".equals(amount.path("currency_code").asText())) {
            return null;
        }
        try {
            // PayPal sends the value as a STRING ("50.00"); JsonNode.decimalValue() returns 0 for a text node, which made every successful
            // payment look like an amount mismatch (FAILED) and never credited it.
            return new BigDecimal(amount.path("value").asText()).movePointRight(2).longValueExact();
        } catch (ArithmeticException | NumberFormatException e) {
            return null;
        }
    }

    private static String usd(long cents) {
        return BigDecimal.valueOf(cents, 2).toPlainString();
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }

    private static String link(JsonNode node, String rel) {
        if (node != null) {
            for (JsonNode link : node.path("links")) {
                if (rel.equals(link.path("rel").asText())) {
                    return link.path("href").asText(null);
                }
            }
        }
        return null;
    }

    private static boolean validOrderId(String value) {
        return value != null && value.matches("[A-Za-z0-9-]{8,100}");
    }
}
