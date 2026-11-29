package com.moovpark.moovapp.notification.internal;

/** Gọi dịch vụ đẩy của trình duyệt. Tách ra để test và dev không gọi mạng ({@code moovapp.push.sender=log}). */
interface PushSender {

    /** SENT: dịch vụ nhận. GONE: đăng ký không còn (404, 410): xoá. RETRY: lỗi tạm thời (mạng, 429, 5xx). REJECTED: không bao giờ thành công với dòng này (400, 401, 403, 413). */
    enum Outcome {SENT, GONE, RETRY, REJECTED}

    Outcome send(String endpoint, byte[] body, String authorization, int ttlSeconds);
}
