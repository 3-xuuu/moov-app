package com.moovpark.moovapp.student.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.staff.CenterRole;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Trung tâm reset thiết bị cho học sinh (B10, plan mục 4.6). Trung tâm lấy từ host, người thao tác từ JWT. */
@RestController
@RequestMapping("/api/admin/students/{studentId}")
class StudentAdminController {

    private final CenterAccess access;
    private final StudentAdminService admin;

    StudentAdminController(CenterAccess access, StudentAdminService admin) {
        this.access = access;
        this.admin = admin;
    }

    /** TEACHER làm được: giáo viên là người nhận yêu cầu hỗ trợ của học sinh. */
    @PostMapping("/devices/reset")
    StudentAdminService.ResetResult reset(@PathVariable UUID studentId) {
        CenterAccess.Context center = access.require(CenterRole.TEACHER);
        return admin.resetDevices(center.centerId(), studentId, center.staffId());
    }

    /** Đặt lại mật khẩu cho bé chưa có email bố mẹ (Nhóm 19). Mật khẩu tạm chỉ hiện một lần này nên không được cache. */
    @PostMapping("/login/reset")
    ResponseEntity<StudentAdminService.LoginReset> resetLogin(@PathVariable UUID studentId) {
        CenterAccess.Context center = access.require(CenterRole.TEACHER);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(admin.resetLogin(center.centerId(), studentId, center.staffId()));
    }
}
