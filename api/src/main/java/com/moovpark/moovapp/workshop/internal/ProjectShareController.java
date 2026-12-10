package com.moovpark.moovapp.workshop.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.tenant.CurrentTenant;
import com.moovpark.moovapp.shared.web.ClientIp;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.io.IOException;
import java.util.UUID;

/**
 * Link chạy thử dự án cho phụ huynh (Nhóm 11, K7b): công khai (không đăng nhập), trung tâm lấy từ HOST (link chỉ mở ở host của trung tâm chủ dự án), mọi phản hồi {@code no-store} và {@code noindex}.
 * CHỈ CHƠI: không có endpoint ghi nào.
 */
@RestController
@RequestMapping("/api/public/project-shares/{token}")
class ProjectShareController {

    private static final String NOINDEX = "noindex, nofollow";

    private final ProjectShareService service;
    private final CurrentTenant tenant;
    private final CenterLookup centers;
    private final ClientIp clientIp;

    ProjectShareController(ProjectShareService service, CurrentTenant tenant, CenterLookup centers, ClientIp clientIp) {
        this.service = service;
        this.tenant = tenant;
        this.centers = centers;
        this.clientIp = clientIp;
    }

    private UUID hostCenter() {
        return centers.findBySlug(tenant.requireCenterSlug()).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "SHARE_NOT_FOUND", "Link này không còn dùng được.")).id();
    }

    @GetMapping
    ResponseEntity<ProjectShareService.ShareMeta> meta(HttpServletRequest request, @PathVariable String token) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header("X-Robots-Tag", NOINDEX).body(service.meta(hostCenter(), token, clientIp.of(request)));
    }

    @GetMapping("/run")
    ResponseEntity<AppPublicationService.AppRunView> run(HttpServletRequest request, @PathVariable String token) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header("X-Robots-Tag", NOINDEX).body(service.run(hostCenter(), token, clientIp.of(request)));
    }

    @GetMapping("/file")
    void file(HttpServletRequest request, HttpServletResponse response, @PathVariable String token) throws IOException {
        StageProjectService.ProjectFile file = service.file(hostCenter(), token, clientIp.of(request));
        response.setHeader("X-Robots-Tag", NOINDEX);
        response.setHeader("X-Project-Version", String.valueOf(file.version()));
        StageFiles.write(response, file, "project");
    }

    @GetMapping("/media/{mediaId}")
    ResponseEntity<StreamingResponseBody> media(HttpServletRequest request, @PathVariable String token, @PathVariable UUID mediaId) {
        ProjectShareService.ShareMedia media = service.media(hostCenter(), token, mediaId, clientIp.of(request));
        org.springframework.http.MediaType type;
        try {
            type = org.springframework.http.MediaType.parseMediaType(media.contentType());
        } catch (RuntimeException e) {
            // Luồng đã mở ở service: loại file hỏng thì đóng luôn, không để rò mô tả file.
            try {
                media.stream().close();
            } catch (IOException ignored) {
                // đã lỗi sẵn
            }
            throw e;
        }
        return ResponseEntity.ok().contentType(type).contentLength(media.sizeBytes())
                .cacheControl(CacheControl.noStore()).header("X-Content-Type-Options", "nosniff").header("Content-Security-Policy", "sandbox; default-src 'none'").header("X-Robots-Tag", NOINDEX)
                .body(out -> {
                    try (java.io.InputStream in = media.stream()) {
                        in.transferTo(out);
                    }
                });
    }
}
