package com.moovpark.moovapp.storage.internal;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * @param type     {@code gcs} (prod) hoặc {@code local} (dev, test). Thiếu giá trị này thì api không khởi động (không có bean
 *                 {@code FileStorage}), để prod không lặng lẽ lưu file vào ổ đĩa của VM.
 * @param localDir thư mục gốc của {@code LocalFileStorage}
 * @param gcs      cấu hình của {@code GcsFileStorage}, chỉ đọc khi {@code type=gcs}
 */
@ConfigurationProperties(prefix = "moovapp.storage")
record StorageProperties(String type, @DefaultValue("./var/files") String localDir, Gcs gcs) {

    /**
     * @param publicBucket    bucket công khai (logo, icon app): {@code allUsers} đọc được từng file (không liệt kê được).
     *                        URL là {@code https://storage.googleapis.com/<bucket>/<key>}, cùng origin với URL ký của bucket
     *                        riêng tư, nên CSP của web chỉ cần một nguồn ({@code MEDIA_ORIGIN})
     * @param mediaBucket     bucket riêng tư (ảnh, audio bài học, báo cáo Excel): chỉ đọc qua URL ký
     * @param credentialsJson nội dung file khoá JSON của service account (biến {@code GCS_CREDENTIALS_JSON}). Bắt buộc là khoá
     *                        service account: URL ký được ký ngay trên máy, không gọi IAM qua mạng
     */
    record Gcs(String publicBucket, String mediaBucket, String credentialsJson) {
    }
}
