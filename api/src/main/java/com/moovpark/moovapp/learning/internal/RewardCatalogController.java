package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.shared.security.CurrentStaff;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Nhiệm vụ mỗi ngày và vật phẩm cửa hàng ở màn Cài đặt của Moov. Quyền MOOV_ADMIN do SecurityConfig quy định cho cả {@code /api/moov-admin/**}. */
@RestController
@RequestMapping("/api/moov-admin/rewards")
class RewardCatalogController {

    /** @param thresholdPct bắt buộc với nhiệm vụ SPEAKING, null với loại khác */
    record QuestUpdateRequest(@NotNull @Min(1) @Max(100) Integer target, @Min(1) @Max(100) Integer thresholdPct, @NotNull @Min(1) @Max(1_000) Integer rewardEnergy, @NotNull Boolean enabled) {
    }

    /** @param requiredBadge null là không đòi huy hiệu; @param requiredLevel 1 là không đòi cấp */
    record ItemUpdateRequest(@NotNull @Min(1) @Max(100_000) Integer price, Gamification.Badge requiredBadge, @NotNull @Min(1) @Max(100) Integer requiredLevel, @NotNull Boolean enabled) {
    }

    private final RewardCatalog catalog;
    private final CurrentStaff staff;

    RewardCatalogController(RewardCatalog catalog, CurrentStaff staff) {
        this.catalog = catalog;
        this.staff = staff;
    }

    @GetMapping
    RewardCatalog.RewardsAdmin all() {
        return catalog.all();
    }

    @PutMapping("/quests/{key}")
    RewardCatalog.QuestAdmin updateQuest(@PathVariable String key, @Valid @RequestBody QuestUpdateRequest request) {
        return catalog.updateQuest(staff.requireId(), key, request.target(), request.thresholdPct(), request.rewardEnergy(), request.enabled());
    }

    @PutMapping("/items/{key}")
    RewardCatalog.ItemAdmin updateItem(@PathVariable String key, @Valid @RequestBody ItemUpdateRequest request) {
        return catalog.updateItem(staff.requireId(), key, request.price(), request.requiredBadge(), request.requiredLevel(), request.enabled());
    }
}
