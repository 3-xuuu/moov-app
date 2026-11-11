package com.moovpark.moovapp.content.internal;

import com.moovpark.moovapp.shared.security.CurrentStaff;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Moov admin gỡ nội dung vì khiếu nại (B10, plan mục 4.8 và 4.10). Quyền MOOV_ADMIN do {@code SecurityConfig} quy định
 * cho cả {@code /api/moov-admin/**}; bắt buộc ghi lý do vào nhật ký.
 *
 * <p>Gỡ khoá là xoá mềm (giữ bản xuất bản, mã đã phát và báo cáo cũ). Gỡ media là xoá thật cả file và trả quota; bài đang
 * dùng media đó sẽ mất ảnh/audio nhưng không hỏng bài.</p>
 */
@RestController
@RequestMapping("/api/moov-admin/content")
class MoovContentController {

    record RemovalRequest(@NotBlank @Size(min = 3, max = 500) String reason) {

        RemovalRequest {
            reason = reason == null ? null : reason.trim();
        }
    }

    private final LibraryService library;
    private final MediaService media;
    private final CurrentStaff currentStaff;

    MoovContentController(LibraryService library, MediaService media, CurrentStaff currentStaff) {
        this.library = library;
        this.media = media;
        this.currentStaff = currentStaff;
    }

    /** Gỡ hẳn một khoá khỏi kho, khỏi mọi app và chặn học sinh mở khoá. Gọi lặp vẫn 204, không ghi nhật ký lần hai. */
    @PostMapping("/courses/{courseId}/remove")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void removeCourse(@PathVariable UUID courseId, @Valid @RequestBody RemovalRequest request) {
        library.removeCourseForModeration(courseId, request.reason(), currentStaff.requireId());
    }

    /** Gỡ một file media khỏi mọi bài đang dùng, xoá file và trả quota cho trung tâm sở hữu. */
    @PostMapping("/media/{mediaId}/remove")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void removeMedia(@PathVariable UUID mediaId, @Valid @RequestBody RemovalRequest request) {
        media.removeForModeration(mediaId, request.reason(), currentStaff.requireId());
    }
}
