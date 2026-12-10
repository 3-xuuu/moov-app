package com.moovpark.moovapp.student;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Email RIÊNG của phụ huynh cho Parent Pulse (Nhóm 11, K7a, V104). Phụ huynh tự nhập ở chế độ phụ huynh và đồng ý nhận thư; xoá là rút đồng ý. Bản rõ ({@link Recipient}) CHỈ để đặt thư vào
 * hàng đợi email, không bao giờ ra API, log hay nơi lưu khác (AGENTS.md, quy tắc 7).
 */
public interface ParentContacts {

    /** Dạng che cho màn hình của phụ huynh. */
    record Contact(String maskedEmail, String locale, Instant consentAt) {
    }

    /** Bản rõ, chỉ cho job gửi thư. */
    record Recipient(String email, String locale, Instant consentAt) {
    }

    Optional<Contact> get(UUID studentId);

    /**
     * Đặt hay đổi email và ngôn ngữ; gọi là xác nhận đồng ý (đổi email thì mốc đồng ý cũng mới: không gửi bù cho người nhận mới).
     *
     * @throws com.moovpark.moovapp.shared.error.ApiException 400 {@code PARENT_EMAIL_INVALID}, {@code PARENT_LOCALE_INVALID}
     */
    Contact set(UUID studentId, String email, String locale);

    /** Rút đồng ý. Gọi lặp không sao. */
    void clear(UUID studentId);

    /** Học sinh (còn hoạt động) đã có email phụ huynh, theo id tăng dần sau {@code afterId}, tối đa {@code limit}. */
    List<UUID> students(UUID afterId, int limit);

    /** Người nhận của các học sinh; học sinh không có hay bị khoá thì vắng. Một câu SELECT. */
    Map<UUID, Recipient> recipients(Collection<UUID> studentIds);
}
