package com.moovpark.moovapp.payment.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.web.ClientIp;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Hai endpoint công khai của nạp tiền (nằm dưới {@code /api/public/**}, SecurityConfig cho qua; IPN là GET nên
 * {@code OriginCheckFilter} không xét):
 * <ul>
 *   <li>IPN của VNPAY: server gọi server, là NGUỒN SỰ THẬT của việc đã thanh toán. Lớp 1 là IP nguồn
 *       ({@code moovapp.vnpay.ipn-allowed-ips}), lớp 2 là chữ ký HMAC; sai một trong hai thì không chạm tới đơn.</li>
 *   <li>Thông tin cho trang kết quả ở trang Moov: trung tâm nào, trạng thái gì. KHÔNG tin tham số trên link khách được
 *       chuyển về: link đó do trình duyệt cầm, ai cũng sửa được.</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/public/payments")
class VnPayIpnController {

    private static final Logger log = LoggerFactory.getLogger(VnPayIpnController.class);

    /** Trần số tham số và độ dài để một request rác không phình bảng nhật ký. */
    private static final int MAX_PARAMS = 40;
    private static final int MAX_VALUE = 255;
    /**
     * Endpoint này công khai nên ai cũng gọi được, kể cả IP không được phép. Chỉ ghi nhật ký tối đa chừng này lượt BỊ CHẶN mỗi
     * giờ (toàn hệ thống) và không kèm tham số: nếu không, một vòng lặp gọi bậy làm đầy đĩa của VM và bảng phải giữ 2 tháng.
     * Lượt từ IP của VNPAY thì luôn được ghi. Chặn bằng 403 vẫn trả đủ, chỉ phần ghi nhật ký bị giới hạn.
     */
    static final int BLOCKED_LOG_PER_HOUR = 50;

    private final PaymentGateway gateway;
    private final TopupService topups;
    private final VnPayProperties props;
    private final ClientIp clientIp;
    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final RateLimiter limiter;

    VnPayIpnController(PaymentGateway gateway, TopupService topups, VnPayProperties props, ClientIp clientIp, JdbcClient jdbc,
                       ObjectMapper json, RateLimiter limiter) {
        this.gateway = gateway;
        this.topups = topups;
        this.props = props;
        this.clientIp = clientIp;
        this.jdbc = jdbc;
        this.json = json;
        this.limiter = limiter;
    }

    /**
     * Phản hồi theo spec VNPAY: {@code RspCode} chỉ cho biết MÌNH đã nhận và xử lý IPN đúng chưa, không phải khách trả tiền
     * thành công hay không (khách huỷ vẫn là 00). VNPAY dùng nó để quyết định có gọi lại không: 00 thành công, 01 không có
     * đơn, 02 đơn đã xác nhận, 04 sai số tiền, 97 sai chữ ký, 99 lỗi khác.
     */
    @GetMapping("/vnpay/ipn")
    ResponseEntity<Map<String, String>> ipn(HttpServletRequest request) {
        String ip = clientIp.exact(request);
        boolean allowed = props.ipnAllowedIps().contains(ip);
        Map<String, String> params = vnpParams(request);

        if (!allowed && props.ipnIpEnforce()) {
            if (limiter.tryAcquire("ipn-blocked-log", BLOCKED_LOG_PER_HOUR, Duration.ofHours(1))) {
                record(ip, false, Map.of(), params.get("vnp_TxnRef"), "99", "IP not allowed");
            }
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(reply("99", "IP not allowed"));
        }

        PaymentGateway.Result result = gateway.verifyIpn(params);
        TopupService.Outcome outcome = topups.settle(result.orderRef(), result, "IPN");
        Map<String, String> body = switch (outcome) {
            case CONFIRMED, RECORDED -> reply("00", "Confirm Success");
            case ALREADY_PAID -> reply("02", "Order already confirmed");
            case NOT_FOUND -> reply("01", "Order not found");
            case AMOUNT_MISMATCH -> reply("04", "Invalid amount");
            case INVALID -> reply("97", "Invalid signature");
            case UNCHANGED -> reply("99", "Unknown error");
        };
        record(ip, allowed, params, params.get("vnp_TxnRef"), body.get("RspCode"), body.get("Message"));
        return ResponseEntity.ok(body);
    }

    /** Trang kết quả ở trang Moov hỏi: đơn này của trung tâm nào, đã thanh toán chưa. 404 nếu không có đơn. */
    @GetMapping("/topups/{orderId}")
    ResponseEntity<TopupService.ReturnInfo> returnInfo(@PathVariable UUID orderId) {
        Optional<TopupService.ReturnInfo> info = topups.returnInfo(orderId);
        return info.map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.notFound().build());
    }

    /** Chỉ các tham số {@code vnp_*}, giá trị đầu tiên, có trần số lượng và độ dài. */
    private static Map<String, String> vnpParams(HttpServletRequest request) {
        Map<String, String> params = new HashMap<>();
        for (Map.Entry<String, String[]> entry : request.getParameterMap().entrySet()) {
            String name = entry.getKey();
            String[] values = entry.getValue();
            if (name.startsWith("vnp_") && values.length > 0 && values[0] != null && params.size() < MAX_PARAMS) {
                params.put(name, values[0].length() > MAX_VALUE ? values[0].substring(0, MAX_VALUE) : values[0]);
            }
        }
        return params;
    }

    private static Map<String, String> reply(String code, String message) {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("RspCode", code);
        body.put("Message", message);
        return body;
    }

    /**
     * Nhật ký IPN (V19, yêu cầu go-live VNPAY). Không ghi chữ ký. Ghi sau khi đơn đã chốt (commit) nên lỗi ghi nhật ký KHÔNG
     * được làm IPN trả 500: tiền đã cộng, VNPAY gọi lại chỉ nhận 02 và coi như IPN lỗi. Lỗi được ghi log và bỏ qua dòng này.
     */
    private void record(String ip, boolean allowed, Map<String, String> params, String ref, String rspCode, String message) {
        try {
            insertLog(ip, allowed, params, ref, rspCode, message);
        } catch (RuntimeException e) {
            log.error("Không ghi được payment_ipn_log (rsp {}): {}", rspCode, e.getClass().getSimpleName());
        }
    }

    private void insertLog(String ip, boolean allowed, Map<String, String> params, String ref, String rspCode, String message) {
        Map<String, String> safe = new TreeMap<>(params);
        safe.remove("vnp_SecureHash");
        safe.remove("vnp_SecureHashType");
        String payload;
        try {
            payload = json.writeValueAsString(safe);
        } catch (JsonProcessingException e) {
            payload = "{}";
        }
        jdbc.sql("""
                        INSERT INTO payment_ipn_log (source_ip, ip_allowed, txn_ref, params, rsp_code, message)
                        VALUES (:ip, :allowed, :ref, CAST(:params AS jsonb), :rsp, :message)""")
                .param("ip", ip != null && ip.length() > 45 ? ip.substring(0, 45) : ip).param("allowed", allowed)
                .param("ref", ref != null && ref.length() > 100 ? ref.substring(0, 100) : ref).param("params", payload)
                .param("rsp", rspCode).param("message", message)
                .update();
    }
}
