package com.moovpark.moovapp.payment.internal;

import com.moovpark.moovapp.shared.web.OutboundHttp;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Dựng {@link PaypalGateway} với khoá PayPal của MỘT trung tâm (K10), dùng lại nguyên logic tạo đơn, capture và đối soát của cổng Moov: chỉ khác nơi lấy
 * client id và secret. Địa chỉ API (sandbox hay live) là cấu hình chung của nền tảng ({@code moovapp.paypal.base-url}). Mỗi lần dựng là một đối tượng mới
 * (token OAuth không dùng chung giữa các trung tâm). Webhook PayPal không dùng: trung tâm không phải khai webhook id, đơn được capture phía server.
 */
@Component
class CenterPaypalFactory {

    private final PaypalProperties platform;
    private final RestClient client = RestClient.builder().requestFactory(OutboundHttp.requestFactory()).build();

    CenterPaypalFactory(PaypalProperties platform) {
        this.platform = platform;
    }

    PaypalGateway create(String clientId, String clientSecret) {
        return new PaypalGateway(new PaypalProperties(clientId, clientSecret, "unused", platform.baseUrl()), client);
    }
}
