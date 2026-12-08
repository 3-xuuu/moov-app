package com.moovpark.moovapp.workshop.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.staff.CenterRole;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.io.IOException;
import java.util.UUID;

/**
 * Giáo viên kiểm duyệt phòng trưng bày (G1). Trung tâm lấy từ host ({@code CenterAccess.require}): chỉ thấy và đổi mục của chính trung tâm mình, id của trung tâm khác là 404 {@code SHOWCASE_NOT_FOUND}.
 * Học sinh hiện bằng biệt danh; KHÔNG có bản chụp trong danh sách (xem trước ở {@code /run} và {@code /file}). Công tắc {@code showcase.enabled} tắt thì chỉ danh sách, ẩn và xoá còn dùng được.
 */
@RestController
@RequestMapping("/api/admin/showcase")
class ShowcaseAdminController {

    private final CenterAccess access;
    private final ShowcaseService service;

    ShowcaseAdminController(CenterAccess access, ShowcaseService service) {
        this.access = access;
        this.service = service;
    }

    /** Mục của trung tâm theo trạng thái (mặc định PENDING: hàng chờ duyệt), mới nhất trước. */
    @GetMapping
    ShowcaseService.ShowcaseAdminPage list(@RequestParam(required = false) String status, @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "0") int size) {
        return service.adminList(access.require(CenterRole.TEACHER).centerId(), status, page, size);
    }

    /** Xem trước mục APP để duyệt (mọi trạng thái). */
    @GetMapping("/{id}/run")
    ResponseEntity<AppPublicationService.AppRunView> run(@PathVariable UUID id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.adminRun(access.require(CenterRole.TEACHER).centerId(), id));
    }

    @GetMapping("/{id}/media/{mediaId}")
    ResponseEntity<StreamingResponseBody> media(@PathVariable UUID id, @PathVariable UUID mediaId) {
        return AppPublicationController.stream(service.adminMedia(access.require(CenterRole.TEACHER).centerId(), id, mediaId));
    }

    /** Tải file mục STAGE hay JR để xem trước. */
    @GetMapping("/{id}/file")
    void file(HttpServletResponse response, @PathVariable UUID id) throws IOException {
        ShowcaseService.ShowcaseFile file = service.adminFile(access.require(CenterRole.TEACHER).centerId(), id);
        response.setHeader("X-Project-Version", String.valueOf(file.file().version()));
        StageFiles.write(response, file.file(), file.filename());
    }

    @PostMapping("/{id}/approve")
    ResponseEntity<Void> approve(@PathVariable UUID id) {
        CenterAccess.Context center = access.require(CenterRole.TEACHER);
        service.approve(center.centerId(), center.staffId(), id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/hide")
    ResponseEntity<Void> hide(@PathVariable UUID id) {
        CenterAccess.Context center = access.require(CenterRole.TEACHER);
        service.hide(center.centerId(), center.staffId(), id);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{id}")
    ResponseEntity<Void> delete(@PathVariable UUID id) {
        CenterAccess.Context center = access.require(CenterRole.TEACHER);
        service.adminDelete(center.centerId(), center.staffId(), id);
        return ResponseEntity.noContent().build();
    }
}
