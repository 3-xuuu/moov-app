package com.moovpark.moovapp.payment.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.moovpark.moovapp.shared.web.OutboundHttp;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import java.time.Instant;

/**
 * Stripe của TRUNG TÂM (K10): tạo Checkout Session bằng restricted key của trung tâm, qua HTTPS có timeout ({@link OutboundHttp}). Chỉ MỘT lời gọi:
 * {@code POST /v1/checkout/sessions} (restricted key chỉ cần quyền "Checkout Sessions: Write"). Việc xác nhận đã trả đi bằng webhook có chữ ký
 * ({@link StripeSignature}), không đọc kết quả từ trình duyệt. Khoá do người gọi truyền vào mỗi lần, không giữ trong đối tượng này.
 */
@Component
class StripeGateway {

    /** @param id mã session ({@code cs_...}), @param url trang thanh toán của Stripe để khách sang trả */
    record Session(String id, String url) {
    }

    private final RestClient client;
    private final String apiUrl;

    @Autowired
    StripeGateway(@Value("${moovapp.stripe.api-url:https://api.stripe.com}") String apiUrl) {
        this(apiUrl, RestClient.builder().requestFactory(OutboundHttp.requestFactory()).build());
    }

    StripeGateway(String apiUrl, RestClient client) {
        this.apiUrl = apiUrl;
        this.client = client;
    }

    /**
     * @param reference   mã đơn cổng của ta, gửi làm {@code client_reference_id} và khoá chống lặp ({@code Idempotency-Key}): gửi lại tạo cùng MỘT session
     * @param expiresAt   Stripe đòi hạn từ 30 phút đến 24 giờ; sau hạn session không trả được nữa
     */
    Session createCheckoutSession(String restrictedKey, String reference, long amountUsdCents, String productName, String successUrl, String cancelUrl, Instant expiresAt) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("mode", "payment");
        form.add("client_reference_id", reference);
        form.add("success_url", successUrl);
        form.add("cancel_url", cancelUrl);
        form.add("expires_at", String.valueOf(expiresAt.getEpochSecond()));
        form.add("line_items[0][quantity]", "1");
        form.add("line_items[0][price_data][currency]", "usd");
        form.add("line_items[0][price_data][unit_amount]", String.valueOf(amountUsdCents));
        form.add("line_items[0][price_data][product_data][name]", productName);
        form.add("metadata[payment_id]", reference);
        JsonNode response = client.post().uri(apiUrl + "/v1/checkout/sessions")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + restrictedKey)
                .header("Idempotency-Key", "moov-center-gateway-" + reference)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form).retrieve().body(JsonNode.class);
        String id = text(response, "id");
        String url = text(response, "url");
        if (id == null || url == null) {
            throw new IllegalStateException("Stripe không trả session hay link thanh toán");
        }
        return new Session(id, url);
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }
}
