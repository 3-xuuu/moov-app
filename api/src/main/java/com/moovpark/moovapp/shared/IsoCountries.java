package com.moovpark.moovapp.shared;

import java.util.Locale;
import java.util.Set;

/** Mã quốc gia hợp lệ: ISO 3166-1 alpha-2 viết hoa theo JDK (web có cùng danh sách ở {@code shared/countries.ts}). Chặn mã bịa như "ZZ". */
public final class IsoCountries {

    private static final Set<String> ISO = Set.of(Locale.getISOCountries());

    private IsoCountries() {
    }

    public static boolean valid(String code) {
        return code != null && ISO.contains(code);
    }
}
