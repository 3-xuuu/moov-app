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

/**
 * Tài khoản học sinh: tạo ở lần OTP đầu tiên (hay bé tự tạo bằng mã thẻ, {@link ChildLogins#create}), tra bằng blind index. SĐT, email và tên đăng nhập chỉ nằm trong DB dạng mã hoá.
 */
@Service
class StudentAccounts {

    static final String PHONE_CONTEXT = "students.phone";
    static final String EMAIL_CONTEXT = "students.email";
    static final String USERNAME_CONTEXT = "students.username";

    record Account(UUID id, String locale, boolean disabled, String contact, String username, boolean mustChangePassword, boolean hasParentEmail) {
    }

    /** Email của gia đình bù cho hồ sơ con không có email riêng; đăng nhập bằng tên nằm ở {@code student_logins} (Nhóm 19). */
    private static final String SELECT_ACCOUNT = """
            SELECT s.id, s.locale, s.disabled_at IS NOT NULL AS disabled, s.phone_enc, COALESCE(s.email_enc, f.email_enc) AS email_enc, s.username_enc,
                   COALESCE(l.must_change, false) AS must_change
              FROM students s
              LEFT JOIN family_accounts f ON f.id = s.family_id
              LEFT JOIN student_logins l ON l.student_id = s.id
            """;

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
     * Trả tài khoản có sẵn, hoặc tạo mới. Hai request cùng lúc cho một email mới: {@code ON CONFLICT DO NOTHING} rồi đọc lại,
     * nên chỉ một tài khoản ra đời. Tài khoản mới chỉ tạo bằng email (plan GĐ2, Lát 0).
     */
    @Transactional(propagation = Propagation.MANDATORY)
    Account findOrCreate(Identifier identifier, String locale) {
        if (identifier.channel() != Identifier.Channel.EMAIL) {
            throw new IllegalArgumentException("Chỉ tạo tài khoản học sinh bằng email");
        }
        String idx = index(identifier);
        byte[] enc = pii.encrypt(EMAIL_CONTEXT, identifier.value());
        jdbc.sql("INSERT INTO students (email_enc, email_idx, locale) VALUES (:enc, :idx, :locale) ON CONFLICT (email_idx) DO NOTHING")
                .param("enc", enc).param("idx", idx).param("locale", locale).update();
        return findByIndex(Identifier.Channel.EMAIL, idx).orElseThrow();
    }

    /** Email bản rõ của tài khoản để gửi OTP đặt PIN (B16); rỗng nếu tài khoản cũ chỉ có SĐT. Không trả ra ngoài service. */
    @Transactional(readOnly = true)
    Optional<Identifier> emailOf(UUID studentId) {
        // Hồ sơ con thêm sau không có email riêng: dùng email của gia đình (V117).
        return jdbc.sql("SELECT COALESCE(s.email_enc, f.email_enc) AS email_enc FROM students s LEFT JOIN family_accounts f ON f.id = s.family_id WHERE s.id = :id AND COALESCE(s.email_enc, f.email_enc) IS NOT NULL")
                .param("id", studentId)
                .query((rs, i) -> new Identifier(Identifier.Channel.EMAIL, pii.decrypt(EMAIL_CONTEXT, rs.getBytes("email_enc")))).optional();
    }

    @Transactional(readOnly = true)
    Account require(UUID studentId) {
        return jdbc.sql(SELECT_ACCOUNT + "WHERE s.id = :id")
                .param("id", studentId)
                .query(this::map)
                .optional()
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Cần đăng nhập."));
    }

    private Optional<Account> findByIndex(Identifier.Channel channel, String idx) {
        String column = channel == Identifier.Channel.PHONE ? "phone_idx" : "email_idx";
        // Tên cột chọn từ enum, không từ dữ liệu người dùng.
        return jdbc.sql(SELECT_ACCOUNT + "WHERE s." + column + " = :idx")
                .param("idx", idx)
                .query(this::map)
                .optional();
    }

    private Account map(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        byte[] phone = rs.getBytes("phone_enc");
        byte[] email = rs.getBytes("email_enc");
        byte[] name = rs.getBytes("username_enc");
        String username = name == null ? null : pii.decrypt(USERNAME_CONTEXT, name);
        // Hiện cho chính học sinh dạng đã che, không trả bản rõ ra ngoài service. Bé không có email lẫn SĐT thì nhận ra mình bằng tên đăng nhập.
        String contact = phone != null
                ? new Identifier(Identifier.Channel.PHONE, pii.decrypt(PHONE_CONTEXT, phone)).masked()
                : email != null ? new Identifier(Identifier.Channel.EMAIL, pii.decrypt(EMAIL_CONTEXT, email)).masked() : username;
        return new Account(rs.getObject("id", UUID.class), rs.getString("locale"), rs.getBoolean("disabled"), contact, username, rs.getBoolean("must_change"), email != null);
    }

    private static String context(Identifier.Channel channel) {
        return channel == Identifier.Channel.PHONE ? PHONE_CONTEXT : EMAIL_CONTEXT;
    }
}
