package com.moovpark.moovapp.student;

/**
 * Gửi OTP tới số điện thoại (plan mục 4.5: Zalo ZNS trước, lỗi thì SMS). Là cổng ra dịch vụ ngoài nên là interface; dev dùng
 * {@code LogOtpSender}. Bản gửi thật qua ZNS và SMS chưa làm (cần Zalo OA và mẫu ZNS được duyệt, plan mục 3).
 *
 * <p>OTP email không đi qua đây: nó vào {@code email_outbox} cùng transaction với lượt OTP.</p>
 */
public interface OtpSender {

    /**
     * Gọi NGOÀI transaction DB (là lời gọi HTTP, AGENTS.md mục Transaction). Có timeout kết nối và đọc.
     *
     * @param phone số E.164
     * @throws Exception nếu không gửi được bằng cả hai đường
     */
    void sendToPhone(String phone, String code, String locale) throws Exception;
}
