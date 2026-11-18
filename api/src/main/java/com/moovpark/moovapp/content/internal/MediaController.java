package com.moovpark.moovapp.content.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import com.moovpark.moovapp.shared.web.UploadedFile;
import com.moovpark.moovapp.staff.CenterRole;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.UUID;

/**
 * Thư viện media (plan mục 4.8). Giáo viên là người soạn bài nên TEACHER làm được cả upload và xoá.
 * Trung tâm luôn lấy từ host; id file trong đường dẫn thuộc trung tâm khác thì trả 404.
 */
@RestController
@RequestMapping("/api/admin/media")
class MediaController {

    private final CenterAccess access;
    private final MediaService media;
    private final RateLimiter limiter;
    private final PlatformSettings settings;

    MediaController(CenterAccess access, MediaService media, RateLimiter limiter, PlatformSettings settings) {
        this.access = access;
        this.media = media;
        this.limiter = limiter;
        this.settings = settings;
    }

    @GetMapping("/usage")
    MediaService.Usage usage() {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return media.usage(context.centerId());
    }

    /** @param kind {@code IMAGE} hoặc {@code AUDIO}; bỏ trống là cả hai. @param q tìm theo tên file (không phân biệt hoa thường và dấu) */
    @GetMapping
    PageResponse<MediaService.MediaView> list(@RequestParam(required = false) String kind, @RequestParam(required = false) String q, @RequestParam(required = false) Integer page,
                                              @RequestParam(required = false) Integer size) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        if (kind != null && !MediaSniffer.IMAGE.equals(kind) && !MediaSniffer.AUDIO.equals(kind)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "kind phải là IMAGE hoặc AUDIO.");
        }
        // Cắt khoảng trắng TRƯỚC khi đo (store cũng cắt), đếm theo code point: chữ Việt dạng tổ hợp không tốn hai ký tự.
        String term = q == null ? null : q.trim();
        if (term != null && term.codePointCount(0, term.length()) > 100) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "q tối đa 100 ký tự.");
        }
        return media.list(context.centerId(), kind, term, Paging.of(page, size));
    }

    /**
     * Quyền và hạn mức kiểm tra TRƯỚC khi lấy file ({@link UploadedFile}): multipart phân tích lười, nên request bị từ chối
     * không làm VM ghi file ra đĩa. File lớn hơn giới hạn multipart (20MB) bị Spring chặn lúc lấy file (413 {@code HTTP_413});
     * {@link MediaService} kiểm tra từng loại. Hạn mức (setting {@code media.uploads_per_hour}) tính cả lượt bị từ chối.
     */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    MediaService.MediaView upload(HttpServletRequest request) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        limiter.check(RateLimiter.key("media:center", context.centerId().toString()), settings.getInt("media.uploads_per_hour"), Duration.ofHours(1));
        MultipartFile file = UploadedFile.require(request, "file");
        try (InputStream stream = file.getInputStream()) {
            return media.upload(context.centerId(), context.staffId(), file.getOriginalFilename(), file.getSize(), stream);
        } catch (IOException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "MEDIA_UNREADABLE", "Không đọc được file tải lên.");
        }
    }

    @DeleteMapping("/{mediaId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable UUID mediaId) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        media.delete(context.centerId(), context.staffId(), mediaId);
    }
}
