package com.moovpark.moovapp.credit.internal;

import com.moovpark.moovapp.credit.CreditQuery;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.security.CurrentStaff;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import com.moovpark.moovapp.staff.StaffMembers;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Moov admin xem sổ và cộng trừ credit bằng tay. Quyền MOOV_ADMIN do SecurityConfig quy định. */
@RestController
@RequestMapping("/api/moov-admin/centers/{centerId}")
class CreditAdminController {

    private final LedgerService ledger;
    private final MinTopupService minTopup;
    private final CreditQuery credits;
    private final StaffMembers staff;
    private final CurrentStaff currentStaff;

    CreditAdminController(LedgerService ledger, MinTopupService minTopup, CreditQuery credits, StaffMembers staff,
                          CurrentStaff currentStaff) {
        this.ledger = ledger;
        this.minTopup = minTopup;
        this.credits = credits;
        this.staff = staff;
        this.currentStaff = currentStaff;
    }

    /**
     * @param delta     dương = cộng, âm = trừ
     * @param note      lý do, bắt buộc (plan mục 4.10); vào sổ và nhật ký thao tác
     * @param requestId do giao diện sinh mới cho mỗi lần mở form; gửi lại cùng giá trị thì chỉ tính một lần
     */
    record AdjustRequest(
            @Min(-1_000_000) @Max(1_000_000) int delta,
            @NotBlank @Size(min = 3, max = 500) String note,
            @NotNull UUID requestId) {

        AdjustRequest {
            note = note == null ? null : note.trim();
        }
    }

    /** @param actorName tên nhân sự đã thao tác (nhân sự Moov hay của trung tâm); null nếu không có người (nạp VNPAY) */
    record EntryView(long id, String type, int delta, int balanceAfter, String note, UUID actorStaffId, String actorName,
                     java.time.Instant createdAt) {
        static EntryView of(LedgerService.Entry e, Map<UUID, String> names) {
            return new EntryView(e.id(), e.type(), e.delta(), e.balanceAfter(), e.note(), e.actorStaffId(),
                    e.actorStaffId() == null ? null : names.get(e.actorStaffId()), e.createdAt());
        }
    }

    record LedgerPage(int balance, PageResponse<EntryView> entries) {
    }

    /**
     * Ví của trung tâm như chủ trung tâm thấy (A5, khối mức nạp tối thiểu ở chi tiết trung tâm): số dư, cờ khoá tạo mã,
     * tình trạng mức nạp tối thiểu.
     */
    @GetMapping("/wallet")
    CreditQuery.Wallet wallet(@PathVariable UUID centerId) {
        return credits.wallet(centerId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không tìm thấy trung tâm."));
    }

    /** @param reason lý do miễn/bỏ miễn, bắt buộc và vào nhật ký thao tác */
    record MinTopupExemptRequest(boolean exempt, @NotBlank @Size(min = 3, max = 500) String reason) {

        MinTopupExemptRequest {
            reason = reason == null ? null : reason.trim();
        }
    }

    /** Miễn mức nạp tối thiểu cho trung tâm pilot. Miễn thì gỡ khoá tạo mã do job đặt ngay. */
    @PatchMapping("/min-topup-exempt")
    MinTopupService.ExemptResult setMinTopupExempt(@PathVariable UUID centerId,
                                                   @Valid @RequestBody MinTopupExemptRequest request) {
        return minTopup.setExempt(centerId, request.exempt(), request.reason(), currentStaff.requireId());
    }

    /** 201 nếu vừa ghi; 200 nếu là lần gửi lặp của một yêu cầu đã xử lý (kết quả cũ, số dư không đổi lần nữa). */
    @PostMapping("/credit-adjustments")
    ResponseEntity<EntryView> adjust(@PathVariable UUID centerId, @Valid @RequestBody AdjustRequest request) {
        LedgerService.Posted posted = ledger.adjustManually(centerId, request.delta(), request.note(), request.requestId(), currentStaff.requireId());
        Map<UUID, String> names = posted.entry().actorStaffId() == null ? Map.of()
                : staff.namesForMoovAdmin(List.of(posted.entry().actorStaffId()));
        return ResponseEntity.status(posted.created() ? HttpStatus.CREATED : HttpStatus.OK).body(EntryView.of(posted.entry(), names));
    }

    @GetMapping("/credit-ledger")
    LedgerPage history(@PathVariable UUID centerId, @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        int balance = ledger.balanceOf(centerId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không tìm thấy trung tâm."));
        Paging paging = Paging.of(page, size);
        var entries = ledger.history(centerId, paging.size(), paging.offset());
        // Moov admin thấy cả tên nhân sự Moov (trung tâm thì không, xem WalletService). Một câu SELECT cho cả trang.
        Map<UUID, String> names = staff.namesForMoovAdmin(
                entries.stream().map(LedgerService.Entry::actorStaffId).filter(Objects::nonNull).distinct().toList());
        var items = entries.stream().map(e -> EntryView.of(e, names)).toList();
        return new LedgerPage(balance, new PageResponse<>(items, paging.page(), paging.size(), ledger.count(centerId)));
    }
}
