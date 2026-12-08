package com.moovpark.moovapp.workshop.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.tenant.CurrentTenant;
import com.moovpark.moovapp.student.CurrentStudent;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.io.IOException;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Remix và dự án tự do phía học sinh (G3). Như {@link ShowcaseController}: chỉ cần đăng nhập, KHÔNG qua cổng "máy đang học", học sinh từ token, trung tâm từ host, không có id học sinh trong URL hay
 * phản hồi. Cổng công tắc và khoá còn hạn nằm ở {@link FreeProjectService}.
 */
@RestController
@RequestMapping("/api/student")
class FreeProjectController {

    private final FreeProjectService service;
    private final CurrentStudent student;
    private final CurrentTenant tenant;
    private final CenterLookup centers;

    FreeProjectController(FreeProjectService service, CurrentStudent student, CurrentTenant tenant, CenterLookup centers) {
        this.service = service;
        this.student = student;
        this.tenant = tenant;
        this.centers = centers;
    }

    /** Remix một mục đã duyệt thành dự án tự do của em (đã sao rồi thì trả bản đã có). */
    @PostMapping("/showcase/items/{id}/remix")
    FreeProjectService.FreeProjectView remix(@PathVariable UUID id) {
        return service.remix(student.requireId(), centerId(), id);
    }

    @GetMapping("/free-projects")
    List<FreeProjectService.FreeProjectView> list() {
        return service.list(student.requireId(), centerId());
    }

    @GetMapping("/free-projects/{id}")
    FreeProjectService.FreeProjectView get(@PathVariable UUID id) {
        return service.get(student.requireId(), centerId(), id);
    }

    /** Chạy thử dự án APP. Phản hồi không cache: công tắc tắt có hiệu lực ngay. */
    @GetMapping("/free-projects/{id}/run")
    ResponseEntity<AppPublicationService.AppRunView> run(@PathVariable UUID id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.run(student.requireId(), centerId(), id));
    }

    @GetMapping("/free-projects/{id}/media/{mediaId}")
    ResponseEntity<StreamingResponseBody> media(@PathVariable UUID id, @PathVariable UUID mediaId) {
        return AppPublicationController.stream(service.media(student.requireId(), centerId(), id, mediaId));
    }

    /** File dự án STAGE hay JR. */
    @GetMapping("/free-projects/{id}/file")
    void file(HttpServletResponse response, @PathVariable UUID id) throws IOException {
        ShowcaseService.ShowcaseFile file = service.file(student.requireId(), centerId(), id);
        response.setHeader("X-Project-Version", String.valueOf(file.file().version()));
        StageFiles.write(response, file.file(), file.filename());
    }

    /** Em xoá dự án của mình: luôn được (kể cả khi phòng đóng hay khoá hết hạn). */
    @DeleteMapping("/free-projects/{id}")
    ResponseEntity<Void> delete(@PathVariable UUID id) {
        service.deleteOwn(student.requireId(), centerId(), id);
        return ResponseEntity.noContent().build();
    }

    private UUID centerId() {
        return centers.findBySlug(tenant.requireCenterSlug()).orElseThrow(NOT_FOUND).id();
    }

    private static final Supplier<ApiException> NOT_FOUND = () -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không tìm thấy trung tâm.");
}
