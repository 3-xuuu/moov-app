package com.moovpark.moovapp.student.internal;

import com.moovpark.moovapp.student.OtpSender;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * In OTP ra log để thử ở máy dev. Đây là chỗ DUY NHẤT được ghi OTP và SĐT ra log (AGENTS.md, quy tắc 7): chỉ dùng ở dev, test
 * và VM load test, không bao giờ bật ở prod. Chỉ tạo khi {@code moovapp.otp.sender=log}.
 */
@Component
@ConditionalOnProperty(name = "moovapp.otp.sender", havingValue = "log")
class LogOtpSender implements OtpSender {

    private static final Logger log = LoggerFactory.getLogger(LogOtpSender.class);

    @Override
    public void sendToPhone(String phone, String code, String locale) {
        log.warn("[DEV] OTP gửi tới {}: {}", phone, code);
    }
}
