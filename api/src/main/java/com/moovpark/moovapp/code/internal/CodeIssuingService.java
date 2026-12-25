package com.moovpark.moovapp.code.internal;

import com.moovpark.moovapp.center.CenterStatusGuard;
import com.moovpark.moovapp.code.CodeIssuing;
import com.moovpark.moovapp.content.CourseCatalog;
import com.moovpark.moovapp.credit.CreditLedger;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Tạo mã cho nguồn không phải nhân viên (đơn mua khoá). Cùng quy tắc với tạo lô: khoá dòng trung tâm rồi đòi ACTIVE, trừ credit qua
 * {@link CreditLedger} (khoá sổ theo id lô), mã sinh bằng {@link CodeFormat}. Khác ở chỗ lô không có người tạo và có đúng một mã.
 */
@Service
class CodeIssuingService implements CodeIssuing {

    private final JdbcClient jdbc;
    private final CenterStatusGuard centerStatus;
    private final CourseCatalog catalog;
    private final CreditLedger ledger;
    private final CodeCosts costs;
    private final AuditLog audit;

    CodeIssuingService(JdbcClient jdbc, CenterStatusGuard centerStatus, CourseCatalog catalog, CreditLedger ledger, CodeCosts costs, AuditLog audit) {
        this.jdbc = jdbc;
        this.centerStatus = centerStatus;
        this.catalog = catalog;
        this.ledger = ledger;
        this.costs = costs;
        this.audit = audit;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Issued issueOne(Request request) {
        List<UUID> courseIds = request.courseIds();
        if (courseIds == null || courseIds.isEmpty() || new HashSet<>(courseIds).size() != courseIds.size()) {
            throw new IllegalArgumentException("courseIds phải không rỗng và không trùng");
        }
        // Khoá dòng trung tâm TRƯỚC khi tra khoá chống trùng: hai lượt cùng requestId chạy song song thì lượt sau đợi rồi thấy lô của lượt trước.
        centerStatus.lockActive(request.centerId());
        Optional<Issued> existing = find(request.centerId(), request.requestId());
        if (existing.isPresent()) {
            return replay(request, existing.get());
        }

        List<CourseCatalog.Course> courses = new ArrayList<>(courseIds.size());
        for (UUID courseId : courseIds) {
            courses.add(catalog.findUsable(request.centerId(), courseId)
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Không tìm thấy khoá học.")));
        }
        CourseCatalog.Course primary = courses.getFirst();
        int creditPerCode = 0;
        if (request.chargeCredit()) {
            for (CourseCatalog.Course course : courses) {
                creditPerCode += costs.perCode(course.source(), request.durationMonths());
            }
        }

        UUID batchId = UUID.randomUUID();
        jdbc.sql("""
                        INSERT INTO code_batches (id, center_id, course_id, request_id, label, quantity, duration_months,
                                                  validity_from, expires_at, course_source, credit_per_code, created_by, source_ref,
                                                  ai_buddy_included, ai_buddy_daily_cap, trial)
                        VALUES (:id, :center, :course, :request, :label, 1, :months, 'ACTIVATION', NULL, :source, :credit, NULL, :ref, :buddy, :buddyCap, :trial)""")
                .param("id", batchId).param("center", request.centerId()).param("course", primary.id()).param("request", request.requestId())
                .param("label", request.label()).param("months", request.durationMonths()).param("source", primary.source())
                .param("credit", creditPerCode).param("ref", request.sourceRef())
                .param("buddy", request.aiBuddyIncluded()).param("buddyCap", request.aiBuddyIncluded() ? request.aiBuddyDailyCap() : null)
                .param("trial", request.trial())
                .update();
        for (CourseCatalog.Course extra : courses.subList(1, courses.size())) {
            jdbc.sql("INSERT INTO code_batch_extra_courses (batch_id, course_id) VALUES (:batch, :course)")
                    .param("batch", batchId).param("course", extra.id()).update();
        }
        // Sổ credit khoá theo id lô nên không có hai dòng cho một lô; lô 0 credit (trung tâm bán lẻ của Moov) không ghi sổ.
        // Không có nhân viên làm việc này: actor là null (như dòng nạp tiền).
        int balanceAfter = ledger.chargeCodeIssue(request.centerId(), batchId, creditPerCode, null);

        UUID codeId = UUID.randomUUID();
        String code = CodeFormat.generate();
        jdbc.sql("INSERT INTO activation_codes (id, center_id, batch_id, seq, code) VALUES (:id, :center, :batch, 1, :code)")
                .param("id", codeId).param("center", request.centerId()).param("batch", batchId).param("code", code).update();

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("source", request.sourceRef());
        payload.put("courses", courseIds.size());
        payload.put("durationMonths", request.durationMonths());
        payload.put("creditTotal", creditPerCode);
        payload.put("balanceAfter", balanceAfter);
        audit.record(AuditLog.ACTOR_SYSTEM, null, request.centerId(), "code.batch_create", "code_batch", batchId.toString(), payload);
        return new Issued(batchId, codeId, CodeFormat.display(code), true);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Issued issueAndActivate(Request request, UUID studentId) {
        Issued issued = issueOne(request);
        if (!issued.created()) {
            return issued;
        }
        int claimed = jdbc.sql("UPDATE activation_codes SET status = 'ACTIVATED', activated_at = now(), activated_by = :student WHERE id = :id AND status = 'AVAILABLE'")
                .param("student", studentId).param("id", issued.codeId()).update();
        if (claimed != 1) {
            throw new IllegalStateException("Mã vừa tạo không kích hoạt được: " + issued.codeId());
        }
        for (UUID courseId : request.courseIds()) {
            // Hạn tối thiểu là bây giờ + số tháng của mã; khoá đang có hạn dài hơn thì giữ. Tiến độ gắn với dòng enrollments nên giữ nguyên dòng.
            jdbc.sql("""
                            INSERT INTO enrollments (student_id, center_id, course_id, access_start, access_end, ai_buddy_included, ai_buddy_daily_cap, trial)
                            VALUES (:student, :center, :course, now(), now() + make_interval(months => :months), :buddy, :buddyCap, :trial)
                            ON CONFLICT (student_id, center_id, course_id) DO UPDATE SET
                                access_end = GREATEST(enrollments.access_end, EXCLUDED.access_end),
                                ai_buddy_included = enrollments.ai_buddy_included OR EXCLUDED.ai_buddy_included,
                                ai_buddy_daily_cap = GREATEST(enrollments.ai_buddy_daily_cap, EXCLUDED.ai_buddy_daily_cap), trial = EXCLUDED.trial, updated_at = now()""")
                    .param("student", studentId).param("center", request.centerId()).param("course", courseId).param("months", request.durationMonths())
                    .param("buddy", request.aiBuddyIncluded()).param("buddyCap", request.aiBuddyIncluded() ? request.aiBuddyDailyCap() : null)
                    .param("trial", request.trial())
                    .update();
        }
        audit.record(AuditLog.ACTOR_SYSTEM, null, request.centerId(), "code.auto_activate", "activation_code", issued.codeId().toString(),
                Map.of("source", request.sourceRef(), "courses", request.courseIds().size()));
        return issued;
    }

    @Override
    @Transactional(readOnly = true)
    public int creditCost(UUID centerId, List<UUID> courseIds, int durationMonths) {
        int total = 0;
        for (UUID courseId : courseIds) {
            CourseCatalog.Course course = catalog.findUsable(centerId, courseId)
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Không tìm thấy khoá học."));
            total += costs.perCode(course.source(), durationMonths);
        }
        return total;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<String> availableCode(UUID centerId, UUID codeId) {
        return jdbc.sql("""
                        SELECT c.code FROM activation_codes c JOIN code_batches b ON b.id = c.batch_id
                         WHERE c.id = :id AND c.center_id = :center AND c.status = 'AVAILABLE'
                           AND (b.expires_at IS NULL OR b.expires_at > now())""")
                .param("id", codeId).param("center", centerId)
                .query(String.class).optional()
                .map(CodeFormat::display);
    }

    @Override
    @Transactional(readOnly = true)
    public Set<UUID> unavailable(UUID centerId, java.util.Collection<UUID> codeIds) {
        if (codeIds.isEmpty()) {
            return Set.of();
        }
        return new HashSet<>(jdbc.sql("""
                        SELECT c.id FROM activation_codes c JOIN code_batches b ON b.id = c.batch_id
                         WHERE c.center_id = :center AND c.id IN (:ids)
                           AND NOT (c.status = 'AVAILABLE' AND (b.expires_at IS NULL OR b.expires_at > now()))""")
                .param("center", centerId).param("ids", codeIds).query(UUID.class).list());
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Issued> find(UUID centerId, UUID requestId) {
        return jdbc.sql("""
                        SELECT b.id AS batch_id, c.id AS code_id, c.code FROM code_batches b
                          JOIN activation_codes c ON c.batch_id = b.id AND c.seq = 1
                         WHERE b.center_id = :center AND b.request_id = :request""")
                .param("center", centerId).param("request", requestId)
                .query((rs, i) -> new Issued(rs.getObject("batch_id", UUID.class), rs.getObject("code_id", UUID.class),
                        CodeFormat.display(rs.getString("code")), false))
                .optional();
    }

    /** Cùng requestId mà khác khoá hay thời hạn là lỗi của người gọi (chống dùng lại khoá chống trùng cho việc khác). */
    private Issued replay(Request request, Issued existing) {
        record Stored(UUID primary, int months) {
        }
        Stored stored = jdbc.sql("SELECT course_id, duration_months FROM code_batches WHERE id = :id")
                .param("id", existing.batchId())
                .query((rs, i) -> new Stored(rs.getObject("course_id", UUID.class), rs.getInt("duration_months"))).single();
        Set<UUID> storedExtra = new HashSet<>(jdbc.sql("SELECT course_id FROM code_batch_extra_courses WHERE batch_id = :id")
                .param("id", existing.batchId()).query(UUID.class).list());
        Set<UUID> asked = new HashSet<>(request.courseIds().subList(1, request.courseIds().size()));
        if (!stored.primary().equals(request.courseIds().getFirst()) || stored.months() != request.durationMonths() || !storedExtra.equals(asked)) {
            throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED", "requestId này đã được dùng cho một mã khác.");
        }
        return existing;
    }
}
