package com.moovpark.moovapp.shared.web;

import java.util.List;

/** Một trang kết quả. {@code page} đếm từ 0. */
public record PageResponse<T>(List<T> items, int page, int size, long total) {
}
