package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.shared.web.Paging;
import com.moovpark.moovapp.staff.CenterRole;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Giáo viên duyệt hay sửa điểm bài nói (đọc to) của đề thi mà máy đã chấm. */
@RestController
@RequestMapping("/api/admin/reports/exam-speakings")
class ExamSpeakingController {

    record SpeakingGradeRequest(@NotNull @Min(0) @Max(100) Integer score, @Size(max = 2000) String comment) {
    }

    private final CenterAccess access;
    private final ExamSpeakingService speaking;

    ExamSpeakingController(CenterAccess access, ExamSpeakingService speaking) {
        this.access = access;
        this.speaking = speaking;
    }

    @GetMapping
    ExamSpeakingService.SpeakingPage list(@RequestParam(defaultValue = "PENDING") @Pattern(regexp = "PENDING|GRADED") String status, @RequestParam(required = false) Integer page,
                                          @RequestParam(required = false) Integer size) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        Paging paging = Paging.of(page, size);
        return speaking.list(context.centerId(), status, paging.page(), paging.size());
    }

    @PutMapping("/{attemptId}/{activityId}")
    ExamSpeakingService.SpeakingItem grade(@PathVariable UUID attemptId, @PathVariable UUID activityId, @Valid @RequestBody SpeakingGradeRequest request) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return speaking.grade(context.centerId(), context.staffId(), attemptId, activityId, request.score(), request.comment());
    }
}
