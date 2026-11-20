package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.tenant.CurrentTenant;
import com.moovpark.moovapp.student.CurrentStudent;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Năng lượng, nhiệm vụ hằng ngày và rương (plan GĐ2 B12). Như {@link GamificationController}: chỉ cần đăng nhập, KHÔNG qua cổng "máy
 * đang học" (xem nhiệm vụ và nhận thưởng chưa phải là đang học, không được giành chỗ của máy khác). Học sinh lấy từ token, trung tâm
 * từ host; không có id học sinh hay trung tâm nào trong URL hay body.
 */
@RestController
@RequestMapping("/api/student")
class QuestsController {

    private final CurrentStudent student;
    private final CurrentTenant tenant;
    private final CenterLookup centers;
    private final Quests quests;
    private final Chests chests;

    QuestsController(CurrentStudent student, CurrentTenant tenant, CenterLookup centers, Quests quests, Chests chests) {
        this.student = student;
        this.tenant = tenant;
        this.centers = centers;
        this.quests = quests;
        this.chests = chests;
    }

    /** Nhiệm vụ hôm nay và tiến độ, giờ làm mới, rương tuần, rương chặng chưa nhận, số dư năng lượng. */
    @GetMapping("/quests")
    Quests.QuestBoard board() {
        return quests.board(student.requireId(), centerId());
    }

    /** Nhận thưởng một nhiệm vụ hôm nay. Bấm lại trả 200 với {@code alreadyClaimed = true} và không cộng gì. */
    @PostMapping("/quests/{key}/claim")
    Chests.RewardClaim claimQuest(@PathVariable String key) {
        return quests.claim(student.requireId(), centerId(), key);
    }

    /** {@code week}: thứ Hai của tuần cần nhận ({@code weekChest.weekStart} của màn nhiệm vụ); bỏ trống là tuần có thể nhận. */
    @PostMapping("/chests/week/claim")
    Chests.RewardClaim claimWeekChest(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate week) {
        return quests.claimWeekChest(student.requireId(), centerId(), week);
    }

    @PostMapping("/chests/module/{moduleId}/claim")
    Chests.RewardClaim claimModuleChest(@PathVariable UUID moduleId) {
        return chests.claimModule(student.requireId(), centerId(), moduleId);
    }

    private UUID centerId() {
        return centers.findBySlug(tenant.requireCenterSlug())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm."))
                .id();
    }
}
