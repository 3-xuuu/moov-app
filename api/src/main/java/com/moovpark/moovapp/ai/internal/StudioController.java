package com.moovpark.moovapp.ai.internal;

import com.moovpark.moovapp.shared.text.UiLanguages;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.web.UploadedFile;
import com.moovpark.moovapp.staff.CenterRole;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.Validator;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * AI sinh bài cho Studio (V6-04, B19). Giáo viên của trung tâm (host): tạo job (202), hỏi lại trạng thái, rồi lưu các bản nháp chọn bằng
 * {@code POST /api/admin/courses/{c}/lessons/{l}/activities/batch} (module content). Nguồn là chữ dán, link https hoặc file (PDF, DOCX, PPTX, XLSX, TXT, MD, CSV, HTML; ≤ 20MB; multipart).
 */
@RestController
@RequestMapping("/api/admin/ai")
class StudioController {

    /** @param types mỗi phần tử là MỘT bài: một trong 18 dạng của {@code StudioJobService.TYPES} (bài học EXAM chỉ nhận {@code EXAM_TYPES}); @param writingTask, talkTask dạng đề thi {@code RUBRIC/TASK_TYPE} cho bài WRITING, TALK; @param instructionLanguage en hoặc vi, mặc định theo ngôn ngữ bài; @param contentLanguage auto (mặc định: theo chữ nguồn, không thì theo khoá), en hoặc vi; @param section chỉ bài học EXAM */
    record GenerateRequest(@NotNull UUID courseId, @NotNull UUID lessonId, @NotNull @Size(min = 1, max = 20) List<@NotNull @Size(max = 16) String> types,
                           @Size(max = 300) String topic, @Size(max = 1000) String objective, @Size(max = 2000) String instructions, @Size(max = 200_000) String sourceText,
                           @Size(max = 2000) String sourceUrl, @Size(max = 60) String subject, @Min(2) @Max(99) Integer learnerAge,
                           @Pattern(regexp = UiLanguages.PATTERN) String instructionLanguage, @Pattern(regexp = "auto|en|vi") String contentLanguage, @Min(0) @Max(1000) Integer points, @Size(max = 60) String section,
                           @Size(max = 81) String writingTask, @Size(max = 81) String talkTask) {
    }

    private final CenterAccess access;
    private final StudioJobService jobs;
    private final ObjectMapper json;
    private final Validator validator;
    private final SpeechCheckService speechCheck;

    StudioController(CenterAccess access, StudioJobService jobs, ObjectMapper json, Validator validator, SpeechCheckService speechCheck) {
        this.speechCheck = speechCheck;
        this.access = access;
        this.jobs = jobs;
        this.json = json;
        this.validator = validator;
    }

    @PostMapping(value = "/generate", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.ACCEPTED)
    StudioJobService.Job generate(@Valid @RequestBody GenerateRequest request) {
        return start(access.require(CenterRole.TEACHER), request, null);
    }

