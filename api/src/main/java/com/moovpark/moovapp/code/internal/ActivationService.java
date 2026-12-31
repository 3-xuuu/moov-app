package com.moovpark.moovapp.code.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.code.StudentEnrollments;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.content.CourseCatalog;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.student.StudentProfiles;
import com.moovpark.moovapp.student.StudentSignIn;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Học sinh nhập mã kích hoạt (Câu 6–11, plan mục 4.7). Mã phải thuộc trung tâm của subdomain đang mở; đổi trạng thái bằng
 * một câu {@code UPDATE ... WHERE status = 'AVAILABLE'} nên hai người nhập cùng một mã thì chỉ một người thành công.
 */
@Service
class ActivationService {

    /** Sai tối đa 5 lần trong 15 phút, tính theo học sinh và theo IP (plan mục 4.7). */
    /** Lỗi đoán mã. Các lỗi khác (chưa đồng ý điều khoản, trung tâm đã đóng) không phải đoán mã nên không tính. */
    private static final Set<String> GUESS_ERRORS = Set.of("CODE_INVALID", "CODE_ALREADY_USED", "CODE_CANCELLED", "CODE_EXPIRED");

    record Activated(UUID courseId, String courseTitle, String centerName, Instant accessStart, Instant accessEnd, boolean renewed) {
    }

    /** Tài khoản bé vừa tự tạo bằng mã thẻ (Nhóm 19) và quyền học vừa kích hoạt. */
    record Registration(UUID studentId, Activated activated) {
    }

    record Enrollment(UUID courseId, String courseTitle, Instant accessStart, Instant accessEnd, boolean expired) {
    }

    record Context(String termsVersion, boolean termsAccepted) {
    }

    private record Consumed(UUID codeId, UUID batchId, UUID courseId, int months, String validityFrom, Instant batchExpiresAt, boolean aiBuddy, Integer aiBuddyCap, boolean trial) {
    }

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final RateLimiter limiter;
    private final CenterLookup centers;
    private final CourseCatalog catalog;
    private final StudentProfiles profiles;
    private final AuditLog audit;
    private final PlatformSettings settings;
    private final StudentEnrollments enrollments;
    private final StudentSignIn accounts;

    ActivationService(JdbcClient jdbc, TransactionTemplate tx, RateLimiter limiter, CenterLookup centers, CourseCatalog catalog,
                      StudentProfiles profiles, AuditLog audit, PlatformSettings settings, StudentEnrollments enrollments, StudentSignIn accounts) {
        this.accounts = accounts;
        this.enrollments = enrollments;
        this.settings = settings;
        this.jdbc = jdbc;
        this.tx = tx;
        this.limiter = limiter;
        this.centers = centers;
        this.catalog = catalog;
        this.profiles = profiles;
        this.audit = audit;
    }

    Context context(UUID studentId, String slug) {
        CenterLookup.CenterRef center = requireCenter(slug);
        return new Context(profiles.currentTermsVersion(), profiles.hasAcceptedCurrentTerms(studentId, center.id()));
    }

