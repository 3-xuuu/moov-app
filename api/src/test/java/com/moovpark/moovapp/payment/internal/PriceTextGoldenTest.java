package com.moovpark.moovapp.payment.internal;

import com.moovpark.moovapp.testsupport.Golden;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/** Giá ghi trong thư link trả tiền Kim cương ở tiếng Việt và Anh giữ nguyên (B29). */
class PriceTextGoldenTest {

    @Test
    void prices() throws Exception {
        Class<?> priceType = Class.forName("com.moovpark.moovapp.payment.internal.AiOrderService$Price");
        StringBuilder out = new StringBuilder();
        for (String lang : new String[]{"vi", "en"}) {
            for (Object[] price : new Object[][]{{"VNPAY", "VND", 7_900_000L, 79_000L}, {"PAYPAL", "USD", 349L, 0L}, {"PAYPAL", "USD", 2_605L, 0L}}) {
                var constructor = priceType.getDeclaredConstructors()[0];
                constructor.setAccessible(true);
                Object value = constructor.newInstance(price);
                out.append(lang).append(' ').append((String) ReflectionTestUtils.invokeMethod(AiOrderService.class, "priceText", value, lang)).append('\n');
            }
        }
        Golden.check("i18n/price-text.txt", out.toString());
    }
}
