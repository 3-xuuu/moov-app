package com.moovpark.moovapp.shop.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.shared.security.CurrentStaff;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import com.moovpark.moovapp.staff.CenterRole;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.UUID;

/** Đơn mua khoá, phía trung tâm. Chỉ OWNER: xác nhận đã nhận tiền là phát một mã (tốn credit của trung tâm). Trung tâm lấy từ host. */
@RestController
@RequestMapping("/api/admin/shop/orders")
class OrderAdminController {

    private final CenterAccess access;
    private final OrderService orders;
    private final CurrentStaff currentStaff;
    private final ShopRevenue revenue;

    OrderAdminController(CenterAccess access, OrderService orders, CurrentStaff currentStaff, ShopRevenue revenue) {
        this.access = access;
        this.orders = orders;
        this.currentStaff = currentStaff;
        this.revenue = revenue;
    }

    /** Tổng quan doanh thu: {@code from}, {@code to} dạng yyyy-MM-dd; bỏ {@code from} là tất cả; {@code group} bỏ trống thì tự chọn. */
    @GetMapping("/revenue/summary")
    ShopRevenue.ShopRevenueSummary revenue(@RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to,
                                           @RequestParam(required = false) ShopRevenue.Group group,
                                           @RequestParam(required = false) ShopRevenue.Compare compare) {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        return revenue.summary(context.centerId(), from, to, group, compare);
    }

    /** @param status PENDING, PAID, EXPIRED hoặc CANCELLED (trạng thái hiển thị); bỏ trống là tất cả; @param q mã đơn hay một phần của nó */
    @GetMapping
    PageResponse<OrderService.ShopOrderView> list(@RequestParam(required = false) String status, @RequestParam(required = false) String q,
                                              @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        return orders.list(context.centerId(), status, q, Paging.of(page, size));
    }

    @GetMapping("/{id}")
    OrderService.ShopOrderView get(@PathVariable UUID id) {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        return orders.get(context.centerId(), id);
    }

    /** "Đã nhận tiền": phát mã và gửi email. Gọi lặp trả đơn đã trả, không tạo mã thứ hai. */
    @PostMapping("/{id}/mark-paid")
    OrderService.ShopOrderView markPaid(@PathVariable UUID id) {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        return orders.settle(context.centerId(), id, currentStaff.requireId());
    }

    @PostMapping("/{id}/cancel")
    OrderService.ShopOrderView cancel(@PathVariable UUID id) {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        return orders.cancel(context.centerId(), id, currentStaff.requireId());
    }

    @PostMapping("/{id}/resend")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void resend(@PathVariable UUID id) {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        orders.resend(context.centerId(), id, currentStaff.requireId());
    }
}
