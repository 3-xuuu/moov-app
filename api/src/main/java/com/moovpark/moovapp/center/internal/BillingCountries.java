package com.moovpark.moovapp.center.internal;

import java.util.Locale;
import java.util.Set;

/** Mã quốc gia thanh toán hợp lệ: ISO 3166-1 alpha-2 viết hoa theo JDK. Chặn mã bịa như "ZZ" vì mã quyết định cổng (VN = VNPAY, còn lại = PayPal). */
final class BillingCountries {

    private static final Set<String> ISO = Set.of(Locale.getISOCountries());

    private BillingCountries() {
    }

    static boolean valid(String code) {
        return code != null && ISO.contains(code);
    }
}
