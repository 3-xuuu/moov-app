package com.moovpark.moovapp.payment.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.staff.CenterRole;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Cổng thanh toán riêng của trung tâm cho cửa hàng khoá (K10). Chỉ OWNER (đây là nơi tiền của phụ huynh về); trung tâm lấy từ host, không từ đường dẫn hay body.
 * Các trường bí mật CHỈ ghi (PUT nhận, không bao giờ trả lại): phản hồi là {@link GatewayAccountService.GatewayView} chỉ có "đã đặt" và 4 ký tự cuối. Danh sách ba cổng
 * trả cùng {@code GET /api/admin/payment-accounts} (trường {@code gateways}).
 */
@RestController
@RequestMapping("/api/admin/payment-accounts/gateways")
class GatewayAccountController {

    record SetVnpay(@NotBlank @Size(max = 40) String tmnCode, @NotBlank @Size(max = 300) String hashSecret) {
        /** Không để khoá lọt vào log hay thông báo lỗi nếu ai đó in record này. */
        @Override
        public String toString() {
            return "SetVnpay[]";
        }
    }

    record SetPaypal(@NotBlank @Size(max = 200) String clientId, @NotBlank @Size(max = 300) String clientSecret) {
        @Override
        public String toString() {
            return "SetPaypal[]";
        }
    }

    /** Mỗi trường để trống thì giữ giá trị đang có (restricted key đặt trước, signing secret của webhook sau). */
    record SetStripe(@Size(max = 300) String restrictedKey, @Size(max = 300) String webhookSecret) {
        @Override
        public String toString() {
            return "SetStripe[]";
        }
    }

    private final CenterAccess access;
    private final GatewayAccountService gateways;

    GatewayAccountController(CenterAccess access, GatewayAccountService gateways) {
        this.access = access;
        this.gateways = gateways;
    }

    @PutMapping("/vnpay")
    GatewayAccountService.GatewayView setVnpay(@Valid @RequestBody SetVnpay body) {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        return gateways.setVnpay(context.centerId(), context.staffId(), body.tmnCode(), body.hashSecret());
    }

    @PutMapping("/paypal")
    GatewayAccountService.GatewayView setPaypal(@Valid @RequestBody SetPaypal body) {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        return gateways.setPaypal(context.centerId(), context.staffId(), body.clientId(), body.clientSecret());
    }

    @PutMapping("/stripe")
    GatewayAccountService.GatewayView setStripe(@Valid @RequestBody SetStripe body) {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        return gateways.setStripe(context.centerId(), context.staffId(), body.restrictedKey(), body.webhookSecret());
    }

    @DeleteMapping("/{kind}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void remove(@PathVariable String kind) {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        String upper = switch (kind) {
            case "vnpay" -> GatewayAccountService.VNPAY;
            case "paypal" -> GatewayAccountService.PAYPAL;
            case "stripe" -> GatewayAccountService.STRIPE;
            default -> throw new ApiException(HttpStatus.NOT_FOUND, "GATEWAY_NOT_FOUND", "Không có cổng này.");
        };
        gateways.remove(context.centerId(), context.staffId(), upper);
    }
}
