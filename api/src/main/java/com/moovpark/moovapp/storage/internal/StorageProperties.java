package com.moovpark.moovapp.storage.internal;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * @param type     {@code local} (dev, test). Bản GCS cho prod chưa làm: thiếu giá trị này thì api không khởi động, để không
 *                 chạy prod mà lưu file vào ổ đĩa của VM.
 * @param localDir thư mục gốc của {@code LocalFileStorage}
 */
@ConfigurationProperties(prefix = "moovapp.storage")
record StorageProperties(String type, @DefaultValue("./var/files") String localDir) {
}
