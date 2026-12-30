package com.moovpark.moovapp.center.internal;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Bố cục app học sinh do chủ trung tâm chọn (Nhóm 14, U6; cột {@code centers.app_layout}). Hàm thuần: dựng lại bố cục ĐỦ trường từ JSON nhận vào, chỉ theo danh sách cho phép.
 * Mã lạ, mã trùng hay ẩn khu bắt buộc thì từ chối; trường vắng là mặc định; mã vắng trong {@code order} được thêm vào cuối, để khu mới của app sau này vẫn hiện ở trung tâm đã chỉnh từ trước.
 *
 * <p>Web có bản sao luật ở {@code shared/appLayout.ts}; hai bên chạy CÙNG bộ ca {@code app-layout-cases/cases.json}. Sửa một bên thì sửa bên kia.
 */
final class AppLayouts {

    /** Khối phụ của trang chủ. Thẻ Học tiếp và danh sách khoá luôn ở đầu nên không nằm trong danh sách. */
    static final List<String> HOME = List.of("streak", "quests", "code", "practice");
    /** Em phải luôn nhập được mã. */
    static final Set<String> HOME_REQUIRED = Set.of("code");
    static final List<String> MENU = List.of("exams", "arena", "shop", "refer", "vocab", "showcase", "practice");
    static final List<String> TABS = List.of("quests", "arena", "shop", "exams", "map", "practice");
    static final List<String> DEFAULT_TABS = List.of("quests", "arena", "shop");
    /** Thanh dưới có 5 ô, hai ô đầu và cuối (Thế giới, Em) cố định. */
    static final int MAX_TABS = 3;

    /** Tên phải khác `Section` của phần thi: OpenAPI gộp theo tên đơn, trùng là đè schema của nhau. */
    record LayoutSection(List<String> order, List<String> hidden) {
    }

    /** @param map NAMED (nút có tên bài) hoặc NUMBERS (chỉ có số). @param lesson NARROW (thẻ gọn) hoặc WIDE (thẻ rộng, đáp án hai cột trên máy tính) */
    record AppLayout(LayoutSection home, List<String> tabs, LayoutSection menu, String map, String lesson) {
    }

    static final AppLayout DEFAULT = new AppLayout(new LayoutSection(HOME, List.of()), DEFAULT_TABS, new LayoutSection(MENU, List.of()), "NAMED", "NARROW");

    private static final Set<String> KEYS = Set.of("home", "tabs", "menu", "map", "lesson");
    private static final Set<String> SECTION_KEYS = Set.of("order", "hidden");

    private AppLayouts() {
    }

    /** Rỗng nếu JSON không hợp lệ. */
    static Optional<AppLayout> normalize(JsonNode raw) {
        if (raw == null || !raw.isObject() || !onlyKeys(raw, KEYS)) {
            return Optional.empty();
        }
        LayoutSection home = section(raw.get("home"), HOME);
        LayoutSection menu = section(raw.get("menu"), MENU);
        List<String> tabs = raw.has("tabs") ? codes(raw.get("tabs"), TABS) : defaultTabs(menu);
        String map = choice(raw.get("map"), "NAMED", "NUMBERS");
        String lesson = choice(raw.get("lesson"), "NARROW", "WIDE");
        if (home == null || menu == null || tabs == null || map == null || lesson == null || home.hidden().stream().anyMatch(HOME_REQUIRED::contains)) {
            return Optional.empty();
        }
        // Mục đã ẩn thì ẩn ở mọi nơi: nằm ở thanh dưới nữa là mâu thuẫn.
        if (tabs.isEmpty() || tabs.size() > MAX_TABS || tabs.stream().anyMatch(menu.hidden()::contains)) {
            return Optional.empty();
        }
        return Optional.of(new AppLayout(home, tabs, menu, map, lesson));
    }

    private static List<String> defaultTabs(LayoutSection menu) {
        return menu == null ? DEFAULT_TABS : DEFAULT_TABS.stream().filter(code -> !menu.hidden().contains(code)).toList();
    }

    private static LayoutSection section(JsonNode node, List<String> allowed) {
        if (node == null) {
            return new LayoutSection(allowed, List.of());
        }
        if (!node.isObject() || !onlyKeys(node, SECTION_KEYS)) {
            return null;
        }
        List<String> order = node.has("order") ? codes(node.get("order"), allowed) : allowed;
        List<String> hidden = node.has("hidden") ? codes(node.get("hidden"), allowed) : List.of();
        if (order == null || hidden == null) {
            return null;
        }
        Set<String> full = new LinkedHashSet<>(order);
        full.addAll(allowed);
        // Thứ tự của danh sách ẩn không có nghĩa: xếp theo danh sách gốc để hai bố cục giống nhau thì bằng nhau.
        return new LayoutSection(List.copyOf(full), allowed.stream().filter(hidden::contains).toList());
    }

    private static List<String> codes(JsonNode node, List<String> allowed) {
        if (!node.isArray() || node.size() > allowed.size()) {
            return null;
        }
        List<String> out = new ArrayList<>();
        for (JsonNode item : node) {
            if (!item.isTextual() || !allowed.contains(item.asText()) || out.contains(item.asText())) {
                return null;
            }
            out.add(item.asText());
        }
        return List.copyOf(out);
    }

    private static String choice(JsonNode node, String fallback, String other) {
        if (node == null) {
            return fallback;
        }
        String value = node.isTextual() ? node.asText() : "";
        return value.equals(fallback) || value.equals(other) ? value : null;
    }

    private static boolean onlyKeys(JsonNode node, Set<String> allowed) {
        for (Iterator<String> names = node.fieldNames(); names.hasNext(); ) {
            if (!allowed.contains(names.next())) {
                return false;
            }
        }
        return true;
    }
}
