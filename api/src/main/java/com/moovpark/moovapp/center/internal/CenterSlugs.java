package com.moovpark.moovapp.center.internal;

import java.security.SecureRandom;
import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Sinh slug (subdomain) từ tên trung tâm khi đăng ký (C1): người đăng ký không còn tự gõ địa chỉ app. Cách làm giống {@code suggestSlug}
 * ở {@code web/src/shared/slug.ts}, thêm: bỏ tiền tố "trung-tam-" (địa chỉ ngắn), chừa chỗ cho hậu tố, tên không có chữ Latin dùng
 * {@code center-<4 ký tự>}. Kết quả luôn đúng {@code ck_centers_slug} và không nằm trong từ cấm của {@link SlugPolicy}.
 *
 * <p>Hàm thuần (chỉ {@link #candidate} dùng số ngẫu nhiên); việc thử lại khi trùng ({@code ux_centers_slug}) nằm ở
 * {@link CenterRegistrationService}, vì chỉ ràng buộc UNIQUE mới chặn được hai người đăng ký cùng lúc.</p>
 */
final class CenterSlugs {

    /** Dài tối đa của phần gốc: slug tối đa 40, chừa 5 ký tự cho hậu tố {@code -xxxx}. */
    static final int MAX_BASE = 30;
    private static final int MIN = 3;
    private static final String TRUNG_TAM = "trung-tam-";
    private static final String ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789";
    private static final Pattern MARKS = Pattern.compile("\\p{M}+");
    private static final Pattern NON_ALNUM = Pattern.compile("[^a-z0-9]+");
    private static final SecureRandom RANDOM = new SecureRandom();

    /** Số lần thử có hậu tố số ({@code -2} tới {@code -9}) trước khi chuyển sang hậu tố ngẫu nhiên. */
    static final int NUMBERED_ATTEMPTS = 9;

    private CenterSlugs() {
    }

    /** Phần gốc của slug: 3 tới 30 ký tự, đúng định dạng, không phải từ cấm. */
    static String base(String centerName) {
        String folded = transliterate(MARKS.matcher(Normalizer.normalize(centerName, Normalizer.Form.NFD)).replaceAll("")
                .replace('đ', 'd').replace('Đ', 'd').toLowerCase(Locale.ROOT));
        String slug = trimDashes(NON_ALNUM.matcher(folded).replaceAll("-"));
        if (slug.startsWith(TRUNG_TAM) && trimDashes(slug.substring(TRUNG_TAM.length())).length() >= MIN) {
            slug = trimDashes(slug.substring(TRUNG_TAM.length()));
        }
        slug = trimDashes(slug.length() > MAX_BASE ? slug.substring(0, MAX_BASE) : slug);
        if (slug.length() < MIN) {
            // Tên không có chữ Latin (hay chỉ một hai ký tự): không có gì để suy ra, cho địa chỉ ngẫu nhiên nhưng đọc được.
            return "center-" + randomSuffix();
        }
        return SlugPolicy.isReserved(slug) ? slug + "-center" : slug;
    }

    /**
     * Ứng viên thứ {@code attempt} (từ 0): chính phần gốc, rồi {@code -2} tới {@code -9}, rồi hậu tố ngẫu nhiên 4 ký tự mỗi lần.
     */
    static String candidate(String base, int attempt) {
        if (attempt <= 0) {
            return base;
        }
        if (attempt < NUMBERED_ATTEMPTS) {
            return base + "-" + (attempt + 1);
        }
        return base + "-" + randomSuffix();
    }

    private static String randomSuffix() {
        StringBuilder out = new StringBuilder(4);
        for (int i = 0; i < 4; i++) {
            out.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        }
        return out.toString();
    }

    /** Chữ Latin không tách được thành chữ cái và dấu (NFD không động tới): không có bước này chúng thành dấu gạch và cắt đôi từ ("Łódź" → "odz", "Søren" → "s-ren"). */
    private static String transliterate(String lower) {
        return lower.replace("ł", "l").replace("ø", "o").replace("æ", "ae").replace("œ", "oe").replace("ß", "ss").replace("ı", "i").replace("þ", "th").replace("ð", "d");
    }

    private static String trimDashes(String s) {
        int start = 0;
        int end = s.length();
        while (start < end && s.charAt(start) == '-') {
            start++;
        }
        while (end > start && s.charAt(end - 1) == '-') {
            end--;
        }
        return s.substring(start, end);
    }
}
