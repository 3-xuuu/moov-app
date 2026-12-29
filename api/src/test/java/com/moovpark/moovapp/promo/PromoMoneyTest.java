package com.moovpark.moovapp.promo;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Số tiền tính theo đơn vị nhỏ nhất: VND x 100, USD theo cent. */
class PromoMoneyTest {

    private static final long MIN_VND = 10_000 * 100L;
    private static final long MIN_USD = 100;

    @Test
    void aPercentDiscountRoundsDownToAWholeDongOrCent() {
        // 15% của 99.999đ là 14.999,85đ: làm tròn XUỐNG 14.999đ, nên số phải trả vẫn chia hết cho 100.
        assertThat(PromoMoney.discountMinor(9_999_900, 15, null, null, MIN_VND, "VND")).isEqualTo(1_499_900);
        // 15% của $23.99 là 359,85 cent.
        assertThat(PromoMoney.discountMinor(2399, 15, null, null, MIN_USD, "USD")).isEqualTo(359);
        assertThat(PromoMoney.discountMinor(59_900_000, 20, null, null, MIN_VND, "VND")).isEqualTo(11_980_000);
    }

    @Test
    void theCapLimitsAPercentDiscount() {
        assertThat(PromoMoney.discountMinor(59_900_000, 50, null, 10_000_000L, MIN_VND, "VND")).isEqualTo(10_000_000);
        assertThat(PromoMoney.discountMinor(2400, 50, null, 500L, MIN_USD, "USD")).isEqualTo(500);
        assertThat(PromoMoney.discountMinor(2400, 10, null, 500L, MIN_USD, "USD")).isEqualTo(240);
    }

    @Test
    void theAmountToPayNeverGoesBelowTheMinimum() {
        assertThat(PromoMoney.discountMinor(59_900_000, null, 100_000_000L, null, MIN_VND, "VND")).isEqualTo(59_900_000 - MIN_VND);
        assertThat(PromoMoney.discountMinor(2400, 90, null, null, 1000, "USD")).isEqualTo(1400);
        assertThat(PromoMoney.discountMinor(2400, null, 500L, null, MIN_USD, "USD")).isEqualTo(500);
        // Giá đã bằng hay thấp hơn mức tối thiểu: không giảm được gì (không bao giờ tăng giá).
        assertThat(PromoMoney.discountMinor(MIN_VND, 50, null, null, MIN_VND, "VND")).isZero();
        assertThat(PromoMoney.discountMinor(500_000, 50, null, null, MIN_VND, "VND")).isZero();
    }

    @Test
    void aDiscountSmallerThanOneUnitIsNothing() {
        assertThat(PromoMoney.discountMinor(5_000, 1, null, null, 0, "VND")).isZero();
        assertThat(PromoMoney.discountMinor(50, 1, null, null, 0, "USD")).isZero();
    }
}
