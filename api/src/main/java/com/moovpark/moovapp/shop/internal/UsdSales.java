package com.moovpark.moovapp.shop.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.payment.CenterGateways;
import com.moovpark.moovapp.payment.CoursePayments;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * Trung tâm nào thu được USD (cùng luật chọn cổng với {@code OrderService.paymentMethods}): trung tâm bán lẻ của Moov khi PayPal của Moov đã cấu hình, trung tâm
 * khác khi đã kết nối PayPal hay Stripe. Trang công khai chỉ được đưa giá USD của các trung tâm này: không thì khách nước ngoài thấy giá USD ở thẻ khoá rồi sang
 * trang mua chỉ trả được VND.
 */
@Component
class UsdSales {

    private final CenterLookup centers;
    private final CoursePayments payments;
    private final CenterGateways gateways;

    UsdSales(CenterLookup centers, CoursePayments payments, CenterGateways gateways) {
        this.centers = centers;
        this.payments = payments;
        this.gateways = gateways;
    }

    boolean accepts(UUID centerId) {
        return centers.shopCreditExempt(centerId) ? payments.available("PAYPAL") : !gateways.acceptingUsd(List.of(centerId)).isEmpty();
    }

    /** Như {@link #accepts} cho cả danh bạ, một câu SELECT. */
    Set<UUID> accepting(Collection<CenterLookup.ListedCenter> listed) {
        boolean moov = payments.available("PAYPAL");
        Set<UUID> own = gateways.acceptingUsd(listed.stream().map(CenterLookup.ListedCenter::id).toList());
        return listed.stream().filter(c -> c.shopCreditExempt() ? moov : own.contains(c.id())).map(CenterLookup.ListedCenter::id).collect(Collectors.toSet());
    }
}
