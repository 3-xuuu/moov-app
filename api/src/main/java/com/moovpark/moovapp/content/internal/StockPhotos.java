package com.moovpark.moovapp.content.internal;

import java.util.List;

/**
 * Cổng ra kho ảnh miễn phí bên ngoài (Pixabay, C3). Ba bản: {@link OffStockPhotos} (mặc định), {@link FakeStockPhotos} (dev, test), {@link PixabayStockPhotos}.
 * Mọi dữ liệu ở đây là dữ liệu từ ngoài, không tin: người gọi vẫn nhận diện loại file, kiểm trần byte và điểm ảnh ({@link MediaService}).
 */
interface StockPhotos {

    /** @param preview URL ảnh nhỏ để hiện trong picker (do nguồn phát, hiện tạm; ảnh dùng trong bài luôn là bản đã tải về kho của trung tâm) */
    record Hit(long id, String preview, int width, int height, String tags, String user, String pageUrl) {
    }

    record Results(List<Hit> hits, long total) {
    }

    /** @param bytes nội dung đã tải (tối đa trần người gọi đưa vào); loại file CHƯA kiểm tra */
    record Photo(byte[] bytes, String tags, String user, String pageUrl) {
    }

    /** Có tìm và nhập được không; false thì endpoint trả 503 {@code STOCK_OFF}. */
    boolean available();

    /** @param query từ khoá; rỗng là ảnh phổ biến (nguồn trả tất cả theo thứ tự phổ biến) @param lang ngôn ngữ giao diện @param page từ 1 */
    Results search(String query, String lang, int page);

    /**
     * Tra ảnh theo id rồi tải về. {@code null} nếu nguồn không có ảnh đó.
     *
     * @param maxBytes trần dung lượng: tải vượt trần thì ném {@link StockException} {@code MEDIA_TOO_LARGE}, không đọc hết
     * @throws StockException lỗi nguồn (không tới được, trả sai, host lạ, chuyển hướng, quá cỡ)
     */
    Photo fetch(long id, long maxBytes);

    /** Lỗi từ nguồn ngoài; {@code code} thành mã lỗi API ({@code STOCK_UNAVAILABLE}, {@code MEDIA_TOO_LARGE}). */
    final class StockException extends RuntimeException {
        private final String code;

        StockException(String code, String message) {
            super(message);
            this.code = code;
        }

        StockException(String code, String message, Throwable cause) {
            super(message, cause);
            this.code = code;
        }

        String code() {
            return code;
        }
    }
}
