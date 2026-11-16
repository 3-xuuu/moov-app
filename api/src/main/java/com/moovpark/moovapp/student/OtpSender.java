package com.moovpark.moovapp.student;

/**
 * Gửi OTP tới số điện thoại (plan mục 4.5: Zalo ZNS trước, lỗi thì SMS). Là cổng ra dịch vụ ngoài nên là interface; prod dùng
 * {@code ZnsOtpSender}, dev dùng {@code LogOtpSender}. SMS dự phòng chưa làm (plan mục 6, dòng 9+).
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

    /**
     * Không gửi được, kèm lý do để người vận hành đọc trong log (mã lỗi của nhà cung cấp, cấu hình thiếu). Thông báo KHÔNG
     * BAO GIỜ chứa SĐT, mã OTP hay token: {@code OtpService} ghi nó ra log, còn exception loại khác chỉ ghi tên lớp.
     */
    class DeliveryException extends Exception {

        public DeliveryException(String safeMessage) {
            super(safeMessage);
        }
    }
}
