package com.moovpark.moovapp.payment.internal;

import com.moovpark.moovapp.center.BillingCountryGuard;
import com.moovpark.moovapp.platform.PlatformSettings;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Đơn nạp credit của trung tâm (CENTER_CREDIT; đơn nạp Kim cương của phụ huynh không tính: mỗi đơn chụp cổng của nó lúc tạo nên đổi nước sau đó không làm sai đối soát, và link trả tiền giữ cả giá VND lẫn USD) còn trả được thì không đổi nước thanh toán: đơn cũ giữ cổng cũ, đơn mới sang cổng khác làm sai đối soát. "Còn trả được" gồm cả
 * FAILED và CANCELLED (khách còn trả lại trên cùng link tới hết hạn, IPN thành công vẫn được nhận) và `topup.country_lock_grace_minutes` phút (mặc định 60) sau hạn thanh toán; đơn quá
 * mốc đó không chặn nữa, kể cả đơn PENDING kẹt vì cổng chưa cấu hình (đối soát bỏ qua nó). Người gọi đã khoá dòng
 * {@code centers}, và {@code TopupService.create} cũng khoá dòng đó trước khi chèn, nên không có đơn chèn lọt giữa lúc đếm và đổi.
 */
@Component
class PendingTopupGuard implements BillingCountryGuard {

    private final JdbcClient jdbc;
    private final PlatformSettings settings;

    PendingTopupGuard(JdbcClient jdbc, PlatformSettings settings) {
        this.jdbc = jdbc;
        this.settings = settings;
    }

    @Override
    public boolean hasPendingPayments(UUID centerId) {
        return Boolean.TRUE.equals(jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM topup_orders
                                        WHERE center_id = :id AND kind = 'CENTER_CREDIT' AND status IN ('PENDING', 'FAILED', 'CANCELLED')
                                          AND expires_at > now() - make_interval(mins => :grace))""")
                .param("id", centerId).param("grace", settings.getInt("topup.country_lock_grace_minutes")).query(Boolean.class).single());
    }
}