    /**
     * @param acceptTerms học sinh tick đồng ý Điều khoản và Chính sách bảo mật. Bắt buộc ở lần đầu vào trung tâm này, và khi
     *                    phiên bản Điều khoản đổi
     * @param confirmRenew học sinh đã xác nhận gia hạn khoá sắp hết hạn (trong cửa sổ gia hạn, {@link StudentEnrollments#held}). Không xác nhận thì mã KHÔNG bị dùng
     *                     (transaction rollback, mã trở lại AVAILABLE) và trả 409 {@code COURSE_ALREADY_ACTIVE} kèm hạn hiện tại và hạn mới
     * @throws ApiException 429 {@code ACTIVATION_LOCKED}, 404 {@code CODE_INVALID}, 409 {@code CODE_ALREADY_USED},
     *                      {@code CODE_CANCELLED}, {@code CODE_EXPIRED}, {@code CENTER_NOT_ACTIVE},
     *                      {@code COURSE_NOT_AVAILABLE}, {@code COURSE_ALREADY_OWNED} (còn hạn dài, xác nhận cũng không dùng được),
     *                      {@code COURSE_ALREADY_ACTIVE}, 400 {@code TERMS_REQUIRED}
     */
    Activated activate(UUID studentId, String slug, String rawCode, boolean acceptTerms, boolean confirmRenew, String clientIp) {
        // Các bộ đếm chạy NGOÀI transaction: thất bại rollback transaction kích hoạt nhưng lượt sai vẫn được tính.
        int maxFailures = settings.getInt("code.activation_max_failures");
        Duration failureWindow = Duration.ofMinutes(settings.getInt("code.activation_failure_window_minutes"));
        String studentKey = "code-activate-fail:student:" + studentId;
        String ipKey = RateLimiter.key("code-activate-fail:ip", clientIp);
        // Theo học sinh: GIỮ chỗ trước khi thử, một câu UPDATE nguyên tử. Hỏi "đã quá chưa" rồi mới đếm sau khi sai thì 200
        // request song song đều qua cửa trước khi lượt nào được tính. Thử đúng hoặc lỗi không phải đoán mã thì trả chỗ.
        if (!limiter.tryAcquire(studentKey, maxFailures, failureWindow)) {
            throw locked();
        }
        // Theo IP: chỉ hỏi trước, đếm sau khi sai. Giữ chỗ ở đây sẽ khoá cả lớp học kích hoạt đúng cùng lúc qua một router.
        if (limiter.isExceeded(ipKey, maxFailures, failureWindow)) {
            limiter.release(studentKey);
            throw locked();
        }
        try {
            Activated activated = tx.execute(status -> doActivate(studentId, slug, rawCode, acceptTerms, confirmRenew));
            limiter.release(studentKey);
            return activated;
        } catch (ApiException e) {
            if (GUESS_ERRORS.contains(e.code())) {
                limiter.tryAcquire(ipKey, maxFailures, failureWindow);
            } else {
                limiter.release(studentKey);
            }
            throw e;
        } catch (RuntimeException e) {
            limiter.release(studentKey);
            throw e;
        }
    }

    /**
     * Bé chưa có tài khoản tự tạo bằng mã thẻ (Nhóm 19): tạo tài khoản và kích hoạt mã là MỘT transaction, lỗi ở đâu thì không còn tài khoản và mã vẫn AVAILABLE. Mã được kiểm và khoá TRƯỚC khi kiểm
     * trùng tên: người không có mã không dò được tên nào đã có người dùng. Lượt đoán mã sai đếm theo IP, chung bộ đếm với {@link #activate}.
     *
     * @throws ApiException 400 {@code USERNAME_INVALID}, {@code PASSWORD_WEAK}, {@code TERMS_REQUIRED}; lỗi mã như {@link #activate}; 409 {@code USERNAME_TAKEN}; 429 {@code RATE_LIMITED}
     */
    Registration register(String slug, String rawCode, String username, String password, boolean acceptTerms, String locale, String clientIp) {
        accounts.requireValidCredentials(username, password);
        if (!acceptTerms) {
            // Tài khoản mới luôn là lần đầu vào trung tâm, nên luôn phải tick.
            throw termsRequired();
        }
        int maxFailures = settings.getInt("code.activation_max_failures");
        Duration failureWindow = Duration.ofMinutes(settings.getInt("code.activation_failure_window_minutes"));
        String ipKey = RateLimiter.key("code-activate-fail:ip", clientIp);
        if (limiter.isExceeded(ipKey, maxFailures, failureWindow)) {
            throw locked();
        }
        try {
            return accounts.limitTakenUsernames(clientIp, () -> tx.execute(status -> {
                CenterLookup.CenterRef center = requireActiveCenter(slug);
                lockUsable(center.id(), normalize(rawCode).orElseThrow(this::invalid));
                UUID studentId = accounts.createAccount(username, password, locale, center.id());
                return new Registration(studentId, doActivate(studentId, slug, rawCode, true, false));
            }));
        } catch (ApiException e) {
            if (GUESS_ERRORS.contains(e.code())) {
                limiter.tryAcquire(ipKey, maxFailures, failureWindow);
            }
            throw e;
        }
    }

