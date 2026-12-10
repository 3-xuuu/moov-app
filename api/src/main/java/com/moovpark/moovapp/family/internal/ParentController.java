package com.moovpark.moovapp.family.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.tenant.CurrentTenant;
import com.moovpark.moovapp.student.ParentMode;
import com.moovpark.moovapp.student.ParentSettings;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Chế độ phụ huynh (plan GĐ2 B16): tổng quan học tập của con và cài đặt. Endpoint nào cũng mở đầu bằng {@link ParentMode#requireUnlocked}: phụ huynh đã
 * nhập PIN trên đúng máy này. Học sinh từ phiên đăng nhập, trung tâm từ host; không có id học sinh hay trung tâm nào trong URL hay body. Gia hạn và thiết bị
 * dùng lại endpoint có sẵn ({@code /api/student/activate}, {@code /api/student/devices}), không có bản riêng ở đây.
 */
@RestController
@RequestMapping("/api/student/parent")
class ParentController {

    /** PUT thay toàn bộ: thiếu trường là 400 (không lặng lẽ đặt lại về mặc định). {@code dailyLimitMinutes} và {@code curfewFrom} null là bỏ giới hạn. */
    record UpdateRequest(Integer dailyLimitMinutes, String curfewFrom, @NotNull Boolean leaderboardHidden, @NotNull Boolean aiEnabled, @NotNull Boolean weeklyReport,
                         @NotNull Boolean sensorsEnabled) {
    }

    private final ParentMode parentMode;
    private final CurrentTenant tenant;
    private final CenterLookup centers;
    private final ParentOverviewService overview;
    private final ParentSettingsFacade settings;

    ParentController(ParentMode parentMode, CurrentTenant tenant, CenterLookup centers, ParentOverviewService overview, ParentSettingsFacade settings) {
        this.parentMode = parentMode;
        this.tenant = tenant;
        this.centers = centers;
        this.overview = overview;
        this.settings = settings;
    }

    /** {@code days}: 1 (hôm nay), 7 (mặc định) hoặc 30. */
    @GetMapping("/overview")
    ParentOverviewService.ParentOverview parentOverview(HttpServletRequest request, @RequestParam(required = false) Integer days) {
        UUID studentId = parentMode.requireUnlocked(request);
        return overview.overview(studentId, centerId(), days == null ? 7 : days);
    }

    @GetMapping("/settings")
    ParentSettingsFacade.FamilySettings parentSettings(HttpServletRequest request) {
        UUID studentId = parentMode.requireUnlocked(request);
        return settings.get(studentId, centerId());
    }

    @PutMapping("/settings")
    ParentSettingsFacade.FamilySettings updateParentSettings(HttpServletRequest request, @Valid @RequestBody UpdateRequest body) {
        UUID studentId = parentMode.requireUnlocked(request);
        return settings.update(studentId, centerId(), new ParentSettings.ParentSettingsView(body.dailyLimitMinutes(), body.curfewFrom(), body.aiEnabled(), body.weeklyReport(), body.sensorsEnabled()),
                body.leaderboardHidden());
    }

    private UUID centerId() {
        return centers.findBySlug(tenant.requireCenterSlug())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm."))
                .id();
    }
}
