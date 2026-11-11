package com.moovpark.moovapp.credit.internal;

import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.security.CurrentStaff;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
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

import java.util.UUID;

/** Moov admin xem sổ và cộng trừ credit bằng tay. Quyền MOOV_ADMIN do SecurityConfig quy định. */
@RestController
@RequestMapping("/api/moov-admin/centers/{centerId}")
class CreditAdminController {

    private final LedgerService ledger;
    private final MinTopupService minTopup;
    private final CurrentStaff currentStaff;

    CreditAdminController(LedgerService ledger, MinTopupService minTopup, CurrentStaff currentStaff) {
        this.ledger = ledger;
        this.minTopup = minTopup;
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

    record EntryView(long id, String type, int delta, int balanceAfter, String note, UUID actorStaffId, java.time.Instant createdAt) {
        static EntryView of(LedgerService.Entry e) {
            return new EntryView(e.id(), e.type(), e.delta(), e.balanceAfter(), e.note(), e.actorStaffId(), e.createdAt());
        }
    }

    record LedgerPage(int balance, PageResponse<EntryView> entries) {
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
        return ResponseEntity.status(posted.created() ? HttpStatus.CREATED : HttpStatus.OK).body(EntryView.of(posted.entry()));
    }

    @GetMapping("/credit-ledger")
    LedgerPage history(@PathVariable UUID centerId, @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        int balance = ledger.balanceOf(centerId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không tìm thấy trung tâm."));
        Paging paging = Paging.of(page, size);
        var items = ledger.history(centerId, paging.size(), paging.offset()).stream().map(EntryView::of).toList();
        return new LedgerPage(balance, new PageResponse<>(items, paging.page(), paging.size(), ledger.count(centerId)));
    }
}
