package com.moovpark.moovapp.payment.internal;

import com.moovpark.moovapp.shared.error.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * Đối soát chủ động với VNPAY khi IPN không tới (máy chủ ta tắt đúng lúc, IP bị chặn nhầm...): hỏi {@code querydr} kết cục
 * thật của đơn rồi chốt bằng ĐÚNG đường {@link TopupService#settle} như IPN, nên cộng credit một lần dù IPN và đối soát
 * chạy chồng. Lời gọi mạng nằm NGOÀI transaction; mỗi bước chốt là một transaction riêng.
 */
@Component
class TopupReconciler {

    private static final Logger log = LoggerFactory.getLogger(TopupReconciler.class);

    /** Số đơn hỏi mỗi lượt: mỗi lời gọi tới 10 giây khi VNPAY chậm, và lịch chỉ một luồng. */
    static final int BATCH = 20;

    private final TopupService topups;

    TopupReconciler(TopupService topups) {
        this.topups = topups;
    }

    /** @return số đơn vừa được cộng credit trong lượt này */
    int runOnce() {
        int confirmed = 0;
        for (TopupService.Pending pending : topups.claimForReconcile(BATCH)) {
            try {
                if (reconcile(pending) == TopupService.Outcome.CONFIRMED) {
                    confirmed++;
                }
            } catch (RuntimeException e) {
                // Một đơn không chốt được (đơn mua khoá mà trung tâm bị khoá tạo mã, thiếu credit, đã đóng; hay cổng lỗi) không được chặn các đơn
                // còn lại của lượt: các đơn sau nó đã bị đóng dấu last_checked_at, nếu ném ra thì chúng không được hỏi nữa tới 10 phút sau,
                // và đơn hỏng cứ đứng đầu lượt mãi (xếp theo created_at). Đơn này còn PENDING, lượt sau hỏi lại.
                log.warn("Đối soát không chốt được đơn {}: {}", pending.id(), describe(e));
            }
        }
        return confirmed;
    }

    /** Đối soát tay một đơn (Moov admin): cùng đường với job. 404 nếu không có đơn. */
    TopupService.Outcome reconcileOne(UUID orderId) {
        PaymentGateway.Result result = topups.reconcile(orderId);
        // Ref của ĐƠN, không phải của kết quả cổng: NOT_FOUND và INCONCLUSIVE không mang orderRef, nên settle sẽ không tìm ra đơn để đóng.
        return topups.settle(orderId.toString(), result, "RECONCILE");
    }

    /** Tên lỗi, kèm mã của {@link ApiException} (CODE_ISSUING_BLOCKED, CREDIT_INSUFFICIENT...) để người vận hành biết vì sao đơn đã thu tiền còn kẹt. */
    static String describe(RuntimeException e) {
        return e instanceof ApiException api ? api.code() : e.getClass().getSimpleName();
    }

    private TopupService.Outcome reconcile(TopupService.Pending pending) {
        // Cổng chưa cấu hình (thiếu hoặc đang xoay key): KHÔNG hỏi và KHÔNG chốt. VnPayGateway.query trả "chưa rõ" khi chưa cấu hình, và
        // nhánh mặc định của settle đóng đơn PENDING quá 2 ngày thành EXPIRED, nên khách đã trả tiền sẽ mất credit. Đơn chờ tới khi cổng chạy lại.
        if (!topups.providerConfigured(pending.provider())) {
            log.warn("Bỏ qua đối soát đơn {}: cổng {} chưa cấu hình", pending.id(), pending.provider());
            return TopupService.Outcome.UNCHANGED;
        }
        PaymentGateway.Result result = topups.reconcile(pending);
        TopupService.Outcome outcome = topups.settle(pending.id().toString(), result, "RECONCILE");
        if (outcome == TopupService.Outcome.CONFIRMED) {
            log.info("Đối soát chốt đơn {}", pending.id());
        }
        return outcome;
    }
}
