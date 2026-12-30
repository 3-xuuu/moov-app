package com.moovpark.moovapp.shared.text;

import java.util.List;

/**
 * Ngôn ngữ GIAO DIỆN (app, thư, thông báo đẩy, thẻ mã in, chứng chỉ), MỘT chỗ duy nhất (B29). Thêm tiếng thì sửa ở đây, ở CHECK của DB (V181), thêm file
 * {@code i18n/ui_<tiếng>.properties} và danh sách của web.
 *
 * <p>Phần AI trả lời em và phụ huynh có đủ các tiếng trên. Ngôn ngữ DẠY của khoá chỉ có vi và en: lấy bằng {@link #viOrEn}, đừng so {@code "en".equals(locale)} (tiếng mới sẽ rơi về tiếng Việt).</p>
 */
public final class UiLanguages {

    public static final String VI = "vi";
    public static final String EN = "en";

    public static final List<String> SUPPORTED = List.of(VI, EN, "zh", "fr", "es", "id");

    /** Dùng cho {@code @Pattern}; khớp với {@link #SUPPORTED} (test kiểm). */
    public static final String PATTERN = "vi|en|zh|fr|es|id";

    private UiLanguages() {
    }

    public static boolean isSupported(String locale) {
        return locale != null && SUPPORTED.contains(locale);
    }

    /** Ngôn ngữ giao diện hợp lệ giữ nguyên; null hay lạ thành tiếng Việt. */
    public static String normalize(String locale) {
        return isSupported(locale) ? locale : VI;
    }

    /** Cho thứ chỉ có vi và en: tiếng Việt (hay null, lạ) ra vi, mọi tiếng khác ra en (chủ dự án chốt 28/12). */
    public static String viOrEn(String locale) {
        return VI.equals(normalize(locale)) ? VI : EN;
    }
}
