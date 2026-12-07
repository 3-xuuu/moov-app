package com.moovpark.moovapp.storage;

import java.io.InputStream;
import java.time.Duration;
import java.util.Optional;

/**
 * API công khai của module {@code storage}: cổng ra nơi lưu file (plan mục 4.8). Prod là GCS, dev và test là thư mục trên máy
 * ({@code LocalFileStorage}). Gọi từ ngoài transaction DB: bản GCS là một lời gọi HTTP.
 *
 * <p>Hai bucket: công khai (logo, icon app, URL không hết hạn) và riêng tư (ảnh, audio bài học, chỉ truy cập bằng URL ký
 * hết hạn). Hai bên không chung key: key riêng tư không bao giờ đọc được qua URL công khai.</p>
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

    /** Đọc file công khai nội bộ (PDF thẻ in). Không trả URL cho người dùng và không gọi qua internet. */
    Optional<byte[]> readPublic(String key);

    /**
     * Lưu một file vào bucket riêng tư, ghi đè nếu đã có. Đọc từ luồng, không giữ cả file trong RAM (file tới 20MB, heap
     * api chỉ khoảng 700MB). Người gọi đã kiểm tra loại và kích thước; {@code contentType} là loại đã nhận diện và là
     * Content-Type khi phát lại.
     *
     * @param key chữ thường/số/{@code - _ . /}, không bao giờ chứa tên file do người dùng đặt
     */
    void putPrivate(String key, InputStream content, long length, String contentType);

    /**
     * Chép một file riêng tư sang key khác ở CÙNG bucket, phía storage (GCS chép server-side, không tải về): giữ nguyên loại nội dung. Ghi đè nếu đích đã có. Dùng khi một trung tâm nhập ảnh từ kho ảnh chung
     * của trung tâm MOOV: file là bản riêng của trung tâm nhập (xoá file gốc không ảnh hưởng bản chép).
     *
     * @throws IllegalArgumentException key không hợp lệ hoặc file nguồn không có
     */
    void copyPrivate(String sourceKey, String targetKey);

    /**
     * Mở file riêng tư để api tự phát lại (app của em chạy offline cần ảnh, âm thanh không hết hạn như URL ký 1 giờ). Luồng đọc từng khúc, không giữ cả file trong RAM; người gọi PHẢI đóng.
     * Chỉ gọi cho key đã tra ra từ DB theo đúng trung tâm: không bao giờ cho người dùng tự đưa key.
     *
     * @return rỗng nếu không có file hoặc key không hợp lệ
     */
    Optional<InputStream> openPrivate(String key);

    /** Xoá file ở bucket riêng tư. Không có file thì không làm gì (gọi lại bao nhiêu lần cũng được). */
    void deletePrivate(String key);

    /**
     * URL tạm để trình duyệt tải file riêng tư, tự hết hạn sau {@code ttl}. Dựng ở máy này, không gọi mạng, nên gọi cho
     * cả danh sách được. Ai có URL là tải được tới lúc hết hạn: không đưa URL vào log hay nhật ký.
     */
    String signedUrl(String key, Duration ttl);
}
