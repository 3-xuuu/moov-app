package com.moovpark.moovapp.storage.internal;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;

/** Phát lại file của {@link LocalFileStorage}. Chỉ dev và test: prod phát file từ bucket công khai của GCS. */
@RestController
@ConditionalOnProperty(name = "moovapp.storage.type", havingValue = "local")
class LocalFileController {

    private final LocalFileStorage storage;

    LocalFileController(LocalFileStorage storage) {
        this.storage = storage;
    }

    /** Chỉ phát PNG (logo và icon) và JPEG (ảnh bìa trang chủ học sinh, C4): đuôi khác coi như không có. */
    @GetMapping(LocalFileStorage.URL_PREFIX + "{*key}")
    ResponseEntity<byte[]> get(@PathVariable String key) {
        String path = key.startsWith("/") ? key.substring(1) : key;
        boolean png = path.endsWith(".png");
        if (!png && !path.endsWith(".jpg")) {
            return ResponseEntity.notFound().build();
        }
        return storage.read(path)
                .map(bytes -> ResponseEntity.ok()
                        // Tên file chứa hash nội dung, nên không bao giờ đổi nội dung: cache được vô thời hạn.
                        .cacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable())
                        .contentType(png ? MediaType.IMAGE_PNG : MediaType.IMAGE_JPEG)
                        .body(bytes))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }
}
