package com.moovpark.moovapp.student.internal;

import com.moovpark.moovapp.shared.crypto.PiiCipher;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

/** Tài khoản học sinh: tạo ở lần OTP đầu tiên, tra bằng blind index. SĐT và email chỉ nằm trong DB dạng mã hoá. */
@Service
class StudentAccounts {

    static final String PHONE_CONTEXT = "students.phone";
    static final String EMAIL_CONTEXT = "students.email";

    record Account(UUID id, String locale, boolean disabled, String contact) {
    }

    private final JdbcClient jdbc;
    private final PiiCipher pii;

    StudentAccounts(JdbcClient jdbc, PiiCipher pii) {
        this.jdbc = jdbc;
        this.pii = pii;
    }

    /** Blind index của giá trị đã chuẩn hoá, dùng chung cho tài khoản và OTP. */
    String index(Identifier identifier) {
        return pii.blindIndex(context(identifier.channel()), identifier.value());
    }

    /**
     * Trả tài khoản có sẵn, hoặc tạo mới. Hai request cùng lúc cho một SĐT mới: {@code ON CONFLICT DO NOTHING} rồi đọc lại,
     * nên chỉ một tài khoản ra đời.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    Account findOrCreate(Identifier identifier, String locale) {
        String idx = index(identifier);
        byte[] enc = pii.encrypt(context(identifier.channel()), identifier.value());
        if (identifier.channel() == Identifier.Channel.PHONE) {
            jdbc.sql("INSERT INTO students (phone_enc, phone_idx, locale) VALUES (:enc, :idx, :locale) ON CONFLICT (phone_idx) DO NOTHING")
                    .param("enc", enc).param("idx", idx).param("locale", locale).update();
        } else {
            jdbc.sql("INSERT INTO students (email_enc, email_idx, locale) VALUES (:enc, :idx, :locale) ON CONFLICT (email_idx) DO NOTHING")
                    .param("enc", enc).param("idx", idx).param("locale", locale).update();
        }
        return findByIndex(identifier.channel(), idx).orElseThrow();
    }

    @Transactional(readOnly = true)
    Account require(UUID studentId) {
        return jdbc.sql("SELECT id, locale, disabled_at IS NOT NULL AS disabled, phone_enc, email_enc FROM students WHERE id = :id")
                .param("id", studentId)
                .query(this::map)
                .optional()
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Cần đăng nhập."));
    }

    private Optional<Account> findByIndex(Identifier.Channel channel, String idx) {
        String column = channel == Identifier.Channel.PHONE ? "phone_idx" : "email_idx";
        // Tên cột chọn từ enum, không từ dữ liệu người dùng.
        return jdbc.sql("SELECT id, locale, disabled_at IS NOT NULL AS disabled, phone_enc, email_enc FROM students WHERE " + column + " = :idx")
                .param("idx", idx)
                .query(this::map)
                .optional();
    }

    private Account map(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        byte[] phone = rs.getBytes("phone_enc");
        byte[] email = rs.getBytes("email_enc");
        // Hiện cho chính học sinh dạng đã che, không trả bản rõ ra ngoài service.
        String contact = phone != null
                ? new Identifier(Identifier.Channel.PHONE, pii.decrypt(PHONE_CONTEXT, phone)).masked()
                : new Identifier(Identifier.Channel.EMAIL, pii.decrypt(EMAIL_CONTEXT, email)).masked();
        return new Account(rs.getObject("id", UUID.class), rs.getString("locale"), rs.getBoolean("disabled"), contact);
    }

    private static String context(Identifier.Channel channel) {
        return channel == Identifier.Channel.PHONE ? PHONE_CONTEXT : EMAIL_CONTEXT;
    }
}
