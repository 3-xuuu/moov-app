package com.moovpark.moovapp.shop.internal;

import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;

/** Nước mua được một gói (V160): phần chung của nước bán các khoá trong gói. */
final class SaleCountries {

    private SaleCountries() {
    }

    /**
     * @param restricted nước bán của những khoá CÓ giới hạn ({@code CourseCatalog.saleCountries}); khoá vắng là bán mọi nước
     * @return null nếu không khoá nào giới hạn; rỗng nếu các khoá không có nước chung (gói không bán được ở đâu)
     */
    static List<String> common(List<UUID> courseIds, Map<UUID, List<String>> restricted) {
        TreeSet<String> common = null;
        for (UUID courseId : courseIds) {
            List<String> countries = restricted.get(courseId);
            if (countries == null) {
                continue;
            }
            if (common == null) {
                common = new TreeSet<>(countries);
            } else {
                common.retainAll(countries);
            }
        }
        return common == null ? null : List.copyOf(common);
    }
}
