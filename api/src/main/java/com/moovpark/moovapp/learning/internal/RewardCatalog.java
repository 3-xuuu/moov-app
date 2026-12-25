package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Moov admin sửa danh mục nhiệm vụ mỗi ngày ({@code daily_quests}) và vật phẩm cửa hàng ({@code shop_items}). Chỉ sửa SỐ, điều kiện và bật tắt
 * của dòng có sẵn: thêm món hay loại nhiệm vụ mới cần hình, chữ và nguồn tiến độ trong code nên vẫn đi bằng migration.
 *
 * <p>Đổi ở đây không đụng cái em đã có: nhiệm vụ đang làm dở hôm nay giữ mục tiêu và thưởng chụp lúc bắt đầu ({@code quest_progress}), món đã mua
 * vẫn của em.</p>
 */
@Service
class RewardCatalog {

    record QuestAdmin(String key, String kind, int target, Integer thresholdPct, int rewardEnergy, boolean enabled) {
    }

    record ItemAdmin(String key, String category, int price, String requiredBadge, int requiredLevel, boolean enabled) {
    }

    /** @param badges mọi huy hiệu chọn được làm điều kiện mua */
    record RewardsAdmin(List<QuestAdmin> quests, List<ItemAdmin> items, List<String> badges) {
    }

    private final JdbcClient jdbc;
    private final AuditLog audit;

    RewardCatalog(JdbcClient jdbc, AuditLog audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    RewardsAdmin all() {
        List<QuestAdmin> quests = jdbc.sql("SELECT key, kind, target, threshold_pct, reward_energy, enabled FROM daily_quests ORDER BY position, key")
                .query(QuestAdmin.class).list();
        List<ItemAdmin> items = jdbc.sql("SELECT key, category, price_energy AS price, required_badge, required_level, enabled FROM shop_items ORDER BY category, position, key")
                .query(ItemAdmin.class).list();
        return new RewardsAdmin(quests, items, Arrays.stream(Gamification.Badge.values()).map(Enum::name).toList());
    }

    /** @throws ApiException 404 {@code QUEST_NOT_FOUND}; 400 {@code QUEST_THRESHOLD_INVALID} chỉ nhiệm vụ luyện nói có điểm đạt, và bắt buộc có */
    @Transactional
    QuestAdmin updateQuest(UUID actor, String key, int target, Integer thresholdPct, int rewardEnergy, boolean enabled) {
        QuestAdmin before = jdbc.sql("SELECT key, kind, target, threshold_pct, reward_energy, enabled FROM daily_quests WHERE key = :key FOR UPDATE")
                .param("key", key).query(QuestAdmin.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "QUEST_NOT_FOUND", "Không tìm thấy nhiệm vụ."));
        if (Quests.Kind.SPEAKING.name().equals(before.kind()) != (thresholdPct != null)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "QUEST_THRESHOLD_INVALID", "Chỉ nhiệm vụ luyện nói có điểm đạt, và phải có.");
        }
        QuestAdmin after = new QuestAdmin(key, before.kind(), target, thresholdPct, rewardEnergy, enabled);
        if (after.equals(before)) {
            return before;
        }
        jdbc.sql("UPDATE daily_quests SET target = :target, threshold_pct = :threshold, reward_energy = :reward, enabled = :enabled WHERE key = :key")
                .param("target", target).param("threshold", thresholdPct).param("reward", rewardEnergy).param("enabled", enabled).param("key", key).update();
        audit.record(AuditLog.ACTOR_STAFF, actor, null, "reward.quest_update", "daily_quest", key, Map.of("before", values(before), "after", values(after)));
        return after;
    }

    /** @throws ApiException 404 {@code ITEM_NOT_FOUND} */
    @Transactional
    ItemAdmin updateItem(UUID actor, String key, int price, Gamification.Badge requiredBadge, int requiredLevel, boolean enabled) {
        ItemAdmin before = jdbc.sql("SELECT key, category, price_energy AS price, required_badge, required_level, enabled FROM shop_items WHERE key = :key FOR UPDATE")
                .param("key", key).query(ItemAdmin.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ITEM_NOT_FOUND", "Không tìm thấy vật phẩm."));
        String badge = requiredBadge == null ? null : requiredBadge.name();
        ItemAdmin after = new ItemAdmin(key, before.category(), price, badge, requiredLevel, enabled);
        if (after.equals(before)) {
            return before;
        }
        jdbc.sql("UPDATE shop_items SET price_energy = :price, required_badge = :badge, required_level = :level, enabled = :enabled WHERE key = :key")
                .param("price", price).param("badge", badge).param("level", requiredLevel).param("enabled", enabled).param("key", key).update();
        audit.record(AuditLog.ACTOR_STAFF, actor, null, "reward.item_update", "shop_item", key, Map.of("before", values(before), "after", values(after)));
        return after;
    }

    // LinkedHashMap chứ không Map.of: điểm đạt và huy hiệu có thể null.
    private static Map<String, Object> values(QuestAdmin q) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("target", q.target());
        out.put("thresholdPct", q.thresholdPct());
        out.put("rewardEnergy", q.rewardEnergy());
        out.put("enabled", q.enabled());
        return out;
    }

    private static Map<String, Object> values(ItemAdmin i) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("price", i.price());
        out.put("requiredBadge", i.requiredBadge());
        out.put("requiredLevel", i.requiredLevel());
        out.put("enabled", i.enabled());
        return out;
    }
}
