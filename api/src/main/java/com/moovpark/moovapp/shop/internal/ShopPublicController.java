package com.moovpark.moovapp.shop.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.tenant.CurrentTenant;
import com.moovpark.moovapp.shared.web.ClientIp;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

/**
 * Cửa hàng khoá, phía phụ huynh (không đăng nhập). Trung tâm lấy từ HOST ({@link CurrentTenant}), không bao giờ từ body hay đường dẫn.
 * Mọi lời gọi có hạn mức theo IP; tạo đơn có thêm hạn mức theo người mua. Phản hồi {@code no-store}: có mã kích hoạt.
 */
@RestController
@RequestMapping("/api/public/shop")
class ShopPublicController {

    private final ProductService products;
    private final OrderService orders;
    private final CurrentTenant tenant;
    private final CenterLookup centers;
    private final ClientIp clientIp;
    private final RateLimiter limiter;
    private final PlatformSettings settings;

    ShopPublicController(ProductService products, OrderService orders, CurrentTenant tenant, CenterLookup centers, ClientIp clientIp,
                         RateLimiter limiter, PlatformSettings settings) {
        this.products = products;
        this.orders = orders;
        this.tenant = tenant;
        this.centers = centers;
        this.clientIp = clientIp;
        this.limiter = limiter;
        this.settings = settings;
    }

    /** Sản phẩm phụ huynh thấy: không có SKU nội bộ, thứ tự bán, trạng thái. */
    record ShopPublicProduct(UUID id, String kind, String name, String description, int durationMonths, long priceVnd, Long listPriceVnd,
                         Integer priceUsdCents, List<String> courses, boolean aiBuddyIncluded, Integer aiBuddyDailyCap) {
    }

    record ShopTrialRequest(@NotNull UUID productId, @NotBlank @Size(max = 254) String email, @Size(max = 60) String childName, @Size(max = 5) String locale,
                            boolean acceptTerms, @NotNull UUID requestId) {
    }

    record ShopCreateOrderRequest(@NotNull UUID productId, @NotBlank @Size(max = 254) String email, @Size(max = 60) String childName,
                              @Size(max = 5) String locale, @NotBlank @Size(max = 12) String provider, boolean acceptTerms, @NotNull UUID requestId) {
    }

    @GetMapping("/products")
    ResponseEntity<List<ShopPublicProduct>> products(HttpServletRequest http) {
        limit(http);
        CenterLookup.CenterRef center = center();
        List<ShopPublicProduct> items = products.listBuyable(center.id()).stream()
                .map(p -> new ShopPublicProduct(p.id(), p.kind(), p.name(), p.description(), p.durationMonths(), p.priceVnd(), p.listPriceVnd(),
                        p.priceUsdCents(), p.courses().stream().map(ProductService.ShopCourseRef::title).toList(), p.aiBuddyIncluded(), products.buddyDailyCap(p)))
                .toList();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(items);
    }

    /** Cách thanh toán đang dùng được ở trung tâm này; rỗng thì trang mua báo cửa hàng chưa mở. */
    @GetMapping("/payment-methods")
    ResponseEntity<List<String>> paymentMethods(HttpServletRequest http) {
        limit(http);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(orders.paymentMethods(center()));
    }

    @PostMapping("/orders")
    ResponseEntity<OrderService.ShopOrderCreated> create(HttpServletRequest http, @Valid @RequestBody ShopCreateOrderRequest request) {
        limit(http);
        OrderService.ShopOrderCreated created = orders.create(tenant.requireCenterSlug(),
                new OrderService.NewOrder(request.productId(), request.email(), request.childName(), request.locale(), request.provider(),
                        request.acceptTerms(), request.requestId()),
                clientIp.of(http));
        return ResponseEntity.status(created.created() ? HttpStatus.CREATED : HttpStatus.OK).cacheControl(CacheControl.noStore()).body(created);
    }

    /** Đăng ký học thử miễn phí: không thanh toán, mã gửi ngay vào email (K4b). */
    @PostMapping("/trials")
    ResponseEntity<OrderService.ShopOrderCreated> trial(HttpServletRequest http, @Valid @RequestBody ShopTrialRequest request) {
        limit(http);
        OrderService.ShopOrderCreated created = orders.createTrial(tenant.requireCenterSlug(),
                new OrderService.NewOrder(request.productId(), request.email(), request.childName(), request.locale(), "FREE", request.acceptTerms(), request.requestId()),
                clientIp.of(http));
        return ResponseEntity.status(created.created() ? HttpStatus.CREATED : HttpStatus.OK).cacheControl(CacheControl.noStore()).body(created);
    }

    /** Token của trình duyệt đã tạo đơn ở header (không ở URL: URL vào log và lịch sử trình duyệt). */
    @GetMapping("/orders/{id}")
    ResponseEntity<OrderService.ShopPublicOrder> order(HttpServletRequest http, @PathVariable UUID id,
                                                   @RequestHeader(value = "X-Order-Token", required = false) String token) {
        limit(http);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(orders.publicView(tenant.requireCenterSlug(), id, token));
    }

    private CenterLookup.CenterRef center() {
        return centers.findBySlug(tenant.requireCenterSlug())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm."));
    }

    private void limit(HttpServletRequest http) {
        limiter.check(RateLimiter.key("shop-public:ip", clientIp.of(http)), settings.getInt("shop.public_reads_per_minute"), Duration.ofMinutes(1));
    }
}
