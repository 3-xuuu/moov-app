package com.moovpark.moovapp.payment.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.web.ClientIp;
import com.moovpark.moovapp.staff.CenterRole;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Tự xác nhận chuyển khoản qua SePay hay Casso (K11). Hai nhóm đường:
 * <ul>
 *   <li>{@code /api/admin/payment-accounts/bank-feed}: chỉ OWNER, trung tâm từ host. Khoá CHỈ ghi (PUT nhận, không bao giờ trả lại).</li>
 *   <li>{@code POST /api/public/payments/bank-feed/{feedId}}: webhook công khai, xác thực bằng khoá của chính trung tâm tìm từ {@code feedId}. Kết nối không có và khoá sai cùng trả 401.
 *       Thành công trả {@code {"success": true}} (SePay đòi 200 kèm cờ này; Casso chế độ nghiêm ngặt đòi {@code success} là 1 hay true).</li>
 * </ul>
 */
@RestController
class BankFeedController {

    /** Thân tối đa (SePay gửi một giao dịch vài trăm byte; Casso tối đa vài chục). Quá mức là rác. */
    private static final int MAX_BODY_BYTES = 65_536;

    record SetFeed(@NotBlank @Size(max = 8) String provider, @NotBlank @Size(max = 200) String secret) {
        /** Không để khoá lọt vào log hay thông báo lỗi nếu ai đó in record này. */
        @Override
        public String toString() {
            return "SetFeed[]";
        }
    }

    private final CenterAccess access;
    private final BankFeedService feeds;
    private final ClientIp clientIp;
    private final RateLimiter limiter;
    private final PlatformSettings settings;
    private final ObjectMapper json;

    BankFeedController(CenterAccess access, BankFeedService feeds, ClientIp clientIp, RateLimiter limiter, PlatformSettings settings, ObjectMapper json) {
        this.json = json;
        this.access = access;
        this.feeds = feeds;
        this.clientIp = clientIp;
        this.limiter = limiter;
        this.settings = settings;
    }

    @GetMapping("/api/admin/payment-accounts/bank-feed")
    BankFeedService.FeedView get() {
        return feeds.get(access.require(CenterRole.OWNER).centerId());
    }

    @PutMapping("/api/admin/payment-accounts/bank-feed")
    BankFeedService.FeedView set(@Valid @RequestBody SetFeed body) {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        return feeds.set(context.centerId(), context.staffId(), body.provider(), body.secret());
    }

    @DeleteMapping("/api/admin/payment-accounts/bank-feed")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void remove() {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        feeds.remove(context.centerId(), context.staffId());
    }

    @GetMapping("/api/admin/payment-accounts/bank-feed/events")
    List<BankFeedService.EventView> events(@RequestParam(defaultValue = "false") boolean problemsOnly, @RequestParam(defaultValue = "50") int limit) {
        return feeds.events(access.require(CenterRole.OWNER).centerId(), problemsOnly, limit);
    }

    @PostMapping(value = "/api/public/payments/bank-feed/{feedId}", consumes = "*/*")
    ResponseEntity<Map<String, Object>> webhook(HttpServletRequest request, @PathVariable UUID feedId, @RequestHeader(value = "Authorization", required = false) String authorization,
                                                @RequestHeader(value = "secure-token", required = false) String secureToken) throws IOException {
        limiter.check(RateLimiter.key("bank-feed-webhook:ip", clientIp.of(request)), settings.getInt("payment.bank_feed_webhooks_per_minute"), Duration.ofMinutes(1));
        // Thân đọc TAY, có trần, vì endpoint chưa xác thực: bind {@code @RequestBody} sẽ đọc hết thân (kể cả chunked không có Content-Length) trước khi chạy dòng nào ở đây.
        byte[] raw = request.getInputStream().readNBytes(MAX_BODY_BYTES + 1);
        if (raw.length > MAX_BODY_BYTES) {
            return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).body(Map.of("success", false));
        }
        JsonNode body;
        try {
            body = raw.length == 0 ? null : json.readTree(raw);
        } catch (IOException e) {
            body = null; // Không phải JSON: vẫn xác thực khoá, rồi không có giao dịch nào để xử lý.
        }
        if (feeds.receive(feedId, authorization, secureToken, body) == BankFeedService.Auth.DENIED) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("success", false));
        }
        return ResponseEntity.ok(Map.of("success", true));
    }
}
