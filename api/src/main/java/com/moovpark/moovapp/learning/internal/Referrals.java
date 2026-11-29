package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.code.StudentEnrollments;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Mời bạn (B23, V63). Mỗi em có một mã mời ở mỗi trung tâm (sinh lúc em mở màn mời bạn lần đầu); link {@code <slug>.app.moovpark.com/moi/<mã>} ghi mã vào cookie, và SAU khi bạn kích hoạt mã
 * đầu tiên ở trung tâm, app gọi {@link #claim}. Khi bạn học xong bài học đầu tiên ({@link #onLessonDone}, trong transaction nộp bài), cả hai nhận {@code referral.energy}.
 *
 * <p>Chống cày: không tự mời mình; một bạn chỉ được mời một lần ở mỗi trung tâm (UNIQUE); chỉ mời được bạn CHƯA học gì ({@code student_stats.activities_completed = 0}), nên tài khoản
 * đã học từ trước không đổi người mời để lấy thưởng; mỗi em tối đa {@code referral.max_per_month} lượt mời mỗi tháng (đếm lúc bạn dùng mã, theo giờ trung tâm, tuần tự hoá bằng khoá dòng mã
 * mời); hạn mức dùng mã theo em. Thưởng cộng MỘT lần, ở câu UPDATE {@code PENDING} thành {@code COMPLETED}, khoá sổ {@code referral:<id>}.</p>
 *
 * <p>Không cho hai em mời nhau (vòng 2): hoàn thành một lượt mời khoá dòng thống kê của bạn rồi của người mời; hai lượt ngược chiều hoàn thành cùng lúc sẽ khoá chéo (deadlock). Vòng dài hơn
 * (A mời B, B mời C, C mời A) cần cả ba hoàn thành đúng cùng lúc; Postgres huỷ một transaction và lần nộp thử lại sẽ thành công, nên không chặn thêm.</p>
 */
@Service
class Referrals {

    private static final String ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
    private static final Pattern CODE = Pattern.compile("[A-Z2-9]{8}");
    private static final int CODE_ATTEMPTS = 8;
    private static final int LIST_LIMIT = 100;

    /** @param nickname null nếu bạn chưa đặt biệt danh; @param status PENDING (chờ bạn học xong bài đầu tiên) hoặc COMPLETED */
    record ReferralInviteView(String nickname, String status, Instant createdAt) {
    }

    /** @param code mã mời của em (web dựng link {@code /moi/<mã>}); @param usedThisMonth số lượt mời đã dùng trong tháng này (tính cả lượt đang chờ) */
    record ReferralView(String code, int energyPerInvite, int maxPerMonth, int usedThisMonth, List<ReferralInviteView> invited) {
    }

    /** @param energy năng lượng mỗi bên sẽ nhận khi em học xong bài học đầu tiên */
    record ReferralClaimView(int energy) {
    }

    private final JdbcClient jdbc;
    private final PlatformSettings settings;
    private final RateLimiter limiter;
    private final StudentEnrollments enrollments;
    private final CenterLookup centers;
    private final EnergyLedger ledger;
    private final TransactionTemplate tx;
    private final SecureRandom random = new SecureRandom();

    Referrals(JdbcClient jdbc, PlatformSettings settings, RateLimiter limiter, StudentEnrollments enrollments, CenterLookup centers, EnergyLedger ledger,
              TransactionTemplate tx) {
        this.jdbc = jdbc;
        this.settings = settings;
        this.limiter = limiter;
        this.enrollments = enrollments;
        this.centers = centers;
        this.ledger = ledger;
        this.tx = tx;
    }

    /** Mã mời, số lượt đã dùng và danh sách bạn đã mời (chỉ biệt danh và trạng thái). Sinh mã lần đầu. */
    @Transactional
    ReferralView view(UUID studentId, UUID centerId) {
        requireProfile(studentId, centerId);
        String code = code(studentId, centerId);
        List<ReferralInviteView> invited = jdbc.sql("""
                        SELECT s.nickname, r.status, r.created_at
                          FROM referrals r
                          LEFT JOIN student_stats s ON s.student_id = r.invitee_id AND s.center_id = r.center_id
                         WHERE r.center_id = :center AND r.inviter_id = :student
                         ORDER BY r.created_at DESC LIMIT :limit""")
                .param("center", centerId).param("student", studentId).param("limit", LIST_LIMIT)
                .query((rs, i) -> new ReferralInviteView(rs.getString("nickname"), rs.getString("status"), rs.getObject("created_at", OffsetDateTime.class).toInstant())).list();
        return new ReferralView(code, settings.getInt("referral.energy"), settings.getInt("referral.max_per_month"), usedThisMonth(studentId, centerId), invited);
    }

    /**
     * Bạn dùng mã mời. Chỉ sau khi bạn đã kích hoạt khoá ở trung tâm và chưa học gì.
     *
     * @throws ApiException 404 {@code PROFILE_NOT_FOUND}, 429 {@code RATE_LIMITED}, 404 {@code REFERRAL_CODE_INVALID} (mã sai hay của trung tâm khác: không phân biệt),
     *                      400 {@code REFERRAL_SELF}, 409 {@code REFERRAL_TOO_LATE}, 409 {@code REFERRAL_CYCLE}, 409 {@code REFERRAL_LIMIT}, 409 {@code REFERRAL_ALREADY_USED}
     */
    ReferralClaimView claim(UUID inviteeId, UUID centerId, String rawCode) {
        requireProfile(inviteeId, centerId);
        // Hạn mức NGOÀI transaction của việc dùng mã: RateLimiter chạy trong transaction của người gọi, nên mã sai (ApiException, rollback) sẽ cuốn theo lượt đếm và không ai bị chặn dò mã.
        limiter.check(RateLimiter.key("referral-claim", inviteeId + ":" + centerId), settings.getInt("referral.claims_per_hour"), Duration.ofHours(1));
        return tx.execute(status -> claimInTransaction(inviteeId, centerId, rawCode));
    }

    private ReferralClaimView claimInTransaction(UUID inviteeId, UUID centerId, String rawCode) {
        String code = rawCode == null ? "" : rawCode.trim().toUpperCase(Locale.ROOT);
        if (!CODE.matcher(code).matches()) {
            throw invalid();
        }
        UUID inviterId = jdbc.sql("SELECT student_id FROM referral_codes WHERE center_id = :center AND code = :code").param("center", centerId).param("code", code)
                .query(UUID.class).optional().orElseThrow(Referrals::invalid);
        if (inviterId.equals(inviteeId)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "REFERRAL_SELF", "Em không tự mời chính mình được.");
        }
        int completed = jdbc.sql("SELECT activities_completed FROM student_stats WHERE student_id = :student AND center_id = :center").param("student", inviteeId).param("center", centerId)
                .query(Integer.class).optional().orElse(0);
        if (completed > 0) {
            throw new ApiException(HttpStatus.CONFLICT, "REFERRAL_TOO_LATE", "Em đã học rồi nên không dùng mã mời được nữa.");
        }
        boolean cycle = jdbc.sql("SELECT EXISTS (SELECT 1 FROM referrals WHERE center_id = :center AND invitee_id = :inviter AND inviter_id = :invitee)")
                .param("center", centerId).param("inviter", inviterId).param("invitee", inviteeId).query(Boolean.class).single();
        if (cycle) {
            throw new ApiException(HttpStatus.CONFLICT, "REFERRAL_CYCLE", "Bạn này đã được em mời rồi, nên không mời lại em được.");
        }
        // Tuần tự hoá các lượt dùng mã của CÙNG một người mời: hai bạn dùng mã cùng lúc không cùng lọt qua phép đếm trần.
        jdbc.sql("SELECT 1 FROM referral_codes WHERE student_id = :inviter AND center_id = :center FOR UPDATE").param("inviter", inviterId).param("center", centerId).query(Integer.class).single();
        if (usedThisMonth(inviterId, centerId) >= settings.getInt("referral.max_per_month")) {
            throw new ApiException(HttpStatus.CONFLICT, "REFERRAL_LIMIT", "Bạn này đã mời đủ số lượt trong tháng này.");
        }
        int inserted = jdbc.sql("INSERT INTO referrals (center_id, inviter_id, invitee_id) VALUES (:center, :inviter, :invitee) ON CONFLICT (center_id, invitee_id) DO NOTHING")
                .param("center", centerId).param("inviter", inviterId).param("invitee", inviteeId).update();
        if (inserted == 0) {
            throw new ApiException(HttpStatus.CONFLICT, "REFERRAL_ALREADY_USED", "Em đã dùng một mã mời ở trung tâm này rồi.");
        }
        return new ReferralClaimView(settings.getInt("referral.energy"));
    }

    /**
     * Bạn vừa học xong một bài học: nếu bạn có lượt mời đang chờ thì hoàn thành nó và thưởng cho cả hai. Chạy trong transaction nộp bài ({@code Gamification.courseProgress}); câu UPDATE có
     * điều kiện {@code status = 'PENDING'} là câu chiếm, nên hai lần nộp song song hay làm lại bài không thưởng hai lần.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    void onLessonDone(UUID inviteeId, UUID centerId) {
        int energy = settings.getInt("referral.energy");
        UUID[] completed = jdbc.sql("""
                        UPDATE referrals SET status = 'COMPLETED', completed_at = now(), energy = :energy
                         WHERE center_id = :center AND invitee_id = :invitee AND status = 'PENDING' RETURNING id, inviter_id""")
                .param("energy", energy).param("center", centerId).param("invitee", inviteeId)
                .query((rs, i) -> new UUID[]{rs.getObject("id", UUID.class), rs.getObject("inviter_id", UUID.class)}).optional().orElse(null);
        if (completed == null || energy <= 0) {
            return;
        }
        UUID referralId = completed[0];
        UUID inviterId = completed[1];
        // Người mời có thể chưa có dòng thống kê (mới chỉ mở màn mời bạn): EnergyLedger cộng vào dòng đó.
        jdbc.sql("INSERT INTO student_stats (student_id, center_id) VALUES (:student, :center) ON CONFLICT (student_id, center_id) DO NOTHING").param("student", inviterId).param("center", centerId).update();
        ledger.apply(inviteeId, centerId, EnergyLedger.Kind.REFERRAL, energy, "referral:" + referralId);
        ledger.apply(inviterId, centerId, EnergyLedger.Kind.REFERRAL, energy, "referral:" + referralId);
    }

    /** Mã mời của em ở trung tâm này; chưa có thì sinh. Sinh trùng mã (hiếm: 31^8) hay hai request song song cùng sinh thì thử lại. */
    private String code(UUID studentId, UUID centerId) {
        for (int attempt = 0; attempt < CODE_ATTEMPTS; attempt++) {
            String existing = jdbc.sql("SELECT code FROM referral_codes WHERE student_id = :student AND center_id = :center").param("student", studentId).param("center", centerId)
                    .query(String.class).optional().orElse(null);
            if (existing != null) {
                return existing;
            }
            jdbc.sql("INSERT INTO referral_codes (student_id, center_id, code) VALUES (:student, :center, :code) ON CONFLICT DO NOTHING")
                    .param("student", studentId).param("center", centerId).param("code", newCode()).update();
        }
        throw new IllegalStateException("Không sinh được mã mời không trùng sau " + CODE_ATTEMPTS + " lần thử");
    }

    private int usedThisMonth(UUID inviterId, UUID centerId) {
        ZoneId zone = centers.learningSettings(centerId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm.")).zone();
        OffsetDateTime monthStart = java.time.LocalDate.now(zone).withDayOfMonth(1).atStartOfDay(zone).toOffsetDateTime();
        return jdbc.sql("SELECT count(*) FROM referrals WHERE center_id = :center AND inviter_id = :inviter AND created_at >= :from")
                .param("center", centerId).param("inviter", inviterId).param("from", monthStart).query(Integer.class).single();
    }

    private void requireProfile(UUID studentId, UUID centerId) {
        if (enrollments.list(studentId, centerId).isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "PROFILE_NOT_FOUND", "Em chưa có khoá học nào ở trung tâm này.");
        }
    }

    private String newCode() {
        StringBuilder code = new StringBuilder();
        for (int i = 0; i < 8; i++) {
            code.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        return code.toString();
    }

    private static ApiException invalid() {
        return new ApiException(HttpStatus.NOT_FOUND, "REFERRAL_CODE_INVALID", "Mã mời không đúng.");
    }
}
