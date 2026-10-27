package com.moovpark.moovapp.storage;

/**
 * API công khai của module {@code storage}: cổng ra nơi lưu file (plan mục 4.8). Prod là GCS, dev và test là thư mục trên máy
 * ({@code LocalFileStorage}). Gọi từ ngoài transaction DB: bản GCS là một lời gọi HTTP.
 *
 * <p>Mới có bucket công khai (logo, icon app). Bucket riêng tư (ảnh, audio bài học, URL ký) thêm cùng Studio.</p>
 */
public interface FileStorage {

    /**
     * Lưu một file vào bucket công khai, ghi đè nếu đã có.
     *
     * @param key         đường dẫn trong bucket, chữ thường/số/{@code - _ . /}, ví dụ {@code centers/<id>/<hash>/logo.png}.
     *                    Chứa hash nội dung thì URL đổi khi nội dung đổi, nên không bị cache cũ.
     * @param contentType MIME của file
     * @return URL dùng được ngay trên trình duyệt và không hết hạn: điện thoại lưu icon lúc cài app (plan mục 4.8)
     */
    String putPublic(String key, byte[] content, String contentType);
}