    /** Kiểm mã còn dùng được và giữ khoá dòng mã tới hết transaction: người thứ hai nhập cùng mã đợi ở đây rồi thấy mã đã dùng. */
    private void lockUsable(UUID centerId, String code) {
        jdbc.sql("""
                        SELECT c.id FROM activation_codes c JOIN code_batches b ON b.id = c.batch_id
                         WHERE c.code = :code AND c.center_id = :center AND c.status = 'AVAILABLE' AND (b.expires_at IS NULL OR b.expires_at > now())
                           FOR UPDATE OF c""")
                .param("code", code).param("center", centerId).query(UUID.class).optional()
                .orElseThrow(() -> whyNotUsable(centerId, code));
    }

    private CenterLookup.CenterRef requireActiveCenter(String slug) {
        CenterLookup.CenterRef center = requireCenter(slug);
        if (!center.active()) {
            // Trung tâm đang tạm khoá hoặc đã đóng thì không phát thêm quyền học (plan mục 4.10: CLOSED không tạo mã).
            throw new ApiException(HttpStatus.CONFLICT, "CENTER_NOT_ACTIVE", "Trung tâm hiện không kích hoạt thêm mã.");
        }
        return center;
    }

    private static ApiException termsRequired() {
        return new ApiException(HttpStatus.BAD_REQUEST, "TERMS_REQUIRED", "Bạn cần đồng ý Điều khoản sử dụng và Chính sách bảo mật.");
    }

    /** Hạn mới tính như câu gia hạn ở {@code doActivate}: lô "từ lúc kích hoạt" cộng số tháng vào hạn hiện tại; lô "từ ngày cấp" lấy hạn cố định của lô nếu xa hơn. */
    private ApiException alreadyActive(UUID studentId, UUID centerId, Consumed consumed, Instant currentEnd) {
        OffsetDateTime end = OffsetDateTime.ofInstant(currentEnd, java.time.ZoneOffset.UTC);
        OffsetDateTime newEnd = "ACTIVATION".equals(consumed.validityFrom())
                ? end.plusMonths(consumed.months())
                : (consumed.batchExpiresAt() != null && consumed.batchExpiresAt().isAfter(currentEnd) ? OffsetDateTime.ofInstant(consumed.batchExpiresAt(), java.time.ZoneOffset.UTC) : end);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("courseId", consumed.courseId());
        details.put("courseTitle", enrollments.courseTitles(studentId, centerId, List.of(consumed.courseId())).get(consumed.courseId()));
        details.put("currentEnd", currentEnd);
        details.put("newEnd", newEnd.toInstant());
        details.put("months", consumed.months());
        return new ApiException(HttpStatus.CONFLICT, "COURSE_ALREADY_ACTIVE", "Em đã có khoá này và còn hạn. Kích hoạt mã sẽ gia hạn thêm.", details);
    }

    private static ApiException locked() {
        return new ApiException(HttpStatus.TOO_MANY_REQUESTS, "ACTIVATION_LOCKED", "Bạn nhập sai mã quá nhiều lần, hãy thử lại sau 15 phút.");
    }

