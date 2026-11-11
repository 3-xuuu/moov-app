package com.moovpark.moovapp.payment.internal;

import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.shared.security.CurrentStaff;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Khu Moov admin cho nạp tiền. Quyền vào {@code /api/moov-admin/**} quy định MỘT chỗ ({@code SecurityConfig}); controller
 * không tự kiểm tra lại.
 */
@RestController
@RequestMapping("/api/moov-admin/topups")
class MoovTopupController {

    private final TopupReconciler reconciler;
    private final TopupService topups;
    private final CurrentStaff currentStaff;
    private final AuditLog audit;
    private final TransactionTemplate tx;

    MoovTopupController(TopupReconciler reconciler, TopupService topups, CurrentStaff currentStaff, AuditLog audit, TransactionTemplate tx) {
        this.reconciler = reconciler;
        this.topups = topups;
        this.currentStaff = currentStaff;
        this.audit = audit;
        this.tx = tx;
    }

    record ReconcileResponse(TopupService.OrderView order, String outcome) {
    }

    /**
     * Hỏi VNPAY kết cục của một đơn và chốt (khi nghi IPN bị lỡ). Cùng đường với IPN và job nên cộng credit tối đa một lần.
     * Thao tác chạm tới tiền nên ghi nhật ký.
     */
    @PostMapping("/{orderId}/reconcile")
    ReconcileResponse reconcile(@PathVariable UUID orderId) {
        UUID staffId = currentStaff.requireId();
        TopupService.Outcome outcome = reconciler.reconcileOne(orderId);
        tx.executeWithoutResult(status -> {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("outcome", outcome.name());
            audit.record(AuditLog.ACTOR_STAFF, staffId, null, "payment.reconcile", "topup_order", orderId.toString(), payload);
        });
        return new ReconcileResponse(topups.find(orderId).orElseThrow(), outcome.name());
    }
}
