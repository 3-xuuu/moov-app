package com.moovpark.moovapp.student.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.staff.CenterRole;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Trung tâm reset thiết bị cho học sinh (B10, plan mục 4.6). Trung tâm lấy từ host, người thao tác từ JWT. */
@RestController
@RequestMapping("/api/admin/students/{studentId}/devices")
class StudentAdminController {

    private final CenterAccess access;
    private final StudentAdminService admin;

    StudentAdminController(CenterAccess access, StudentAdminService admin) {
        this.access = access;
        this.admin = admin;
    }

    /** TEACHER làm được: giáo viên là người nhận yêu cầu hỗ trợ của học sinh. */
    @PostMapping("/reset")
    StudentAdminService.ResetResult reset(@PathVariable UUID studentId) {
        CenterAccess.Context center = access.require(CenterRole.TEACHER);
        return admin.resetDevices(center.centerId(), studentId, center.staffId());
    }
}
