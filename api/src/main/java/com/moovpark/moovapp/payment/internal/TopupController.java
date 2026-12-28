package com.moovpark.moovapp.payment.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.invoice.InvoiceDetails;
import com.moovpark.moovapp.invoice.InvoiceRequests;
import com.moovpark.moovapp.promo.PromoCodes;
import com.moovpark.moovapp.shared.web.ClientIp;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import com.moovpark.moovapp.staff.CenterRole;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Nạp credit trong trang quản trị trung tâm (B8). Trung tâm lấy từ host ({@link CenterAccess}); chỉ OWNER, vì đây là tiền
 * của trung tâm.
 */
@RestController
@RequestMapping("/api/admin/topups")
class TopupController {

    private final CenterAccess access;
    private final TopupService topups;
    private final ClientIp clientIp;
    private final PromoCodes promos;
    private final InvoiceRequests invoices;

    TopupController(CenterAccess access, TopupService topups, ClientIp clientIp, PromoCodes promos, InvoiceRequests invoices) {
        this.promos = promos;
        this.invoices = invoices;
        this.access = access;
        this.topups = topups;
        this.clientIp = clientIp;
    }

    /** @param requestId do giao diện sinh mỗi lần mở form nạp; gửi lại cùng giá trị thì chỉ có một đơn */
    record CreateRequest(@Min(1) int credits, @NotNull UUID requestId, @Size(max = 40) String promoCode, InvoiceDetails invoice) {
    }

    record PromoTopupQuoteRequest(@Min(1) int credits, @NotBlank @Size(max = 40) String code) {
    }

    /** Các mức nạp, giá quy đổi và cổng thanh toán đã bật chưa (cho form nạp). */
    @GetMapping("/options")
    TopupService.Options options() {
        return topups.options(access.require(CenterRole.OWNER));
    }

    /** 201 nếu vừa tạo, 200 nếu là lần gửi lặp cùng requestId. {@code paymentUrl} là link để chuyển khách sang VNPAY. */
    @PostMapping
    ResponseEntity<TopupService.Created> create(@Valid @RequestBody CreateRequest request, HttpServletRequest http) {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        // Đếm lượt thử mã trước transaction tạo đơn: mã sai làm đơn rollback vẫn bị đếm.
        if (PromoCodes.normalize(request.promoCode()) != null) {
            promos.checkLimit("center", context.centerId().toString());
        }
        TopupService.Created created = topups.create(context, request.credits(), request.promoCode(), request.requestId(), request.invoice(), clientIp.exact(http));
        String paymentUrl = topups.paymentUrl(context, created.order().id(), clientIp.exact(http));
        return ResponseEntity.status(created.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(new TopupService.Created(created.order(), paymentUrl, created.created()));
    }

    /** Giá sau khi áp mã của Moov, để form nạp hiện trước khi tạo đơn. */
    @PostMapping("/promo-quote")
    PromoCodes.PromoQuote promoQuote(@Valid @RequestBody PromoTopupQuoteRequest request) {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        promos.checkLimit("center", context.centerId().toString());
        return topups.promoQuote(context, request.credits(), request.code());
    }

    /** Xin (hay sửa) hoá đơn do Moov xuất cho một đơn nạp của trung tâm. */
    @PutMapping("/{orderId}/invoice")
    InvoiceRequests.InvoiceSummary saveInvoice(@PathVariable UUID orderId, @RequestBody InvoiceDetails request) {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        // Đơn của người khác là 404 trước khi tính hạn mức: không đốt được hạn mức của đơn không phải của mình.
        topups.get(context.centerId(), orderId);
        invoices.checkSaveLimit(orderId);
        return topups.saveInvoice(context, orderId, request);
    }

    @GetMapping
    PageResponse<TopupService.OrderView> list(@RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        return topups.list(context.centerId(), Paging.of(page, size));
    }

    /** Trạng thái một đơn (trang kết quả hỏi lại tới khi hết PENDING). Nguồn sự thật là IPN, không phải tham số trên link quay về. */
    @GetMapping("/{orderId}")
    TopupService.OrderView get(@PathVariable UUID orderId) {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        return topups.get(context.centerId(), orderId);
    }
}
