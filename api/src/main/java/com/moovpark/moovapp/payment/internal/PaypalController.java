package com.moovpark.moovapp.payment.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.AppUrls;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.web.ClientIp;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.time.Duration;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Return URL và webhook PayPal. Return URL chỉ kích hoạt capture API; không chứa kết quả tiền do trình duyệt cung cấp. */
@RestController
@RequestMapping("/api/public/payments/paypal")
class PaypalController {

    private static final Logger log = LoggerFactory.getLogger(PaypalController.class);

    private final PaypalGateway paypal;
    private final TopupService topups;
    private final AppUrls urls;
    private final RateLimiter limiter;
    private final ClientIp clientIp;
    private final PlatformSettings settings;

    PaypalController(PaypalGateway paypal, TopupService topups, AppUrls urls, RateLimiter limiter, ClientIp clientIp, PlatformSettings settings) {
        this.settings = settings;
        this.limiter = limiter;
        this.clientIp = clientIp;
        this.paypal = paypal;
        this.topups = topups;
        this.urls = urls;
    }

    @GetMapping("/return/{orderId}")
    ResponseEntity<Void> capture(@PathVariable UUID orderId, @RequestParam(name = "token", required = false) String paypalOrderId) {
        if (paypalOrderId != null) {
            try {
                topups.capturePaypal(orderId, paypalOrderId);
            } catch (ApiException e) {
                // Mã đơn lạ: vẫn về trang kết quả (trang tự báo không tìm thấy) thay vì trả JSON lỗi thô vào trình duyệt.
                // Đơn mua khoá đã capture mà cửa hàng không phát được mã cũng vào đây: ghi log (mã lỗi, không có dữ liệu cá nhân) để người vận hành thấy.
                log.warn("PayPal return không chốt được đơn {}: {}", orderId, e.code());
            } catch (RuntimeException e) {
                // Tiền đã capture nhưng chốt lỗi (rollback, đơn còn PENDING): webhook và đối soát chốt lại sau. Khách vẫn về trang kết quả, không thấy lỗi 500 thô.
                log.warn("PayPal return không chốt được đơn {}: {}", orderId, e.getClass().getSimpleName());
            }
        }
        return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(resultPage(orderId))).build();
    }

    /** Trang kết quả: đơn Kim cương của học sinh về {@code /payments/ai}, đơn nạp credit của trung tâm về {@code /payments/topup}. */
    private String resultPage(UUID orderId) {
        // Đơn mua khoá (V96): khách về trang cảm ơn trên host của trung tâm bán, không về trang của Moov.
        Optional<TopupService.CourseReturn> course = topups.courseReturn(orderId);
        if (course.isPresent()) {
            return urls.student(course.get().centerSlug(), "/buy/orders/" + course.get().courseOrderId());
        }
        return urls.platform((topups.isStudentAi(orderId) ? "/payments/ai/" : "/payments/topup/") + orderId);
    }

    /** Khách bấm Cancel trên PayPal: không capture. Đơn vẫn PENDING, đối soát về sau mới kết luận (khách còn trả lại được tới hết hạn). */
    @GetMapping("/cancel/{orderId}")
    ResponseEntity<Void> cancel(@PathVariable UUID orderId) {
        return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(resultPage(orderId))).build();
    }

    @PostMapping("/webhook")
    ResponseEntity<Void> webhook(HttpServletRequest request, @RequestBody JsonNode event) {
        // Webhook thật của PayPal đến từ ít địa chỉ và thưa; mỗi lượt giả mạo tốn hai lời gọi sang PayPal (token, kiểm chữ ký) nên chặn theo IP.
        limiter.check(RateLimiter.key("paypal-webhook:ip", clientIp.of(request)), settings.getInt("payment.paypal_webhooks_per_minute"), Duration.ofMinutes(1));
        JsonNode order = event.path("resource").path("supplementary_data").path("related_ids").path("order_id");
        if (!order.isTextual() && "CHECKOUT.ORDER.APPROVED".equals(event.path("event_type").asText())) {
            // Sự kiện duyệt đơn mang mã đơn ở resource.id (không có related_ids): đây là đường duy nhất capture đơn khách đã duyệt rồi đóng tab.
            order = event.path("resource").path("id");
        }
        // App PayPal live dùng chung với moovpark và Talent nên phần lớn sự kiện tới đây là đơn của hệ thống khác: trả 200 ngay (PayPal không gửi
        // lại), không tốn hai lời gọi PayPal để kiểm chữ ký. Tra trước bằng mã đơn CHƯA xác thực là an toàn: chỉ một câu SELECT, không đổi gì.
        if (!order.isTextual() || !topups.ownsPaypalOrder(order.asText())) {
            return ResponseEntity.ok().build();
        }
        if (!paypal.verifyWebhook(headers(request), event)) {
            return ResponseEntity.badRequest().build();
        }
        topups.settlePaypalWebhook(order.asText());
        return ResponseEntity.ok().build();
    }

    private static Map<String, String> headers(HttpServletRequest request) {
        Map<String, String> result = new HashMap<>();
        Enumeration<String> names = request.getHeaderNames();
        while (names.hasMoreElements()) {
            String name = names.nextElement();
            result.put(name.toLowerCase(java.util.Locale.ROOT), request.getHeader(name));
        }
        return result;
    }
}