    private Activated doActivate(UUID studentId, String slug, String rawCode, boolean acceptTerms, boolean confirmRenew) {
        CenterLookup.CenterRef center = requireActiveCenter(slug);
        boolean needsConsent = !profiles.hasAcceptedCurrentTerms(studentId, center.id());
        if (needsConsent && !acceptTerms) {
            throw termsRequired();
        }
        String code = normalize(rawCode).orElseThrow(this::invalid);

        // Một câu UPDATE vừa kiểm tra mã còn dùng được vừa chiếm mã: không có khe hở giữa "đọc" và "ghi" (quy tắc 5).
        Consumed consumed = jdbc.sql("""
                        UPDATE activation_codes c SET status = 'ACTIVATED', activated_at = now(), activated_by = :student
                          FROM code_batches b
                         WHERE c.code = :code AND c.center_id = :center AND c.status = 'AVAILABLE' AND b.id = c.batch_id
                           AND (b.expires_at IS NULL OR b.expires_at > now())
                        RETURNING c.id, c.batch_id, b.course_id, b.duration_months, b.validity_from, b.expires_at, b.ai_buddy_included, b.ai_buddy_daily_cap, b.trial""")
                .param("student", studentId).param("code", code).param("center", center.id())
                .query((rs, i) -> new Consumed(rs.getObject("id", UUID.class), rs.getObject("batch_id", UUID.class), rs.getObject("course_id", UUID.class),
                        rs.getInt("duration_months"), rs.getString("validity_from"), instant(rs.getObject("expires_at", OffsetDateTime.class)),
                        rs.getBoolean("ai_buddy_included"), (Integer) rs.getObject("ai_buddy_daily_cap"), rs.getBoolean("trial")))
                .optional()
                .orElseThrow(() -> whyNotUsable(center.id(), code));

        // Khoá đã bị Moov admin gỡ vì khiếu nại (B10): không cấp quyền học cho một khoá không còn phát được. Câu UPDATE
        // vừa chiếm mã nằm trong transaction này, nên lỗi làm mã trở lại AVAILABLE. Dùng isLive, không dùng findUsable:
        // trung tâm tự gỡ khoá khỏi app thì mã đã bán vẫn phải kích hoạt được.
        // Lô nhiều khoá (Combo, Nhóm 11): mã cấp quyền học cho cả các khoá phụ; khoá nào bị gỡ thì cả mã không dùng được (mã trở lại AVAILABLE).
        List<UUID> extraCourses = jdbc.sql("SELECT course_id FROM code_batch_extra_courses WHERE batch_id = :batch ORDER BY course_id")
                .param("batch", consumed.batchId()).query(UUID.class).list();
        if (!catalog.isLive(consumed.courseId()) || !extraCourses.stream().allMatch(catalog::isLive)) {
            throw new ApiException(HttpStatus.CONFLICT, "COURSE_NOT_AVAILABLE",
                    "Khoá học này đã tạm ngừng phát hành. Hãy liên hệ trung tâm.");
        }

        // Đã có khoá và còn hạn dài: không cho dùng mã, kể cả khi client gửi confirmRenew. Khoá theo (em, trung tâm) để hai mã cùng khoá nhập song song
        // không cùng thấy "chưa có" rồi cộng dồn; lấy SAU khi chiếm mã nên không khoá chéo với lượt khác đang giữ khoá này.
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(:key, 0))").param("key", "code-activate:" + center.id() + ":" + studentId).query(Object.class).single();
        List<UUID> courseIds = Stream.concat(Stream.of(consumed.courseId()), extraCourses.stream()).toList();
        enrollments.requireNotHeld(studentId, center.id(), courseIds, consumed.trial());

        // Khoá sắp hết hạn (trong cửa sổ gia hạn): không dùng mã ngay, hỏi xác nhận trước (mã chưa bị dùng). Khoá đã hết hạn thì kích hoạt lại luôn, không cần hỏi.
        // Lỗi ném ở đây làm cả transaction rollback, nên mã trở lại AVAILABLE và chưa ghi gì.
        // Mã nhiều khoá (Combo) mở thêm được ít nhất một khoá thì cộng dồn hạn, không hỏi: người mua mua thêm có chủ đích.
        if (!confirmRenew && extraCourses.isEmpty()) {
            Instant current = jdbc.sql("SELECT access_end FROM enrollments WHERE student_id = :student AND center_id = :center AND course_id = :course AND access_end > now()")
                    .param("student", studentId).param("center", center.id()).param("course", consumed.courseId())
                    .query((rs, i) -> instant(rs.getObject("access_end", OffsetDateTime.class))).optional().orElse(null);
            if (current != null) {
                throw alreadyActive(studentId, center.id(), consumed, current);
            }
        }

        if (needsConsent) {
            profiles.recordConsent(studentId, center.id());
        }

