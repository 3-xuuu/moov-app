package com.moovpark.moovapp.testsupport;

import org.springframework.jdbc.core.JdbcTemplate;

import java.security.SecureRandom;
import java.util.UUID;

/** Mã kích hoạt đã dùng, dựng thẳng trong DB: cho test chỉ cần biết em đã kích hoạt bao nhiêu mã (lượt AI miễn phí theo mã). */
public final class CodeFixtures {

    private static final String ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ";
    private static final SecureRandom RANDOM = new SecureRandom();

    private CodeFixtures() {
    }

    /** @param creditPerCode giá trung tâm đã trả cho mã; 0 là mã không trả tiền */
    public static void activated(JdbcTemplate jdbc, UUID studentId, UUID centerId, UUID courseId, int creditPerCode) {
        UUID batch = UUID.randomUUID();
        jdbc.update("INSERT INTO code_batches (id, center_id, course_id, request_id, quantity, duration_months, validity_from, course_source, credit_per_code, source_ref)"
                + " VALUES (?, ?, ?, ?, 1, 12, 'ACTIVATION', 'OWN', ?, 'test')", batch, centerId, courseId, UUID.randomUUID(), creditPerCode);
        StringBuilder code = new StringBuilder();
        for (int i = 0; i < 16; i++) {
            code.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        }
        jdbc.update("INSERT INTO activation_codes (id, center_id, batch_id, seq, code, status, activated_at, activated_by) VALUES (?, ?, ?, 1, ?, 'ACTIVATED', now(), ?)",
                UUID.randomUUID(), centerId, batch, code.toString(), studentId);
    }
}
