package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.tenant.CurrentTenant;
import com.moovpark.moovapp.student.CurrentStudent;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * XP, streak, huy hiệu, bảng xếp hạng và biệt danh của học sinh (plan mục 4.9, tuần 6). Chỉ cần đăng nhập, KHÔNG qua cổng "máy đang
 * học" (như trang chủ, {@link HomeController}): xem điểm của mình chưa phải là đang học, không được giành chỗ của máy khác. Học sinh
 * lấy từ token, trung tâm từ host.
 */
@RestController
@RequestMapping("/api/student")
class GamificationController {

    record NicknameRequest(@NotNull String nickname) {
    }

    private final CurrentStudent student;
    private final CurrentTenant tenant;
    private final CenterLookup centers;
    private final Gamification gamification;

    GamificationController(CurrentStudent student, CurrentTenant tenant, CenterLookup centers, Gamification gamification) {
        this.student = student;
        this.tenant = tenant;
        this.centers = centers;
        this.gamification = gamification;
    }

    @GetMapping("/progress")
    Gamification.Progress progress() {
        UUID studentId = student.requireId();
        return gamification.progress(studentId, centerId());
    }

    /** Top 20 tuần này của trung tâm, hoặc của một khoá (`courseId`), kèm dòng của chính học sinh. */
    @GetMapping("/leaderboard")
    Gamification.Leaderboard leaderboard(@RequestParam(required = false) UUID courseId) {
        UUID studentId = student.requireId();
        return gamification.leaderboard(studentId, centerId(), courseId);
    }

    /** Đặt hoặc đổi biệt danh: có biệt danh mới vào bảng xếp hạng. */
    @PutMapping("/nickname")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void setNickname(@Valid @RequestBody NicknameRequest request) {
        UUID studentId = student.requireId();
        gamification.setNickname(studentId, centerId(), request.nickname());
    }

    record AvatarRequest(@NotNull String avatar) {
    }

    /** Chọn avatar miễn phí (không cần cấp độ hay mua). */
    @PutMapping("/avatar")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void setAvatar(@Valid @RequestBody AvatarRequest request) {
        UUID studentId = student.requireId();
        gamification.setAvatar(studentId, centerId(), request.avatar());
    }

    @DeleteMapping("/nickname")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void clearNickname() {
        UUID studentId = student.requireId();
        gamification.clearNickname(studentId, centerId());
    }

    private UUID centerId() {
        return centers.findBySlug(tenant.requireCenterSlug())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm."))
                .id();
    }
}
