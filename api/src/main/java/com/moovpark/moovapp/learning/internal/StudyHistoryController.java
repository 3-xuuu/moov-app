package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.tenant.CurrentTenant;
import com.moovpark.moovapp.student.CurrentStudent;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.UUID;

/** Lịch sử học của học sinh (plan GĐ2 B11). Chỉ cần đăng nhập, không qua cổng "máy đang học" (như {@link GamificationController}). */
@RestController
@RequestMapping("/api/student")
class StudyHistoryController {

    private final CurrentStudent student;
    private final CurrentTenant tenant;
    private final CenterLookup centers;
    private final StudyHistory history;

    StudyHistoryController(CurrentStudent student, CurrentTenant tenant, CenterLookup centers, StudyHistory history) {
        this.student = student;
        this.tenant = tenant;
        this.centers = centers;
        this.history = history;
    }

    /** Mỗi dòng là một bài học của một ngày, ngày mới nhất trước. Ngày theo múi giờ trung tâm; mặc định 30 ngày gần nhất. */
    @GetMapping("/history")
    StudyHistory.HistoryPage studyHistory(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                              @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        UUID studentId = student.requireId();
        UUID centerId = centers.findBySlug(tenant.requireCenterSlug())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm."))
                .id();
        return history.page(studentId, centerId, from, to);
    }
}
