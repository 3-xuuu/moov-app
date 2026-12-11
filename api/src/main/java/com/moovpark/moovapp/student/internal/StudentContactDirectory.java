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
    public Map<UUID, String> masked(Collection<UUID> studentIds) {
        Map<UUID, String> masked = new HashMap<>();
        if (studentIds.isEmpty()) {
            return masked;
        }
        jdbc.sql("SELECT s.id, s.phone_enc, COALESCE(s.email_enc, f.email_enc) AS email_enc FROM students s LEFT JOIN family_accounts f ON f.id = s.family_id WHERE s.id IN (:ids)")
                .param("ids", studentIds)
                .query((rs, i) -> {
                    byte[] phone = rs.getBytes("phone_enc");
                    Identifier identifier = phone != null
                            ? new Identifier(Identifier.Channel.PHONE, pii.decrypt(StudentAccounts.PHONE_CONTEXT, phone))
                            : new Identifier(Identifier.Channel.EMAIL, pii.decrypt(StudentAccounts.EMAIL_CONTEXT, rs.getBytes("email_enc")));
                    return masked.put(rs.getObject("id", UUID.class), identifier.masked());
                })
                .list();
        return masked;
    }
}
