package com.moovpark.moovapp.workshop.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.tenant.CurrentTenant;
import com.moovpark.moovapp.student.CurrentStudent;
import com.moovpark.moovapp.student.ParentMode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.time.Duration;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Cài app của em lên điện thoại, phía học sinh (E1). Như {@code WorkshopController}: chỉ cần đăng nhập, KHÔNG qua cổng "máy đang học"; học sinh từ token, trung tâm từ host, không có id học sinh
 * trong URL. Chia sẻ bằng link ({@code LINK}) đòi phụ huynh mở khoá TRƯỚC mọi việc khác.
 */
@RestController
@RequestMapping("/api/student")
class AppPublicationController {

    record AppPublishRequest(@NotNull @Size(max = 10) String visibility, @NotNull @Size(max = 100) String name, @NotNull @Size(max = 20) String icon) {
    }

    private final AppPublicationService service;
    private final CurrentStudent student;
    private final CurrentTenant tenant;
    private final CenterLookup centers;
    private final ParentMode parentMode;

    AppPublicationController(AppPublicationService service, CurrentStudent student, CurrentTenant tenant, CenterLookup centers, ParentMode parentMode) {
        this.service = service;
        this.student = student;
        this.tenant = tenant;
        this.centers = centers;
        this.parentMode = parentMode;
    }

    @GetMapping("/courses/{courseId}/activities/{activityId}/publication")
    AppPublicationService.AppPublicationView get(@PathVariable UUID courseId, @PathVariable UUID activityId) {
        return service.get(student.requireId(), centerId(), courseId, activityId);
    }

    /**
     * Hai đường vào một việc. Cookie phiên phụ huynh `moov_pm` có Path `/api/student/parent` (chỉ đi kèm request tới đó, để không rò sang endpoint khác), nên
     * xuất bản LINK, việc cần cổng phụ huynh, PHẢI đi qua đường `/parent/...` thì trình duyệt mới gửi cookie; đường thường dùng cho SELF. Gọi LINK ở đường thường
     * không bao giờ mang cookie nên luôn 403 `PARENT_LOCKED` (an toàn, chỉ là không dùng được). Cùng cách với `/api/student/parent/ai-credit/orders`.
     */
    @PutMapping({"/courses/{courseId}/activities/{activityId}/publication", "/parent/courses/{courseId}/activities/{activityId}/publication"})
    AppPublicationService.AppPublicationView publish(HttpServletRequest request, @PathVariable UUID courseId, @PathVariable UUID activityId, @Valid @RequestBody AppPublishRequest body) {
        UUID studentId = student.requireId();
        if (AppPublicationService.LINK.equals(body.visibility())) {
            // Link công khai là việc của phụ huynh: PIN đã nhập trên đúng máy này. Cổng nằm TRƯỚC mọi kiểm tra khác.
            parentMode.requireUnlocked(request);
        }
        service.checkPublishRate(studentId);
        return service.publish(studentId, centerId(), courseId, activityId, body.visibility(), body.name(), body.icon());
    }

    @PostMapping("/courses/{courseId}/activities/{activityId}/publication/rotate")
    AppPublicationService.AppPublicationView rotate(@PathVariable UUID courseId, @PathVariable UUID activityId) {
        return service.rotate(student.requireId(), centerId(), courseId, activityId);
    }

    @DeleteMapping("/courses/{courseId}/activities/{activityId}/publication")
    ResponseEntity<Void> unpublish(@PathVariable UUID activityId) {
        service.unpublish(student.requireId(), centerId(), activityId);
        return ResponseEntity.noContent().build();
    }

    /** Chính em mở app của mình (SELF hay LINK). */
    @GetMapping("/apps/{token}")
    ResponseEntity<AppPublicationService.AppRunView> open(@PathVariable String token) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.openAsOwner(student.requireId(), centerId(), token));
    }

    @GetMapping("/apps/{token}/media/{mediaId}")
    ResponseEntity<StreamingResponseBody> media(@PathVariable String token, @PathVariable UUID mediaId) {
        return stream(service.mediaAsOwner(student.requireId(), centerId(), token, mediaId));
    }

    /**
     * Phát file dữ liệu người dùng cùng origin. Trả {@link StreamingResponseBody} (luồng đọc một lần), KHÔNG phải {@code InputStreamResource}: Spring xử lý header {@code Range} của resource bằng cách
     * đọc luồng hai lần và làm hỏng phản hồi của Safari (luôn gửi {@code Range} cho thẻ audio). Máy khách tải file bằng fetch rồi dùng blob, nên không cần 206. {@code nosniff} và {@code sandbox} như {@code LocalMediaController}; LINK cache lâu (id media không đổi nội dung), SELF chỉ cache riêng. */
    static ResponseEntity<StreamingResponseBody> stream(AppPublicationService.AppMedia media) {
        // Cả hai đều chỉ cache riêng và ngắn: link bị gỡ hay công tắc khẩn tắt LINK phải có hiệu lực trong vài phút, không để trình duyệt hay proxy giữ file tới một năm.
        // (App LINK chạy offline nhờ service worker của web giữ file, không nhờ cache HTTP.)
        CacheControl cache = media.shareable() ? CacheControl.maxAge(Duration.ofMinutes(5)).cachePrivate() : CacheControl.maxAge(Duration.ofHours(1)).cachePrivate();
        try {
            return response(media, cache);
        } catch (RuntimeException e) {
            // Luồng đã mở ở service: dựng phản hồi lỗi (loại file hỏng...) thì đóng luôn, không để rò mô tả file.
            try {
                media.stream().close();
            } catch (java.io.IOException ignored) {
                // đã lỗi sẵn
            }
            throw e;
        }
    }

    private static ResponseEntity<StreamingResponseBody> response(AppPublicationService.AppMedia media, CacheControl cache) {
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(media.contentType())).contentLength(media.sizeBytes()).cacheControl(cache)
                .header("Accept-Ranges", "none").header("X-Content-Type-Options", "nosniff").header("Content-Security-Policy", "sandbox; default-src 'none'")
                .body(out -> {
                    try (java.io.InputStream in = media.stream()) {
                        in.transferTo(out);
                    }
                });
    }

    private UUID centerId() {
        return centers.findBySlug(tenant.requireCenterSlug()).orElseThrow(NOT_FOUND).id();
    }

    private static final Supplier<ApiException> NOT_FOUND = () -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm.");
}
