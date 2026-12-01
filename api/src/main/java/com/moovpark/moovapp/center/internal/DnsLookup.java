package com.moovpark.moovapp.center.internal;

import java.util.List;

/**
 * Truy vấn DNS để xác minh tên miền riêng (C5). CHỈ DNS: không bao giờ kết nối HTTP hay TCP tới host người dùng nhập (chống SSRF). Tách thành interface để test thay bằng bản giả.
 */
interface DnsLookup {

    /** Không tra được DNS (hết thời hạn chờ, máy chủ DNS không trả lời): KHÁC "không có bản ghi". Kiểm lại định kỳ bỏ qua lượt này thay vì tính là thất bại. */
    class UnavailableException extends RuntimeException {
        UnavailableException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /** Nội dung các bản ghi TXT của {@code name} (mỗi bản ghi một chuỗi, đã nối các đoạn, bỏ dấu nháy); rỗng nếu không có bản ghi (kể cả tên không tồn tại). @throws UnavailableException khi không tra được (hết thời hạn, máy chủ DNS lỗi) */
    List<String> txt(String name);

    /** Địa chỉ IP (dạng chuỗi) mà {@code host} phân giải ra, đã đi theo CNAME; rỗng nếu không phân giải được. */
    List<String> addresses(String host);
}
