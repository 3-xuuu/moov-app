package com.moovpark.moovapp.student.internal;

import com.moovpark.moovapp.shared.text.UiLanguages;
import com.moovpark.moovapp.shared.crypto.PiiCipher;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.student.ParentContacts;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
class ParentContactService implements ParentContacts {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(ParentContactService.class);

    /** Ngữ cảnh mã hoá (AAD): ghép chặt ciphertext với đúng cột, nên chép sang cột khác thì giải mã lỗi. */
    private static final String CONTEXT = "student_parent_contacts.email";
    /** Chỉ nhận dạng thông dụng: không dấu cách, không ký tự điều khiển, đúng một '@', miền có dấu chấm. */
    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._+-]{1,64}@[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?(?:\\.[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?)+");

    private final JdbcClient jdbc;
    private final PiiCipher cipher;
    private final com.moovpark.moovapp.platform.PlatformSettings settings;

    ParentContactService(JdbcClient jdbc, PiiCipher cipher, com.moovpark.moovapp.platform.PlatformSettings settings) {
        this.settings = settings;
        this.jdbc = jdbc;
        this.cipher = cipher;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Contact> get(UUID studentId) {
        return jdbc.sql("SELECT email_cipher, locale, consent_at FROM student_parent_contacts WHERE student_id = :student").param("student", studentId)
                .query((rs, i) -> new Contact(mask(cipher.decrypt(CONTEXT, rs.getBytes("email_cipher"))), rs.getString("locale"), rs.getObject("consent_at", OffsetDateTime.class).toInstant())).optional();
    }

    @Override
    @Transactional
    public Contact set(UUID studentId, String email, String locale) {
        String clean = email == null ? "" : email.strip();
        if (clean.length() > 254 || !EMAIL.matcher(clean).matches()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "PARENT_EMAIL_INVALID", "Email của phụ huynh không hợp lệ.");
        }
        if (!UiLanguages.isSupported(locale)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "PARENT_LOCALE_INVALID", "Ngôn ngữ nhận thư chỉ là " + String.join(", ", UiLanguages.SUPPORTED) + ".");
        }
        String normalized = clean.toLowerCase(java.util.Locale.ROOT);
        byte[] encrypted = cipher.encrypt(CONTEXT, normalized);
        // Email này chưa được xác nhận (chỉ nhập, không bấm link): giới hạn số học sinh cùng trỏ về một hộp thư để không dùng Parent Pulse (thư mang chữ do trung tâm đặt) làm thư rác tới địa chỉ lạ.
        String blind = cipher.blindIndex(CONTEXT, normalized);
        long others = jdbc.sql("SELECT count(*) FROM student_parent_contacts WHERE email_blind = :blind AND student_id <> :student").param("blind", blind).param("student", studentId).query(Long.class).single();
        if (others >= settings.getInt("parent.contacts_per_email")) {
            throw new ApiException(HttpStatus.CONFLICT, "PARENT_EMAIL_IN_USE", "Email này đã được dùng cho nhiều học sinh. Hãy dùng email khác của phụ huynh.");
        }
        // Gửi lại đúng email cũ (đổi ngôn ngữ) giữ mốc đồng ý; đổi sang email khác là đồng ý mới nên mốc mới (mốc cũ làm người nhận mới nhận bù sự kiện đã qua).
        boolean sameEmail = decryptEquals(studentId, normalized);
        jdbc.sql("""
                        INSERT INTO student_parent_contacts (student_id, email_cipher, email_blind, locale) VALUES (:student, :cipher, :blind, :locale)
                        ON CONFLICT (student_id) DO UPDATE SET email_cipher = EXCLUDED.email_cipher, email_blind = EXCLUDED.email_blind, locale = EXCLUDED.locale, updated_at = now(),
                               consent_at = CASE WHEN :same THEN student_parent_contacts.consent_at ELSE now() END""")
                .param("student", studentId).param("cipher", encrypted).param("blind", blind).param("locale", locale).param("same", sameEmail).update();
        return get(studentId).orElseThrow();
    }

    private boolean decryptEquals(UUID studentId, String normalized) {
        return jdbc.sql("SELECT email_cipher FROM student_parent_contacts WHERE student_id = :student").param("student", studentId).query((rs, i) -> rs.getBytes("email_cipher")).optional()
                .map(bytes -> cipher.decrypt(CONTEXT, bytes).equals(normalized)).orElse(false);
    }

    @Override
    @Transactional
    public void clear(UUID studentId) {
        jdbc.sql("DELETE FROM student_parent_contacts WHERE student_id = :student").param("student", studentId).update();
    }

    @Override
    @Transactional(readOnly = true)
    public List<UUID> students(UUID afterId, int limit) {
        return jdbc.sql("""
                        SELECT c.student_id FROM student_parent_contacts c
                         WHERE (CAST(:after AS uuid) IS NULL OR c.student_id > :after)
                           AND EXISTS (SELECT 1 FROM students s WHERE s.id = c.student_id AND s.disabled_at IS NULL)
                         ORDER BY c.student_id LIMIT :limit""").param("after", afterId).param("limit", limit).query(UUID.class).list();
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, Recipient> recipients(Collection<UUID> studentIds) {
        Map<UUID, Recipient> out = new HashMap<>();
        if (studentIds.isEmpty()) {
            return out;
        }
        jdbc.sql("""
                        SELECT c.student_id, c.email_cipher, c.locale, c.consent_at FROM student_parent_contacts c
                          JOIN students s ON s.id = c.student_id AND s.disabled_at IS NULL
                         WHERE c.student_id IN (:ids)""").param("ids", studentIds)
                .query((rs, i) -> {
                    UUID student = rs.getObject("student_id", UUID.class);
                    try {
                        out.put(student, new Recipient(cipher.decrypt(CONTEXT, rs.getBytes("email_cipher")), rs.getString("locale"), rs.getObject("consent_at", OffsetDateTime.class).toInstant()));
                    } catch (RuntimeException e) {
                        // Dòng không giải mã được (khoá PII đổi sau khi khôi phục DB, dữ liệu hỏng): bỏ qua dòng đó, không để một dòng chặn thư của cả trang. Chỉ ghi id học sinh, không ghi gì của email.
                        log.warn("Email phụ huynh của học sinh {} không giải mã được, bỏ qua", student);
                    }
                    return student;
                }).list();
        return out;
    }

    /** {@code a***@gmail.com}: đủ để phụ huynh nhận ra địa chỉ của mình, không đủ để người khác dùng. */
    static String mask(String email) {
        int at = email.indexOf('@');
        return at <= 0 ? "***" : email.charAt(0) + "***" + email.substring(at);
    }
}
