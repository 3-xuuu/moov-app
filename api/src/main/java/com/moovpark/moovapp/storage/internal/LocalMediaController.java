package com.moovpark.moovapp.storage.internal;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.file.Path;
import java.util.Map;

/**
 * Phát file riêng tư cho dev và test, thay cho URL ký của GCS. Không cần đăng nhập: chữ ký và hạn trong URL là quyền
 * truy cập (như URL ký thật), nên đường dẫn này nằm dưới {@code /api/public}. Trả {@code Resource} để Spring tự xử lý
 * header {@code Range}: iOS đòi Range mới phát được audio.
 */
@RestController
@ConditionalOnProperty(name = "moovapp.storage.type", havingValue = "local")
class LocalMediaController {

    // Loại phát lại suy từ đuôi file, mà đuôi do server đặt theo loại đã nhận diện (MediaSniffer), không phải do client.
    private static final Map<String, MediaType> TYPES = Map.of(
            "png", MediaType.IMAGE_PNG,
            "jpg", MediaType.IMAGE_JPEG,
            "webp", MediaType.parseMediaType("image/webp"),
            "mp3", MediaType.parseMediaType("audio/mpeg"),
            "m4a", MediaType.parseMediaType("audio/mp4"),
            "wav", MediaType.parseMediaType("audio/wav"),
            // Báo cáo Excel của giáo viên (module report): tải về, không mở trong trang.
            "xlsx", MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"));

    private final LocalFileStorage storage;

    LocalMediaController(LocalFileStorage storage) {
        this.storage = storage;
    }

    @GetMapping(LocalFileStorage.MEDIA_URL_PREFIX + "{*key}")
    ResponseEntity<Resource> get(@PathVariable String key, @RequestParam long exp, @RequestParam String sig) {
        String path = key.startsWith("/") ? key.substring(1) : key;
        String extension = path.substring(path.lastIndexOf('.') + 1);
        MediaType type = TYPES.get(extension);
        // Sai chữ ký, hết hạn, không có file, đuôi lạ: cùng một 404, không cho dò file nào tồn tại.
        if (type == null) {
            return ResponseEntity.notFound().build();
        }
        return storage.openPrivate(path, exp, sig)
                .<ResponseEntity<Resource>>map((Path file) -> ResponseEntity.ok()
                        .contentType(type)
                        // nosniff: trình duyệt không được đoán lại loại. Ảnh và audio phát inline (hiện, nghe ngay); báo cáo Excel của giáo viên là
                        // attachment (tải về). Bản GCS đặt cùng Content-Type và Content-Disposition ở metadata của object (GcsFileStorage.disposition).
                        .header("X-Content-Type-Options", "nosniff")
                        // Dữ liệu người dùng phát cùng origin: sandbox + chặn mọi tài nguyên, phòng khi loại file bị nhận nhầm.
                        // Bản GCS không gắn được hai header này nhưng phát từ origin khác (storage.googleapis.com): xem GcsFileStorage.
                        .header("Content-Security-Policy", "sandbox; default-src 'none'")
                        .header(HttpHeaders.CONTENT_DISPOSITION, extension.equals("xlsx") ? "attachment; filename=\"bao-cao-hoc-sinh.xlsx\"" : "inline")
                        // Không cache ở chỗ dùng chung: URL đổi mỗi giờ và ai giữ URL cũng tải được tới lúc hết hạn.
                        .cacheControl(CacheControl.noStore())
                        .body(new FileSystemResource(file)))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }
}
