package com.moovpark.moovapp.invoice.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.invoice.InvoiceRequests;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import com.moovpark.moovapp.staff.CenterRole;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Yêu cầu hoá đơn của đơn mua khoá, phía trung tâm. Chỉ OWNER: có thông tin người mua và là tiền của trung tâm. Trung tâm lấy từ host. */
@RestController
@RequestMapping("/api/admin/shop/invoices")
class InvoiceCenterController {

    /** @param enabled có nhận yêu cầu xuất hoá đơn cho đơn mua khoá không; yêu cầu đã có vẫn xử lý được khi tắt */
    record InvoiceSettings(@NotNull Boolean enabled) {
    }

    private final CenterAccess access;
    private final InvoiceDesk desk;

    InvoiceCenterController(CenterAccess access, InvoiceDesk desk) {
        this.access = access;
        this.desk = desk;
    }

    @GetMapping
    PageResponse<InvoiceDesk.InvoiceView> list(@RequestParam(required = false) String status, @RequestParam(required = false) Integer page,
                                               @RequestParam(required = false) Integer size) {
        return desk.list(InvoiceRequests.SELLER_CENTER, owner().centerId(), status, Paging.of(page, size));
    }

    /** Kèm thông tin người mua đã điền. */
    @GetMapping("/{id}")
    InvoiceDesk.InvoiceDetailView get(@PathVariable UUID id) {
        return desk.get(InvoiceRequests.SELLER_CENTER, owner().centerId(), id);
    }

    @PostMapping("/{id}/issue")
    InvoiceDesk.InvoiceView issue(@PathVariable UUID id, @Valid @RequestBody InvoiceMoovController.InvoiceIssueRequest request) {
        CenterAccess.Context context = owner();
        return desk.issue(InvoiceRequests.SELLER_CENTER, context.centerId(), context.staffId(), id, request.detailsVersion(), request.invoiceNo(), request.invoiceUrl());
    }

    @PostMapping("/{id}/reject")
    InvoiceDesk.InvoiceView reject(@PathVariable UUID id, @Valid @RequestBody InvoiceMoovController.InvoiceRejectRequest request) {
        CenterAccess.Context context = owner();
        return desk.reject(InvoiceRequests.SELLER_CENTER, context.centerId(), context.staffId(), id, request.detailsVersion(), request.reason());
    }

    @GetMapping("/settings")
    InvoiceSettings settings() {
        return new InvoiceSettings(desk.centerEnabled(owner().centerId()));
    }

    @PutMapping("/settings")
    InvoiceSettings update(@Valid @RequestBody InvoiceSettings request) {
        CenterAccess.Context context = owner();
        return new InvoiceSettings(desk.setCenterEnabled(context.centerId(), context.staffId(), request.enabled()));
    }

    private CenterAccess.Context owner() {
        return access.require(CenterRole.OWNER);
    }
}
