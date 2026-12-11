package com.moovpark.moovapp.content.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.staff.CenterRole;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Cấu hình đề thi (giờ theo phần, thang điểm, B25; Figma V6-12 mở rộng): TEACHER, trung tâm lấy từ host. */
@RestController
@RequestMapping("/api/admin/courses/{courseId}/lessons/{lessonId}/exam-config")
class ExamConfigController {

    record RowRequest(int min, double score) {
    }

    record SectionRequest(@NotNull String name, int minutes) {
    }

    record RulesRequest(int passScore, Integer maxAttempts, int waitHours, Integer minLessonsDone, boolean requiresMock, @Size(max = 20) String passMode, Integer passCount, boolean shuffleQuestions,
                        boolean shuffleOptions, @Size(max = 20) String showAnswers, @Size(max = 10) String scoreCounts) {
    }

    record DrawRuleRequest(@NotNull String tag, int count) {
    }

    record DrawRequest(@Size(max = ExamConfigService.MAX_DRAW_TAGS) Map<@NotNull UUID, @NotNull String> tags, @Size(max = ExamConfigService.MAX_DRAW_RULES) List<@NotNull @Valid DrawRuleRequest> rules, Integer all) {
    }

    record ConfigRequest(@Size(max = ExamConfigService.MAX_SECTIONS) List<@NotNull @Valid SectionRequest> sections, @NotNull String scoreScale,
                         @Size(max = ExamConfigService.MAX_SECTIONS) Map<@NotNull String, @Size(max = ExamConfigService.MAX_ROWS) List<@NotNull @Valid RowRequest>> scoreTable,
                         @Size(max = 12) String role, @Valid RulesRequest rules, @Valid DrawRequest draw) {
    }

    private final CenterAccess access;
    private final ExamConfigService service;

    ExamConfigController(CenterAccess access, ExamConfigService service) {
        this.access = access;
        this.service = service;
    }

    @GetMapping
    ExamConfigService.Config get(@PathVariable UUID courseId, @PathVariable UUID lessonId) {
        return service.get(access.require(CenterRole.TEACHER).centerId(), courseId, lessonId);
    }

    @PutMapping
    ExamConfigService.Config put(@PathVariable UUID courseId, @PathVariable UUID lessonId, @Valid @RequestBody ConfigRequest request) {
        Map<String, List<ExamConfigService.Row>> table = new java.util.LinkedHashMap<>();
        if (request.scoreTable() != null) {
            request.scoreTable().forEach((name, rows) -> table.put(name, rows.stream().map(r -> new ExamConfigService.Row(r.min(), r.score())).toList()));
        }
        return service.put(access.require(CenterRole.TEACHER).centerId(), courseId, lessonId,
                new ExamConfigService.Config(request.sections() == null ? List.of() : request.sections().stream().map(s -> new ExamConfigService.SectionTime(s.name(), s.minutes())).toList(), request.scoreScale(), table, request.role(),
                        request.rules() == null ? null : new ExamConfigService.ExamRuleSet(request.rules().passScore(), request.rules().maxAttempts(), request.rules().waitHours(), request.rules().minLessonsDone(), request.rules().requiresMock(),
                                request.rules().passMode(), request.rules().passCount(), request.rules().shuffleQuestions(), request.rules().shuffleOptions(), request.rules().showAnswers(), request.rules().scoreCounts()),
                        request.draw() == null ? null : new ExamConfigService.ExamDrawConfig(request.draw().tags(), request.draw().rules() == null ? List.of() : request.draw().rules().stream().map(r -> new ExamConfigService.ExamDrawRule(r.tag(), r.count())).toList(), request.draw().all())));
    }
}
