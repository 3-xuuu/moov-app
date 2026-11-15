package com.moovpark.moovapp.payment;

import java.time.ZoneId;
import java.util.List;

/** API công khai của module {@code payment} cho tổng quan Moov admin (A5): tiền nạp theo tháng, không lộ đơn nào. */
public interface TopupStats {

    /**
     * Đơn PAID trong một tháng, tính theo giờ thanh toán.
     *
     * @param month     dạng {@code 2026-11}
     * @param credits   tổng credit đã cộng
     * @param amountVnd tổng tiền đã thu (số chụp vào đơn lúc tạo)
     * @param orders    số đơn
     */
    record TopupMonth(String month, long credits, long amountVnd, long orders) {
    }

    /**
     * @param months  {@code count} tháng gần nhất, cũ trước, tháng hiện tại cuối; tháng không có đơn vẫn có dòng 0
     * @param pending số đơn đang chờ thanh toán (ứng viên đối soát)
     */
    record TopupSummary(List<TopupMonth> months, long pending) {
    }

    TopupSummary summary(ZoneId zone, int count);
}
