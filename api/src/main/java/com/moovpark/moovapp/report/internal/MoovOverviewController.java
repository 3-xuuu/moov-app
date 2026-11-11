package com.moovpark.moovapp.report.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.code.CodeStats;
import com.moovpark.moovapp.student.StudentStats;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Tổng quan cho Moov admin (B10, plan mục 4.10): số trung tâm, lô/mã và học sinh. Chỉ GHÉP số đếm từ API công khai của
 * {@code center}, {@code code}, {@code student}; không đọc bảng của module khác.
 */
@RestController
@RequestMapping("/api/moov-admin/overview")
class MoovOverviewController {

    record Overview(long centers, long codeBatches, long codesCreated, long codesActivated, long students) {
    }

    private final CenterLookup centers;
    private final CodeStats codes;
    private final StudentStats students;

    MoovOverviewController(CenterLookup centers, CodeStats codes, StudentStats students) {
        this.centers = centers;
        this.codes = codes;
        this.students = students;
    }

    @GetMapping
    Overview overview() {
        CodeStats.Stats codeStats = codes.stats();
        return new Overview(centers.countCenters(), codeStats.codeBatches(), codeStats.codesCreated(),
                codeStats.codesActivated(), students.countStudents());
    }
}
