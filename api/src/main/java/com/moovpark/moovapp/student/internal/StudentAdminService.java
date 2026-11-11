package com.moovpark.moovapp.student.internal;

import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.UUID;

/**
 * Việc trung tâm làm thay học sinh (B10, plan mục 4.6): reset thiết bị. Chỉ áp dụng cho học sinh đã từng vào trung tâm
 * (có dòng {@code student_center_profiles} do kích hoạt mã tạo), nên trung tâm A không đụng được học sinh chỉ học ở B.
 */
@Service
class StudentAdminService {

    record ResetResult(int removedDevices) {
    }

    private final JdbcClient jdbc;
    private final AuditLog audit;

    StudentAdminService(JdbcClient jdbc, AuditLog audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    /**
     * Xoá mềm mọi máy đang hoạt động của tài khoản học sinh, trả lại chỗ cho máy mới. Máy bị trung tâm xoá không tính
     * vào lượt tự xoá của học sinh. Thiết bị gắn với tài khoản (dùng chung ở mọi trung tâm), nên reset ở trung tâm A
     * cũng trả chỗ cho máy khi học ở trung tâm B; quyền chỉ xét học sinh đã từng vào trung tâm A.
     *
     * @throws ApiException 404 {@code STUDENT_NOT_FOUND} (không có học sinh, hoặc học sinh chưa từng vào trung tâm này)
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
        int removed = jdbc.sql("""
                        UPDATE devices SET removed_at = now(), removed_by = 'CENTER'
                         WHERE student_id = :student AND removed_at IS NULL""")
                .param("student", studentId).update();
        jdbc.sql("UPDATE students SET active_device_id = NULL WHERE id = :id").param("id", studentId).update();
        if (removed > 0) {
            audit.record(AuditLog.ACTOR_STAFF, actorStaffId, centerId, "device.center_reset", "student", studentId.toString(),
                    Map.of("devicesRemoved", removed));
        }
        return new ResetResult(removed);
    }

    private static ApiException studentNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "STUDENT_NOT_FOUND", "Không tìm thấy học sinh ở trung tâm này.");
    }
}
