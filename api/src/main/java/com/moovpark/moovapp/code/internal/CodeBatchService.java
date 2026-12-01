package com.moovpark.moovapp.code.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.moovpark.moovapp.center.CenterStatusGuard;
import com.moovpark.moovapp.content.CourseCatalog;
import com.moovpark.moovapp.credit.CreditLedger;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import com.moovpark.moovapp.staff.StaffMembers;
import com.moovpark.moovapp.student.StudentContacts;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Code Engine phía trung tâm: tạo lô (trừ credit), xem lô và mã, huỷ mã chưa kích hoạt (hoàn credit). Plan mục 4.7. */
@Service
class CodeBatchService {

    static final String STATUS_AVAILABLE = "AVAILABLE";
    static final String STATUS_ACTIVATED = "ACTIVATED";
    static final String STATUS_CANCELLED = "CANCELLED";
    /** Không lưu trong DB: tính lúc đọc (AGENTS.md, quy tắc 9). */
    static final String STATUS_EXPIRED = "EXPIRED";

    /** Câu 7, 8. Cũng là các mốc của setting {@code code.credit_cost} và {@code ck_code_batches_duration}. */
    private static final Set<Integer> DURATIONS = Set.of(1, 3, 6, 9, 12);

    record NewBatch(UUID courseId, int quantity, int durationMonths, String validityFrom, String label, UUID requestId) {
    }

    /** @param unsent mã còn dùng được và CHƯA gửi email lần nào: số mã màn gửi cho phụ huynh mới còn dùng được (A3) */
    record Counts(int available, int activated, int cancelled, int expired, int unsent) {
    }

    /** @param courseWorld thế giới của khoá (ảnh hành tinh trong danh sách lô), null nếu khoá chưa chọn; @param number số thứ tự của lô trong trung tâm (#0145); @param createdByName tên người tạo (người đã nhận lời ở trung tâm này), null nếu không biết */
    record BatchView(UUID id, int number, String createdByName, UUID courseId, String courseTitle, String courseWorld, String label, int quantity, int durationMonths,
                     String validityFrom, Instant expiresAt, int creditPerCode, int creditTotal, Instant createdAt, Counts counts,
                     Instant exportedAt) {
    }

    /** @param created false nếu là lần gửi lặp cùng requestId: trả lô cũ, không trừ credit lần nữa */
    record Issued(BatchView batch, boolean created) {
    }

    /**
     * @param status    AVAILABLE, ACTIVATED, CANCELLED hoặc EXPIRED (tính lúc đọc, xem {@link #ACCESS_EXPIRED})
     * @param sentAt    lần gửi email gần nhất cho phụ huynh (B7); null nếu chưa gửi lần nào
     * @param sentCount số lần đã gửi email
     * @param student   học sinh đã kích hoạt, DẠNG CHE (SĐT hay email, như báo cáo); null nếu chưa kích hoạt. Không bao giờ bản rõ
     * @param accessEnd hạn học của học sinh đó ở khoá của lô; null nếu chưa kích hoạt
     */
    record CodeView(UUID id, int seq, String code, String status, Instant activatedAt, Instant cancelledAt, Instant sentAt, int sentCount,
                    String student, Instant accessEnd) {
    }

    /** @param refundedCredits 0 nếu mã đã huỷ từ trước (bấm huỷ lần hai) */
    record Cancelled(CodeView code, int refundedCredits) {
    }

    private record BatchRow(UUID id, int number, UUID createdBy, UUID courseId, UUID requestId, String label, int quantity, int durationMonths,
                            String validityFrom, Instant expiresAt, int creditPerCode, Instant createdAt, Instant exportedAt) {

        boolean expired(Instant now) {
            return expiresAt != null && expiresAt.isBefore(now);
        }
    }

