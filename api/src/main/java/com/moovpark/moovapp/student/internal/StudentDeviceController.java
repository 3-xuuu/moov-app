package com.moovpark.moovapp.student.internal;

import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.student.CurrentStudent;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.Optional;
import java.util.UUID;

/** Danh sách máy, đăng ký máy này, xoá máy, giành quyền học (plan mục 4.6). Học sinh luôn lấy từ token, không từ đường dẫn. */
@RestController
@RequestMapping("/api/student/devices")
class StudentDeviceController {

    private final DeviceService devices;
    private final CurrentStudent currentStudent;
    private final StudentCookies cookies;

    StudentDeviceController(DeviceService devices, CurrentStudent currentStudent, StudentCookies cookies) {
        this.devices = devices;
        this.currentStudent = currentStudent;
        this.cookies = cookies;
    }

    @GetMapping
    DeviceService.DeviceList list(HttpServletRequest http) {
        return devices.list(currentStudent.requireId(), cookies.readDevice(http));
    }

    /** Đăng ký máy này sau khi học sinh đã xoá bớt một máy. 409 {@code DEVICE_LIMIT_REACHED} nếu vẫn đủ máy. */
    @PostMapping("/current")
    DeviceService.DeviceList registerCurrent(HttpServletRequest http, HttpServletResponse response) {
        UUID studentId = currentStudent.requireId();
        UUID uid = cookies.readDevice(http).orElseGet(UUID::randomUUID);
        if (devices.register(studentId, uid, http.getHeader(HttpHeaders.USER_AGENT)).isEmpty()) {
            throw new ApiException(HttpStatus.CONFLICT, "DEVICE_LIMIT_REACHED", "Tài khoản đã đủ số thiết bị, hãy xoá một thiết bị.");
        }
        cookies.writeDevice(response, uid);
        return devices.list(studentId, Optional.of(uid));
    }

    /** Trả lời "Học trên máy này?" (mã {@code OTHER_DEVICE_ACTIVE}): máy này thành máy đang học. */
    @PostMapping("/current/claim")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void claim(HttpServletRequest http) {
        UUID uid = cookies.readDevice(http)
                .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "DEVICE_NOT_REGISTERED", "Thiết bị này chưa được đăng ký."));
        devices.claim(currentStudent.requireId(), uid);
    }

    @DeleteMapping("/{deviceId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void remove(@PathVariable UUID deviceId) {
        devices.remove(currentStudent.requireId(), deviceId);
    }
}
