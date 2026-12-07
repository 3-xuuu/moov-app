package com.moovpark.moovapp.content;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Danh mục đồ sưu tầm theo thế giới Moov (C7, V80), API công khai của `content`. Trước đây nằm ở `learning.internal.Collectibles`; chuyển sang đây (Nhóm 9, W1) vì cảnh của thế giới riêng
 * của trung tâm (`content`) cũng phải kiểm món sưu tầm theo danh mục của thế giới GỐC, mà `content` không được phụ thuộc ngược `learning`. Khoá dạng {@code <thế giới>-<tên>}; tên hiển thị
 * ở i18n `student.collectibles` của web. Lâu Đài có tên riêng theo phòng; các thế giới còn lại dùng số thứ tự theo phòng (`<thế giới>-1..8`).
 */
public final class WorldCollectibles {

    public static final int PER_WORLD = 8;
    /** Thứ tự thế giới trong album (theo `WORLDS` của web: thứ tự hành trình, không theo chữ cái). */
    public static final List<String> WORLD_ORDER = List.of("sky", "jungle", "ocean", "pyramid", "space", "robot", "ice", "castle");
    private static final Map<String, List<String>> CATALOG = catalog();

    private WorldCollectibles() {
    }

    /** Các món của một thế giới (đúng {@link #PER_WORLD}), hoặc {@code null} nếu thế giới không có danh mục. */
    public static List<String> items(String world) {
        return world == null ? null : CATALOG.get(world);
    }

    private static Map<String, List<String>> catalog() {
        Map<String, List<String>> map = new LinkedHashMap<>();
        map.put("castle", List.of("castle-crown", "castle-key", "castle-book", "castle-candy", "castle-rainbow", "castle-bell", "castle-throne", "castle-star"));
        for (String world : List.of("sky", "jungle", "ocean", "pyramid", "space", "robot", "ice")) {
            List<String> items = new ArrayList<>();
            for (int i = 1; i <= PER_WORLD; i++) {
                items.add(world + "-" + i);
            }
            map.put(world, List.copyOf(items));
        }
        return Map.copyOf(map);
    }
}
