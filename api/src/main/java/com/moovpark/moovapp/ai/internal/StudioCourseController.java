package com.moovpark.moovapp.ai.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.content.CourseSubjects;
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
import java.util.UUID;

/**
 * AI tạo cả khoá và dịch khoá cho Studio (B19b), giáo viên của trung tâm (host). Dàn bài, sinh bài tập và dịch là job nền (202, hỏi lại {@code GET /course-jobs/{id}}); {@code apply} dựng khoá nháp.
 * Nguồn của dàn bài là chữ dán, link https hoặc file như sinh bài ({@link StudioController}). Luật nghiệp vụ ở {@link StudioCourseService}.
 */
@RestController
@RequestMapping("/api/admin/ai")
class StudioCourseController {

    /**
     * Quy mô: hoặc đều cho mọi chương ({@code modules}, {@code lessonsPerModule}, {@code activitiesPerLesson}, mỗi cái 1 đến 30), hoặc từng chương ({@code moduleSizes}, một mục mỗi chương
     * theo thứ tự, khi đó ba trường kia bỏ trống). Tổng chịu trần của lượt soạn.
     *
     * @param activityTypes bỏ trống là năm dạng cũ (MCQ, FILL_BLANK, MATCH, ORDER, FLASHCARD); @param contentLanguage auto (mặc định: theo chữ nguồn), en hoặc vi
     */
    record OutlineRequest(@Pattern(regexp = CourseSubjects.PATTERN, message = "Môn không hợp lệ.") String subject, @Size(max = 20) String level, @Min(2) @Max(99) Integer learnerAge, @Pattern(regexp = "en|vi") String instructionLanguage,
                          @Pattern(regexp = "auto|en|vi") String contentLanguage, @Size(max = 300) String topic, @Size(max = 1000) String objective, @Size(max = 2000) String instructions,
                          @Size(max = 100_000) String sourceText, @Size(max = 2000) String sourceUrl, @Min(1) @Max(30) Integer modules, @Min(1) @Max(30) Integer lessonsPerModule,
                          @Min(1) @Max(30) Integer activitiesPerLesson, @Valid @Size(min = 1, max = 30) List<@NotNull ModuleSizeRequest> moduleSizes,
                          @Size(max = 12) List<@NotNull @Size(max = 16) String> activityTypes) {
    }

    /** Quy mô một chương: số bài học, số bài tập mỗi bài học (mỗi cái 1 đến 30). */
    record ModuleSizeRequest(@Min(1) @Max(30) int lessons, @Min(1) @Max(30) int activitiesPerLesson) {
    }

    /** @param outline dàn bài đã sửa: {@code title}, {@code description}, {@code modules[].title}, {@code modules[].lessons[].title|objective|plan[].type|topic} */
    /** @param outline khung đã sửa; bỏ trống là dùng khung gốc của mẫu */
    record FromTemplateRequest(@NotNull UUID templateId, JsonNode outline) {
    }

    record GenerateRequest(@NotNull JsonNode outline) {
    }

    record TranslateRequest(@NotNull UUID courseId, @NotNull @Pattern(regexp = "en|vi") String targetLanguage) {
    }

    private final CenterAccess access;
    private final StudioCourseService courses;
    private final ObjectMapper json;
    private final Validator validator;

    StudioCourseController(CenterAccess access, StudioCourseService courses, ObjectMapper json, Validator validator) {
        this.access = access;
        this.courses = courses;
        this.json = json;
        this.validator = validator;
    }

    @PostMapping(value = "/course/outline", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.ACCEPTED)
    StudioCourseService.CourseJob outline(@Valid @RequestBody OutlineRequest request) {
        return startOutline(access.require(CenterRole.TEACHER), request, null);
    }

