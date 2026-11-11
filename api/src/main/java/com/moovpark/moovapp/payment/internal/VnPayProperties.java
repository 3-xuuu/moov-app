package com.moovpark.moovapp.payment.internal;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.util.List;

/**
 * Cấu hình VNPAY (khoá {@code moovapp.vnpay}). Thiếu {@code tmnCode} hay {@code hashSecret} thì nạp tiền tắt (503
 * {@code PAYMENT_NOT_CONFIGURED}), api vẫn khởi động: merchant VNPAY chưa có thì các phần khác vẫn chạy.
 *
 * @param baseUrl         trang thanh toán (sandbox: https://sandbox.vnpayment.vn/paymentv2/vpcpay.html)
 * @param apiUrl          Merchant Web API cho đối soát querydr
 * @param ipnAllowedIps   IP máy chủ VNPAY được gọi IPN. Rỗng thì (khi {@code ipnIpEnforce}) mọi IPN bị chặn
 * @param ipnIpEnforce    false chỉ để rollout hay dev: IPN từ IP lạ vẫn được xử lý (chữ ký vẫn bắt buộc)
 */
@ConfigurationProperties(prefix = "moovapp.vnpay")
public record VnPayProperties(
        String tmnCode,
        String hashSecret,
        @DefaultValue("https://sandbox.vnpayment.vn/paymentv2/vpcpay.html") String baseUrl,
        @DefaultValue("https://sandbox.vnpayment.vn/merchant_webapi/api/transaction") String apiUrl,
        @DefaultValue List<String> ipnAllowedIps,
        @DefaultValue("true") boolean ipnIpEnforce) {

    boolean configured() {
        return tmnCode != null && !tmnCode.isBlank() && hashSecret != null && !hashSecret.isBlank();
    }
}