    /**
     * Có file (PDF, DOCX, PPTX, XLSX, TXT, MD, CSV, HTML): phần {@code request} là JSON như trên, phần {@code file} là file. Cả hai phần chỉ được đọc SAU {@code access.require} ({@code resolve-lazily}:
     * khai {@code @RequestPart} thì Spring ghi tới 21MB ra đĩa tạm trước các cổng quyền, AGENTS.md mục multipart), và file được kiểm dung lượng trước khi {@code getBytes()}.
     */
    @PostMapping(value = "/generate", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.ACCEPTED)
    StudioJobService.Job generateWithPdf(HttpServletRequest http) {
        CenterAccess.Context center = access.require(CenterRole.TEACHER);
        MultipartFile part = UploadedFile.require(http, "request");
        MultipartFile file = UploadedFile.require(http, "file");
        if (file.getSize() > StudioSources.MAX_FILE_BYTES) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "FILE_INVALID", "File phải có dung lượng từ 1 byte tới 30MB.");
        }
        GenerateRequest request;
        try {
            request = json.readValue(part.getBytes(), GenerateRequest.class);
        } catch (IOException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Phần request không phải JSON hợp lệ.");
        }
        if (request == null || !validator.validate(request).isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Phần request không hợp lệ.");
        }
        try {
            return start(center, request, new StudioJobService.SourceFile(file.getBytes(), file.getOriginalFilename(), file.getContentType()));
        } catch (IOException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "FILE_INVALID", "Không đọc được file.");
        }
    }

    record SpeechCheckRequest(@jakarta.validation.constraints.NotBlank @Size(max = 1000) String text) {
    }

    /** Câu luyện nói này máy chấm có đọc được không (báo ngay lúc soạn). */
    @PostMapping("/pronunciation/check")
    SpeechCheckService.SpeechCheckView checkSentence(@Valid @RequestBody SpeechCheckRequest request) {
        return speechCheck.check(access.require(CenterRole.TEACHER).centerId(), request.text());
    }

    @GetMapping("/status")
    StudioJobService.Status status() {
        access.require(CenterRole.TEACHER);
        return jobs.status();
    }

    @GetMapping("/jobs")
    List<StudioJobService.Job> list() {
        return jobs.list(access.require(CenterRole.TEACHER).centerId());
    }

    /** Dừng một job AI (mọi loại) khi giáo viên rời trang hay bấm Dừng; xem {@link StudioJobService#cancel}. */
    @PostMapping("/jobs/{jobId}/cancel")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void cancel(@PathVariable UUID jobId) {
        jobs.cancel(access.require(CenterRole.TEACHER).centerId(), jobId);
    }

    /** Web báo đã lưu bản nháp của job sinh bài vào bài học; xem {@link StudioJobService#markSaved}. */
    @PostMapping("/jobs/{jobId}/saved")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void saved(@PathVariable UUID jobId) {
        jobs.markSaved(access.require(CenterRole.TEACHER).centerId(), jobId);
    }

    /**
     * @param items số thứ tự các bài muốn sinh lại; bỏ trống là mọi bài lỗi; @param types dạng mới theo số thứ tự bài (chỉ các bài đổi dạng, trong {@code retryTypes} của bài)
     * @param topics chủ đề mới theo số thứ tự bài, chỉ nhận chủ đề trong {@code suggestedTopics} của bài; @param dropSource số thứ tự các bài soạn không dùng tài liệu
     */
    record RetryRequest(@Size(max = 500) List<@NotNull Integer> items, @Size(max = 500) Map<Integer, @NotNull String> types,
                        @Size(max = 500) Map<Integer, @NotNull String> topics, @Size(max = 500) List<@NotNull Integer> dropSource) {
    }

    /** Sinh lại các bài lỗi của job sinh bài hay tạo khoá đã xong; theo dõi tiếp bằng đúng job đó. Xem {@link StudioJobService#retry}. */
    @PostMapping("/jobs/{jobId}/retry")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void retry(@PathVariable UUID jobId, @Valid @RequestBody RetryRequest request) {
        CenterAccess.Context center = access.require(CenterRole.TEACHER);
        jobs.retry(center.centerId(), center.staffId(), jobId, request.items() == null ? java.util.Set.of() : new java.util.HashSet<>(request.items()), new StudioJobService.RetryChanges(
                request.types() == null ? Map.of() : request.types(), request.topics() == null ? Map.of() : request.topics(),
                request.dropSource() == null ? java.util.Set.of() : new java.util.HashSet<>(request.dropSource())));
    }

    @GetMapping("/jobs/{jobId}")
    StudioJobService.Job get(@PathVariable UUID jobId) {
        return jobs.get(access.require(CenterRole.TEACHER).centerId(), jobId);
    }

    private StudioJobService.Job start(CenterAccess.Context center, GenerateRequest r, StudioJobService.SourceFile file) {
        return jobs.request(center.centerId(), center.staffId(), new StudioJobService.Command(r.courseId(), r.lessonId(), r.types(), r.topic(), r.objective(),
                r.instructions(), r.sourceText(), r.sourceUrl(), file, r.subject(), r.learnerAge(), r.instructionLanguage(), r.contentLanguage(), r.points(), r.section(), r.writingTask(), r.talkTask()));
    }
}
