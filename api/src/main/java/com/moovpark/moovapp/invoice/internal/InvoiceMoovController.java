package com.moovpark.moovapp.invoice.internal;

import com.moovpark.moovapp.invoice.InvoiceRequests;
import com.moovpark.moovapp.shared.security.CurrentStaff;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Yêu cầu hoá đơn mà Moov là người bán (nạp code, Kim cương). Quyền vào {@code /api/moov-admin/**} quy định một chỗ ({@code SecurityConfig}). */
@RestController
@RequestMapping("/api/moov-admin/invoices")
class InvoiceMoovController {

    /** @param detailsVersion bản thông tin người mua mà màn đang hiện ({@code InvoiceDetailView.detailsVersion}) */
    record InvoiceIssueRequest(@NotNull Integer detailsVersion, String invoiceNo, String invoiceUrl) {
    }

    record InvoiceRejectRequest(@NotNull Integer detailsVersion, String reason) {
    }

    private final InvoiceDesk desk;
    private final CurrentStaff currentStaff;

    InvoiceMoovController(InvoiceDesk desk, CurrentStaff currentStaff) {
        this.desk = desk;
        this.currentStaff = currentStaff;
    }

    @GetMapping
    PageResponse<InvoiceDesk.InvoiceView> list(@RequestParam(required = false) String status, @RequestParam(required = false) Integer page,
                                               @RequestParam(required = false) Integer size) {
        return desk.list(InvoiceRequests.SELLER_MOOV, null, status, Paging.of(page, size));
    }

    /** Kèm thông tin người mua đã điền. */
    @GetMapping("/{id}")
    InvoiceDesk.InvoiceDetailView get(@PathVariable UUID id) {
        return desk.get(InvoiceRequests.SELLER_MOOV, null, id);
    }

    @PostMapping("/{id}/issue")
    InvoiceDesk.InvoiceView issue(@PathVariable UUID id, @Valid @RequestBody InvoiceIssueRequest request) {
        return desk.issue(InvoiceRequests.SELLER_MOOV, null, currentStaff.requireId(), id, request.detailsVersion(), request.invoiceNo(), request.invoiceUrl());
    }

    @PostMapping("/{id}/reject")
    InvoiceDesk.InvoiceView reject(@PathVariable UUID id, @Valid @RequestBody InvoiceRejectRequest request) {
        return desk.reject(InvoiceRequests.SELLER_MOOV, null, currentStaff.requireId(), id, request.detailsVersion(), request.reason());
    }
}
