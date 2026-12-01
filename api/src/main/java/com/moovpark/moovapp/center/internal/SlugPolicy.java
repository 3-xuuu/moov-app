package com.moovpark.moovapp.center.internal;

import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** Slug là subdomain: chữ thường, số, gạch ngang, 3–40 ký tự. */
final class SlugPolicy {

    // Trùng ck_centers_slug (V1), SLUG trong web/src/shared/slug.ts và TenantResolver. Đổi thì đổi cả bốn.
    private static final Pattern FORMAT = Pattern.compile("^[a-z0-9][a-z0-9-]{1,38}[a-z0-9]$");

    // Plan mục 4.4. Các tên này là subdomain hệ thống hoặc dễ bị mạo danh.
    private static final Set<String> RESERVED = Set.of(
            "www", "api", "app", "admin", "cdn", "static", "mail", "moov", "help", "support", "status", "docs", "blog");

    private SlugPolicy() {
    }

    static boolean isReserved(String slug) {
        return RESERVED.contains(slug);
    }

    /** @return slug đã chuẩn hoá (bỏ khoảng trắng, chữ thường) */
    static String validate(String input) {
        String slug = input.trim().toLowerCase(Locale.ROOT);
        if (!FORMAT.matcher(slug).matches()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "SLUG_INVALID",
                    "Địa chỉ gồm chữ thường, số và dấu gạch ngang, dài 3–40 ký tự, không bắt đầu hoặc kết thúc bằng dấu gạch.");
        }
        if (RESERVED.contains(slug)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "SLUG_RESERVED", "Địa chỉ này đã được hệ thống giữ.");
        }
        return slug;
    }
}
