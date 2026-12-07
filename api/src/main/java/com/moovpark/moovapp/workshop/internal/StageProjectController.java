package com.moovpark.moovapp.workshop.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.tenant.CurrentTenant;
import com.moovpark.moovapp.student.CurrentStudent;
import com.moovpark.moovapp.student.StudentDevices;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.io.InputStream;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Sân khấu Khối phía học sinh (S1). Lưu và tải dự án chỉ cần đăng nhập và khoá còn hạn (như Xưởng App: KHÔNG qua cổng "máy đang học", lưu nháp không giành chỗ); NỘP bài qua
 * {@link StudentDevices#requireActive} như mọi lần nộp. Học sinh từ token, trung tâm từ host.
 *
 * <p>Thân PUT là {@code application/octet-stream} và version ở header {@code X-Project-Version}: KHÔNG khai {@code @RequestParam} hay {@code @RequestBody} (Spring đọc hết thân vào bộ nhớ
 * không giới hạn); service đọc có chặn từ {@code request.getInputStream()} sau các cổng quyền và hạn mức.</p>
 */
@RestController
@RequestMapping("/api/student/courses/{courseId}/activities/{activityId}/stage")
class StageProjectController {

    private final StageProjectService service;
    private final CurrentStudent student;
    private final StudentDevices devices;
    private final CurrentTenant tenant;
    private final CenterLookup centers;

    StageProjectController(StageProjectService service, CurrentStudent student, StudentDevices devices, CurrentTenant tenant, CenterLookup centers) {
        this.service = service;
        this.student = student;
        this.devices = devices;
        this.tenant = tenant;
        this.centers = centers;
    }

    @GetMapping("/project")
    StageProjectService.ProjectMeta meta(@PathVariable UUID courseId, @PathVariable UUID activityId) {
        return service.meta(student.requireId(), centerId(), courseId, activityId);
    }

    /** File {@code .sb3} (dự án em đã lưu, không thì dự án mẫu); {@code X-Project-Version} và {@code X-Project-Saved} đi cùng để app biết version đang sửa. */
    @GetMapping("/project.sb3")
    void file(HttpServletResponse response, @PathVariable UUID courseId, @PathVariable UUID activityId) throws IOException {
        StageProjectService.ProjectFile file = service.file(student.requireId(), centerId(), courseId, activityId);
        response.setHeader("X-Project-Version", String.valueOf(file.version()));
        response.setHeader("X-Project-Saved", String.valueOf(file.saved()));
        StageFiles.write(response, file, "project.sb3");
    }

    @PutMapping("/project")
    StageProjectService.ProjectSaved save(HttpServletRequest request, @PathVariable UUID courseId, @PathVariable UUID activityId) throws IOException {
        UUID studentId = student.requireId();
        int expected = version(request.getHeader("X-Project-Version"));
        try (InputStream body = request.getInputStream()) {
            return service.save(studentId, centerId(), courseId, activityId, expected, request.getContentLengthLong(), body);
        }
    }

    @PostMapping("/submit")
    StageProjectService.StageSubmitResult submit(HttpServletRequest request, @PathVariable UUID courseId, @PathVariable UUID activityId) {
        UUID studentId = devices.requireActive(request);
        return service.submit(studentId, centerId(), courseId, activityId);
    }

    private static int version(String header) {
        try {
            int value = Integer.parseInt(header == null ? "" : header.trim());
            if (value >= 0) {
                return value;
            }
        } catch (NumberFormatException ignored) {
            // rơi xuống lỗi chung
        }
        throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Thiếu hoặc sai header X-Project-Version.");
    }

    private UUID centerId() {
        return centers.findBySlug(tenant.requireCenterSlug()).orElseThrow(NOT_FOUND).id();
    }

    private static final Supplier<ApiException> NOT_FOUND = () -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm.");
}
