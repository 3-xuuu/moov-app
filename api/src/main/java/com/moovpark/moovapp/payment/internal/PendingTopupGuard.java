package com.moovpark.moovapp.payment.internal;

import com.moovpark.moovapp.center.BillingCountryGuard;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Đơn nạp đang chờ thì không đổi nước thanh toán: đơn cũ giữ cổng cũ, đơn mới sang cổng khác làm sai đối soát. Người gọi đã khoá dòng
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
        return Boolean.TRUE.equals(jdbc.sql("SELECT EXISTS (SELECT 1 FROM topup_orders WHERE center_id = :id AND status = 'PENDING')")
                .param("id", centerId).query(Boolean.class).single());
    }
}
