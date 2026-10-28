package com.moovpark.moovapp.student.internal;

import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.student.CurrentStudent;
import com.moovpark.moovapp.student.StudentDevices;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Thiết bị của học sinh (Câu 18, plan mục 4.6): tối đa {@code device.max_active} máy, chỉ một máy học tại một thời điểm,
 * tự xoá máy tối đa {@code device.self_remove_per_year} lần trong 12 tháng. Mỗi trình duyệt là một máy.
 */
@Service
class DeviceService implements StudentDevices {

    record DeviceView(UUID id, String label, Instant createdAt, Instant lastSeenAt, boolean current, boolean active) {
    }

    /** @param selfRemovalsLeft số lần tự xoá còn lại trong 12 tháng (lần xoá máy chưa học bài nào không tính) */
    record DeviceList(List<DeviceView> devices, int maxDevices, int selfRemovalsLeft, boolean currentRegistered) {
    }

    private final JdbcClient jdbc;
    private final PlatformSettings settings;
    private final AuditLog audit;
    private final CurrentStudent currentStudent;
    private final StudentCookies cookies;

    DeviceService(JdbcClient jdbc, PlatformSettings settings, AuditLog audit, CurrentStudent currentStudent, StudentCookies cookies) {
        this.jdbc = jdbc;
        this.settings = settings;
        this.audit = audit;
        this.currentStudent = currentStudent;
        this.cookies = cookies;
    }

    /**
     * Đăng ký máy của request cho học sinh. Máy đã đăng ký thì chỉ cập nhật lần cuối thấy. Khoá dòng học sinh để hai máy mới
     * đăng nhập cùng lúc không cùng lọt qua giới hạn.
     *
     * @return id máy, hoặc rỗng nếu tài khoản đã đủ máy (học sinh phải xoá một máy rồi đăng ký lại)
     */
    @Transactional
    Optional<UUID> register(UUID studentId, UUID deviceUid, String userAgent) {
        lockStudent(studentId);
        Optional<UUID> existing = findActive(studentId, deviceUid);
        if (existing.isPresent()) {
            jdbc.sql("UPDATE devices SET last_seen_at = now() WHERE id = :id").param("id", existing.get()).update();
            return existing;
        }
        int active = jdbc.sql("SELECT count(*) FROM devices WHERE student_id = :student AND removed_at IS NULL")
                .param("student", studentId).query(Integer.class).single();
        if (active >= settings.getInt("device.max_active")) {
            return Optional.empty();
        }
        return jdbc.sql("INSERT INTO devices (student_id, device_uid, label) VALUES (:student, :uid, :label) RETURNING id")
                .param("student", studentId).param("uid", deviceUid).param("label", label(userAgent))
                .query(UUID.class).optional();
    }

    @Transactional(readOnly = true)
    DeviceList list(UUID studentId, Optional<UUID> currentUid) {
        UUID active = jdbc.sql("SELECT active_device_id FROM students WHERE id = :id").param("id", studentId)
                .query((rs, i) -> rs.getObject("active_device_id", UUID.class)).optional().orElse(null);
        List<DeviceView> devices = jdbc.sql("""
                        SELECT id, device_uid, label, created_at, last_seen_at FROM devices
                         WHERE student_id = :student AND removed_at IS NULL ORDER BY created_at""")
                .param("student", studentId)
                .query((rs, i) -> new DeviceView(rs.getObject("id", UUID.class), rs.getString("label"),
                        rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                        rs.getObject("last_seen_at", OffsetDateTime.class).toInstant(),
                        currentUid.isPresent() && currentUid.get().equals(rs.getObject("device_uid", UUID.class)),
                        rs.getObject("id", UUID.class).equals(active)))
                .list();
        int left = Math.max(0, settings.getInt("device.self_remove_per_year") - countedSelfRemovals(studentId));
        return new DeviceList(devices, settings.getInt("device.max_active"), left, devices.stream().anyMatch(DeviceView::current));
    }

