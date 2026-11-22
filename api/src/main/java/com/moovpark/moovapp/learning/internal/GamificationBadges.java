package com.moovpark.moovapp.learning.internal;

/** Cửa sổ cho module {@code learning} (ngoài {@code internal}) đọc số loại huy hiệu mà không lộ {@code Gamification}. */
public final class GamificationBadges {

    private GamificationBadges() {
    }

    public static int kinds() {
        return Gamification.Badge.values().length;
    }
}
