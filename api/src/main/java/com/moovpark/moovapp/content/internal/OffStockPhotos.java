package com.moovpark.moovapp.content.internal;

import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;

/**
 * Mặc định (không có khoá Pixabay): kho ảnh ngoài tắt, tab Pixabay ẩn. Thiếu hay RỖNG ({@code MOOVAPP_STOCK_MODE=}) đều là tắt: {@code matchIfMissing} không đủ vì biến môi trường
 * rỗng vẫn là "có giá trị" và sẽ làm api không khởi động với lỗi thiếu bean {@code StockPhotos} không nhắc tới biến.
 */
@Component
@ConditionalOnExpression("'${moovapp.stock.mode:off}'.isEmpty() or '${moovapp.stock.mode:off}' == 'off'")
class OffStockPhotos implements StockPhotos {

    @Override
    public boolean available() {
        return false;
    }

    @Override
    public Results search(String query, String lang, int page) {
        throw new StockException("STOCK_OFF", "Kho ảnh Pixabay đang tắt.");
    }

    @Override
    public Photo fetch(long id, long maxBytes) {
        throw new StockException("STOCK_OFF", "Kho ảnh Pixabay đang tắt.");
    }
}
