package com.moovpark.moovapp.promo;

/** Tính tiền giảm, chỉ số nguyên theo đơn vị nhỏ nhất (VND x 100, hoặc cent USD). Tách riêng để test không cần DB. */
final class PromoMoney {

    private PromoMoney() {
    }

    /**
     * @param percent          phần trăm giảm; null thì dùng {@code amountMinor}
     * @param amountMinor      số tiền giảm cố định; chỉ đọc khi {@code percent} null
     * @param capMinor         trần giảm, null là không có trần
     * @param minPayableMinor  số phải trả không thấp hơn mức này: mức giảm bị kẹp lại, không từ chối
     * @param currency         VND làm tròn XUỐNG tới 1 đồng (100 đơn vị), USD tới 1 cent
     * @return số tiền giảm; 0 nếu giá đã bằng hay thấp hơn mức phải trả tối thiểu
     */
    static long discountMinor(long listMinor, Integer percent, Long amountMinor, Long capMinor, long minPayableMinor, String currency) {
        long discount = percent != null ? Math.multiplyExact(listMinor, percent) / 100 : amountMinor;
        if (capMinor != null) {
            discount = Math.min(discount, capMinor);
        }
        discount = Math.min(discount, Math.max(0, listMinor - minPayableMinor));
        long unit = "VND".equals(currency) ? 100 : 1;
        return discount - discount % unit;
    }
}
