package com.moovpark.moovapp.payment.internal;

import com.moovpark.moovapp.shared.text.UiLanguages;
import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.invoice.InvoiceDetails;
import com.moovpark.moovapp.invoice.InvoiceRequests;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.promo.PromoCodes;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.tenant.CurrentTenant;
import com.moovpark.moovapp.shared.web.ClientIp;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import com.moovpark.moovapp.student.CurrentStudent;
import com.moovpark.moovapp.student.ParentMode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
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

import java.time.Duration;
import java.util.UUID;

/**
 * Nạp AI Credit (plan GĐ2 B17): ba nhóm endpoint trên {@link AiOrderService}. Học sinh từ phiên đăng nhập, trung tâm từ host; không có id học sinh hay trung tâm
 * nào trong URL hay body (trừ trang công khai: token và id đơn là bí mật không đoán được).
 */
class AiPayControllers {

    private AiPayControllers() {
    }

    record AiPayLinkRequest(@Min(1) int credits, @Pattern(regexp = UiLanguages.PATTERN) String locale) {
    }

    /** @param requestId do giao diện sinh mỗi lần mở form; gửi lại cùng giá trị thì chỉ có một đơn */
    record AiBuyRequest(@Min(1) int credits, @NotNull UUID requestId, @Pattern(regexp = "VNPAY|PAYPAL") String provider, @Pattern(regexp = UiLanguages.PATTERN) String locale,
                        @Size(max = 40) String promoCode, InvoiceDetails invoice) {
    }

    record PromoAiQuoteRequest(@Min(1) int credits, @Pattern(regexp = "VNPAY|PAYPAL") String provider, @NotBlank @Size(max = 40) String code) {
    }

    record AiCheckoutRequest(@Pattern(regexp = UiLanguages.PATTERN) String locale) {
    }

    private static String localeOf(String locale) {
        return locale == null ? "vi" : locale;
    }

    /** Em chọn gói và tạo link trả tiền cho phụ huynh (V2-09). Chỉ cần đăng nhập. */
    @RestController
    @RequestMapping("/api/student/ai-credit")
    static class StudentLinks {

        private final AiOrderService orders;
        private final CurrentStudent student;
        private final CurrentTenant tenant;
        private final CenterLookup centers;

        StudentLinks(AiOrderService orders, CurrentStudent student, CurrentTenant tenant, CenterLookup centers) {
            this.orders = orders;
            this.student = student;
            this.tenant = tenant;
            this.centers = centers;
        }

        /** Tạo link, gửi tới email tài khoản và trả về để app hiện QR. */
        @PostMapping("/pay-links")
        ResponseEntity<AiOrderService.PayLinkCreated> createAiPayLink(@Valid @RequestBody AiPayLinkRequest request) {
            UUID centerId = centers.findBySlug(tenant.requireCenterSlug())
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm.")).id();
            return ResponseEntity.status(HttpStatus.CREATED).body(orders.createLink(student.requireId(), centerId, request.credits(), localeOf(request.locale())));
        }
    }

    /** Phụ huynh mua ngay trong chế độ phụ huynh (V4-04), sau khi mở khoá bằng PIN. */
    @RestController
    @RequestMapping("/api/student/parent/ai-credit")
    static class ParentOrders {

        private final AiOrderService orders;
        private final ParentMode parentMode;
        private final CurrentTenant tenant;
        private final CenterLookup centers;
        private final ClientIp clientIp;
        private final PromoCodes promos;
        private final InvoiceRequests invoices;

        ParentOrders(AiOrderService orders, ParentMode parentMode, CurrentTenant tenant, CenterLookup centers, ClientIp clientIp, PromoCodes promos,
                     InvoiceRequests invoices) {
            this.promos = promos;
            this.invoices = invoices;
            this.orders = orders;
            this.parentMode = parentMode;
            this.tenant = tenant;
            this.centers = centers;
            this.clientIp = clientIp;
        }

        /** 201 nếu vừa tạo, 200 nếu là lần gửi lặp cùng requestId. {@code paymentUrl} là link để chuyển sang VNPAY. */
        @PostMapping("/orders")
        ResponseEntity<AiOrderService.AiOrderCreated> buyAiCredit(HttpServletRequest http, @Valid @RequestBody AiBuyRequest request) {
            UUID studentId = parentMode.requireUnlocked(http);
            AiOrderService.AiOrderCreated created = orders.buyNow(studentId, centerId(), request.credits(), request.requestId(), request.provider(), request.promoCode(), request.invoice(),
                    localeOf(request.locale()), clientIp.exact(http));
            return ResponseEntity.status(created.created() ? HttpStatus.CREATED : HttpStatus.OK).body(created);
        }

        /** Giá sau khi áp mã của Moov, để màn mua hiện trước khi tạo đơn. */
        @PostMapping("/promo-quote")
        PromoCodes.PromoQuote promoQuote(HttpServletRequest http, @Valid @RequestBody PromoAiQuoteRequest request) {
            UUID studentId = parentMode.requireUnlocked(http);
            promos.checkLimit("student", studentId.toString());
            return orders.promoQuote(studentId, centerId(), request.credits(), request.provider(), request.code());
        }

