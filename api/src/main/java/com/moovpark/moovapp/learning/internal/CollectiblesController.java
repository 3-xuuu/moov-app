package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.tenant.CurrentTenant;
import com.moovpark.moovapp.student.CurrentStudent;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Đồ sưu tầm của bản đồ (C7). Chỉ cần đăng nhập, KHÔNG qua cổng "máy đang học" (chạm đồ vật trên bản đồ chưa phải là đang học). Học sinh từ token, trung tâm từ host.
 */
@RestController
@RequestMapping("/api/student/collectibles")
class CollectiblesController {

    private final CurrentStudent student;
    private final CurrentTenant tenant;
    private final CenterLookup centers;
    private final Collectibles collectibles;

    CollectiblesController(CurrentStudent student, CurrentTenant tenant, CenterLookup centers, Collectibles collectibles) {
        this.student = student;
        this.tenant = tenant;
        this.centers = centers;
        this.collectibles = collectibles;
    }

    record FindRequest(@NotBlank @Size(max = 20) String world, @NotBlank @Size(max = 40) String item) {
    }

    /** 201 khi lần đầu tìm thấy; 200 khi đã có (không đổi gì). */
    @PostMapping
    ResponseEntity<Collectibles.FoundResult> find(@Valid @RequestBody FindRequest request) {
        Collectibles.FoundResult result = collectibles.find(student.requireId(), centerId(), request.world(), request.item());
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK).body(result);
    }

    @GetMapping
    List<Collectibles.Album> albums() {
        return collectibles.albums(student.requireId(), centerId());
    }

    private UUID centerId() {
        return centers.findBySlug(tenant.requireCenterSlug())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm.")).id();
    }
}
