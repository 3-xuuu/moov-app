package com.moovpark.moovapp.code.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.credit.CreditQuery;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import com.moovpark.moovapp.staff.CenterRole;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Code Engine trong trang quản trị trung tâm (plan mục 4.7). Trung tâm lấy từ host ({@link CenterAccess}).
 *
 * <p>Quyền: TEACHER xem lô và mã (để phát mã cho phụ huynh); chỉ OWNER tạo lô (tiêu credit) và huỷ mã (hoàn credit).</p>
 */
@RestController
@RequestMapping("/api/admin")
class CodeAdminController {

    private final CenterAccess access;
    private final CodeBatchService batches;
    private final CreditQuery credits;
    private final PlatformSettings settings;
    private final RateLimiter limiter;

    CodeAdminController(CenterAccess access, CodeBatchService batches, CreditQuery credits, PlatformSettings settings, RateLimiter limiter) {
        this.access = access;
        this.batches = batches;
        this.credits = credits;
        this.settings = settings;
        this.limiter = limiter;
    }

    /**
     * @param quantity       trần thật là setting {@code code.max_per_batch}; 10.000 ở đây chỉ chặn giá trị vô lý
     * @param durationMonths 3, 6 hoặc 12 (Câu 7, 8); số khác trong khoảng bị service từ chối
     * @param validityFrom   ACTIVATION (mặc định ở giao diện) hoặc ISSUE
     * @param requestId      do giao diện sinh mới mỗi lần mở form; gửi lại cùng giá trị thì chỉ tạo một lô
     */
    record CreateBatchRequest(
            @NotNull UUID courseId,
            @Min(1) @Max(10_000) int quantity,
            @Min(3) @Max(12) int durationMonths,
            @NotNull @Pattern(regexp = "ACTIVATION|ISSUE") String validityFrom,
            @Size(max = 100) String label,
            @NotNull UUID requestId) {

        CreateBatchRequest {
            label = label == null || label.isBlank() ? null : label.trim();
        }
    }

    /**
     * Dữ liệu cho form tạo lô. {@code creditCost} theo nguồn khoá (OWN, LIBRARY) rồi số tháng, như setting
     * {@code code.credit_cost}. {@code codeIssuingBlocked}: tạo lô sẽ bị 409 {@code CODE_ISSUING_BLOCKED}, giao diện khoá nút
     * Tạo lô và nói lý do ({@code blockedReason}: {@code MIN_TOPUP} là chưa nạp đủ mức tối thiểu, Figma V5-16).
     */
    record IssueOptions(int creditBalance, int maxPerBatch, Map<String, Map<String, Integer>> creditCost,
                        boolean codeIssuingBlocked, String blockedReason) {
    }

    @GetMapping("/code-batches/options")
    IssueOptions options() {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        CreditQuery.Issuing issuing = credits.issuing(context.centerId()).orElse(new CreditQuery.Issuing(0, false, null));
        return new IssueOptions(issuing.balance(), settings.getInt("code.max_per_batch"),
                creditCost(settings.get("code.credit_cost")), issuing.blocked(), issuing.blockedReason());
    }

