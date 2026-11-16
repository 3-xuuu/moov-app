package com.moovpark.moovapp.storage.internal;

import java.util.regex.Pattern;

/** Luật key dùng chung cho mọi bản {@code FileStorage}: chỉ chữ thường, số, {@code - _ . /}, không thoát ra ngoài thư mục gốc. */
final class StorageKeys {

    // Không bắt đầu bằng '/' hay '.', không có "//"; ".." chặn riêng ở valid. File tạm ".upload-*" của bản local không khớp.
    private static final Pattern KEY = Pattern.compile("[a-z0-9][a-z0-9_.-]*(/[a-z0-9][a-z0-9_.-]*)*");
    private static final int MAX_LENGTH = 300;

    private StorageKeys() {
    }

    static boolean valid(String key) {
        return key != null && key.length() <= MAX_LENGTH && KEY.matcher(key).matches() && !key.contains("..");
    }

    static String require(String key) {
        if (!valid(key)) {
            throw new IllegalArgumentException("Key không hợp lệ: " + key);
        }
        return key;
    }
}
