package com.moovpark.moovapp.center.internal;

import com.moovpark.moovapp.shared.text.UiLanguages;

/**
 * Ngôn ngữ app của trung tâm theo nước thanh toán lúc đăng ký (C1, B29): VN → vi; FR, BE, CH, LU, MC → fr; Tây Ban Nha và các nước Mỹ Latinh nói tiếng Tây Ban Nha → es;
 * ID → id; CN → zh; TW, HK, MO → en (app chỉ có chữ giản thể); còn lại → en. Chỉ áp cho trung tâm đăng ký mới; trung tâm đã có giữ nguyên.
 */
final class CenterLanguages {

    private CenterLanguages() {
    }

    static String forCountry(String country) {
        return switch (country) {
            case "VN" -> "vi";
            case "FR", "BE", "CH", "LU", "MC" -> "fr";
            case "ES", "MX", "GT", "HN", "SV", "NI", "CR", "PA", "CU", "DO", "PR", "CO", "VE", "EC", "PE", "BO", "PY", "CL", "AR", "UY" -> "es";
            case "ID" -> "id";
            case "CN" -> "zh";
            default -> UiLanguages.EN;
        };
    }
}
