package com.moovpark.moovapp.arena.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.tenant.CurrentTenant;
import com.moovpark.moovapp.student.CurrentStudent;
import com.moovpark.moovapp.student.StudentDevices;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Đấu thực hành của học sinh. Học sinh từ phiên đăng nhập, trung tâm từ host: không có id học sinh hay trung tâm nào trong URL hay body. Tạo và vào trận đi qua
 * {@link StudentDevices#requireActive} như thách đấu; danh sách bài và trạng thái chỉ cần đăng nhập.
 */
@RestController
@RequestMapping("/api/student/arena/practice")
class PracticeDuelController {

    record PracticeCreateRequest(@NotNull UUID courseId, @NotNull UUID activityId) {
    }

    /** @param code mã 6 ký tự bạn gửi (không phân biệt hoa thường, khoảng trắng hai đầu bị bỏ) */
    record PracticeJoinRequest(@NotBlank @Size(max = 12) String code) {
    }

    private final CurrentStudent student;
    private final StudentDevices devices;
    private final CurrentTenant tenant;
    private final CenterLookup centers;
    private final PracticeDuels duels;

    PracticeDuelController(CurrentStudent student, StudentDevices devices, CurrentTenant tenant, CenterLookup centers, PracticeDuels duels) {
        this.student = student;
        this.devices = devices;
        this.tenant = tenant;
        this.centers = centers;
        this.duels = duels;
    }

    /** Các bài dự án em có thể chọn để đấu. */
    @GetMapping("/tasks")
    PracticeDuels.PracticeTasks tasks() {
        return duels.tasks(student.requireId(), centerId());
    }

    /** Trận hiện tại của em (chờ bạn, đang chạy, hay vừa xong). Máy khách hỏi mỗi giây. */
    @GetMapping("/duel")
    PracticeDuels.PracticeState current() {
        return duels.current(student.requireId(), centerId());
    }

    @PostMapping("/duel")
    PracticeDuels.PracticeState create(HttpServletRequest request, @Valid @RequestBody PracticeCreateRequest body) {
        return duels.create(devices.requireActive(request), centerId(), body.courseId(), body.activityId());
    }

    @PostMapping("/duel/join")
    PracticeDuels.PracticeState join(HttpServletRequest request, @Valid @RequestBody PracticeJoinRequest body) {
        return duels.join(devices.requireActive(request), centerId(), body.code());
    }

    /** Rời trận đang chờ bạn. */
    @DeleteMapping("/duel")
    PracticeDuels.PracticeState leave() {
        return duels.leave(student.requireId(), centerId());
    }

    private UUID centerId() {
        return centers.findBySlug(tenant.requireCenterSlug())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm."))
                .id();
    }
}
