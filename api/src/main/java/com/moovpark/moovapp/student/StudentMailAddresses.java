package com.moovpark.moovapp.student;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/**
 * Email BẢN RÕ của tài khoản học sinh, chỉ để đặt thư vào hàng đợi ({@code notification.EmailOutbox}) cho việc hệ thống tự gửi (nhắc khoá sắp
 * hết hạn). Khác {@link StudentContacts} (dạng che, cho giáo viên): bản rõ này KHÔNG được trả ra API, ghi log hay lưu ở đâu ngoài hàng
 * đợi email (AGENTS.md, quy tắc 7: dữ liệu của trẻ em).
 */
public interface StudentMailAddresses {

    /** @param locale ngôn ngữ email của em: vi hoặc en */
    record Recipient(String email, String locale) {
    }

    /**
     * Người nhận của từng học sinh, một câu SELECT cho cả danh sách. Tài khoản chỉ có SĐT (tài khoản cũ trước Lát 0), đã bị khoá, hay không
     * tồn tại thì vắng trong kết quả.
     */
    Map<UUID, Recipient> forEmail(Collection<UUID> studentIds);
}