    private static final String BATCH_COLUMNS =
            "id, number, created_by, course_id, request_id, label, quantity, duration_months, validity_from, expires_at, credit_per_code, created_at, exported_at";
    /**
     * Mã ACTIVATED mà quyền học (enrollments) của học sinh đó ở khoá của lô đã hết hạn (AGENTS.md, quy tắc 9: EXPIRED tính lúc
     * đọc). Gia hạn bằng mã mới cùng khoá kéo dài chung một dòng enrollments, nên mã cũ của học sinh ấy hết "EXPIRED" theo.
     * Dùng trong câu SELECT một trang mã trên {@code activation_codes} không bí danh (câu con theo UNIQUE (student, center,
     * course), nên chỉ tốn khi mã ACTIVATED). Số đếm của cả lô ({@link #views}) KHÔNG dùng câu con này: nó JOIN một lần.
     */
    private static final String ACCESS_EXPIRED = accessExpired("activation_codes");

    /** Như {@link #ACCESS_EXPIRED} cho bảng mã đặt bí danh {@code alias} (danh sách mã của lô lọc và phân trang rồi mới tính). */
    private static String accessExpired(String alias) {
        return "(" + alias + ".status = 'ACTIVATED' AND EXISTS (SELECT 1 FROM enrollments e JOIN code_batches cb ON cb.id = " + alias + ".batch_id"
                + " WHERE e.student_id = " + alias + ".activated_by AND e.center_id = " + alias + ".center_id"
                + " AND e.course_id = cb.course_id AND e.access_end < now()))";
    }

    private static final String CODE_COLUMNS =
            "id, seq, code, status, activated_at, cancelled_at, sent_at, sent_count, " + ACCESS_EXPIRED + " AS access_expired";

    private final JdbcClient jdbc;
    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate tx;
    private final CenterStatusGuard centerStatus;
    private final CourseCatalog catalog;
    private final CreditLedger ledger;
    private final PlatformSettings settings;
    private final AuditLog audit;
    private final StaffMembers staff;
    private final StudentContacts contacts;

    CodeBatchService(JdbcClient jdbc, JdbcTemplate jdbcTemplate, TransactionTemplate tx, CenterStatusGuard centerStatus,
                     CourseCatalog catalog, CreditLedger ledger, PlatformSettings settings, AuditLog audit, StaffMembers staff,
                     StudentContacts contacts) {
        this.jdbc = jdbc;
        this.jdbcTemplate = jdbcTemplate;
        this.tx = tx;
        this.centerStatus = centerStatus;
        this.catalog = catalog;
        this.ledger = ledger;
        this.settings = settings;
        this.audit = audit;
        this.staff = staff;
        this.contacts = contacts;
    }

    // ── Tạo lô ────────────────────────────────────────────────────────────────

    /**
     * Một transaction (plan mục 4.7): khoá dòng {@code centers} và đòi ACTIVE, kiểm tra cờ khoá tạo mã và số dư, ghi sổ
     * {@code CODE_ISSUE}, insert lô và các mã. Thiếu credit thì không có gì được ghi.
     */
    Issued create(UUID centerId, NewBatch request, UUID actorStaffId) {
        Optional<BatchRow> existing = findByRequest(centerId, request.requestId());
        if (existing.isPresent()) {
            return replay(centerId, existing.get(), request);
        }
        try {
            BatchView created = tx.execute(status -> issue(centerId, request, actorStaffId));
            return new Issued(created, true);
        } catch (DuplicateKeyException e) {
            // Hai request cùng requestId chạy song song: bên thua rollback hết (kể cả credit đã trừ) rồi trả lô của bên thắng.
            // Không thấy lô thì lỗi trùng đến từ chỗ khác (trùng mã: xác suất ~1e-18 với 80 bit), ném tiếp.
            BatchRow winner = findByRequest(centerId, request.requestId()).orElseThrow(() -> e);
            return replay(centerId, winner, request);
        }
    }

