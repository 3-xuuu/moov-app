package com.moovpark.moovapp.content.internal;

import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.web.ClientIp;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.time.Duration;
import java.util.UUID;

/**
 * Phát audio đọc to (K8) cho app học sinh: {@code GET /api/public/read-aloud/{mediaId}}. Đường theo ID, không phải URL ký 1 giờ, để service worker giữ được file cho em học offline
 * (URL ký đổi mỗi lần tải nên không bao giờ trùng khoá cache). Cố ý ở {@code /api/public} (không cookie): service worker chỉ giữ đường này, KHÔNG giữ {@code /api/student}.
 *
 * <p>An toàn: chỉ phát media có nguồn {@code TTS} hay {@code RECORDED} (một dòng media khác của bất kỳ trung tâm nào, kể cả ảnh, là 404 như id không có); id là uuid ngẫu nhiên và nội dung
 * chỉ là giọng đọc đề bài em vốn đã thấy, không chứa dữ liệu của em hay trung tâm. Hạn mức theo IP ({@code read_aloud.reads_per_minute}: cả lớp thường chung một IP).
 * {@link StreamingResponseBody} thay vì {@code Resource} vì Spring xử lý {@code Range} của Resource bằng cách đọc luồng hai lần; app tải file bằng {@code fetch} rồi phát từ blob nên không cần 206.</p>
 */
@RestController
@RequestMapping("/api/public/read-aloud")
class ReadAloudController {

    private final ReadAloudService service;
    private final RateLimiter limiter;
    private final PlatformSettings settings;
    private final ClientIp clientIp;

    ReadAloudController(ReadAloudService service, RateLimiter limiter, PlatformSettings settings, ClientIp clientIp) {
        this.service = service;
        this.limiter = limiter;
        this.settings = settings;
        this.clientIp = clientIp;
    }

    @GetMapping("/{mediaId}")
    ResponseEntity<StreamingResponseBody> get(HttpServletRequest request, @PathVariable UUID mediaId) {
        limiter.check(RateLimiter.key("read-aloud:ip", clientIp.of(request)), settings.getInt("read_aloud.reads_per_minute"), Duration.ofMinutes(1));
        ReadAloudService.Audio audio = service.find(mediaId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "AUDIO_NOT_FOUND", "Không tìm thấy audio."));
        // Id không đổi nội dung (đổi giọng là một id mới): cache riêng một giờ là đủ, service worker lo phần offline.
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(audio.contentType())).contentLength(audio.sizeBytes())
                .cacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePrivate())
                .header("Accept-Ranges", "none").header("X-Content-Type-Options", "nosniff").header("Content-Security-Policy", "sandbox; default-src 'none'")
                .body(out -> {
                    // Mở file Ở ĐÂY (không phải trước khi trả phản hồi): request bị huỷ trước khi luồng chạy thì không có gì để rò.
                    try (java.io.InputStream in = service.open(audio).orElseThrow(() -> new java.io.FileNotFoundException("Audio " + mediaId + " không còn trong storage"))) {
                        in.transferTo(out);
                    }
                });
    }
}
