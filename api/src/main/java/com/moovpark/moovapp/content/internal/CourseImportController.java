package com.moovpark.moovapp.content.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.shared.security.CurrentStaff;
import com.moovpark.moovapp.staff.CenterRole;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Nhập khoá do AI dựng sẵn (lát I5). TEACHER của trung tâm lấy từ host; khoá luôn là NHÁP MỚI của trung tâm đó, nên không có đường nào chạm khoá trung tâm khác.
 * {@code ?dryRun=true}: chỉ kiểm, gom mọi lỗi theo {@code path}. 201 khi tạo, 200 khi gọi lại cùng {@code draftId} (trả khoá đã có).
 * Thân là JSON thô ({@link JsonNode}) vì bộ kiểm tự đọc từng trường để báo MỌI lỗi theo đường dẫn, không dừng ở lỗi đầu tiên của Jackson. Caddy cho đường dẫn này tới 16MB.
 */
@RestController
@RequestMapping("/api/admin/course-imports")
class CourseImportController {

    private final CenterAccess access;
    private final CurrentStaff staff;
    private final CourseImportService service;

    CourseImportController(CenterAccess access, CurrentStaff staff, CourseImportService service) {
        this.access = access;
        this.staff = staff;
        this.service = service;
    }

    /** Nhập theo mã bản nháp: BE tự kéo bản nháp từ ai-service (đường chính cho giáo viên). */
    record FromAi(@jakarta.validation.constraints.NotBlank String draftId) {
    }

    @PostMapping("/from-ai")
    ResponseEntity<?> fromAi(@jakarta.validation.Valid @RequestBody FromAi request, @RequestParam(defaultValue = "false") boolean dryRun) {
        var center = access.require(CenterRole.TEACHER);
        // Gọi lại cùng draftId trả khoá cũ mà không kéo gì và không tốn lượt; còn lại đi cùng đường với nhập thân JSON.
        if (!dryRun && request.draftId().matches(com.moovpark.moovapp.content.CourseImports.DRAFT_ID_PATTERN)) {
            CourseImportService.Imported again = service.replay(center.centerId(), com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode().put("draftId", request.draftId()));
            if (again != null) {
                return ResponseEntity.ok(again);
            }
        }
        service.checkRate(center.centerId(), request.draftId(), dryRun);
        JsonNode body = service.fetchDraft(center.centerId(), request.draftId());
        if (dryRun) {
            return ResponseEntity.ok(service.dryRun(center.centerId(), body));
        }
        CourseImportService.Imported done = service.importCourse(center.centerId(), staff.requireId(), body);
        return ResponseEntity.status(done.created() ? HttpStatus.CREATED : HttpStatus.OK).body(done);
    }

    @PostMapping
    ResponseEntity<?> importCourse(@RequestBody JsonNode body, @RequestParam(defaultValue = "false") boolean dryRun) {
        var center = access.require(CenterRole.TEACHER);
        if (dryRun) {
            service.checkRate(center.centerId(), null, true);
            return ResponseEntity.ok(service.dryRun(center.centerId(), body));
        }
        // Gọi lại cùng draftId (ai-service thử lại sau khi mất phản hồi) không tạo gì nên không tốn lượt hạn mức.
        CourseImportService.Imported again = service.replay(center.centerId(), body);
        if (again != null) {
            return ResponseEntity.ok(again);
        }
        service.checkRate(center.centerId(), CourseImportService.draftIdOf(body), false);
        CourseImportService.Imported done = service.importCourse(center.centerId(), staff.requireId(), body);
        return ResponseEntity.status(done.created() ? HttpStatus.CREATED : HttpStatus.OK).body(done);
    }
}
