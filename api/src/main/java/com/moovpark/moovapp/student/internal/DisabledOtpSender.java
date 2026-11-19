package com.moovpark.moovapp.student.internal;

import com.moovpark.moovapp.student.OtpSender;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Tắt OTP tới SĐT ({@code moovapp.otp.sender=off}): prod chạy được khi chưa có Zalo OA và mẫu ZNS được duyệt. Học sinh nhập
 * SĐT nhận 400 {@code PHONE_LOGIN_DISABLED} (kiểm ở {@code OtpService} trước khi tạo mã), đăng nhập bằng email vẫn chạy.
 */
@Component
@ConditionalOnProperty(name = "moovapp.otp.sender", havingValue = "off")
class DisabledOtpSender implements OtpSender {

    @Override
    public boolean phoneEnabled() {
        return false;
    }

    @Override
    public void sendToPhone(String phone, String code, String locale) throws DeliveryException {
        throw new DeliveryException("OTP tới SĐT đang tắt (moovapp.otp.sender=off)");
    }
}
