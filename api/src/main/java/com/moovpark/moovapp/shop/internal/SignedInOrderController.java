package com.moovpark.moovapp.shop.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.code.StudentEnrollments;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.tenant.CurrentTenant;
import com.moovpark.moovapp.shared.web.ClientIp;
import com.moovpark.moovapp.student.CurrentStudent;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.List;

/**
 * Mua khoá ở {@code /buy} khi một em đang đăng nhập: trang mua biết em đã có khoá nào và api không nhận đơn mua lại khoá đó. Em lấy từ phiên đăng nhập,
 * không từ email trong đơn: tra theo email thì ai cũng dò được "email này đã mua gì" (cùng lý do với {@link UpgradeController}).
 */
@RestController
@RequestMapping("/api/student/course-store")
class SignedInOrderController {

    private final CurrentStudent currentStudent;
    private final CurrentTenant tenant;
    private final CenterLookup centers;
    private final StudentEnrollments enrollments;
    private final OrderService orders;
    private final ClientIp clientIp;
    private final RateLimiter limiter;
    private final PlatformSettings settings;

    SignedInOrderController(CurrentStudent currentStudent, CurrentTenant tenant, CenterLookup centers, StudentEnrollments enrollments, OrderService orders, ClientIp clientIp,
                            RateLimiter limiter, PlatformSettings settings) {
        this.currentStudent = currentStudent;
        this.tenant = tenant;
        this.centers = centers;
        this.enrollments = enrollments;
        this.orders = orders;
        this.clientIp = clientIp;
        this.limiter = limiter;
        this.settings = settings;
    }

    /** Khoá em đang có ở trung tâm này mà chưa tới lúc gia hạn: gói chỉ gồm các khoá này thì không mua được. */
    @GetMapping("/held")
    ResponseEntity<List<StudentEnrollments.Held>> held(HttpServletRequest http) {
        limit(http);
        CenterLookup.CenterRef center = centers.findBySlug(tenant.requireCenterSlug())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm."));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(enrollments.held(currentStudent.requireId(), center.id()));
    }

    @PostMapping("/orders")
    ResponseEntity<OrderService.ShopOrderCreated> create(HttpServletRequest http, @Valid @RequestBody ShopPublicController.ShopCreateOrderRequest request) {
        limit(http);
        OrderService.ShopOrderCreated created = orders.createSignedIn(tenant.requireCenterSlug(), currentStudent.requireId(),
                new OrderService.NewOrder(request.productId(), request.email(), request.childName(), request.locale(), request.provider(),
                        request.acceptTerms(), request.requestId(), request.country(), request.promoCode(), request.invoice()),
                clientIp.of(http));
        return ResponseEntity.status(created.created() ? HttpStatus.CREATED : HttpStatus.OK).cacheControl(CacheControl.noStore()).body(created);
    }

    /** Cùng bộ đếm với {@link ShopPublicController}: gửi lặp một đơn cổng đang chờ là một lần gọi ra PayPal, và trả về trước các hạn mức đặt đơn. */
    private void limit(HttpServletRequest http) {
        limiter.check(RateLimiter.key("shop-public:ip", clientIp.of(http)), settings.getInt("shop.public_reads_per_minute"), Duration.ofMinutes(1));
    }
}
