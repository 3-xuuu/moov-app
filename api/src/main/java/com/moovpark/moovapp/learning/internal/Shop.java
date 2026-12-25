package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * Cửa hàng vật phẩm ảo (V42, plan GĐ2 B13, Figma V2-04): trang phục, khung avatar, theme phòng học, mua bằng năng lượng. Không bán bằng
 * tiền thật. Năng lượng và đồ đều của MỘT trung tâm (như XP).
 *
 * <p>Mua: {@code INSERT ... ON CONFLICT DO NOTHING} vào {@code student_items} là câu CHIẾM (khoá chính), rồi mới trừ năng lượng qua
 * {@link EnergyLedger} (khoá sổ {@code shop:<vật phẩm>}). Hai bước cùng một transaction: không đủ năng lượng thì ném lỗi và dòng vừa chiếm
 * rollback theo. Mặc: khoá dòng {@code student_stats} để hai lệnh mặc song song không cùng bỏ món cũ rồi cùng đặt món mới (unique index
 * một phần sẽ nổ 500).</p>
 */
@Service
class Shop {

    /**
     * Một món trong cửa hàng, đã ghép với trạng thái của em.
     *
     * @param category {@code OUTFIT}, {@code FRAME} hoặc {@code THEME}
     * @param requiredBadge huy hiệu cần có để mua, null nếu không đòi
     * @param requiredLevel cấp tối thiểu để mua (1 là không đòi); @param locked đòi huy hiệu mà em chưa có HOẶC cấp của em chưa tới {@code requiredLevel}: không mua được (đã mua rồi thì không còn "khoá")
     */
    record ShopEntry(String key, String category, int price, String requiredBadge, int requiredLevel, boolean locked, boolean owned, boolean equipped) {
    }

    /** @param level cấp hiện tại của em ở trung tâm này (cho web ghi "Mở ở cấp N") */
    record ShopCatalog(int energyBalance, int level, List<ShopEntry> items) {
    }

    record ShopPurchase(String key, int price, int energyBalance) {
    }

    private final JdbcClient jdbc;
    private final EnergyLedger energy;
    private final PlatformSettings platform;

    Shop(JdbcClient jdbc, EnergyLedger energy, PlatformSettings platform) {
        this.jdbc = jdbc;
        this.energy = energy;
        this.platform = platform;
    }

    /** Cấp của em ở trung tâm (từ 1): hàm của XP, cùng công thức với {@code /progress}. Chưa có dòng thống kê thì cấp 1. */
    int levelOf(UUID studentId, UUID centerId) {
        long xp = jdbc.sql("SELECT xp_total FROM student_stats WHERE student_id = :student AND center_id = :center")
                .param("student", studentId).param("center", centerId).query(Long.class).optional().orElse(0L);
        return Gamification.levelOf(xp, platform.getInt("gamification.level_base_xp"), platform.getInt("gamification.level_step_xp")).level();
    }

    /** Danh mục còn bán và đồ em đang có (món đã tắt mà em đã mua vẫn hiện). Số câu SELECT cố định (cấp của em, danh mục, số dư năng lượng), không tăng theo số món đã mua. */
    @Transactional(readOnly = true)
    ShopCatalog catalog(UUID studentId, UUID centerId) {
        int level = levelOf(studentId, centerId);
        List<ShopEntry> items = jdbc.sql("""
                        SELECT i.key, i.category, i.price_energy, i.required_badge, i.required_level, si.item_key IS NOT NULL AS owned, COALESCE(si.equipped, false) AS equipped,
                               (i.required_badge IS NOT NULL AND NOT EXISTS (
                                   SELECT 1 FROM student_badges b
                                    WHERE b.student_id = :student AND b.center_id = :center AND b.badge = i.required_badge)) OR i.required_level > :level AS locked
                          FROM shop_items i
                          LEFT JOIN student_items si ON si.student_id = :student AND si.center_id = :center AND si.item_key = i.key
                         WHERE i.enabled OR si.item_key IS NOT NULL
                         ORDER BY i.position""")
                .param("student", studentId).param("center", centerId).param("level", level)
                .query((rs, n) -> new ShopEntry(rs.getString("key"), rs.getString("category"), rs.getInt("price_energy"), rs.getString("required_badge"), rs.getInt("required_level"),
                        rs.getBoolean("locked") && !rs.getBoolean("owned"), rs.getBoolean("owned"), rs.getBoolean("equipped")))
                .list();
        return new ShopCatalog(energy.balance(studentId, centerId), level, items);
    }

