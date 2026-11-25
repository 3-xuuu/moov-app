package com.moovpark.moovapp.payment.internal;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Cấu hình PayPal Orders v2. Secret chỉ đọc từ biến môi trường, không lưu trong source hay database. */
@ConfigurationProperties(prefix = "moovapp.paypal")
public record PaypalProperties(
        String clientId,
        String clientSecret,
        String webhookId,
        @DefaultValue("https://api-m.sandbox.paypal.com") String baseUrl) {

    boolean configured() {
        return clientId != null && !clientId.isBlank()
                && clientSecret != null && !clientSecret.isBlank()
                && webhookId != null && !webhookId.isBlank();
    }
}
