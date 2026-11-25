package com.moovpark.moovapp.payment.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.shared.web.ClientIp;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import com.moovpark.moovapp.staff.CenterRole;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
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

    TopupController(CenterAccess access, TopupService topups, ClientIp clientIp) {
        this.access = access;
        this.topups = topups;
        this.clientIp = clientIp;
    }

    /** @param requestId do giao diện sinh mỗi lần mở form nạp; gửi lại cùng giá trị thì chỉ có một đơn */
    record CreateRequest(@Min(1) int credits, @NotNull UUID requestId) {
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
        TopupService.Created created = topups.create(context, request.credits(), request.requestId(), clientIp.exact(http));
        String paymentUrl = topups.paymentUrl(context, created.order().id(), clientIp.exact(http));
        return ResponseEntity.status(created.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(new TopupService.Created(created.order(), paymentUrl, created.created()));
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