    private BatchView issue(UUID centerId, NewBatch request, UUID actorStaffId) {
        CourseCatalog.Course course = catalog.findUsable(centerId, request.courseId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Không tìm thấy khoá học."));
        if (!DURATIONS.contains(request.durationMonths())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_DURATION", "Thời hạn mã là 1, 3, 6, 9 hoặc 12 tháng.");
        }
        int maxPerBatch = settings.getInt("code.max_per_batch");
        if (request.quantity() > maxPerBatch) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "BATCH_TOO_LARGE", "Mỗi lô tối đa " + maxPerBatch + " mã.");
        }
        int creditPerCode = creditPerCode(course.source(), request.durationMonths());

        centerStatus.lockActive(centerId);

        UUID batchId = UUID.randomUUID();
        BatchRow batch = jdbc.sql("""
                        INSERT INTO code_batches (id, center_id, course_id, request_id, label, quantity, duration_months,
                                                  validity_from, expires_at, course_source, credit_per_code, created_by)
                        VALUES (:id, :center, :course, :request, :label, :quantity, :months, :validity,
                                CASE WHEN :validity = 'ISSUE' THEN now() + make_interval(months => :months) END,
                                :source, :credit, :actor)
                        RETURNING\s""" + BATCH_COLUMNS)
                .param("id", batchId)
                .param("center", centerId)
                .param("course", course.id())
                .param("request", request.requestId())
                .param("label", request.label())
                .param("quantity", request.quantity())
                .param("months", request.durationMonths())
                .param("validity", request.validityFrom())
                .param("source", course.source())
                .param("credit", creditPerCode)
                .param("actor", actorStaffId)
                .query(CodeBatchService::mapBatch)
                .single();

        int creditTotal = creditPerCode * request.quantity();
        int balanceAfter = ledger.chargeCodeIssue(centerId, batchId, creditTotal, actorStaffId);

        insertCodes(centerId, batchId, request.quantity());

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("courseId", course.id());
        payload.put("quantity", request.quantity());
        payload.put("durationMonths", request.durationMonths());
        payload.put("validityFrom", request.validityFrom());
        payload.put("creditTotal", creditTotal);
        payload.put("balanceAfter", balanceAfter);
        audit.record(AuditLog.ACTOR_STAFF, actorStaffId, centerId, "code.batch_create", "code_batch", batchId.toString(), payload);

