package com.moovpark.moovapp.center;

import java.util.UUID;

/**
 * Cổng cho module khác chặn việc đổi nước thanh toán của trung tâm. {@code payment} cài nó: {@code center} không được đọc bảng của
 * {@code payment} (AGENTS.md, mục Module), và gọi thẳng sang {@code payment} thì thành vòng phụ thuộc.
 */
public interface BillingCountryGuard {

    /** @return true nếu trung tâm còn khoản thanh toán chờ kết quả: nước thanh toán (và cổng) chưa được đổi. */
    boolean hasPendingPayments(UUID centerId);
}
