package com.moovpark.moovapp.aicredit;

import java.util.UUID;

/**
 * API công khai của module {@code aicredit}: doanh thu AI của trung tâm (B17), tiền VND. Chỉ {@code payment} gọi, khi chốt đơn nạp AI đã thanh toán.
 */
public interface AiRevenue {

    /**
     * Cộng phần chia của một đơn nạp AI vào doanh thu của trung tâm (dòng sổ {@code SHARE}, khoá {@code ai-share:<orderId>}), cùng transaction của
     * người gọi. Trung tâm MOOV (kho giáo trình, không có học sinh) không nhận.
     *
     * @param vnd phần chia, đã làm tròn xuống; &lt;= 0 thì không làm gì
     * @return số VND thực sự cộng (0 nếu không có phần chia hoặc trung tâm không nhận)
     */
    long share(UUID centerId, UUID orderId, long vnd);
}
