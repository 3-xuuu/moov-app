package com.moovpark.moovapp.learning.internal;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;

/** Cộng số ngày LÀM VIỆC (thứ hai đến thứ sáu, bỏ thứ bảy và chủ nhật) vào một thời điểm, giữ nguyên giờ trong ngày. Chưa tính ngày lễ. Hàm thuần. */
final class WorkingDays {

    private WorkingDays() {
    }

    static Instant add(Instant from, int days, ZoneId zone) {
        ZonedDateTime at = from.atZone(zone);
        int left = days;
        while (left > 0) {
            at = at.plusDays(1);
            if (at.getDayOfWeek() != DayOfWeek.SATURDAY && at.getDayOfWeek() != DayOfWeek.SUNDAY) {
                left--;
            }
        }
        return at.toInstant();
    }
}
