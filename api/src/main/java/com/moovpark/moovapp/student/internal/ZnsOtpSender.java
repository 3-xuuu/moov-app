package com.moovpark.moovapp.student.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.moovpark.moovapp.shared.web.OutboundHttp;
import com.moovpark.moovapp.student.OtpSender;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Gửi OTP tới SĐT qua Zalo ZNS ({@code moovapp.otp.sender=zns}, plan mục 4.5). SMS dự phòng chưa làm (plan mục 6, dòng 9+):
 * ZNS lỗi là {@code OtpService} trả 502 {@code OTP_DELIVERY_FAILED}, học sinh vẫn đăng nhập được bằng email.
 *
 * <p>CHƯA chạy với Zalo thật: địa chỉ, tên trường ({@code phone}, {@code template_id}, {@code template_data},
 * {@code tracking_id}, header {@code access_token}) và mã lỗi token lấy từ tài liệu ZNS. Đối chiếu khi có OA và mẫu đã
 * duyệt. Mọi lỗi ra ngoài là {@link DeliveryException} với thông báo không chứa SĐT, mã hay token (AGENTS.md, quy tắc 7).</p>
 */
@Component
@ConditionalOnProperty(name = "moovapp.otp.sender", havingValue = "zns")
class ZnsOtpSender implements OtpSender {

    private static final Logger log = LoggerFactory.getLogger(ZnsOtpSender.class);
    // Mã lỗi ZNS khi access token sai hoặc hết hạn: làm mới token rồi gửi lại đúng một lần.
    static final Set<Integer> TOKEN_ERRORS = Set.of(-124, -216);

    private final ZaloTokens tokens;
    private final ZnsProperties properties;
    private final RestClient api;

    ZnsOtpSender(ZaloTokens tokens, ZnsProperties properties) {
        this.tokens = tokens;
        this.properties = required(properties);
        this.api = RestClient.builder().baseUrl(properties.apiUrl()).requestFactory(OutboundHttp.requestFactory()).build();
        if (properties.developmentMode()) {
            log.warn("ZNS ở chế độ phát triển (ZNS_DEVELOPMENT_MODE): Zalo chỉ gửi tới SĐT người thử, học sinh thật không nhận được OTP");
        }
    }

    @Override
    public void sendToPhone(String phone, String code, String locale) throws DeliveryException {
        String to = znsPhone(phone);
        ZaloTokens.Access access = tokens.accessToken();
        int error = send(access.token(), to, code);
        if (TOKEN_ERRORS.contains(error)) {
            tokens.invalidate(access);
            error = send(tokens.accessToken().token(), to, code);
        }
        if (error != 0) {
            throw new DeliveryException("ZNS từ chối gửi (mã " + error + ")");
        }
    }

    /** @return mã lỗi của ZNS, 0 là đã nhận */
    private int send(String accessToken, String phone, String code) throws DeliveryException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("phone", phone);
        body.put("template_id", properties.otpTemplateId());
        body.put("template_data", Map.of(properties.otpParam(), code));
        // Mã theo dõi ngẫu nhiên, không gắn với học sinh: chỉ để đối chiếu với nhật ký của Zalo khi cần.
        body.put("tracking_id", UUID.randomUUID().toString().replace("-", ""));
        if (properties.developmentMode()) {
            body.put("mode", "development");
        }
        JsonNode response;
        try {
            response = api.post().header("access_token", accessToken).contentType(MediaType.APPLICATION_JSON)
                    .body(body).retrieve().body(JsonNode.class);
        } catch (RestClientException e) {
            throw new DeliveryException("Gọi ZNS lỗi: " + ZaloTokens.describe(e));
        }
        if (response == null || !response.path("error").canConvertToInt()) {
            throw new DeliveryException("Phản hồi ZNS không đọc được");
        }
        return response.path("error").asInt();
    }

    /** ZNS chỉ gửi tới SĐT Việt Nam, dạng {@code 84xxxxxxxxx}. {@code Identifier} đã chuẩn hoá về E.164. */
    static String znsPhone(String e164) throws DeliveryException {
        if (e164 == null || !e164.matches("\\+84\\d{9,10}")) {
            throw new DeliveryException("ZNS chỉ gửi được tới SĐT Việt Nam");
        }
        return e164.substring(1);
    }

    /** Cấu hình thiếu thì api không khởi động: lỗi phải lộ ngay, không đợi tới lần gửi OTP đầu tiên. */
    private static ZnsProperties required(ZnsProperties properties) {
        Map<String, String> required = new LinkedHashMap<>();
        required.put("app-id", properties.appId());
        required.put("app-secret", properties.appSecret());
        required.put("otp-template-id", properties.otpTemplateId());
        required.put("otp-param", properties.otpParam());
        required.forEach((name, value) -> {
            if (!StringUtils.hasText(value)) {
                throw new IllegalStateException("moovapp.otp.zns." + name + " bắt buộc khi moovapp.otp.sender=zns");
            }
        });
        return properties;
    }
}
