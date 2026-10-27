package com.moovpark.moovapp.notification;

/**
 * Cổng gửi email, chọn bằng {@code moovapp.email.sender}: {@code smtp} (mặc định, prod), {@code log} (dev, in ra log),
 * test dùng bản ghi lại. Không có bản nào thì api không khởi động: thà báo lỗi ngay còn hơn nuốt email.
 *
 * <p>Ném exception khi gửi lỗi: worker sẽ thử lại với thời gian chờ tăng dần.</p>
 */
public interface EmailSender {

    void send(OutgoingEmail email) throws Exception;
}
