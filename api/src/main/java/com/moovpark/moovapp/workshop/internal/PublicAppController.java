package com.moovpark.moovapp.workshop.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.tenant.CurrentTenant;
import com.moovpark.moovapp.shared.web.ClientIp;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.util.UUID;
import java.util.function.Supplier;

/**
 * Link app của em mở công khai (E1), chỉ app {@code LINK}. Trung tâm lấy từ HOST: link chỉ mở ở đúng host của trung tâm chủ app (mở ở trung tâm khác là 404). Có hạn mức theo IP
 * ({@code workshop.public_reads_per_minute}). Mọi lý do không mở được là cùng một 404 (không dò được token, app SELF hay app đã gỡ). Không có biệt danh hay id học sinh trong bất kỳ phản hồi nào.
 */
@RestController
@RequestMapping("/api/public/apps")
class PublicAppController {

    private final AppPublicationService service;
    private final CurrentTenant tenant;
    private final CenterLookup centers;
    private final ClientIp clientIp;

    PublicAppController(AppPublicationService service, CurrentTenant tenant, CenterLookup centers, ClientIp clientIp) {
        this.service = service;
        this.tenant = tenant;
        this.centers = centers;
        this.clientIp = clientIp;
    }

    @GetMapping("/{token}")
    ResponseEntity<AppPublicationService.AppRunView> open(HttpServletRequest request, @PathVariable String token) {
        // Không cache chung: app gỡ rồi thì không còn mở được; bản chạy offline do service worker giữ.
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.openPublic(centerId(), token, clientIp.of(request)));
    }

    /** Tên và icon cho manifest. Manifest không gửi cookie, nên endpoint này không cần đăng nhập với MỌI app (kể cả SELF): chỉ có tên và icon, và token không đoán được. */
    @GetMapping("/{token}/meta")
    ResponseEntity<AppPublicationService.AppMeta> meta(HttpServletRequest request, @PathVariable String token) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.meta(centerId(), token, clientIp.of(request)));
    }

    @GetMapping("/{token}/media/{mediaId}")
    ResponseEntity<StreamingResponseBody> media(HttpServletRequest request, @PathVariable String token, @PathVariable UUID mediaId) {
        return AppPublicationController.stream(service.mediaPublic(centerId(), token, mediaId, clientIp.of(request)));
    }

    private UUID centerId() {
        return centers.findBySlug(tenant.requireCenterSlug()).orElseThrow(NOT_FOUND).id();
    }

    private static final Supplier<ApiException> NOT_FOUND = () -> new ApiException(HttpStatus.NOT_FOUND, "APP_NOT_FOUND", "Không tìm thấy app này.");
}