    /**
     * Học sinh tự xoá một máy. Máy từng học bài thì tốn một trong các lượt tự xoá của 12 tháng; hết lượt thì từ chối và
     * học sinh liên hệ trung tâm để reset. Máy chưa học bài nào (ví dụ tab Safari dùng để kích hoạt mã trước khi cài app)
     * xoá thoải mái (mục 2, điểm 12).
     */
    @Transactional
    void remove(UUID studentId, UUID deviceId) {
        // Khoá dòng học sinh: hai lần xoá song song không cùng thấy "còn lượt".
        lockStudent(studentId);
        boolean learned = jdbc.sql("SELECT first_learned_at IS NOT NULL FROM devices WHERE id = :id AND student_id = :student AND removed_at IS NULL")
                .param("id", deviceId).param("student", studentId).query(Boolean.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "DEVICE_NOT_FOUND", "Không tìm thấy thiết bị."));
        if (learned && countedSelfRemovals(studentId) >= settings.getInt("device.self_remove_per_year")) {
            throw new ApiException(HttpStatus.FORBIDDEN, "DEVICE_REMOVAL_LIMIT",
                    "Bạn đã dùng hết số lần tự xoá thiết bị trong năm, hãy liên hệ trung tâm để được reset.");
        }
        jdbc.sql("UPDATE devices SET removed_at = now(), removed_by = 'STUDENT' WHERE id = :id").param("id", deviceId).update();
        jdbc.sql("UPDATE students SET active_device_id = NULL WHERE id = :id AND active_device_id = :device")
                .param("id", studentId).param("device", deviceId).update();
        audit.record(AuditLog.ACTOR_STUDENT, studentId, null, "device.self_remove", "device", deviceId.toString(),
                Map.of("countedAsRemoval", learned));
    }

    /** "Học trên máy này?": máy của request thành máy đang học, máy kia nhận 409 ở lần gọi tiếp theo. */
    @Transactional
    void claim(UUID studentId, UUID deviceUid) {
        UUID deviceId = findActive(studentId, deviceUid)
                .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "DEVICE_NOT_REGISTERED", "Thiết bị này chưa được đăng ký."));
        jdbc.sql("UPDATE students SET active_device_id = :device WHERE id = :id").param("id", studentId).param("device", deviceId).update();
    }

    @Override
    @Transactional
    public UUID requireActive(HttpServletRequest request) {
        UUID studentId = currentStudent.requireId();
        UUID deviceUid = cookies.readDevice(request)
                .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "DEVICE_NOT_REGISTERED", "Thiết bị này chưa được đăng ký."));
        UUID deviceId = findActive(studentId, deviceUid)
                .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "DEVICE_NOT_REGISTERED", "Thiết bị này chưa được đăng ký."));

        // Chưa có máy nào đang học thì máy này giành chỗ bằng một câu UPDATE có điều kiện: hai máy cùng lúc thì chỉ một máy thắng.
        jdbc.sql("UPDATE students SET active_device_id = :device WHERE id = :id AND active_device_id IS NULL")
                .param("id", studentId).param("device", deviceId).update();
        UUID active = jdbc.sql("SELECT active_device_id FROM students WHERE id = :id").param("id", studentId)
                .query((rs, i) -> rs.getObject("active_device_id", UUID.class)).single();
        if (!deviceId.equals(active)) {
            throw new ApiException(HttpStatus.CONFLICT, "OTHER_DEVICE_ACTIVE", "Tài khoản đang học trên một thiết bị khác.");
        }
        // Đường nóng của app học: chỉ ghi khi máy lần đầu học, hoặc đã hơn một phút kể từ lần cuối.
        jdbc.sql("""
                        UPDATE devices SET last_seen_at = now(), first_learned_at = COALESCE(first_learned_at, now())
                         WHERE id = :id AND (first_learned_at IS NULL OR last_seen_at < now() - interval '1 minute')""")
                .param("id", deviceId).update();
        return studentId;
    }

    private void lockStudent(UUID studentId) {
        jdbc.sql("SELECT id FROM students WHERE id = :id FOR UPDATE").param("id", studentId).query(UUID.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Cần đăng nhập."));
    }

    private Optional<UUID> findActive(UUID studentId, UUID deviceUid) {
        return jdbc.sql("SELECT id FROM devices WHERE student_id = :student AND device_uid = :uid AND removed_at IS NULL")
                .param("student", studentId).param("uid", deviceUid).query(UUID.class).optional();
    }

    private int countedSelfRemovals(UUID studentId) {
        return jdbc.sql("""
                        SELECT count(*) FROM devices
                         WHERE student_id = :student AND removed_by = 'STUDENT' AND first_learned_at IS NOT NULL
                           AND removed_at > now() - interval '12 months'""")
                .param("student", studentId).query(Integer.class).single();
    }

    /** Tên dễ đọc cho danh sách máy: "iPhone · Safari". Không lưu nguyên User-Agent. */
    static String label(String userAgent) {
        String ua = userAgent == null ? "" : userAgent;
        String os = ua.contains("iPhone") ? "iPhone" : ua.contains("iPad") ? "iPad" : ua.contains("Android") ? "Android"
                : ua.contains("Windows") ? "Windows" : ua.contains("Mac OS") ? "Mac" : ua.contains("Linux") ? "Linux" : "Thiết bị";
        String browser = ua.contains("Edg/") ? "Edge" : ua.contains("Firefox/") ? "Firefox"
                : (ua.contains("Chrome/") || ua.contains("CriOS/")) ? "Chrome" : ua.contains("Safari/") ? "Safari" : null;
        return browser == null ? os : os + " · " + browser;
    }
}
