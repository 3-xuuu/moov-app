package com.moovpark.moovapp.ai.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.content.WritingGuide;
import com.moovpark.moovapp.quota.CenterQuotas;
import com.moovpark.moovapp.staff.CenterRole;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** AI chấm nháp bài viết của đề thi: giáo viên (TEACHER) của trung tâm lấy từ host. */
@RestController
@RequestMapping("/api/admin/ai/exam-writings")
class WritingDraftController {

    record WritingDraftRequest(@NotBlank @Size(max = 40) String rubric, @NotBlank @Size(max = 40) String taskType, @Size(max = 6) List<@Size(max = 300) String> contentPoints,
                        @Size(max = 2000) String visualFacts, @Size(max = 2) String feedbackLanguage) {
    }

    /**
     * @param enabled AI chấm viết có đang bật không: tắt thì web ẩn nút
     * @param runsLeft lượt chấm viết trung tâm còn
     * @param gradeRuns mỗi lần chấm tốn bao nhiêu lượt, theo hệ
     */
    record WritingDraftStatus(boolean enabled, int runsLeft, CenterQuotas.WritingGradeRuns gradeRuns) {
    }

    /** @param draft bản nháp đã lưu, null nếu chưa chấm; @param guide cài đặt soạn sẵn của bài, null nếu không có */
    record WritingDraftView(WritingDraftService.WritingDraft draft, WritingGuide guide) {
    }

    private final CenterAccess access;
    private final WritingDraftService drafts;

    WritingDraftController(CenterAccess access, WritingDraftService drafts) {
        this.access = access;
        this.drafts = drafts;
    }

    @GetMapping("/status")
    WritingDraftStatus status() {
        UUID centerId = access.require(CenterRole.TEACHER).centerId();
        return new WritingDraftStatus(drafts.enabled(), drafts.runsLeft(centerId), drafts.gradeRuns());
    }

    @GetMapping("/agreement")
    WritingDraftService.WritingAgreement agreement() {
        return drafts.agreement(access.require(CenterRole.TEACHER).centerId());
    }

    @GetMapping("/{attemptId}/{activityId}/draft")
    WritingDraftView view(@PathVariable UUID attemptId, @PathVariable UUID activityId) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return new WritingDraftView(drafts.find(context.centerId(), attemptId, activityId).orElse(null), drafts.guide(context.centerId(), attemptId, activityId).orElse(null));
    }

    @PostMapping("/{attemptId}/{activityId}/draft")
    WritingDraftView create(@PathVariable UUID attemptId, @PathVariable UUID activityId, @Valid @RequestBody WritingDraftRequest request) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        WritingDraftService.WritingDraft draft = drafts.create(context.centerId(), context.staffId(), attemptId, activityId,
                new WritingDraftService.Command(request.rubric(), request.taskType(), request.contentPoints(), request.visualFacts(), request.feedbackLanguage()));
        return new WritingDraftView(draft, drafts.guide(context.centerId(), attemptId, activityId).orElse(null));
    }
}
