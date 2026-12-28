package com.moovpark.moovapp.payment.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.moovpark.moovapp.shared.text.UiLanguages;
import com.moovpark.moovapp.shared.web.OutboundHttp;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.text.Normalizer;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * VNPAY 2.1.0. Copy từ moovpark-backend ({@code VnPayGateway}) rồi sửa:
 * <ul>
 *   <li>Số tiền so BẰNG NHAU theo đơn vị nhỏ nhất (VND x 100), không chia làm tròn như bản gốc.</li>
 *   <li>Đối soát (querydr) BẮT BUỘC chữ ký trả về hợp lệ: bản gốc mặc định bỏ qua khi lệch. Ở đây kết quả "thành công" từ
 *       querydr cộng credit thật, nên phản hồi không ký đúng là INCONCLUSIVE.</li>
 *   <li>Thiếu cấu hình thì {@link #configured()} là false thay vì ném lỗi lúc khởi động.</li>
 * </ul>
 * Spec: https://sandbox.vnpayment.vn/apis/docs/thanh-toan-pay/pay.html
 */
@Component
class VnPayGateway implements PaymentGateway {

    private static final Logger log = LoggerFactory.getLogger(VnPayGateway.class);

    /** VNPAY đòi giờ Việt Nam cho vnp_CreateDate, vnp_ExpireDate, vnp_TransactionDate, bất kể máy chạy múi giờ nào. */
    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private final VnPayProperties props;
    private final RestClient apiClient;

    @Autowired
    VnPayGateway(VnPayProperties props) {
        this(props, defaultClient());
    }

    VnPayGateway(VnPayProperties props, RestClient apiClient) {
        this.props = props;
        this.apiClient = apiClient;
        if (!props.configured()) {
            log.warn("VNPAY chưa cấu hình (moovapp.vnpay.tmn-code, hash-secret): nạp credit tắt.");
        } else if (props.baseUrl().contains("sandbox")) {
            log.warn("VNPAY đang trỏ sandbox ({}): khách không trả tiền thật. Prod phải đặt VNPAY_BASE_URL và VNPAY_API_URL.", props.baseUrl());
        }
    }

    private static RestClient defaultClient() {
        return RestClient.builder().requestFactory(OutboundHttp.requestFactory()).build();
    }

    @Override
    public boolean configured() {
        return props.configured();
    }

    @Override
    public String checkoutUrl(Checkout c) {
        return checkoutUrl(props.baseUrl(), props.tmnCode(), props.hashSecret(), c);
    }

    @Override
    public Result verifyIpn(Map<String, String> params) {
        if (!props.configured()) {
            return Result.of(Kind.INVALID);
        }
        return verifyIpn(params, props.tmnCode(), props.hashSecret());
    }

    /**
     * Dựng link thanh toán VNPAY với thông tin merchant truyền vào. Dùng chung cho cổng của Moov (cấu hình {@code moovapp.vnpay}) và cổng RIÊNG của trung tâm
     * (K10, TmnCode và HashSecret của chính trung tâm): một bản logic ký, không chép lại.
     */
    static String checkoutUrl(String baseUrl, String tmnCode, String hashSecret, Checkout c) {
        if (!"VND".equals(c.currency()) || c.amountMinor() % 100L != 0) {
            throw new IllegalArgumentException("VNPAY chỉ nhận VND nguyên");
        }
        Map<String, String> params = new HashMap<>();
        params.put("vnp_Version", "2.1.0");
        params.put("vnp_Command", "pay");
        params.put("vnp_TmnCode", tmnCode);
        // VNPAY nhận số tiền nhân 100.
        params.put("vnp_Amount", String.valueOf(c.amountMinor()));
        params.put("vnp_CurrCode", "VND");
        params.put("vnp_TxnRef", c.orderRef());
        params.put("vnp_OrderInfo", safeDescription(c.description(), c.orderRef()));
        params.put("vnp_OrderType", "other");
        // VNPAY chỉ có giao diện vn và en: mọi ngôn ngữ khác tiếng Việt đi bản en.
        params.put("vnp_Locale", UiLanguages.EN.equals(UiLanguages.viOrEn(c.locale())) ? "en" : "vn");
        params.put("vnp_ReturnUrl", c.returnUrl());
        params.put("vnp_IpAddr", c.clientIp() == null || c.clientIp().isBlank() ? "127.0.0.1" : c.clientIp());
        params.put("vnp_CreateDate", vn(c.createdAt()));
        params.put("vnp_ExpireDate", vn(c.expiresAt()));
        return baseUrl + "?" + VnPayLibrary.signedQuery(params, hashSecret);
    }

    /** Kiểm IPN theo merchant truyền vào (xem {@link #checkoutUrl(String, String, String, Checkout)}). */
    static Result verifyIpn(Map<String, String> params, String tmnCode, String hashSecret) {
        String orderRef = params.get("vnp_TxnRef");
        String responseCode = params.get("vnp_ResponseCode");
        if (orderRef == null || responseCode == null) {
            return Result.of(Kind.INVALID);
        }
        // Chữ ký TRƯỚC mọi thứ khác: sai chữ ký thì không tin và không phản hồi gì về đơn (không cho dò mã đơn).
        if (!VnPayLibrary.validate(params, hashSecret)) {
            log.warn("IPN VNPAY sai chữ ký");
            return Result.of(Kind.INVALID);
        }
        if (!tmnCode.equals(params.get("vnp_TmnCode"))) {
            log.warn("IPN VNPAY của merchant khác");
            return Result.of(Kind.INVALID);
        }
        Long amountMinor = parseLong(params.get("vnp_Amount"));
        if (amountMinor == null) {
            return Result.of(Kind.INVALID);
        }
        String txnNo = params.get("vnp_TransactionNo");
        // Thành công thật khi CẢ HAI mã là 00 (spec VNPAY).
        if ("00".equals(responseCode) && "00".equals(params.get("vnp_TransactionStatus"))) {
            return new Result(Kind.SUCCESS, orderRef, txnNo, amountMinor, responseCode);
        }
        Kind kind = "24".equals(responseCode) ? Kind.CANCELLED : Kind.FAILED;
        return new Result(kind, orderRef, txnNo, amountMinor, responseCode);
    }

    /**
     * querydr: hash của REQUEST là chuỗi nối bằng '|' (không URL-encode, khác luồng pay):
     * {@code requestId|version|command|tmnCode|txnRef|transactionDate|createDate|ipAddr|orderInfo}.
     */
    @Override
    public Result query(String orderRef, Instant orderCreatedAt) {
        if (!props.configured()) {
            return Result.of(Kind.INCONCLUSIVE);
        }
        String requestId = UUID.randomUUID().toString().replace("-", "");
        String createDate = vn(Instant.now());
        // Phải đúng giờ đã gửi lúc tạo link (cùng một thời điểm, cùng múi giờ Việt Nam), không thì VNPAY báo không thấy.
        String transactionDate = vn(orderCreatedAt);
        String orderInfo = "Query transaction " + orderRef;
        String ip = "127.0.0.1";
        String hashData = String.join("|", requestId, "2.1.0", "querydr", props.tmnCode(), orderRef, transactionDate,
                createDate, ip, orderInfo);

        Map<String, String> body = new LinkedHashMap<>();
        body.put("vnp_RequestId", requestId);
        body.put("vnp_Version", "2.1.0");
        body.put("vnp_Command", "querydr");
        body.put("vnp_TmnCode", props.tmnCode());
        body.put("vnp_TxnRef", orderRef);
        body.put("vnp_OrderInfo", orderInfo);
        body.put("vnp_TransactionDate", transactionDate);
        body.put("vnp_CreateDate", createDate);
        body.put("vnp_IpAddr", ip);
        body.put("vnp_SecureHash", VnPayLibrary.hmacSha512(props.hashSecret(), hashData));
        try {
            JsonNode response = apiClient.post().uri(props.apiUrl()).contentType(MediaType.APPLICATION_JSON).body(body)
                    .retrieve().body(JsonNode.class);
            return response == null ? Result.of(Kind.INCONCLUSIVE) : parseQuery(orderRef, response);
        } catch (RuntimeException e) {
            // Lỗi mạng, timeout, JSON hỏng: không đổi gì, lần sau hỏi lại. Không ghi nội dung phản hồi.
            log.warn("querydr lỗi cho đơn {}: {}", orderRef, e.getClass().getSimpleName());
            return Result.of(Kind.INCONCLUSIVE);
        }
    }

    /**
     * {@code vnp_ResponseCode} là kết quả của LỆNH HỎI (00 = hỏi được, 91 = không có giao dịch); {@code vnp_TransactionStatus}
     * mới là kết cục của giao dịch (00 thành công, 02 lỗi, 24 khách huỷ...).
     */
    private Result parseQuery(String orderRef, JsonNode res) {
        if (!validQuerySignature(res)) {
            log.warn("querydr phản hồi sai chữ ký, bỏ qua (đơn {})", orderRef);
            return Result.of(Kind.INCONCLUSIVE);
        }
        String responseCode = text(res, "vnp_ResponseCode");
        if ("91".equals(responseCode)) {
            return Result.of(Kind.NOT_FOUND);
        }
        if (!"00".equals(responseCode) || !orderRef.equals(text(res, "vnp_TxnRef"))) {
            return Result.of(Kind.INCONCLUSIVE);
        }
        Long amountMinor = parseLong(text(res, "vnp_Amount"));
        String status = text(res, "vnp_TransactionStatus");
        String txnNo = text(res, "vnp_TransactionNo");
        if (amountMinor == null || status == null) {
            return Result.of(Kind.INCONCLUSIVE);
        }
        Kind kind = switch (status) {
            case "00" -> Kind.SUCCESS;
            case "24" -> Kind.CANCELLED;
            // Giao dịch đang xử lý hay nghi ngờ (01, 05, 06, 07...): chưa kết luận, hỏi lại sau.
            case "01", "05", "06", "07", "09" -> Kind.INCONCLUSIVE;
            default -> Kind.FAILED;
        };
        return new Result(kind, orderRef, txnNo, amountMinor, status);
    }

    /** Hash của phản hồi querydr theo thứ tự trường của spec 2.1.0 (trường thiếu là chuỗi rỗng). */
    private boolean validQuerySignature(JsonNode res) {
        String received = text(res, "vnp_SecureHash");
        if (received == null || received.isBlank()) {
            return false;
        }
        String base = String.join("|", nz(res, "vnp_ResponseId"), nz(res, "vnp_Command"), nz(res, "vnp_ResponseCode"),
                nz(res, "vnp_Message"), nz(res, "vnp_TmnCode"), nz(res, "vnp_TxnRef"), nz(res, "vnp_Amount"),
                nz(res, "vnp_BankCode"), nz(res, "vnp_PayDate"), nz(res, "vnp_TransactionNo"), nz(res, "vnp_TransactionType"),
                nz(res, "vnp_TransactionStatus"), nz(res, "vnp_OrderInfo"));
        // Các tài liệu VNPAY không thống nhất việc hai trường khuyến mãi cuối có nằm trong chuỗi ký không. Nhận cả hai dạng:
        // mỗi dạng đều là chuỗi mà chỉ người có HashSecret ký được, nên nhận cả hai không làm yếu kiểm tra.
        String withPromotion = base + "|" + nz(res, "vnp_PromotionCode") + "|" + nz(res, "vnp_PromotionAmount");
        return VnPayLibrary.matches(VnPayLibrary.hmacSha512(props.hashSecret(), base), received)
                || VnPayLibrary.matches(VnPayLibrary.hmacSha512(props.hashSecret(), withPromotion), received);
    }

    private static String vn(Instant instant) {
        return ZonedDateTime.ofInstant(instant, VN).format(DATE);
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }

    private static String nz(JsonNode node, String field) {
        String value = text(node, field);
        return value == null ? "" : value;
    }

    private static Long parseLong(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * vnp_OrderInfo chỉ để hiển thị. Chỉ giữ chữ, số, khoảng trắng và gạch ngang (bỏ dấu tiếng Việt): VNPAY mã hoá các ký tự
     * khác không giống JVM nên hai bên ra hai chữ ký khác nhau ("Sai chữ ký", lỗi đã gặp ở moovpark-backend).
     */
    private static String safeDescription(String description, String orderRef) {
        if (description == null || description.isBlank()) {
            return "Thanh toan don hang " + orderRef;
        }
        String safe = Normalizer.normalize(description, Normalizer.Form.NFD)
                .replaceAll("\\p{InCombiningDiacriticalMarks}+", "")
                .replace('đ', 'd').replace('Đ', 'D')
                .replaceAll("[^A-Za-z0-9 -]", " ")
                .replaceAll("\\s+", " ")
                .trim();
        return safe.length() > 255 ? safe.substring(0, 255) : safe;
    }
}
