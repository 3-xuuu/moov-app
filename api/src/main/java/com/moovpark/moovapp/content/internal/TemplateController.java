package com.moovpark.moovapp.content.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.staff.CenterRole;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Mẫu khoá học cho trung tâm (C2, thay Kho Moov): xem các mẫu Moov đã xuất bản và dựng khoá nháp từ một mẫu. TEACHER làm được (như tạo khoá). Trung tâm lấy từ host
 * ({@link CenterAccess}); mẫu không thuộc trung tâm nào nên không có phân quyền theo trung tâm, chỉ lọc mẫu đã xuất bản.
 */
@RestController
@RequestMapping("/api/admin/templates")
class TemplateController {

    record TemplateCreatedCourse(UUID courseId) {
    }

    private final CenterAccess access;
    private final TemplateService templates;

    TemplateController(CenterAccess access, TemplateService templates) {
        this.access = access;
        this.templates = templates;
    }

    @GetMapping
    List<TemplateService.TemplateSummary> list() {
        access.require(CenterRole.TEACHER);
        return templates.listPublished();
    }

    @GetMapping("/{id}")
    TemplateService.TemplateDetail get(@PathVariable UUID id) {
        access.require(CenterRole.TEACHER);
        return templates.getPublished(id);
    }

    /** Dựng khoá nháp từ mẫu; trả id khoá để web mở Studio. */
    @PostMapping("/{id}/use")
    @ResponseStatus(HttpStatus.CREATED)
    TemplateCreatedCourse use(@PathVariable UUID id) {
        CenterAccess.Context center = access.require(CenterRole.TEACHER);
        return new TemplateCreatedCourse(templates.use(center.centerId(), center.staffId(), id));
    }
}
