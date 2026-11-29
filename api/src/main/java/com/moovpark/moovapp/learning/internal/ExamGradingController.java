package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import com.moovpark.moovapp.staff.CenterRole;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Chấm bài viết của đề thi (B25): giáo viên (TEACHER) trong trung tâm của host. Đặt ở {@code /api/admin/reports/...} như các báo cáo khác. Trung tâm lấy từ host,
 * không từ body hay đường dẫn; lần thi của trung tâm khác là 404.
 */
@RestController
@RequestMapping("/api/admin/reports/exam-writings")
class ExamGradingController {

    record GradeRequest(@NotNull Double score, @Size(max = 2000) String comment) {
    }

    private final CenterAccess access;
    private final ExamGradingService grading;

    ExamGradingController(CenterAccess access, ExamGradingService grading) {
        this.access = access;
        this.grading = grading;
    }

    /** {@code status}: PENDING (mặc định), GRADED hoặc ALL. */
    @GetMapping
    PageResponse<ExamGradingService.WritingItem> list(@RequestParam(defaultValue = "PENDING") @Pattern(regexp = "PENDING|GRADED|ALL") String status, @RequestParam(required = false) Integer page,
                                                      @RequestParam(required = false) Integer size) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        Paging paging = Paging.of(page, size);
        return grading.list(context.centerId(), status, paging.page(), paging.size());
    }

    @PutMapping("/{attemptId}/{activityId}")
    ExamGradingService.WritingItem grade(@PathVariable UUID attemptId, @PathVariable UUID activityId, @Valid @RequestBody GradeRequest request) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return grading.grade(context.centerId(), context.staffId(), attemptId, activityId, request.score(), request.comment());
    }
}
