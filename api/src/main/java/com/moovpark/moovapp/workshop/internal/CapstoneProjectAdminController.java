package com.moovpark.moovapp.workshop.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.staff.CenterRole;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.UUID;

/** Giáo viên mở dự án đúng như lúc em nộp (chỉ đọc). Trung tâm từ host: bài của trung tâm khác là 404. */
@RestController
@RequestMapping("/api/admin/reports/capstones/{id}")
class CapstoneProjectAdminController {

    private final CenterAccess access;
    private final CapstoneProjects projects;

    CapstoneProjectAdminController(CenterAccess access, CapstoneProjects projects) {
        this.access = access;
        this.projects = projects;
    }

    /** Thông tin bản nộp; với Xưởng App kèm {@code design} và {@code blocks} để chạy ngay trên trang. */
    @GetMapping("/project")
    CapstoneProjects.CapstoneProject project(@PathVariable UUID id) {
        return projects.submitted(access.require(CenterRole.TEACHER).centerId(), id);
    }

    /** File dự án của Sân khấu Khối ({@code .sb3}) hay Sân khấu Bé. */
    @GetMapping("/project-file")
    void file(HttpServletResponse response, @PathVariable UUID id) throws IOException {
        StageProjectService.ProjectFile file = projects.submittedFile(access.require(CenterRole.TEACHER).centerId(), id);
        StageFiles.write(response, file, "project");
    }
}