    @GetMapping("/code-batches")
    PageResponse<CodeBatchService.BatchView> list(@RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size,
                                                  @RequestParam(required = false) String q) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        requireShortQuery(q);
        return batches.list(context.centerId(), q, Paging.of(page, size));
    }

    /** 201 nếu vừa tạo; 200 nếu là lần gửi lặp cùng requestId (lô cũ, không trừ credit lần nữa). */
    @PostMapping("/code-batches")
    ResponseEntity<CodeBatchService.BatchView> create(@Valid @RequestBody CreateBatchRequest request) {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        CodeBatchService.Issued issued = batches.create(context.centerId(), new CodeBatchService.NewBatch(request.courseId(),
                request.quantity(), request.durationMonths(), request.validityFrom(), request.label(),
                request.requestId()), context.staffId());
        return ResponseEntity.status(issued.created() ? HttpStatus.CREATED : HttpStatus.OK).body(issued.batch());
    }

    @GetMapping("/code-batches/{batchId}")
    CodeBatchService.BatchView get(@PathVariable UUID batchId) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return batches.get(context.centerId(), batchId);
    }

    /**
     * Danh sách mã BẢN RÕ cho giáo viên (để phát cho phụ huynh). Mã là bí mật như khi tải file, nên lần xem đầu của một giáo viên
     * với một lô trong một giờ tính như MỘT lượt xuất: có {@code audit_log} ({@code code.list}) và tính vào hạn mức
     * {@link CodeExportController#EXPORTS_PER_CENTER_PER_HOUR} mỗi giờ mỗi trung tâm. Các trang sau của cùng lô trong giờ đó không
     * tính nữa, nếu không lô 1.000 mã (nhiều trang) tự đụng hạn mức.
     */
    @GetMapping("/code-batches/{batchId}/codes")
    PageResponse<CodeBatchService.CodeView> codes(@PathVariable UUID batchId, @RequestParam(required = false) Integer page,
                                                  @RequestParam(required = false) Integer size, @RequestParam(required = false) String status, @RequestParam(required = false) String q) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        requireShortQuery(q);
        if (status != null && !status.isEmpty() && !Set.of("AVAILABLE", "ACTIVATED", "EXPIRED", "CANCELLED").contains(status)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_STATUS", "status phải là AVAILABLE, ACTIVATED, EXPIRED hoặc CANCELLED.");
        }
        String view = "code-view:" + batchId + ":" + context.staffId();
        // Chưa có "lease" của giờ này: đây là lần xem đầu. Hỏi bằng đọc (không tăng bộ đếm): lease chỉ được GIỮ sau khi đã ghi nhật ký,
        // nên lượt bị từ chối hay lỗi không để lại trạng thái nào và hai yêu cầu song song không đẩy nhau thành "đã xem" mà chưa ghi.
        // Hai lần xem đầu song song cùng ghi và cùng tính hạn mức (ghi dư, không bao giờ thiếu).
        if (!limiter.isExceeded(view, 1, Duration.ofHours(1))) {
            // Thứ tự: lô có thật (404 không tốn hạn mức), hạn mức (429 không để lại dòng "đã xem"), nhật ký, rồi mới giữ lease.
            batches.requireBatchExists(context.centerId(), batchId);
            limiter.check("code-export:" + context.centerId(), CodeExportController.EXPORTS_PER_CENTER_PER_HOUR, Duration.ofHours(1));
            batches.recordCodeView(context.centerId(), batchId, context.staffId());
            limiter.tryAcquire(view, 1, Duration.ofHours(1));
        }
        return batches.codes(context.centerId(), batchId, status, q, Paging.of(page, size));
    }

    /** Ô tìm quét ILIKE trên mọi lô: giới hạn độ dài (bằng ghi chú lô dài nhất) để một lời gọi không tốn công vô hạn. */
    private static void requireShortQuery(String q) {
        if (q != null && q.length() > 100) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_QUERY", "Từ khoá tìm tối đa 100 ký tự.");
        }
    }

    /** Huỷ lần hai trả 200 với {@code refundedCredits = 0}: credit chỉ hoàn một lần. */
    @PostMapping("/codes/{codeId}/cancel")
    CodeBatchService.Cancelled cancel(@PathVariable UUID codeId) {
        CenterAccess.Context context = access.require(CenterRole.OWNER);
        return batches.cancel(context.centerId(), codeId, context.staffId());
    }

    private static Map<String, Map<String, Integer>> creditCost(JsonNode node) {
        Map<String, Map<String, Integer>> result = new LinkedHashMap<>();
        node.fields().forEachRemaining(source -> {
            Map<String, Integer> perMonths = new LinkedHashMap<>();
            source.getValue().fields().forEachRemaining(months -> perMonths.put(months.getKey(), months.getValue().intValue()));
            result.put(source.getKey(), perMonths);
        });
        return result;
    }
}
