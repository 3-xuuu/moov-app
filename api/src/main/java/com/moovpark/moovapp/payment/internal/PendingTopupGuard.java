package com.moovpark.moovapp.payment.internal;

import com.moovpark.moovapp.center.BillingCountryGuard;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Đơn nạp còn trả được thì không đổi nước thanh toán: đơn cũ giữ cổng cũ, đơn mới sang cổng khác làm sai đối soát. "Còn trả được" gồm cả
 * FAILED và CANCELLED (khách còn trả lại trên cùng link tới hết hạn, IPN thành công vẫn được nhận) và một giờ sau hạn thanh toán; đơn quá
 * mốc đó không chặn nữa, kể cả đơn PENDING kẹt vì cổng chưa cấu hình (đối soát bỏ qua nó). Người gọi đã khoá dòng
 * {@code centers}, và {@code TopupService.create} cũng khoá dòng đó trước khi chèn, nên không có đơn chèn lọt giữa lúc đếm và đổi.
 */
@Component
class PendingTopupGuard implements BillingCountryGuard {

    private final JdbcClient jdbc;

    PendingTopupGuard(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean hasPendingPayments(UUID centerId) {
        return Boolean.TRUE.equals(jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM topup_orders
                                        WHERE center_id = :id AND status IN ('PENDING', 'FAILED', 'CANCELLED')
                                          AND expires_at > now() - interval '1 hour')""")
                .param("id", centerId).query(Boolean.class).single());
    }
}
