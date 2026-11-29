package com.moovpark.moovapp.arena.internal;

import java.util.List;

/**
 * Bậc của điểm hạng: Đồng, Bạc, Vàng, Kim cương, mỗi bậc chia I đến III (12 bậc con, mỗi bậc con rộng {@code arena.tier_points} điểm). Kim cương III là bậc cuối: điểm
 * cao hơn vẫn ở đó. Web dịch tên bậc theo {@code key}; api chỉ trả khoá và số bậc con.
 */
record Tiers(String key, int division) {

    private static final List<String> KEYS = List.of("BRONZE", "SILVER", "GOLD", "DIAMOND");
    private static final int DIVISIONS = 3;

    static Tiers of(int rating, int tierPoints) {
        int steps = Math.min(KEYS.size() * DIVISIONS - 1, Math.max(0, rating) / tierPoints);
        return new Tiers(KEYS.get(steps / DIVISIONS), steps % DIVISIONS + 1);
    }

    /** Số thứ tự của bậc lớn (0 Đồng tới 3 Kim cương): độ khó của Toán nhanh. */
    int index() {
        return KEYS.indexOf(key);
    }
}