        /** Có nhận yêu cầu xuất hoá đơn cho đơn Kim cương không, để màn mua hiện hay ẩn phần hoá đơn. */
        @GetMapping("/invoice-options")
        InvoiceRequests.InvoiceOptions invoiceOptions(HttpServletRequest http) {
            parentMode.requireUnlocked(http);
            return invoices.options(centerId(), InvoiceRequests.SELLER_MOOV);
        }

        /** Xin (hay sửa) hoá đơn do Moov xuất cho một đơn Kim cương của con. */
        @PutMapping("/orders/{id}/invoice")
        InvoiceRequests.InvoiceSummary saveInvoice(HttpServletRequest http, @PathVariable UUID id, @RequestBody InvoiceDetails request) {
            UUID studentId = parentMode.requireUnlocked(http);
            // Đơn của người khác là 404 trước khi tính hạn mức: không đốt được hạn mức của đơn không phải của mình.
            orders.requireOrder(studentId, id);
            invoices.checkSaveLimit(id);
            return orders.saveInvoice(studentId, id, request);
        }

        /** Các đơn nạp AI của con ở trung tâm này, mới nhất trước (kể cả đơn chưa trả hay thất bại). */
        @GetMapping("/orders")
        PageResponse<AiOrderService.AiOrder> listParentAiOrders(HttpServletRequest http, @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
            UUID studentId = parentMode.requireUnlocked(http);
            return orders.ordersOf(studentId, Paging.of(page, size));
        }

        private UUID centerId() {
            return centers.findBySlug(tenant.requireCenterSlug())
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm.")).id();
        }
    }

    /**
     * Trang trả tiền công khai (không đăng nhập) ở {@code app.moovpark.com/pay/ai/<token>} và trang kết quả {@code /payments/ai/<orderId>}. Công khai nên có hạn
     * mức theo IP; không lộ dữ liệu của em (không tên, biệt danh, id). Cùng tên miền với trang kết quả nạp credit (merchant VNPAY cấu hình theo một tên miền).
     */
    @RestController
    @RequestMapping("/api/public")
    static class Public {

        private final AiOrderService orders;
        private final ClientIp clientIp;
        private final RateLimiter limiter;
        private final PlatformSettings settings;

        Public(AiOrderService orders, ClientIp clientIp, RateLimiter limiter, PlatformSettings settings) {
            this.orders = orders;
            this.clientIp = clientIp;
            this.limiter = limiter;
            this.settings = settings;
        }

        @GetMapping("/ai-pay/{token}")
        AiOrderService.PayLinkInfo aiPayLinkInfo(@PathVariable String token, HttpServletRequest http) {
            limit(http);
            return orders.linkInfo(requireToken(token));
        }

        /** Mỗi lần gọi tạo một đơn VNPAY mới và trả link thanh toán. */
        @PostMapping("/ai-pay/{token}/checkout")
        ResponseEntity<AiOrderService.AiOrderCreated> aiPayCheckout(@PathVariable String token, @Valid @RequestBody(required = false) AiCheckoutRequest request, HttpServletRequest http) {
            limit(http);
            AiOrderService.AiOrderCreated created = orders.checkout(requireToken(token), localeOf(request == null ? null : request.locale()), clientIp.exact(http));
            // 200 khi dùng lại đơn còn sống của link (bấm hai lần), 201 khi tạo đơn mới.
            return ResponseEntity.status(created.created() ? HttpStatus.CREATED : HttpStatus.OK).body(created);
        }

        /**
         * Trạng thái một đơn nạp AI cho trang kết quả; id đơn là uuid ngẫu nhiên nên không đoán được. KHÔNG có hạn mức theo IP (như trang kết quả nạp
         * credit): trang kết quả hỏi lại liên tục tới khi hết PENDING, và nhiều phụ huynh sau một IP chung (trường, văn phòng) không được ăn hạn mức của nhau.
         */
        @GetMapping("/payments/ai/{orderId}")
        ResponseEntity<AiOrderService.AiReturnInfo> aiPaymentResult(@PathVariable UUID orderId) {
            return orders.returnInfo(orderId).map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.notFound().build());
        }

        /** Hạn mức theo IP cho xem link và bấm trả tiền (setting {@code ai.public_requests_per_hour}). */
        private void limit(HttpServletRequest http) {
            limiter.check(RateLimiter.key("ai-pay:ip", clientIp.of(http)), settings.getInt("ai.public_requests_per_hour"), Duration.ofHours(1));
        }

        /** Token thật là 43 ký tự url-safe; chuỗi lạ bị từ chối trước khi đụng DB. */
        private static String requireToken(String token) {
            if (token == null || token.length() < 20 || token.length() > 100 || !token.matches("[A-Za-z0-9_-]+")) {
                throw new ApiException(HttpStatus.NOT_FOUND, "LINK_NOT_FOUND", "Link trả tiền không đúng.");
            }
            return token;
        }
    }
}
