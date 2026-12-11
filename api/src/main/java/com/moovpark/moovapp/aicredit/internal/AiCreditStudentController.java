package com.moovpark.moovapp.aicredit.internal;

import com.moovpark.moovapp.aicredit.AiWallets;
import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.tenant.CurrentTenant;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import com.moovpark.moovapp.student.CurrentStudent;
import com.moovpark.moovapp.student.ParentMode;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Ví AI Credit của học sinh (plan GĐ2 B17). Học sinh từ phiên đăng nhập, trung tâm từ host; không có id học sinh hay trung tâm nào trong URL hay body. Số
 * dư (thanh trên, V2-09) chỉ cần đăng nhập, KHÔNG qua cổng "máy đang học" (xem số dư chưa phải là đang học); nhật ký (V4-04) cần mở khoá chế độ phụ huynh.
 */
@RestController
@RequestMapping("/api/student")
class AiCreditStudentController {

    /**
     * @param balance số dư MỘT ví chung mọi trung tâm (V114)
     * @param packs các gói đang bán, giá hiện hành (đơn nạp chụp lại lúc tạo)
     * @param currency tiền tệ trung tâm này trả: VND (VNPAY, trung tâm ở Việt Nam) hay USD (PayPal); gói không có {@code usdCents} thì không bán được khi USD
     */
    record AiCreditView(int balance, String currency, List<AiWallets.Pack> packs) {
    }

    private final AiWalletService wallets;
    private final CurrentStudent student;
    private final CurrentTenant tenant;
    private final CenterLookup centers;
    private final ParentMode parentMode;

    AiCreditStudentController(AiWalletService wallets, CurrentStudent student, CurrentTenant tenant, CenterLookup centers, ParentMode parentMode) {
        this.wallets = wallets;
        this.student = student;
        this.tenant = tenant;
        this.centers = centers;
        this.parentMode = parentMode;
    }

    @GetMapping("/ai-credit")
    AiCreditView aiCredit() {
        UUID center = centerId();
        String currency = "VN".equals(centers.billingCountry(center).orElse(null)) ? "VND" : "USD";
        return new AiCreditView(wallets.balance(student.requireId()), currency, wallets.packs());
    }

    /** Nhật ký nạp và dùng Kim cương của con ở MỌI trung tâm (mới nhất trước; mỗi dòng có tên trung tâm nơi phát sinh), sau khi phụ huynh mở khoá bằng PIN. */
    @GetMapping("/parent/ai-credit/ledger")
    PageResponse<AiWalletService.AiLedgerEntry> parentAiLedger(HttpServletRequest request, @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        UUID studentId = parentMode.requireUnlocked(request);
        return wallets.history(studentId, Paging.of(page, size));
    }

    private UUID centerId() {
        return centers.findBySlug(tenant.requireCenterSlug())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm."))
                .id();
    }
}
