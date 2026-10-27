package com.moovpark.moovapp.center.internal;

/**
 * URL các icon của app. Không có cột riêng: cả bộ nằm cùng thư mục với logo (tên cố định), và {@code logo_url} chỉ đổi sau khi
 * đã tải đủ bộ lên storage ({@link BrandingService#replaceLogo}), nên có logo là có đủ icon.
 */
record IconUrls(String icon192, String icon512, String maskable512, String appleTouch180) {

    static final String ICON_192 = "icon-192.png";
    static final String ICON_512 = "icon-512.png";
    static final String MASKABLE_512 = "icon-maskable-512.png";
    static final String APPLE_TOUCH_180 = "apple-touch-180.png";

    /** @return null nếu trung tâm chưa có logo */
    static IconUrls of(String logoUrl) {
        if (logoUrl == null) {
            return null;
        }
        String dir = logoUrl.substring(0, logoUrl.length() - BrandingService.LOGO_FILE.length());
        return new IconUrls(dir + ICON_192, dir + ICON_512, dir + MASKABLE_512, dir + APPLE_TOUCH_180);
    }
}
