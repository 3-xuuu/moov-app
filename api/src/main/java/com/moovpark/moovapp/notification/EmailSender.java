package com.moovpark.moovapp.notification;

/**
 * Cổng gửi email. Dev dùng {@code LogEmailSender}, test dùng bản ghi lại. Bản SMTP (dùng SMTP có sẵn của MoovPark,
 * plan mục 4.2) làm cùng đăng ký trung tâm, là chỗ đầu tiên cần gửi email thật. Chưa có bản nào cho prod thì api
 * không khởi động: thà báo lỗi ngay còn hơn nuốt email.
 *
 * <p>Ném exception khi gửi lỗi: worker sẽ thử lại với thời gian chờ tăng dần.</p>
 */
public interface EmailSender {

    void send(OutgoingEmail email) throws Exception;
}
