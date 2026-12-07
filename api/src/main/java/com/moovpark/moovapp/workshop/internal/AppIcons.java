package com.moovpark.moovapp.workshop.internal;

import java.util.Set;

/**
 * Icon dựng sẵn cho app của em (E1): em chọn một trong các khoá này. Ảnh PNG tương ứng nằm ở {@code web/public/app-icons/<khoá>-{180,192,512}.png} (nền kín nên cùng một file dùng cho icon thường, maskable và apple-touch-icon), nên server không xử lý ảnh
 * và em không tải ảnh lên (ảnh của trẻ em không đi vào icon công khai). Thêm icon: thêm khoá ở đây, thêm bốn PNG, và thêm vào {@code appIcons.ts} của web.
 */
final class AppIcons {

    static final Set<String> KEYS = Set.of("rocket", "star", "heart", "robot", "cat", "dog", "game", "music", "book", "rainbow");

    private AppIcons() {
    }
}
