package com.moovpark.moovapp.learning;

import java.time.LocalDate;

/**
 * Luật sống còn của chuỗi ngày học, MỘT chỗ cho mọi nơi đọc chuỗi (tiến độ của em, báo cáo giáo viên, báo cáo phụ huynh, job nhắc). Chuỗi còn sống khi ngày học gần nhất cách
 * hôm nay không quá {@code graceDays} ngày; {@code graceDays} là setting {@code gamification.streak_grace_days} (7: nghỉ tới 7 ngày vẫn giữ chuỗi, sang ngày thứ 8 mới đứt; 1 là
 * luật cũ: bỏ một ngày là đứt). Ngày tính theo múi giờ trung tâm, người gọi tự đổi.
 */
public final class StreakRules {

    private StreakRules() {
    }

    /** @param last ngày học gần nhất (null: chưa học bao giờ) */
    public static boolean alive(LocalDate last, LocalDate today, int graceDays) {
        return last != null && !last.plusDays(graceDays).isBefore(today);
    }

    /** Số ngày còn lại (kể cả hôm nay) để học một bài giữ chuỗi; 0 khi đã đứt. Học hôm nay (last = today) thì chuỗi an toàn tới hết {@code graceDays} ngày sau. */
    public static int daysLeft(LocalDate last, LocalDate today, int graceDays) {
        if (!alive(last, today, graceDays)) {
            return 0;
        }
        // Kẹp ở graceDays + 1: ngày học gần nhất ở tương lai (trung tâm đổi múi giờ lùi) không được ra số "còn 9 ngày".
        return (int) Math.min(graceDays + 1L, graceDays - java.time.temporal.ChronoUnit.DAYS.between(last, today) + 1);
    }
}
