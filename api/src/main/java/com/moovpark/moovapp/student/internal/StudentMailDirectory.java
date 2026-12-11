package com.moovpark.moovapp.student.internal;

import com.moovpark.moovapp.shared.crypto.PiiCipher;
import com.moovpark.moovapp.student.StudentMailAddresses;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Giải mã email của học sinh cho việc gửi thư của hệ thống. Bản rõ chỉ nằm trong bộ nhớ của lời gọi. */
@Service
class StudentMailDirectory implements StudentMailAddresses {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(StudentMailDirectory.class);

    private final JdbcClient jdbc;
    private final PiiCipher pii;

    StudentMailDirectory(JdbcClient jdbc, PiiCipher pii) {
        this.jdbc = jdbc;
        this.pii = pii;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, Recipient> forEmail(Collection<UUID> studentIds) {
        Map<UUID, Recipient> out = new HashMap<>();
        if (studentIds.isEmpty()) {
            return out;
        }
        // Hồ sơ con thêm sau (V117) không có email riêng: thư của em gửi tới email của gia đình.
        jdbc.sql("""
                        SELECT s.id, COALESCE(s.email_enc, f.email_enc) AS email_enc, s.locale
                          FROM students s LEFT JOIN family_accounts f ON f.id = s.family_id
                         WHERE s.id IN (:ids) AND COALESCE(s.email_enc, f.email_enc) IS NOT NULL AND s.disabled_at IS NULL""")
                .param("ids", studentIds)
                .query((rs, i) -> {
                    UUID id = rs.getObject("id", UUID.class);
                    try {
                        out.put(id, new Recipient(pii.decrypt(StudentAccounts.EMAIL_CONTEXT, rs.getBytes("email_enc")), rs.getString("locale")));
                    } catch (RuntimeException e) {
                        // Một email hỏng (sai khoá sau khi khôi phục DB, dữ liệu bị sửa) không được làm hỏng cả lô: em đó chỉ không có email. Không ghi
                        // địa chỉ, không ghi nguyên nhân của PiiCipher (có thể chứa dữ liệu); id học sinh là đủ để điều tra.
                        log.warn("Không giải mã được email của học sinh {}, bỏ qua", id);
                    }
                    return null;
                })
                .list();
        return out;
    }
}