    /** Có file: phần {@code request} là JSON như trên, phần {@code file} là file; đọc SAU {@code access.require} như {@link StudioController#generateWithPdf} (AGENTS.md, mục multipart). */
    @PostMapping(value = "/course/outline", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.ACCEPTED)
    StudioCourseService.CourseJob outlineWithFile(HttpServletRequest http) {
        CenterAccess.Context center = access.require(CenterRole.TEACHER);
        MultipartFile part = UploadedFile.require(http, "request");
        MultipartFile file = UploadedFile.require(http, "file");
        if (file.getSize() > StudioSources.MAX_FILE_BYTES) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "FILE_INVALID", "File phải có dung lượng từ 1 byte tới 20MB.");
        }
        OutlineRequest request;
        try {
            request = json.readValue(part.getBytes(), OutlineRequest.class);
        } catch (IOException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Phần request không phải JSON hợp lệ.");
        }
        if (request == null || !validator.validate(request).isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Phần request không hợp lệ.");
        }
        try {
            return startOutline(center, request, new StudioJobService.SourceFile(file.getBytes(), file.getOriginalFilename(), file.getContentType()));
        } catch (IOException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "FILE_INVALID", "Không đọc được file.");
        }
    }

    @PostMapping("/course/{outlineJobId}/generate")
    @ResponseStatus(HttpStatus.ACCEPTED)
    StudioCourseService.CourseJob generate(@PathVariable UUID outlineJobId, @Valid @RequestBody GenerateRequest request) {
        CenterAccess.Context center = access.require(CenterRole.TEACHER);
        return courses.requestContent(center.centerId(), center.staffId(), outlineJobId, request.outline());
    }

    /** "Nhờ AI điền theo mẫu" (C2): tạo job COURSE thẳng từ khung của mẫu; sau đó theo dõi và áp dụng như job tạo khoá. */
    @PostMapping("/course/from-template")
    @ResponseStatus(HttpStatus.ACCEPTED)
    StudioCourseService.CourseJob fromTemplate(@Valid @RequestBody FromTemplateRequest request) {
        CenterAccess.Context center = access.require(CenterRole.TEACHER);
        return courses.requestFromTemplate(center.centerId(), center.staffId(), request.templateId(), request.outline());
    }

    @PostMapping("/translate")
    @ResponseStatus(HttpStatus.ACCEPTED)
    StudioCourseService.CourseJob translate(@Valid @RequestBody TranslateRequest request) {
        CenterAccess.Context center = access.require(CenterRole.TEACHER);
        return courses.requestTranslate(center.centerId(), center.staffId(), request.courseId(), request.targetLanguage());
    }

    @GetMapping("/course-jobs/{jobId}")
    StudioCourseService.CourseJob get(@PathVariable UUID jobId) {
        return courses.get(access.require(CenterRole.TEACHER).centerId(), jobId);
    }

    /** Tạo khoá nháp từ job COURSE hay TRANSLATE đã xong. Gọi lại trả đúng khoá đã tạo. */
    @PostMapping("/course-jobs/{jobId}/apply")
    @ResponseStatus(HttpStatus.CREATED)
    StudioCourseService.Applied apply(@PathVariable UUID jobId) {
        CenterAccess.Context center = access.require(CenterRole.TEACHER);
        return courses.apply(center.centerId(), center.staffId(), jobId);
    }

    private StudioCourseService.CourseJob startOutline(CenterAccess.Context center, OutlineRequest r, StudioJobService.SourceFile file) {
        List<AiGateway.ModuleSize> sizes = r.moduleSizes() == null ? null : r.moduleSizes().stream().map(m -> new AiGateway.ModuleSize(m.lessons(), m.activitiesPerLesson())).toList();
        return courses.requestOutline(center.centerId(), center.staffId(), new StudioCourseService.OutlineCommand(r.subject(), r.level(), r.learnerAge(), r.instructionLanguage(), r.contentLanguage(),
                r.topic(), r.objective(), r.instructions(), r.sourceText(), r.sourceUrl(), file, r.modules(), r.lessonsPerModule(), r.activitiesPerLesson(), sizes, r.activityTypes()));
    }
}