    /**
     * @throws ApiException 404 {@code ITEM_NOT_FOUND} (không có hoặc đã ngừng bán), 409 {@code ITEM_LOCKED} (thiếu huy hiệu hay chưa đủ cấp; thông báo nói rõ cấp cần),
     *                      409 {@code ITEM_OWNED}, 409 {@code ENERGY_INSUFFICIENT}, 409 {@code ITEM_PRICE_CHANGED} (Moov vừa tăng giá: không trừ
     *                      nhiều hơn {@code seenPrice} là giá em đang thấy; giảm giá thì bán theo giá mới)
     */
    @Transactional
    ShopPurchase buy(UUID studentId, UUID centerId, String key, Integer seenPrice) {
        record Item(String category, int price, String requiredBadge, int requiredLevel) {
        }
        Item item = jdbc.sql("SELECT category, price_energy, required_badge, required_level FROM shop_items WHERE key = :key AND enabled")
                .param("key", key).query((rs, n) -> new Item(rs.getString("category"), rs.getInt("price_energy"), rs.getString("required_badge"), rs.getInt("required_level")))
                .optional().orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ITEM_NOT_FOUND", "Không tìm thấy vật phẩm."));
        if (seenPrice != null && item.price() > seenPrice) {
            throw new ApiException(HttpStatus.CONFLICT, "ITEM_PRICE_CHANGED", "Giá vật phẩm vừa đổi. Em xem lại giá rồi mua nhé.");
        }
        if (item.requiredBadge() != null && !jdbc.sql("SELECT EXISTS (SELECT 1 FROM student_badges WHERE student_id = :student AND center_id = :center AND badge = :badge)")
                .param("student", studentId).param("center", centerId).param("badge", item.requiredBadge()).query(Boolean.class).single()) {
            throw new ApiException(HttpStatus.CONFLICT, "ITEM_LOCKED", "Em chưa mở được vật phẩm này.");
        }
        if (item.requiredLevel() > 1 && levelOf(studentId, centerId) < item.requiredLevel()) {
            // Cùng mã ITEM_LOCKED, thông báo nói rõ cấp cần (web hiện "Mở ở cấp N" từ danh mục, không đọc thông báo này).
            throw new ApiException(HttpStatus.CONFLICT, "ITEM_LOCKED", "Em cần đạt cấp " + item.requiredLevel() + " để mở vật phẩm này.");
        }
        int claimed = jdbc.sql("""
                        INSERT INTO student_items (student_id, center_id, item_key, category) VALUES (:student, :center, :key, :category)
                        ON CONFLICT (student_id, center_id, item_key) DO NOTHING""")
                .param("student", studentId).param("center", centerId).param("key", key).param("category", item.category()).update();
        if (claimed == 0) {
            throw new ApiException(HttpStatus.CONFLICT, "ITEM_OWNED", "Em đã có vật phẩm này.");
        }
        int balance = energy.apply(studentId, centerId, EnergyLedger.Kind.SHOP, -item.price(), "shop:" + key);
        return new ShopPurchase(key, item.price(), balance);
    }

    /**
     * Mặc một món em đã mua, bỏ món cùng loại đang mặc. Mặc lại món đang mặc là không đổi gì (vẫn 204).
     *
     * @throws ApiException 404 {@code ITEM_NOT_OWNED}
     */
    @Transactional
    void equip(UUID studentId, UUID centerId, String key) {
        lockStats(studentId, centerId);
        String category = jdbc.sql("SELECT category FROM student_items WHERE student_id = :student AND center_id = :center AND item_key = :key")
                .param("student", studentId).param("center", centerId).param("key", key).query(String.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ITEM_NOT_OWNED", "Em chưa có vật phẩm này."));
        jdbc.sql("""
                        UPDATE student_items SET equipped = false
                         WHERE student_id = :student AND center_id = :center AND category = :category AND equipped AND item_key <> :key""")
                .param("student", studentId).param("center", centerId).param("category", category).param("key", key).update();
        jdbc.sql("UPDATE student_items SET equipped = true WHERE student_id = :student AND center_id = :center AND item_key = :key AND NOT equipped")
                .param("student", studentId).param("center", centerId).param("key", key).update();
    }

    /**
     * Bỏ món đang mặc (về mặc định). Món chưa mặc thì không đổi gì (204).
     *
     * @throws ApiException 404 {@code ITEM_NOT_OWNED}
     */
    @Transactional
    void unequip(UUID studentId, UUID centerId, String key) {
        lockStats(studentId, centerId);
        int updated = jdbc.sql("UPDATE student_items SET equipped = false WHERE student_id = :student AND center_id = :center AND item_key = :key")
                .param("student", studentId).param("center", centerId).param("key", key).update();
        if (updated == 0) {
            throw new ApiException(HttpStatus.NOT_FOUND, "ITEM_NOT_OWNED", "Em chưa có vật phẩm này.");
        }
    }

    /** Tuần tự hoá các lệnh mặc/bỏ của một em ở một trung tâm. Không có dòng thống kê thì không có gì để khoá (và em cũng chưa mua được gì). */
    private void lockStats(UUID studentId, UUID centerId) {
        jdbc.sql("SELECT 1 FROM student_stats WHERE student_id = :student AND center_id = :center FOR UPDATE")
                .param("student", studentId).param("center", centerId).query(Integer.class).optional();
    }
}
