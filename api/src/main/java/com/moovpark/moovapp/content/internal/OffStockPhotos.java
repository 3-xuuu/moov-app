package com.moovpark.moovapp.content.internal;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** Mặc định (không có khoá Pixabay): kho ảnh ngoài tắt, tab Pixabay ẩn. */
@Component
@ConditionalOnProperty(name = "moovapp.stock.mode", havingValue = "off", matchIfMissing = true)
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