        // Gia hạn bằng mã mới cùng khoá: cộng vào access_end hiện tại, giữ nguyên dòng (và tiến độ gắn với nó). Lô "tính từ
        // lúc kích hoạt" cộng số tháng vào max(now, access_end); lô "tính từ ngày cấp" có hạn cố định của lô.
        boolean fromActivation = "ACTIVATION".equals(consumed.validityFrom());
        Granted granted = grant(studentId, center.id(), consumed.courseId(), fromActivation, consumed.months(), consumed.batchExpiresAt(), consumed.aiBuddy(), consumed.aiBuddyCap(), consumed.trial());
        for (UUID extra : extraCourses) {
            grant(studentId, center.id(), extra, fromActivation, consumed.months(), consumed.batchExpiresAt(), consumed.aiBuddy(), consumed.aiBuddyCap(), consumed.trial());
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("courseId", consumed.courseId());
        payload.put("accessEnd", granted.end());
        payload.put("renewed", !granted.inserted());
        if (!extraCourses.isEmpty()) {
            payload.put("extraCourses", extraCourses);
        }
        audit.record(AuditLog.ACTOR_STUDENT, studentId, center.id(), "code.activate", "activation_code", consumed.codeId().toString(), payload);

        String title = enrollments.courseTitles(studentId, center.id(), List.of(consumed.courseId())).get(consumed.courseId());
        return new Activated(consumed.courseId(), title, center.name(), granted.start(), granted.end(), !granted.inserted());
    }

    private record Granted(Instant start, Instant end, boolean inserted) {
    }

    /**
     * Cấp hoặc gia hạn quyền học một khoá. Gia hạn bằng mã mới cùng khoá: cộng vào access_end hiện tại, giữ nguyên dòng (và tiến độ
     * gắn với nó). Lô "tính từ lúc kích hoạt" cộng số tháng vào max(now, access_end); lô "tính từ ngày cấp" có hạn cố định của lô.
     */
    private Granted grant(UUID studentId, UUID centerId, UUID courseId, boolean fromActivation, int months, Instant batchExpiresAt, boolean aiBuddy, Integer aiBuddyCap, boolean trial) {
        return jdbc.sql("""
                        INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end, ai_buddy_included, ai_buddy_daily_cap, trial)
                        VALUES (:student, :center, :course, now(),
                                CASE WHEN :fromActivation THEN now() + make_interval(months => :months) ELSE CAST(:fixedEnd AS timestamptz) END, :buddy, :buddyCap, :trial)
                        ON CONFLICT (student_id, center_id, course_id) DO UPDATE SET
                            access_end = CASE WHEN :fromActivation
                                              THEN GREATEST(now(), enrollments.access_end) + make_interval(months => :months)
                                              ELSE GREATEST(enrollments.access_end, EXCLUDED.access_end) END,
                            ai_buddy_included = enrollments.ai_buddy_included OR EXCLUDED.ai_buddy_included,
                            ai_buddy_daily_cap = GREATEST(enrollments.ai_buddy_daily_cap, EXCLUDED.ai_buddy_daily_cap),
                            trial = EXCLUDED.trial,
                            updated_at = now()
                        RETURNING access_start, access_end, (xmax = 0) AS inserted""")
                .param("student", studentId).param("center", centerId).param("course", courseId)
                .param("fromActivation", fromActivation).param("months", months)
                .param("buddy", aiBuddy).param("buddyCap", aiBuddy ? aiBuddyCap : null).param("trial", trial)
                .param("fixedEnd", batchExpiresAt == null ? null : OffsetDateTime.ofInstant(batchExpiresAt, java.time.ZoneOffset.UTC))
                .query((rs, i) -> new Granted(instant(rs.getObject("access_start", OffsetDateTime.class)),
                        instant(rs.getObject("access_end", OffsetDateTime.class)), rs.getBoolean("inserted")))
                .single();
    }

