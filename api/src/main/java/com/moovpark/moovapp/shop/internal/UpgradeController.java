package com.moovpark.moovapp.shop.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.invoice.InvoiceDetails;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.tenant.CurrentTenant;
import com.moovpark.moovapp.shared.web.ClientIp;
import com.moovpark.moovapp.student.ParentMode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Nâng cấp lẻ lên Combo trong chế độ phụ huynh (Nhóm 11, K4a). Mở đầu bằng {@link ParentMode#requireUnlocked}: phụ huynh đã nhập PIN trên máy của con, nên
 * em nào được nâng cấp lấy từ phiên đăng nhập (không có id học sinh trong URL hay body) và không ai dò được "email này đã mua gì". Đường dẫn nằm dưới
 * {@code /api/student/parent} vì cookie phiên phụ huynh chỉ được gửi tới đó.
 */
@RestController
@RequestMapping("/api/student/parent/shop")
class UpgradeController {

    record ShopUpgradeQuote(List<UpgradeService.Option> options, List<String> methods) {
    }

    record ShopUpgradeRequest(@NotNull UUID productId, @NotBlank @Size(max = 254) String email, @Size(max = 60) String childName, @Size(max = 5) String locale,
                              @NotBlank @Size(max = 12) String provider, boolean acceptTerms, @NotNull UUID requestId, @Size(max = 40) String promoCode,
                              InvoiceDetails invoice) {
    }

    private final ParentMode parentMode;
    private final CurrentTenant tenant;
    private final CenterLookup centers;
    private final UpgradeService upgrades;
    private final OrderService orders;
    private final ClientIp clientIp;

    UpgradeController(ParentMode parentMode, CurrentTenant tenant, CenterLookup centers, UpgradeService upgrades, OrderService orders, ClientIp clientIp) {
        this.parentMode = parentMode;
        this.tenant = tenant;
        this.centers = centers;
        this.upgrades = upgrades;
        this.orders = orders;
        this.clientIp = clientIp;
    }

    /** Combo bé nâng lên được, kèm giá phải trả thêm, và cách trả tiền dùng được (chuyển khoản, VNPAY; PayPal không dùng cho nâng cấp). */
    @GetMapping("/upgrade")
    ResponseEntity<ShopUpgradeQuote> quote(@RequestParam(required = false) String lang, HttpServletRequest request) {
        UUID studentId = parentMode.requireUnlocked(request);
        CenterLookup.CenterRef center = center();
        List<UpgradeService.Option> options = upgrades.options(center.id(), studentId, lang);
        List<String> methods = options.isEmpty() ? List.of() : orders.paymentMethods(center).stream().filter(m -> !"PAYPAL".equals(m) && !"STRIPE".equals(m)).toList();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new ShopUpgradeQuote(options, methods));
    }

    @PostMapping("/upgrade-orders")
    ResponseEntity<OrderService.ShopOrderCreated> create(HttpServletRequest http, @Valid @RequestBody ShopUpgradeRequest request) {
        UUID studentId = parentMode.requireUnlocked(http);
        OrderService.ShopOrderCreated created = orders.createUpgrade(tenant.requireCenterSlug(), studentId,
                new OrderService.NewOrder(request.productId(), request.email(), request.childName(), request.locale(), request.provider(), request.acceptTerms(),
                        request.requestId(), null, request.promoCode(), request.invoice()),
                clientIp.of(http));
        return ResponseEntity.status(created.created() ? HttpStatus.CREATED : HttpStatus.OK).cacheControl(CacheControl.noStore()).body(created);
    }

    private CenterLookup.CenterRef center() {
        return centers.findBySlug(tenant.requireCenterSlug())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm."));
    }
}
