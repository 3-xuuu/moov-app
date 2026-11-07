package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.tenant.CurrentTenant;
import com.moovpark.moovapp.student.CurrentStudent;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Trang chủ và menu chuyển trung tâm của học sinh (plan mục 4.9, 4.10). Chỉ cần đăng nhập, KHÔNG qua cổng "máy đang học"
 * ({@link HomeService}): mở trang chủ không được giành chỗ học của máy khác.
 */
@RestController
@RequestMapping("/api/student")
class HomeController {

    private final CurrentStudent student;
    private final CurrentTenant tenant;
    private final CenterLookup centers;
    private final HomeService home;

    HomeController(CurrentStudent student, CurrentTenant tenant, CenterLookup centers, HomeService home) {
        this.student = student;
        this.tenant = tenant;
        this.centers = centers;
        this.home = home;
    }

    /** Khoá của học sinh ở trung tâm của host, kèm bài nên học tiếp. */
    @GetMapping("/home")
    HomeService.Home home() {
        var studentId = student.requireId();
        var center = centers.findBySlug(tenant.requireCenterSlug())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm."));
        return home.home(studentId, center.id());
    }

    /** Mọi trung tâm học sinh có khoá, để chuyển trung tâm. Host chỉ dùng để đánh dấu trung tâm đang mở. */
    @GetMapping("/centers")
    List<HomeService.StudentCenter> centers() {
        var studentId = student.requireId();
        return home.centers(studentId, tenant.requireCenterSlug());
    }
}
