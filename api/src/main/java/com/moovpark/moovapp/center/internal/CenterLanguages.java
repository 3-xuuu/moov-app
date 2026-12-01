package com.moovpark.moovapp.center.internal;

import java.util.Set;

/**
 * Ngôn ngữ app của trung tâm theo nước thanh toán lúc đăng ký (C1): VN → vi; FR, BE, CH, LU, MC → fr; JP → ja; KR → ko; còn lại → en.
 * Chỉ trả ngôn ngữ app đã có ({@link #SUPPORTED}, khớp {@code ck_centers_locale} và {@code ck_staff_users_locale}); fr, ja, ko về en cho tới
 * B29/U21, khi đó chỉ cần thêm vào {@link #SUPPORTED} (và sửa CHECK bằng migration).
 */
final class CenterLanguages {

    /** Trùng ck_centers_locale (V1) và ck_staff_users_locale. Đổi thì đổi migration. */
    static final Set<String> SUPPORTED = Set.of("vi", "en");

    private CenterLanguages() {
    }

    static String forCountry(String country) {
        String wanted = switch (country) {
            case "VN" -> "vi";
            case "FR", "BE", "CH", "LU", "MC" -> "fr";
            case "JP" -> "ja";
            case "KR" -> "ko";
            default -> "en";
        };
        return SUPPORTED.contains(wanted) ? wanted : "en";
    }
}
