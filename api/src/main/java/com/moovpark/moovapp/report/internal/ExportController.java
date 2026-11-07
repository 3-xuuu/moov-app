package com.moovpark.moovapp.report.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.code.StudentEnrollments;
import com.moovpark.moovapp.staff.CenterRole;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Xuất báo cáo học sinh ra Excel bằng job nền (plan mục 4.9, 4.12). Yêu cầu trả 202 ngay; giáo viên hỏi lại trạng thái, khi DONE thì có
 * {@code downloadUrl} (URL ký 10 phút, gọi lại để lấy URL mới). Trung tâm lấy từ HOST: job của trung tâm khác là 404.
 */
@RestController
@RequestMapping("/api/admin/reports/exports")
class ExportController {

    /** @param courseId null là mọi khoá; @param filter ALL (mặc định), ACTIVE hoặc EXPIRED */
    record ExportRequest(UUID courseId, @Pattern(regexp = "ALL|ACTIVE|EXPIRED") String filter) {
    }

    private final CenterAccess access;
    private final ExportService exports;

    ExportController(CenterAccess access, ExportService exports) {
        this.access = access;
        this.exports = exports;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    ExportService.ExportJob request(@Valid @RequestBody ExportRequest request) {
        CenterAccess.Context center = access.require(CenterRole.TEACHER);
        return exports.request(center.centerId(), center.staffId(), request.courseId(), request.filter() == null ? StudentEnrollments.ALL : request.filter());
    }

    @GetMapping
    List<ExportService.ExportJob> list() {
        CenterAccess.Context center = access.require(CenterRole.TEACHER);
        return exports.list(center.centerId());
    }

    @GetMapping("/{jobId}")
    ExportService.ExportJob get(@PathVariable UUID jobId) {
        CenterAccess.Context center = access.require(CenterRole.TEACHER);
        return exports.get(center.centerId(), jobId);
    }
}
