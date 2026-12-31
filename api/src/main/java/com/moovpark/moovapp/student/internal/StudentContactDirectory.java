package com.moovpark.moovapp.student.internal;

import com.moovpark.moovapp.shared.crypto.PiiCipher;
import com.moovpark.moovapp.student.StudentContacts;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Giải mã rồi che SĐT hoặc email của học sinh để hiện cho giáo viên. Bản rõ chỉ nằm trong bộ nhớ trong lúc che. */
@Service
class StudentContactDirectory implements StudentContacts {

    private final JdbcClient jdbc;
    private final PiiCipher pii;

    StudentContactDirectory(JdbcClient jdbc, PiiCipher pii) {
        this.jdbc = jdbc;
        this.pii = pii;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, String> maskedEmails(Collection<UUID> studentIds) {
        Map<UUID, String> masked = new HashMap<>();
        if (studentIds.isEmpty()) {
            return masked;
        }
        jdbc.sql("SELECT s.id, COALESCE(s.email_enc, f.email_enc) AS email_enc FROM students s LEFT JOIN family_accounts f ON f.id = s.family_id WHERE s.id IN (:ids) AND COALESCE(s.email_enc, f.email_enc) IS NOT NULL").param("ids", studentIds)
                .query((rs, i) -> masked.put(rs.getObject("id", UUID.class), new Identifier(Identifier.Channel.EMAIL, pii.decrypt(StudentAccounts.EMAIL_CONTEXT, rs.getBytes("email_enc"))).masked()))
                .list();
        return masked;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, String> masked(UUID centerId, Collection<UUID> studentIds) {
        Map<UUID, String> masked = new HashMap<>();
        if (studentIds.isEmpty()) {
            return masked;
        }
        jdbc.sql("""
                        SELECT s.id, s.phone_enc, COALESCE(s.email_enc, f.email_enc) AS email_enc, s.username_enc, l.created_center_id
                          FROM students s
                          LEFT JOIN family_accounts f ON f.id = s.family_id
                          LEFT JOIN student_logins l ON l.student_id = s.id
                         WHERE s.id IN (:ids)""")
                .param("ids", studentIds)
                .query((rs, i) -> {
                    UUID id = rs.getObject("id", UUID.class);
                    byte[] phone = rs.getBytes("phone_enc");
                    byte[] email = rs.getBytes("email_enc");
                    byte[] username = rs.getBytes("username_enc");
                    if (phone != null) {
                        masked.put(id, new Identifier(Identifier.Channel.PHONE, pii.decrypt(StudentAccounts.PHONE_CONTEXT, phone)).masked());
                    } else if (email != null) {
                        masked.put(id, new Identifier(Identifier.Channel.EMAIL, pii.decrypt(StudentAccounts.EMAIL_CONTEXT, email)).masked());
                    } else if (username != null) {
                        // Bé chưa có email bố mẹ (Nhóm 19): tên đăng nhập là cách duy nhất giáo viên nhận ra em để đặt lại mật khẩu. Tên này do app gợi ý, không phải tên thật.
                        // Chỉ trung tâm nơi bé tự tạo thấy nguyên: biết tên là thử được mật khẩu.
                        String name = pii.decrypt(StudentAccounts.USERNAME_CONTEXT, username);
                        masked.put(id, centerId.equals(rs.getObject("created_center_id", UUID.class)) ? name : maskedUsername(name));
                    }
                    return null;
                })
                .list();
        return masked;
    }

    /** Hai ký tự đầu, và hai ký tự cuối nếu còn giấu được ít nhất ba: tên 4 ký tự mà hiện cả hai đầu là hiện hết. */
    static String maskedUsername(String name) {
        return name.substring(0, 2) + "***" + (name.length() >= 7 ? name.substring(name.length() - 2) : "");
    }
}