        return view(batch, course.title(), catalog.worlds(List.of(course.id())).get(course.id()), staff.names(centerId, List.of(actorStaffId)).get(actorStaffId),
                new Counts(request.quantity(), 0, 0, 0, request.quantity()));
    }

    private int creditPerCode(String source, int durationMonths) {
        JsonNode cost = settings.get("code.credit_cost").path(source).path(String.valueOf(durationMonths));
        if (!cost.isIntegralNumber()) {
            // SettingValidator đảm bảo đủ nguồn và mốc 1/3/6/9/12: thiếu là setting hỏng, không phải lỗi người dùng.
            throw new IllegalStateException("code.credit_cost thiếu " + source + "." + durationMonths);
        }
        return cost.intValue();
    }

    /** Insert theo nhóm (một lượt gửi cho cả lô 1.000 mã), id sinh ở app. */
    private void insertCodes(UUID centerId, UUID batchId, int quantity) {
        List<Object[]> rows = new ArrayList<>(quantity);
        for (int seq = 1; seq <= quantity; seq++) {
            rows.add(new Object[]{UUID.randomUUID(), centerId, batchId, seq, CodeFormat.generate()});
        }
        jdbcTemplate.batchUpdate("INSERT INTO activation_codes (id, center_id, batch_id, seq, code) VALUES (?, ?, ?, ?, ?)", rows);
    }

    /** Lần gửi lặp cùng requestId: trả lô cũ. Cùng requestId mà nội dung khác là lỗi của người gọi. */
    private Issued replay(UUID centerId, BatchRow existing, NewBatch request) {
        boolean same = existing.courseId().equals(request.courseId())
                && existing.quantity() == request.quantity()
                && existing.durationMonths() == request.durationMonths()
                && existing.validityFrom().equals(request.validityFrom())
                && Objects.equals(existing.label(), request.label());
        if (!same) {
            throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED", "requestId này đã được dùng cho một lô khác.");
        }
        return new Issued(views(centerId, List.of(existing)).getFirst(), false);
    }

    private Optional<BatchRow> findByRequest(UUID centerId, UUID requestId) {
        return jdbc.sql("SELECT " + BATCH_COLUMNS + " FROM code_batches WHERE center_id = :center AND request_id = :request")
                .param("center", centerId).param("request", requestId)
                .query(CodeBatchService::mapBatch)
                .optional();
    }

    // ── Xem ───────────────────────────────────────────────────────────────────

    /** Bốn câu SELECT cố định cho mỗi trang, không tăng theo số lô. */
    @Transactional(readOnly = true)
    PageResponse<BatchView> list(UUID centerId, String query, Paging paging) {
        // Tìm theo ghi chú lô, số lô (#0145 hay 145), hoặc đúng một mã (16 ký tự, có hay không gạch): phụ huynh đưa mã thì tìm ra lô của nó.
        String text = query == null ? "" : query.trim();
        String code = text.replaceAll("[-\\s]", "").toUpperCase(java.util.Locale.ROOT);
        String digits = text.replaceFirst("^#", "");
        Integer number = digits.matches("\\d{1,9}") ? Integer.valueOf(digits) : null;
        String where = " WHERE b.center_id = :center AND (:q = '' OR b.label ILIKE '%' || :likeQ || '%' OR b.number = :number"
                + " OR EXISTS (SELECT 1 FROM activation_codes c WHERE c.batch_id = b.id AND c.code = :code))";
        String likeQ = text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
        long total = jdbc.sql("SELECT count(*) FROM code_batches b" + where)
                .param("center", centerId).param("q", text).param("likeQ", likeQ).param("number", number, java.sql.Types.INTEGER).param("code", code)
                .query(Long.class).single();
        List<BatchRow> rows = jdbc.sql("SELECT " + BATCH_COLUMNS
                        + " FROM code_batches b" + where + " ORDER BY b.created_at DESC, b.id LIMIT :limit OFFSET :offset")
                .param("center", centerId).param("q", text).param("likeQ", likeQ).param("number", number, java.sql.Types.INTEGER).param("code", code)
                .param("limit", paging.size()).param("offset", paging.offset())
                .query(CodeBatchService::mapBatch)
                .list();
        return new PageResponse<>(views(centerId, rows), paging.page(), paging.size(), total);
    }

    @Transactional(readOnly = true)
    BatchView get(UUID centerId, UUID batchId) {
        return views(centerId, List.of(requireBatch(centerId, batchId))).getFirst();
    }

    /** @throws ApiException 404 {@code CODE_BATCH_NOT_FOUND}: kiểm tra nhẹ (một dòng), không đếm mã như {@link #get} */
    @Transactional(readOnly = true)
    void requireBatchExists(UUID centerId, UUID batchId) {
        requireBatch(centerId, batchId);
    }

    /**
     * Ghi nhật ký một lần giáo viên xem danh sách mã bản rõ (rà soát bảo mật 16/11): mã là bí mật như khi tải file, nên cũng có
     * {@code audit_log}. Gọi một lần cho mỗi (giáo viên, lô) trong một giờ ({@code CodeAdminController}), không phải mỗi trang.
     *
     * @throws ApiException 404 {@code CODE_BATCH_NOT_FOUND}
     */
    @Transactional
    void recordCodeView(UUID centerId, UUID batchId, UUID actorStaffId) {
        BatchRow batch = requireBatch(centerId, batchId);
        audit.record(AuditLog.ACTOR_STAFF, actorStaffId, centerId, "code.list", "code_batch", batchId.toString(),
                Map.of("codes", batch.quantity()));
    }

    @Transactional(readOnly = true)
    PageResponse<CodeView> codes(UUID centerId, UUID batchId, String status, String query, Paging paging) {
        BatchRow batch = requireBatch(centerId, batchId);
        boolean batchExpired = batch.expired(Instant.now());
        String code = query == null ? "" : query.replaceAll("[-\\s]", "").toUpperCase(java.util.Locale.ROOT);
        String statusFilter = status == null ? "" : status;
        // Điều kiện rẻ (lô, mã) áp trước; cột tính (hạn học, hết hạn) chỉ tính cho các dòng của trang khi không lọc theo trạng thái.
        String cheap = " FROM activation_codes WHERE center_id = :center AND batch_id = :batch AND (:code = '' OR code = :code)";
        String derived = "ac.id, ac.seq, ac.code, ac.status, ac.activated_at, ac.cancelled_at, ac.sent_at, ac.sent_count, ac.activated_by, "
                + accessExpired("ac") + " AS access_expired, "
                + "(SELECT max(e.access_end) FROM enrollments e JOIN code_batches cb ON cb.id = ac.batch_id"
                + " WHERE e.student_id = ac.activated_by AND e.center_id = ac.center_id AND e.course_id = cb.course_id) AS access_end";
        long total;
        List<CodeRow> rows;
        if (statusFilter.isEmpty()) {
            total = jdbc.sql("SELECT count(*)" + cheap)
                    .param("center", centerId).param("batch", batchId).param("code", code).query(Long.class).single();
            rows = jdbc.sql("SELECT " + derived + " FROM (SELECT *" + cheap + " ORDER BY seq LIMIT :limit OFFSET :offset) ac ORDER BY ac.seq")
                    .param("center", centerId).param("batch", batchId).param("code", code).param("limit", paging.size()).param("offset", paging.offset())
                    .query((rs, i) -> codeRow(rs, batchExpired))
                    .list();
        } else {
            // Trạng thái hiển thị tính lúc đọc (EXPIRED): muốn lọc theo đúng giá trị đó thì phải tính cho mọi mã của lô trước.
            String inner = "SELECT " + derived + ", CASE WHEN " + accessExpired("ac") + " THEN 'EXPIRED' WHEN :batchExpired AND ac.status = 'AVAILABLE' THEN 'EXPIRED' ELSE ac.status END AS state"
                    + " FROM (SELECT *" + cheap + ") ac";
            total = jdbc.sql("SELECT count(*) FROM (" + inner + ") c WHERE state = :status")
                    .param("center", centerId).param("batch", batchId).param("code", code).param("batchExpired", batchExpired).param("status", statusFilter)
                    .query(Long.class).single();
            rows = jdbc.sql("SELECT * FROM (" + inner + ") c WHERE state = :status ORDER BY seq LIMIT :limit OFFSET :offset")
                    .param("center", centerId).param("batch", batchId).param("code", code).param("batchExpired", batchExpired).param("status", statusFilter)
                    .param("limit", paging.size()).param("offset", paging.offset())
                    .query((rs, i) -> codeRow(rs, batchExpired))
                    .list();
        }
        Map<UUID, String> masked = contacts.masked(rows.stream().map(CodeRow::activatedBy).filter(Objects::nonNull).distinct().toList());
        List<CodeView> items = rows.stream().map(row -> row.view(row.activatedBy() == null ? null : masked.get(row.activatedBy()))).toList();
        return new PageResponse<>(items, paging.page(), paging.size(), total);
    }

    /** Một dòng của danh sách mã của lô: mã chưa kèm học sinh (tra dạng che một lần cho cả trang). */
    private record CodeRow(UUID id, int seq, String code, String status, Instant activatedAt, Instant cancelledAt, Instant sentAt, int sentCount,
                           UUID activatedBy, Instant accessEnd) {

        CodeView view(String student) {
            return new CodeView(id, seq, code, status, activatedAt, cancelledAt, sentAt, sentCount, student, accessEnd);
        }
    }

    private static CodeRow codeRow(ResultSet rs, boolean batchExpired) throws SQLException {
        String status = rs.getString("status");
        if ((batchExpired && STATUS_AVAILABLE.equals(status)) || rs.getBoolean("access_expired")) {
            status = STATUS_EXPIRED;
        }
        return new CodeRow(rs.getObject("id", UUID.class), rs.getInt("seq"), CodeFormat.display(rs.getString("code")), status,
                instant(rs, "activated_at"), instant(rs, "cancelled_at"), instant(rs, "sent_at"), rs.getInt("sent_count"),
                rs.getObject("activated_by", UUID.class), instant(rs, "access_end"));
    }

    private BatchRow requireBatch(UUID centerId, UUID batchId) {
        // Lọc theo center_id: lô của trung tâm khác trả 404 như không tồn tại.
        return jdbc.sql("SELECT " + BATCH_COLUMNS + " FROM code_batches WHERE id = :id AND center_id = :center")
                .param("id", batchId).param("center", centerId)
                .query(CodeBatchService::mapBatch)
                .optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CODE_BATCH_NOT_FOUND", "Không tìm thấy lô mã."));
    }

    /** Đếm trạng thái và lấy tên khoá cho cả danh sách: mỗi việc một câu SELECT. */
    private List<BatchView> views(UUID centerId, List<BatchRow> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        List<UUID> ids = rows.stream().map(BatchRow::id).toList();
        Map<UUID, Map<String, Integer>> counts = new HashMap<>();
        Map<UUID, Integer> unsent = new HashMap<>();
        jdbc.sql("""
                        SELECT ac.batch_id,
                               CASE WHEN ac.status = 'ACTIVATED' AND e.access_end < now() THEN 'EXPIRED' ELSE ac.status END AS state,
                               count(*) AS n,
                               count(*) FILTER (WHERE ac.status = 'AVAILABLE' AND ac.sent_at IS NULL) AS unsent
                          FROM activation_codes ac
                          JOIN code_batches cb ON cb.id = ac.batch_id
                          LEFT JOIN enrollments e ON e.student_id = ac.activated_by AND e.center_id = ac.center_id AND e.course_id = cb.course_id
                         WHERE ac.center_id = :center AND ac.batch_id IN (:ids) GROUP BY ac.batch_id, state""")
                .param("center", centerId).param("ids", ids)
                .query((rs, i) -> {
                    UUID batchId = rs.getObject("batch_id", UUID.class);
                    unsent.merge(batchId, rs.getInt("unsent"), Integer::sum);
                    return counts.computeIfAbsent(batchId, k -> new HashMap<>()).put(rs.getString("state"), rs.getInt("n"));
                })
                .list();
        Map<UUID, String> titles = catalog.titles(rows.stream().map(BatchRow::courseId).distinct().toList());
        Map<UUID, String> worlds = catalog.worlds(rows.stream().map(BatchRow::courseId).distinct().toList());
        Map<UUID, String> creators = staff.names(centerId, rows.stream().map(BatchRow::createdBy).distinct().toList());

        Instant now = Instant.now();
        return rows.stream().map(row -> {
            Map<String, Integer> byStatus = counts.getOrDefault(row.id(), Map.of());
            int available = byStatus.getOrDefault(STATUS_AVAILABLE, 0);
            // Lô "tính từ ngày cấp" đã quá hạn: mã chưa dùng thành EXPIRED (mục 2, điểm 2). Mã đã kích hoạt thì EXPIRED khi
            // quyền học hết hạn (cột `state` ở câu SELECT trên).
            boolean expired = row.expired(now);
            Counts c = new Counts(expired ? 0 : available, byStatus.getOrDefault(STATUS_ACTIVATED, 0),
                    byStatus.getOrDefault(STATUS_CANCELLED, 0),
                    (expired ? available : 0) + byStatus.getOrDefault(STATUS_EXPIRED, 0),
                    expired ? 0 : unsent.getOrDefault(row.id(), 0));
            return view(row, titles.get(row.courseId()), worlds.get(row.courseId()), creators.get(row.createdBy()), c);
        }).toList();
    }

    private static BatchView view(BatchRow row, String courseTitle, String courseWorld, String createdByName, Counts counts) {
        return new BatchView(row.id(), row.number(), createdByName, row.courseId(), courseTitle, courseWorld, row.label(), row.quantity(), row.durationMonths(),
                row.validityFrom(), row.expiresAt(), row.creditPerCode(), row.creditPerCode() * row.quantity(), row.createdAt(), counts,
                row.exportedAt());
    }

    // ── Xuất file ─────────────────────────────────────────────────────────────

    /** @param code dạng hiển thị {@code XXXX-XXXX-XXXX-XXXX}; {@code status} đã tính EXPIRED */
    record ExportCode(int seq, String code, String status) {
    }

    record ExportData(BatchView batch, List<ExportCode> codes) {
    }

    /**
     * Toàn bộ mã của một lô để xuất Excel hoặc in thẻ. Mã kích hoạt là bí mật (ai có mã là dùng được), nên mỗi lần xuất
     * ghi nhật ký cùng transaction với việc đọc. Đọc xong thì trả về, việc dựng file làm NGOÀI transaction.
     *
     * @param format {@code xlsx} hoặc {@code pdf}, chỉ để ghi nhật ký
     */
    @Transactional
    ExportData exportData(UUID centerId, UUID batchId, String format, UUID actorStaffId) {
        BatchRow batch = requireBatch(centerId, batchId);
        Instant now = Instant.now();
        List<ExportCode> codes = jdbc.sql("SELECT " + CODE_COLUMNS
                        + " FROM activation_codes WHERE center_id = :center AND batch_id = :batch ORDER BY seq")
                .param("center", centerId).param("batch", batchId)
                .query((rs, i) -> {
                    CodeView c = mapCode(rs, batch.expired(now));
                    return new ExportCode(c.seq(), c.code(), c.status());
                })
                .list();

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("format", format);
        payload.put("codes", codes.size());
        audit.record(AuditLog.ACTOR_STAFF, actorStaffId, centerId, "code.export", "code_batch", batchId.toString(), payload);
        // Mã trong file có thể được phát tay: màn gửi email cảnh báo (V30, A3).
        jdbc.sql("UPDATE code_batches SET exported_at = now() WHERE id = :id AND center_id = :center")
                .param("id", batchId).param("center", centerId).update();

        return new ExportData(views(centerId, List.of(batch)).getFirst(), codes);
    }

    // ── Huỷ mã ────────────────────────────────────────────────────────────────

    /**
     * Huỷ mã chưa kích hoạt và hoàn đủ credit đã trừ cho mã đó (Câu 10). Đổi trạng thái bằng
     * {@code UPDATE ... WHERE status = 'AVAILABLE'} (AGENTS.md, quy tắc 5): bấm huỷ hai lần, hay huỷ đúng lúc học sinh
     * kích hoạt, thì chỉ một bên đổi được dòng. Mã EXPIRED của lô "tính từ ngày cấp" vẫn là AVAILABLE trong DB nên huỷ
     * được để lấy lại credit (mục 2, điểm 2).
     */
    @Transactional
    Cancelled cancel(UUID centerId, UUID codeId, UUID actorStaffId) {
        // Trung tâm tạm ngưng hay đóng thì sổ credit và trạng thái mã đứng yên (dễ điều tra khi có khiếu nại; rà soát bảo mật 16/11).
        // Trạng thái kiểm ngay trong câu UPDATE (JOIN centers), KHÔNG khoá dòng centers trước: kích hoạt mã khoá dòng mã rồi mới lấy
        // KEY SHARE dòng centers qua khoá ngoại của enrollments, nên huỷ mà khoá centers (FOR UPDATE) trước thì hai bên chờ nhau
        // (deadlock). Còn lại một deadlock hiếm cũ giữa huỷ và gửi cùng một mã (gửi khoá centers rồi mới tới dòng mã).
        record Changed(UUID batchId, int creditPerCode) {
        }
        Optional<Changed> changed = jdbc.sql("""
                        UPDATE activation_codes c SET status = 'CANCELLED', cancelled_at = now(), cancelled_by = :actor
                          FROM code_batches b, centers ce
                         WHERE c.id = :id AND c.center_id = :center AND c.status = 'AVAILABLE' AND b.id = c.batch_id
                           AND ce.id = c.center_id AND ce.status = 'ACTIVE'
                        RETURNING c.batch_id, b.credit_per_code""")
                .param("actor", actorStaffId).param("id", codeId).param("center", centerId)
                .query((rs, i) -> new Changed(rs.getObject("batch_id", UUID.class), rs.getInt("credit_per_code")))
                .optional();

        if (changed.isEmpty()) {
            String centerStatusNow = jdbc.sql("SELECT status FROM centers WHERE id = :id").param("id", centerId)
                    .query(String.class).optional().orElse("");
            if (!"ACTIVE".equals(centerStatusNow)) {
                throw new ApiException(HttpStatus.CONFLICT, "CENTER_NOT_ACTIVE",
                        "Trung tâm đang tạm khoá hoặc đã ngừng nên không thực hiện được thao tác này.");
            }
            CodeView current = findCode(centerId, codeId)
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CODE_NOT_FOUND", "Không tìm thấy mã."));
            if (STATUS_CANCELLED.equals(current.status())) {
                return new Cancelled(current, 0);
            }
            throw new ApiException(HttpStatus.CONFLICT, "CODE_ALREADY_ACTIVATED", "Mã đã được kích hoạt nên không huỷ được.");
        }

        int refund = changed.get().creditPerCode();
        Integer balanceAfter = refund > 0 ? ledger.refundCodeCancel(centerId, codeId, refund, actorStaffId) : null;

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("batchId", changed.get().batchId());
        payload.put("refundedCredits", refund);
        payload.put("balanceAfter", balanceAfter);
        audit.record(AuditLog.ACTOR_STAFF, actorStaffId, centerId, "code.cancel", "activation_code", codeId.toString(), payload);

        return new Cancelled(findCode(centerId, codeId).orElseThrow(), refund);
    }

    private Optional<CodeView> findCode(UUID centerId, UUID codeId) {
        return jdbc.sql("SELECT " + CODE_COLUMNS + " FROM activation_codes WHERE id = :id AND center_id = :center")
                .param("id", codeId).param("center", centerId)
                .query((rs, i) -> mapCode(rs, false))
                .optional();
    }

    // ── Đọc dòng ──────────────────────────────────────────────────────────────

    private static BatchRow mapBatch(ResultSet rs, int row) throws SQLException {
        OffsetDateTime expiresAt = rs.getObject("expires_at", OffsetDateTime.class);
        OffsetDateTime exportedAt = rs.getObject("exported_at", OffsetDateTime.class);
        return new BatchRow(rs.getObject("id", UUID.class), rs.getInt("number"), rs.getObject("created_by", UUID.class), rs.getObject("course_id", UUID.class), rs.getObject("request_id", UUID.class),
                rs.getString("label"), rs.getInt("quantity"), rs.getInt("duration_months"), rs.getString("validity_from"),
                expiresAt == null ? null : expiresAt.toInstant(), rs.getInt("credit_per_code"),
                rs.getObject("created_at", OffsetDateTime.class).toInstant(), exportedAt == null ? null : exportedAt.toInstant());
    }

    /** @param batchExpired lô "tính từ ngày cấp" đã quá hạn: mã AVAILABLE hiển thị EXPIRED */
    private static CodeView mapCode(ResultSet rs, boolean batchExpired) throws SQLException {
        String status = rs.getString("status");
        if ((batchExpired && STATUS_AVAILABLE.equals(status)) || rs.getBoolean("access_expired")) {
            status = STATUS_EXPIRED;
        }
        return new CodeView(rs.getObject("id", UUID.class), rs.getInt("seq"), CodeFormat.display(rs.getString("code")), status,
                instant(rs, "activated_at"), instant(rs, "cancelled_at"), instant(rs, "sent_at"), rs.getInt("sent_count"), null, null);
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }
}