    /** Khoá học của học sinh ở trung tâm đang mở, còn hạn trước. */
    List<Enrollment> enrollments(UUID studentId, String slug) {
        CenterLookup.CenterRef center = requireCenter(slug);
        record Row(UUID courseId, Instant start, Instant end) {
        }
        List<Row> rows = jdbc.sql("""
                        SELECT course_id, access_start, access_end FROM enrollments
                         WHERE student_id = :student AND center_id = :center ORDER BY access_end DESC LIMIT 100""")
                .param("student", studentId).param("center", center.id())
                .query((rs, i) -> new Row(rs.getObject("course_id", UUID.class), instant(rs.getObject("access_start", OffsetDateTime.class)),
                        instant(rs.getObject("access_end", OffsetDateTime.class))))
                .list();
        Map<UUID, String> titles = enrollments.courseTitles(studentId, center.id(), rows.stream().map(Row::courseId).toList());
        Instant now = Instant.now();
        return rows.stream().map(r -> new Enrollment(r.courseId(), titles.get(r.courseId()), r.start(), r.end(), !r.end().isAfter(now))).toList();
    }

    /**
     * Pass Code ở trang chủ app.moovpark.com: mã thuộc trung tâm nào, để web đưa học sinh sang app của trung tâm đó (đăng
     * nhập và kích hoạt ở đó). Chỉ trả slug, không nói trạng thái mã. Lộ trung tâm của mã là có chủ đích: người cầm thẻ vốn
     * thấy tên trung tâm, còn người không có thẻ không đoán được mã (16 ký tự trên 32 chữ cái). Mã sai định dạng hay không có
     * đều là {@code CODE_INVALID}.
     */
    String centerSlugOf(String rawCode) {
        String code = normalize(rawCode).orElseThrow(this::invalid);
        return jdbc.sql("SELECT center_id FROM activation_codes WHERE code = :code")
                .param("code", code)
                .query(UUID.class).optional()
                .flatMap(centers::findById)
                .map(CenterLookup.CenterRef::slug)
                .orElseThrow(this::invalid);
    }

    /** Mã không dùng được: nói rõ lý do cho người cầm đúng mã (cancelled, used, expired), còn mã lạ thì chỉ "không hợp lệ". */
    private ApiException whyNotUsable(UUID centerId, String code) {
        record Found(String status, Instant batchExpiresAt) {
        }
        Optional<Found> found = jdbc.sql("""
                        SELECT c.status, b.expires_at FROM activation_codes c JOIN code_batches b ON b.id = c.batch_id
                         WHERE c.code = :code AND c.center_id = :center""")
                .param("code", code).param("center", centerId)
                .query((rs, i) -> new Found(rs.getString("status"), instant(rs.getObject("expires_at", OffsetDateTime.class))))
                .optional();
        if (found.isEmpty()) {
            return invalid();
        }
        return switch (found.get().status()) {
            case "ACTIVATED" -> new ApiException(HttpStatus.CONFLICT, "CODE_ALREADY_USED", "Mã này đã được sử dụng.");
            case "CANCELLED" -> new ApiException(HttpStatus.CONFLICT, "CODE_CANCELLED", "Mã này đã bị huỷ, hãy liên hệ trung tâm.");
            // AVAILABLE mà không chiếm được: lô tính từ ngày cấp đã quá hạn.
            default -> new ApiException(HttpStatus.CONFLICT, "CODE_EXPIRED", "Mã này đã hết hạn, hãy liên hệ trung tâm.");
        };
    }

    private ApiException invalid() {
        // Cùng một lỗi cho mã sai định dạng, mã không có, và mã của trung tâm khác: không cho dò mã nào thuộc trung tâm nào.
        return new ApiException(HttpStatus.NOT_FOUND, "CODE_INVALID", "Mã không đúng, hãy kiểm tra lại.");
    }

    private CenterLookup.CenterRef requireCenter(String slug) {
        return centers.findBySlug(slug)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm."));
    }

    /** Học sinh gõ hoặc quét: chữ hoa, bỏ dấu gạch và khoảng trắng (plan mục 4.7). */
    static Optional<String> normalize(String input) {
        if (input == null) {
            return Optional.empty();
        }
        String code = input.replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT);
        if (code.length() != CodeFormat.LENGTH) {
            return Optional.empty();
        }
        for (int i = 0; i < code.length(); i++) {
            if (CodeFormat.ALPHABET.indexOf(code.charAt(i)) < 0) {
                return Optional.empty();
            }
        }
        return Optional.of(code);
    }

    private static Instant instant(OffsetDateTime value) {
        return value == null ? null : value.toInstant();
    }
}
