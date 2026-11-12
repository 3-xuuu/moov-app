package com.moovpark.moovapp.code.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.center.CenterStatusGuard;
import com.moovpark.moovapp.content.CourseCatalog;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.AppUrls;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Gửi mã kích hoạt cho phụ huynh qua email (B7, plan mục 4.10 "Gửi mã cho phụ huynh"). Một mã gửi tới một địa chỉ.
 *
 * <p>Thiết kế:</p>
 * <ul>
 *   <li>Email đi qua {@code email_outbox} trong CÙNG transaction với việc đánh dấu đã gửi: rollback thì cả hai mất, commit thì
 *       chắc chắn có email. Phần {@code code} của payload được mã hoá ({@link EmailOutbox#CODE_TEMPLATE}).</li>
 *   <li>Địa chỉ phụ huynh KHÔNG lưu ở đâu ngoài {@code email_outbox} (bị purge) và không vào log, nhật ký, cột nào của
 *       {@code activation_codes}: đó là dữ liệu của gia đình học sinh (AGENTS.md, quy tắc 7).</li>
 *   <li>Chỉ gửi mã còn AVAILABLE và chưa hết hạn. Đổi trạng thái có tranh chấp nên dùng một câu
 *       {@code UPDATE ... WHERE status = 'AVAILABLE'} (quy tắc 5): huỷ hay kích hoạt đúng lúc đang gửi thì chỉ một bên thắng.</li>
 *   <li>Chống dùng làm đường gửi thư rác: trung tâm nào cũng đăng ký được, nên có hạn mức theo trung tâm (giờ), theo người
 *       nhận (ngày, chung mọi trung tâm) và thời gian chờ giữa hai lần gửi cùng một mã. Hạn mức ở {@code platform_settings}.</li>
 * </ul>
 *
 * <p>Kết quả từng địa chỉ trả riêng ({@link Outcome}): dán 100 email mà một dòng sai thì 99 dòng còn lại vẫn đi.</p>
 */
@Service
class CodeDeliveryService {

    /** Email ASCII đơn giản. Không nhận khoảng trắng hay ký tự điều khiển: địa chỉ này đi vào header thư (chống chèn header). */
    private static final Pattern EMAIL = Pattern.compile("^[A-Za-z0-9._%+'-]{1,64}@[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)+$");
    private static final int EMAIL_MAX = 254;
    private static final Duration HOUR = Duration.ofHours(1);
    private static final Duration DAY = Duration.ofDays(1);

    enum Outcome {
        SENT, INVALID_EMAIL, NOT_FOUND, NOT_AVAILABLE, COOLDOWN, RATE_LIMITED
    }

    /** @param seq số thứ tự mã trong lô */
    record Result(int seq, Outcome result) {
    }

    record Item(int seq, String email) {
    }

    /** Mã đã tra ra id (null nếu không có trong lô). */
    private record Resolved(int seq, UUID codeId, String email) {
    }

    private final JdbcClient jdbc;
    private final CenterStatusGuard centerStatus;
    private final EmailOutbox outbox;
    private final RateLimiter limiter;
    private final PlatformSettings settings;
    private final AuditLog audit;
    private final AppUrls urls;
    private final CourseCatalog catalog;

    CodeDeliveryService(JdbcClient jdbc, CenterStatusGuard centerStatus, EmailOutbox outbox, RateLimiter limiter,
                        PlatformSettings settings, AuditLog audit, AppUrls urls, CourseCatalog catalog) {
        this.jdbc = jdbc;
        this.centerStatus = centerStatus;
        this.outbox = outbox;
        this.limiter = limiter;
        this.settings = settings;
        this.audit = audit;
        this.urls = urls;
        this.catalog = catalog;
    }

    /** Gửi mã {@code seq} của lô tới từng địa chỉ. Lô của trung tâm khác trả 404 như không tồn tại. */
    @Transactional
    List<Result> sendBatch(CenterAccess.Context context, UUID batchId, List<Item> items) {
        int max = settings.getInt("code.send_max_per_request");
        if (items.isEmpty() || items.size() > max) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "TOO_MANY_RECIPIENTS", "Mỗi lần gửi tối đa " + max + " email.");
        }
        // Một mã xuất hiện hai lần (gửi cho cả mẹ và bố) không làm hỏng cả danh sách: dòng đầu gửi, dòng sau gặp COOLDOWN.
        Set<Integer> seen = new HashSet<>();
        items.forEach(item -> seen.add(item.seq()));
        // Lọc theo center_id: lô của trung tâm khác không tồn tại với người gọi.
        boolean exists = jdbc.sql("SELECT EXISTS (SELECT 1 FROM code_batches WHERE id = :id AND center_id = :center)")
                .param("id", batchId).param("center", context.centerId()).query(Boolean.class).single();
        if (!exists) {
            throw new ApiException(HttpStatus.NOT_FOUND, "CODE_BATCH_NOT_FOUND", "Không tìm thấy lô mã.");
        }
        Map<Integer, UUID> ids = new HashMap<>();
        jdbc.sql("SELECT seq, id FROM activation_codes WHERE center_id = :center AND batch_id = :batch AND seq IN (:seqs)")
                .param("center", context.centerId()).param("batch", batchId).param("seqs", seen)
                .query((rs, i) -> ids.put(rs.getInt("seq"), rs.getObject("id", UUID.class)))
                .list();
        List<Resolved> resolved = items.stream().map(i -> new Resolved(i.seq(), ids.get(i.seq()), i.email())).toList();
        return deliver(context, "code_batch", batchId.toString(), resolved);
    }

    /** Gửi một mã. Không gửi được thì ném lỗi tương ứng với {@link Outcome}. */
    @Transactional
    Result sendOne(CenterAccess.Context context, UUID codeId, String email) {
        Optional<Integer> seq = jdbc.sql("SELECT seq FROM activation_codes WHERE id = :id AND center_id = :center")
                .param("id", codeId).param("center", context.centerId()).query(Integer.class).optional();
        if (seq.isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "CODE_NOT_FOUND", "Không tìm thấy mã.");
        }
        Result result = deliver(context, "activation_code", codeId.toString(), List.of(new Resolved(seq.get(), codeId, email))).getFirst();
        if (result.result() == Outcome.SENT) {
            return result;
        }
        throw refusal(result.result());
    }

    private static ApiException refusal(Outcome outcome) {
        return switch (outcome) {
            case INVALID_EMAIL -> new ApiException(HttpStatus.BAD_REQUEST, "INVALID_EMAIL", "Địa chỉ email không hợp lệ.");
            case NOT_AVAILABLE -> new ApiException(HttpStatus.CONFLICT, "CODE_NOT_SENDABLE",
                    "Mã đã kích hoạt, đã huỷ hoặc đã hết hạn nên không gửi được.");
            case COOLDOWN -> new ApiException(HttpStatus.TOO_MANY_REQUESTS, "SEND_COOLDOWN", "Mã này vừa được gửi, hãy chờ một lát.");
            case RATE_LIMITED -> new ApiException(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", "Gửi quá nhiều email, hãy thử lại sau.");
            case NOT_FOUND, SENT -> new ApiException(HttpStatus.NOT_FOUND, "CODE_NOT_FOUND", "Không tìm thấy mã.");
        };
    }

    private List<Result> deliver(CenterAccess.Context context, String targetType, String targetId, List<Resolved> items) {
        // Khoá dòng centers và đòi ACTIVE (như tạo lô): trung tâm bị khoá thì không gửi thêm mã.
        centerStatus.lockActive(context.centerId());
        int perHour = settings.getInt("code.sends_per_hour");
        int perDay = settings.getInt("code.sends_per_recipient_per_day");
        int cooldown = settings.getInt("code.send_cooldown_seconds");
        String activateUrl = urls.center(context.slug(), "/activate");

        // RateLimiter chạy trong transaction này nên mỗi khoá người nhận bị khoá dòng tới lúc commit. Hai trung tâm dán cùng
        // hai địa chỉ theo thứ tự ngược nhau sẽ khoá chéo (deadlock) vì dòng `centers` của họ khác nhau. Xử lý theo thứ tự khoá
        // người nhận để mọi transaction xin khoá cùng một thứ tự; kết quả vẫn trả theo thứ tự người dùng gửi.
        String[] emails = new String[items.size()];
        Integer[] order = new Integer[items.size()];
        for (int i = 0; i < items.size(); i++) {
            emails[i] = normalize(items.get(i).email());
            order[i] = i;
        }
        java.util.Arrays.sort(order, java.util.Comparator.comparing(i -> emails[i] == null ? "" : recipientBucket(emails[i])));

        Outcome[] outcomes = new Outcome[items.size()];
        // Một mã xuất hiện nhiều lần: dòng ĐẦU (theo thứ tự người dùng gửi) được xử lý, các dòng sau là COOLDOWN, không phụ
        // thuộc thứ tự khoá ở trên.
        Set<UUID> firstSeen = new HashSet<>();
        for (int i = 0; i < items.size(); i++) {
            UUID codeId = items.get(i).codeId();
            if (codeId != null && !firstSeen.add(codeId)) {
                outcomes[i] = Outcome.COOLDOWN;
            }
        }
        boolean centerExhausted = false;
        int sent = 0;
        for (int i : order) {
            Resolved item = items.get(i);
            Outcome outcome;
            if (outcomes[i] != null) {
                continue;
            } else if (item.codeId() == null) {
                outcome = Outcome.NOT_FOUND;
            } else if (emails[i] == null) {
                outcome = Outcome.INVALID_EMAIL;
            } else if (centerExhausted) {
                // Hết hạn mức giờ của trung tâm thì các dòng còn lại không cần chạm DB nữa (giữ khoá dòng centers lâu vô ích).
                outcome = Outcome.RATE_LIMITED;
            } else {
                outcome = deliverOne(context, item, emails[i], perHour, perDay, cooldown, activateUrl);
                centerExhausted = outcome == Outcome.RATE_LIMITED && centerCapReached(context.centerId(), perHour);
            }
            outcomes[i] = outcome;
            if (outcome == Outcome.SENT) {
                sent++;
            }
        }
        List<Result> results = new ArrayList<>(items.size());
        for (int i = 0; i < items.size(); i++) {
            results.add(new Result(items.get(i).seq(), outcomes[i]));
        }

        // Không đưa email vào nhật ký: chỉ số lượng.
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("requested", items.size());
        payload.put("sent", sent);
        audit.record(AuditLog.ACTOR_STAFF, context.staffId(), context.centerId(), "code.send", targetType, targetId, payload);
        return results;
    }

    private boolean centerCapReached(UUID centerId, int perHour) {
        return limiter.isExceeded(centerKey(centerId), perHour, HOUR);
    }

    private static String centerKey(UUID centerId) {
        return "code-send:center:" + centerId;
    }

    private Outcome deliverOne(CenterAccess.Context context, Resolved item, String email, int perHour, int perDay, int cooldown,
                               String activateUrl) {
        // Khoá đã bị Moov admin gỡ vì khiếu nại: không gửi mã cho phụ huynh vì kích hoạt sẽ thất bại. Hỏi qua API công khai
        // của module content, không đọc bảng courses ở đây.
        Optional<UUID> courseId = jdbc.sql("""
                        SELECT b.course_id FROM activation_codes c JOIN code_batches b ON b.id = c.batch_id
                         WHERE c.id = :id AND c.center_id = :center""")
                .param("id", item.codeId()).param("center", context.centerId())
                .query(UUID.class).optional();
        if (courseId.isEmpty()) {
            return Outcome.NOT_FOUND;
        }
        // Chỉ chặn khi Moov admin gỡ khoá; trung tâm tự gỡ khỏi app thì mã đã tạo vẫn gửi được (mã đã bán).
        if (!catalog.isLive(courseId.get())) {
            return Outcome.NOT_AVAILABLE;
        }

        // Giữ chỗ hạn mức TRƯỚC, trả lại nếu hoá ra không gửi (một lượt không gửi không đáng tính).
        String centerKey = centerKey(context.centerId());
        String recipientKey = RateLimiter.key("code-send:rcpt", recipientBucket(email));
        if (!limiter.tryAcquire(centerKey, perHour, HOUR)) {
            limiter.release(centerKey);
            return Outcome.RATE_LIMITED;
        }
        if (!limiter.tryAcquire(recipientKey, perDay, DAY)) {
            limiter.release(centerKey);
            limiter.release(recipientKey);
            return Outcome.RATE_LIMITED;
        }

        // Chiếm lượt gửi bằng một câu UPDATE có điều kiện: mã còn AVAILABLE, lô chưa quá hạn, hết thời gian chờ.
        Optional<String> code = jdbc.sql("""
                        UPDATE activation_codes c SET sent_at = now(), sent_count = c.sent_count + 1
                          FROM code_batches b
                         WHERE c.id = :id AND c.center_id = :center AND b.id = c.batch_id
                           AND c.status = 'AVAILABLE' AND (b.expires_at IS NULL OR b.expires_at > now())
                           AND (c.sent_at IS NULL OR c.sent_at <= now() - make_interval(secs => CAST(:cooldown AS double precision)))
                        RETURNING c.code""")
                .param("id", item.codeId()).param("center", context.centerId()).param("cooldown", cooldown)
                .query(String.class)
                .optional();
        if (code.isEmpty()) {
            limiter.release(centerKey);
            limiter.release(recipientKey);
            return whyNotSent(context.centerId(), item.codeId());
        }

        outbox.enqueue(email, EmailOutbox.CODE_TEMPLATE, context.locale(), Map.of(
                "centerName", context.name(),
                "code", CodeFormat.display(code.get()),
                "activateUrl", activateUrl));
        return Outcome.SENT;
    }

    /** Mã không đổi được dòng: hoặc không còn dùng được, hoặc vừa mới gửi. */
    private Outcome whyNotSent(UUID centerId, UUID codeId) {
        record State(String status, Instant expiresAt) {
        }
        Optional<State> state = jdbc.sql("""
                        SELECT c.status, b.expires_at FROM activation_codes c JOIN code_batches b ON b.id = c.batch_id
                         WHERE c.id = :id AND c.center_id = :center""")
                .param("id", codeId).param("center", centerId)
                .query((rs, i) -> {
                    OffsetDateTime expiresAt = rs.getObject("expires_at", OffsetDateTime.class);
                    return new State(rs.getString("status"), expiresAt == null ? null : expiresAt.toInstant());
                })
                .optional();
        if (state.isEmpty()) {
            return Outcome.NOT_FOUND;
        }
        boolean usable = CodeBatchService.STATUS_AVAILABLE.equals(state.get().status())
                && (state.get().expiresAt() == null || state.get().expiresAt().isAfter(Instant.now()));
        return usable ? Outcome.COOLDOWN : Outcome.NOT_AVAILABLE;
    }

    /**
     * Khoá đếm hạn mức theo người nhận: bỏ phần {@code +nhãn} và (với Gmail) dấu chấm, vì {@code victim+1@gmail.com},
     * {@code v.ictim@gmail.com} đều về cùng một hộp thư. Không bỏ thì một trung tâm xấu lách hạn mức mỗi địa chỉ mỗi ngày bằng
     * cách đổi nhãn. Chỉ dùng làm khoá đếm: thư vẫn gửi tới địa chỉ nguyên bản.
     */
    static String recipientBucket(String normalizedEmail) {
        int at = normalizedEmail.lastIndexOf('@');
        String local = normalizedEmail.substring(0, at);
        String domain = normalizedEmail.substring(at + 1);
        int plus = local.indexOf('+');
        if (plus > 0) {
            local = local.substring(0, plus);
        }
        if (domain.equals("gmail.com") || domain.equals("googlemail.com")) {
            local = local.replace(".", "");
            domain = "gmail.com";
        }
        return local + "@" + domain;
    }

    /** Chữ thường, cắt khoảng trắng hai đầu; null nếu không đúng dạng. */
    static String normalize(String raw) {
        if (raw == null) {
            return null;
        }
        String email = raw.trim().toLowerCase(Locale.ROOT);
        return email.length() <= EMAIL_MAX && EMAIL.matcher(email).matches() ? email : null;
    }
}
