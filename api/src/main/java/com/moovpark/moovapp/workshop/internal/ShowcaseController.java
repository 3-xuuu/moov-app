package com.moovpark.moovapp.workshop.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.tenant.CurrentTenant;
import com.moovpark.moovapp.student.CurrentStudent;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.io.IOException;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Phòng trưng bày phía học sinh (G1). Như {@code WorkshopController}: chỉ cần đăng nhập, KHÔNG qua cổng "máy đang học", KHÔNG đòi PIN phụ huynh (phòng trưng bày chỉ trong một trung tâm, giáo viên duyệt
 * trước); học sinh từ token, trung tâm từ host, không có id học sinh trong URL hay phản hồi. Cổng công tắc và khoá còn hạn nằm ở {@link ShowcaseService}.
 */
@RestController
@RequestMapping("/api/student/showcase")
class ShowcaseController {

    record ShowcaseSubmitRequest(@NotNull UUID courseId, @NotNull UUID activityId, @NotNull @Size(max = 100) String title) {
    }

    record ShowcaseReactionRequest(@NotNull @Size(max = 20) String emoji) {
    }

    record ShowcaseReportRequest(@NotNull @Size(max = 20) String reason) {
    }

    private final ShowcaseService service;
    private final CurrentStudent student;
    private final CurrentTenant tenant;
    private final CenterLookup centers;

    ShowcaseController(ShowcaseService service, CurrentStudent student, CurrentTenant tenant, CenterLookup centers) {
        this.service = service;
        this.student = student;
        this.tenant = tenant;
        this.centers = centers;
    }

    /** Gửi (hay gửi lại) dự án đã lưu của em cho một bài. Trả mục của em (chờ duyệt). */
    @PostMapping("/items")
    ShowcaseService.ShowcaseMine submit(@Valid @RequestBody ShowcaseSubmitRequest body) {
        return service.submit(student.requireId(), centerId(), body.courseId(), body.activityId(), body.title());
    }

    /** Các bài em gửi được (kèm cờ đã lưu dự án). Không qua cổng "máy đang học". */
    @GetMapping("/submittable")
    List<ShowcaseService.ShowcaseSubmittable> submittable() {
        return service.submittable(student.requireId(), centerId());
    }

    /** Mục đã duyệt của trung tâm này. `page` tính từ 0, `size` bị chặn bởi `showcase.page_size_max`. Không có bản chụp dự án. */
    @GetMapping("/items")
    ShowcaseService.ShowcaseItemPage list(@RequestParam(required = false) String kind, @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "0") int size) {
        return service.list(student.requireId(), centerId(), kind, page, size);
    }

    @GetMapping("/items/mine")
    List<ShowcaseService.ShowcaseMine> mine() {
        return service.mine(student.requireId(), centerId());
    }

    @GetMapping("/items/{id}")
    ShowcaseService.ShowcaseItem get(@PathVariable UUID id) {
        return service.get(student.requireId(), centerId(), id);
    }

    /** Chạy thử mục APP (cùng dạng với app đã cài). Phản hồi không cache: ẩn hay công tắc tắt có hiệu lực ngay. */
    @GetMapping("/items/{id}/run")
    ResponseEntity<AppPublicationService.AppRunView> run(@PathVariable UUID id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.run(student.requireId(), centerId(), id));
    }

    @GetMapping("/items/{id}/media/{mediaId}")
    ResponseEntity<StreamingResponseBody> media(@PathVariable UUID id, @PathVariable UUID mediaId) {
        return AppPublicationController.stream(service.media(student.requireId(), centerId(), id, mediaId));
    }

    /** File mục STAGE hay JR (bản sao ở bucket riêng tư). */
    @GetMapping("/items/{id}/file")
    void file(HttpServletResponse response, @PathVariable UUID id) throws IOException {
        ShowcaseService.ShowcaseFile file = service.file(student.requireId(), centerId(), id);
        response.setHeader("X-Project-Version", String.valueOf(file.file().version()));
        StageFiles.write(response, file.file(), file.filename());
    }

    @PutMapping("/items/{id}/reaction")
    ResponseEntity<Void> react(@PathVariable UUID id, @Valid @RequestBody ShowcaseReactionRequest body) {
        service.react(student.requireId(), centerId(), id, body.emoji());
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/items/{id}/reaction")
    ResponseEntity<Void> unreact(@PathVariable UUID id) {
        service.unreact(student.requireId(), centerId(), id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/items/{id}/report")
    ResponseEntity<Void> report(@PathVariable UUID id, @Valid @RequestBody ShowcaseReportRequest body) {
        service.report(student.requireId(), centerId(), id, body.reason());
        return ResponseEntity.noContent().build();
    }

    /** Em xoá mục của mình: luôn được (kể cả khi phòng đóng hay khoá hết hạn). */
    @DeleteMapping("/items/{id}")
    ResponseEntity<Void> delete(@PathVariable UUID id) {
        service.deleteOwn(student.requireId(), centerId(), id);
        return ResponseEntity.noContent().build();
    }

    private UUID centerId() {
        return centers.findBySlug(tenant.requireCenterSlug()).orElseThrow(NOT_FOUND).id();
    }

    private static final Supplier<ApiException> NOT_FOUND = () -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không tìm thấy trung tâm.");
}
