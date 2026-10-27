package com.moovpark.moovapp.shared.web;

/** Chuẩn hoá tham số phân trang từ query string: không bao giờ trả "tất cả", kích thước trang có trần. */
public record Paging(int page, int size) {

    public static final int DEFAULT_SIZE = 20;
    public static final int MAX_SIZE = 100;

    public static Paging of(Integer page, Integer size) {
        int p = page == null ? 0 : Math.max(page, 0);
        int s = size == null ? DEFAULT_SIZE : Math.min(Math.max(size, 1), MAX_SIZE);
        return new Paging(p, s);
    }

    public long offset() {
        return (long) page * size;
    }
}
