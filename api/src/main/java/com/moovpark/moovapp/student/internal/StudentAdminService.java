package com.moovpark.moovapp.student.internal;

import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Việc trung tâm làm thay học sinh (B10, plan mục 4.6): reset thiết bị, đặt lại mật khẩu đăng nhập (Nhóm 19). Chỉ áp dụng cho học sinh đã từng vào trung tâm
 * (có dòng {@code student_center_profiles} do kích hoạt mã tạo), nên trung tâm A không đụng được học sinh chỉ học ở B.
 */
@Service
class StudentAdminService {

    record ResetResult(int removedDevices) {
    }

    /** Mật khẩu tạm bản rõ: chỉ đi ra response của đúng lần đặt lại, không lưu, không ghi nhật ký. */
    record LoginReset(String username, String password) {
    }

    private final ChildLogins logins;
    private final JdbcClient jdbc;
    private final AuditLog audit;
    private final RateLimiter limiter;
    private final PlatformSettings settings;

    StudentAdminService(JdbcClient jdbc, AuditLog audit, RateLimiter limiter, PlatformSettings settings, ChildLogins logins) {
        this.logins = logins;
        this.jdbc = jdbc;
        this.audit = audit;
        this.limiter = limiter;
        this.settings = settings;
    }

    /**
     * Xoá mềm mọi máy đang hoạt động của tài khoản học sinh, trả lại chỗ cho máy mới. Máy bị trung tâm xoá không tính
     * vào lượt tự xoá của học sinh. Thiết bị gắn với tài khoản (dùng chung ở mọi trung tâm), nên reset ở trung tâm A
     * cũng trả chỗ cho máy khi học ở trung tâm B; quyền chỉ xét học sinh đã từng vào trung tâm A.
     *
     * @throws ApiException 404 {@code STUDENT_NOT_FOUND} (không có học sinh, hoặc học sinh chưa từng vào trung tâm này),
     *                      429 {@code DEVICE_RESET_TOO_SOON} (đã reset trong khung giờ của setting)
     */
    @Transactional
    ResetResult resetDevices(UUID centerId, UUID studentId, UUID actorStaffId) {
        // Khoá dòng học sinh: hai lần reset song song hoặc reset chen lúc học sinh đăng ký máy không lọt giới hạn.
        jdbc.sql("SELECT id FROM students WHERE id = :id FOR UPDATE").param("id", studentId)
                .query(UUID.class).optional()
                .orElseThrow(StudentAdminService::studentNotFound);
        boolean belongs = jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM student_center_profiles
                                        WHERE student_id = :student AND center_id = :center)""")
                .param("student", studentId).param("center", centerId).query(Boolean.class).single();
        if (!belongs) {
            throw studentNotFound();
        }
        // Thiết bị gắn với tài khoản (dùng chung mọi trung tâm): một trung tâm lặp lại việc reset sẽ đá học sinh khỏi máy ở trung tâm
        // khác và xoá bộ đếm giới hạn máy. Tối đa một lần mỗi device.center_reset_hours giờ (mặc định 24) cho mỗi học sinh
        // (rà soát bảo mật 16/11). Hỏi SAU khi xác nhận học sinh thuộc trung tâm này (giáo viên trung tâm khác nhận 404, không đốt
        // được lượt của em) và chỉ TÍNH khi thật sự xoá máy (reset lúc em chưa có máy nào không khoá cả các trung tâm khác 24 giờ).
        // Dòng học sinh đã khoá FOR UPDATE nên hai lần reset song song đi lần lượt.
        Duration window = Duration.ofHours(settings.getInt("device.center_reset_hours"));
        String allowance = "device-reset:student:" + studentId;
        if (limiter.isExceeded(allowance, 1, window)) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "DEVICE_RESET_TOO_SOON",
                    "Thiết bị của học sinh này vừa được reset. Hãy thử lại sau " + window.toHours() + " giờ.");
        }
        int removed = jdbc.sql("""
                        UPDATE devices SET removed_at = now(), removed_by = 'CENTER'
                         WHERE student_id = :student AND removed_at IS NULL""")
                .param("student", studentId).update();
        jdbc.sql("UPDATE students SET active_device_id = NULL WHERE id = :id").param("id", studentId).update();
        if (removed > 0) {
            limiter.tryAcquire(allowance, 1, window);
            audit.record(AuditLog.ACTOR_STAFF, actorStaffId, centerId, "device.center_reset", "student", studentId.toString(),
                    Map.of("devicesRemoved", removed));
        }
        return new ResetResult(removed);
    }

    /**
     * Đặt lại mật khẩu cho bé đã tự tạo tài khoản ở trung tâm này và chưa có email bố mẹ (Nhóm 19). Mọi phiên cũ bị thu hồi và bật cờ {@code must_change}: api CHỈ báo cờ (Session), việc bắt bé đổi ở
     * lần vào kế tiếp do web làm.
     *
     * @throws ApiException 404 {@code STUDENT_NOT_FOUND}; 409 {@code PARENT_EMAIL_EXISTS}, {@code LOGIN_OTHER_CENTER}; 429 {@code LOGIN_RESET_TOO_OFTEN}
     */
    @Transactional
    LoginReset resetLogin(UUID centerId, UUID studentId, UUID actorStaffId) {
        // Khoá dòng học sinh: bé thêm email bố mẹ cùng lúc thì một bên đợi bên kia, đã có email là trung tâm không đặt lại được.
        jdbc.sql("SELECT id FROM students WHERE id = :id FOR UPDATE").param("id", studentId)
                .query(UUID.class).optional()
                .orElseThrow(StudentAdminService::studentNotFound);
        boolean belongs = jdbc.sql("SELECT EXISTS (SELECT 1 FROM student_center_profiles WHERE student_id = :student AND center_id = :center)")
                .param("student", studentId).param("center", centerId).query(Boolean.class).single();
        if (!belongs) {
            throw studentNotFound();
        }
        if (logins.hasParentEmail(studentId)) {
            throw new ApiException(HttpStatus.CONFLICT, "PARENT_EMAIL_EXISTS", "Bé đã có email bố mẹ: dùng \"Quên mật khẩu\" để gửi mã về bố mẹ.");
        }
        if (!logins.resettableBy(centerId, List.of(studentId)).contains(studentId)) {
            throw new ApiException(HttpStatus.CONFLICT, "LOGIN_OTHER_CENTER", "Chỉ trung tâm nơi bé tự tạo tài khoản mới đặt lại được mật khẩu.");
        }
        if (!limiter.tryAcquire("child-login-reset:student:" + studentId, settings.getInt("child_login.center_resets_per_day"), Duration.ofDays(1))) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "LOGIN_RESET_TOO_OFTEN", "Mật khẩu của bé vừa được đặt lại nhiều lần, hãy thử lại vào ngày mai.");
        }
        String password = logins.randomPassword();
        logins.savePassword(studentId, password, true);
        logins.revokeSessions(studentId, Optional.empty());
        audit.record(AuditLog.ACTOR_STAFF, actorStaffId, centerId, "student.login_reset", "student", studentId.toString(), Map.of());
        return new LoginReset(logins.usernameOf(studentId).orElseThrow(), password);
    }

    private static ApiException studentNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "STUDENT_NOT_FOUND", "Không tìm thấy học sinh ở trung tâm này.");
    }
}
