package com.moovpark.moovapp.content.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.content.CourseSubjects;
import com.moovpark.moovapp.staff.CenterRole;
import jakarta.validation.Valid;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Studio: soạn cây khoá và xuất bản (plan mục 4.8, tuần 3). Giáo viên là người soạn bài nên TEACHER làm được mọi việc
 * ở đây, kể cả xuất bản; chủ trung tâm không phải duyệt. Mọi thao tác trả về cả cây mới để giao diện thay thế một lần.
 *
 * <p>Id khoá nằm trong đường dẫn nhưng chỉ để chọn khoá: trung tâm luôn lấy từ host, và service lọc mọi câu SQL theo
 * trung tâm đó, nên id của trung tâm khác trả 404.</p>
 */
@RestController
@RequestMapping("/api/admin/courses/{courseId}")
class CourseTreeController {

    private static final String LESSON_KIND = "STANDARD|EXAM";

    private final CenterAccess access;
    private final CourseTreeService tree;
    private final CoursePublishService publisher;
    private final ActivityService activities;

    CourseTreeController(CenterAccess access, CourseTreeService tree, CoursePublishService publisher, ActivityService activities) {
        this.access = access;
        this.tree = tree;
        this.publisher = publisher;
        this.activities = activities;
    }

    /** Nhãn cấp độ: tối đa 6 nhãn (khớp {@code ck_courses_levels}, V35: DB chỉ kiểm số nhãn), mỗi nhãn tối đa 20 ký tự (chỉ kiểm ở đây). */
    static final int MAX_LEVELS = 6;
    static final int MAX_LEVEL_LENGTH = 20;

    /**
     * @param world            slug một thế giới đang hiện; null = giữ nguyên
     * @param teachingLanguage {@code en} hoặc {@code vi}; null = giữ nguyên
     * @param subject          môn (V82); null = giữ nguyên
     * @param levels           nhãn cấp độ theo thứ tự; null = giữ nguyên, danh sách rỗng = bỏ hết
     * @param customWorldId    thế giới riêng của trung tâm (đã xuất bản, chép từ đúng thế giới mẫu của khoá); null = giữ nguyên
     * @param clearCustomWorld true = gỡ thế giới riêng (khoá về cảnh mẫu); không đi kèm {@code customWorldId}
     * @param ageMin           độ tuổi của khoá (V120, Nhóm 13), cùng {@code ageMax}: cả hai hoặc không; null = giữ nguyên; @param clearAge true = bỏ độ tuổi
     * @param durationWeeks    số tuần gợi ý (1 đến 104); null = giữ nguyên; @param clearDuration true = bỏ thời lượng
     * @param intro            lời mở đầu kể chuyện, 1 đến 4 khung {@code {say, imageMediaId?, mood?}}; null = giữ nguyên, danh sách rỗng = bỏ
     */
    record UpdateCourseRequest(@NotBlank @Size(max = 200) String title, @Size(max = 2000) String description,
                               @Pattern(regexp = "[a-z][a-z0-9-]{1,19}", message = "Thế giới không hợp lệ.") String world,
                               @Pattern(regexp = "en|vi", message = "Ngôn ngữ dạy không hợp lệ.") String teachingLanguage,
                               @Pattern(regexp = CourseSubjects.PATTERN, message = "Môn không hợp lệ.") String subject,
                               @Size(max = MAX_LEVELS, message = "Tối đa 6 cấp độ.")
                               List<@NotBlank(message = "Cấp độ không được để trống.") @Size(max = MAX_LEVEL_LENGTH, message = "Mỗi cấp độ tối đa 20 ký tự.") String> levels,
                               UUID customWorldId, Boolean clearCustomWorld,
                               @Min(3) @Max(18) Integer ageMin, @Min(3) @Max(18) Integer ageMax, Boolean clearAge,
                               @Min(1) @Max(104) Integer durationWeeks, Boolean clearDuration,
                               @Size(max = 4, message = "Lời mở đầu tối đa 4 khung.") List<CourseTreeService.@NotNull @Valid IntroFrame> intro) {

        UpdateCourseRequest {
            title = title == null ? null : title.trim();
            description = description == null || description.isBlank() ? null : description.trim();
            // Cắt khoảng trắng và bỏ nhãn trùng (không phân biệt hoa thường), giữ thứ tự nhập. Phần tử null giữ nguyên để @NotBlank từ chối.
            if (levels != null) {
                java.util.Set<String> seen = new java.util.HashSet<>();
                levels = levels.stream().map(level -> level == null ? null : level.trim())
                        .filter(level -> level == null || seen.add(level.toLowerCase(java.util.Locale.ROOT))).toList();
            }
        }
    }

    record TitleRequest(@NotBlank @Size(max = 200) String title) {

        TitleRequest {
            title = title == null ? null : title.trim();
        }
    }

    /** {@code timeLimitMinutes}: giờ làm bài của đề thi; bỏ trống thì giữ giờ hiện có (hoặc mặc định). Bài học thường không có giờ. */
    record LessonRequest(@NotBlank @Size(max = 200) String title, @NotNull @Pattern(regexp = LESSON_KIND) String kind,
                         @Min(1) @Max(300) Integer timeLimitMinutes) {

        LessonRequest {
            title = title == null ? null : title.trim();
        }
    }

    /** Danh sách id theo thứ tự mới. Trần 1.000 vì setting trần module, bài đều nhỏ hơn. */
    record MoveLessonRequest(@NotNull UUID targetModuleId, @NotEmpty @Size(max = 1000) List<@NotNull UUID> ids) {
    }

    record OrderRequest(@NotEmpty @Size(max = 1000) List<@NotNull UUID> ids) {
    }

    /**
     * {@code hintEnabled}: bật Auto-Hint (B18, gợi ý AI cho em khi làm sai), chỉ cho loại có đáp án máy chấm được và ngoài đề thi. Tạo mới: vắng là tắt; sửa:
     * vắng là GIỮ NGUYÊN (client cũ không biết trường này không được vô tình tắt nó). {@code section}: phần (kỹ năng) của bài tập trong đề thi, chỉ cho bài học EXAM. {@code points} null là điểm mặc định của loại bài. {@code content} có hình dạng riêng của từng loại: {@code ActivityCodec} kiểm tra. */
    record ActivityRequest(@NotNull @Size(max = 16) String type, @NotBlank @Size(max = 200) String title, @Min(0) @Max(1000) Integer points,
                           @Size(max = 60) String section, @NotNull JsonNode content, Boolean hintEnabled) {

        ActivityRequest {
            title = title == null ? null : title.trim();
            section = section == null || section.isBlank() ? null : section.trim();
        }
    }

    @GetMapping
    CourseTreeService.CourseTree get(@PathVariable UUID courseId) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return tree.get(context.centerId(), courseId);
    }

    @PatchMapping
    CourseTreeService.CourseTree update(@PathVariable UUID courseId, @Valid @RequestBody UpdateCourseRequest request) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return tree.updateCourse(context.centerId(), courseId, request.title(), request.description(), request.world(), request.teachingLanguage(), request.subject(), request.levels(), request.customWorldId(), Boolean.TRUE.equals(request.clearCustomWorld()),
                new CourseTreeService.JourneyInfo(request.ageMin(), request.ageMax(), Boolean.TRUE.equals(request.clearAge()), request.durationWeeks(), Boolean.TRUE.equals(request.clearDuration()), request.intro()));
    }

    @PostMapping("/modules")
    @ResponseStatus(HttpStatus.CREATED)
    CourseTreeService.CourseTree addModule(@PathVariable UUID courseId, @Valid @RequestBody TitleRequest request) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return tree.addModule(context.centerId(), courseId, request.title());
    }

    @PutMapping("/modules/order")
    CourseTreeService.CourseTree reorderModules(@PathVariable UUID courseId, @Valid @RequestBody OrderRequest request) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return tree.reorderModules(context.centerId(), courseId, request.ids());
    }

    @PatchMapping("/modules/{moduleId}")
    CourseTreeService.CourseTree renameModule(@PathVariable UUID courseId, @PathVariable UUID moduleId,
                                              @Valid @RequestBody TitleRequest request) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return tree.renameModule(context.centerId(), courseId, moduleId, request.title());
    }

    @DeleteMapping("/modules/{moduleId}")
    CourseTreeService.CourseTree deleteModule(@PathVariable UUID courseId, @PathVariable UUID moduleId) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return tree.deleteModule(context.centerId(), courseId, moduleId, context.staffId());
    }

    @PostMapping("/modules/{moduleId}/lessons")
    @ResponseStatus(HttpStatus.CREATED)
    CourseTreeService.CourseTree addLesson(@PathVariable UUID courseId, @PathVariable UUID moduleId,
                                           @Valid @RequestBody LessonRequest request) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return tree.addLesson(context.centerId(), courseId, moduleId, request.title(), request.kind(), request.timeLimitMinutes());
    }

    @PutMapping("/modules/{moduleId}/lessons/order")
    CourseTreeService.CourseTree reorderLessons(@PathVariable UUID courseId, @PathVariable UUID moduleId,
                                                @Valid @RequestBody OrderRequest request) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return tree.reorderLessons(context.centerId(), courseId, moduleId, request.ids());
    }

    /** Chuyển bài sang module khác; {@code ids} là thứ tự mới của module đích, đã gồm bài này. */
    @PutMapping("/lessons/{lessonId}/move")
    CourseTreeService.CourseTree moveLesson(@PathVariable UUID courseId, @PathVariable UUID lessonId,
                                            @Valid @RequestBody MoveLessonRequest request) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return tree.moveLesson(context.centerId(), courseId, lessonId, request.targetModuleId(), request.ids());
    }

    @PatchMapping("/lessons/{lessonId}")
    CourseTreeService.CourseTree updateLesson(@PathVariable UUID courseId, @PathVariable UUID lessonId,
                                              @Valid @RequestBody LessonRequest request) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return tree.updateLesson(context.centerId(), courseId, lessonId, request.title(), request.kind(), request.timeLimitMinutes());
    }

    @DeleteMapping("/lessons/{lessonId}")
    CourseTreeService.CourseTree deleteLesson(@PathVariable UUID courseId, @PathVariable UUID lessonId) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return tree.deleteLesson(context.centerId(), courseId, lessonId, context.staffId());
    }

    // ── Bài tập (cấp 4) ───────────────────────────────────────────────────────

    /** Bản đầy đủ CÓ ĐÁP ÁN, cho trình soạn. */
    @GetMapping("/activities/{activityId}")
    ActivityService.ActivityView getActivity(@PathVariable UUID courseId, @PathVariable UUID activityId) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return activities.get(context.centerId(), courseId, activityId);
    }

    /** Bài tập đã lưu, dựng đúng như học sinh thấy (không đáp án): khung xem trước của trình soạn bài. */
    @GetMapping("/activities/{activityId}/preview")
    ActivityDelivery.Delivered previewActivity(@PathVariable UUID courseId, @PathVariable UUID activityId) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return activities.preview(context.centerId(), courseId, activityId);
    }

    @PostMapping("/lessons/{lessonId}/activities")
    @ResponseStatus(HttpStatus.CREATED)
    CourseTreeService.CourseTree addActivity(@PathVariable UUID courseId, @PathVariable UUID lessonId, @Valid @RequestBody ActivityRequest request) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return activities.create(context.centerId(), courseId, lessonId, request.type(), request.title(), request.points(), request.section(), request.content(), request.hintEnabled());
    }

    /** Lưu nhiều bài một lần (B19: bản nháp AI giáo viên đã chọn). Cùng luật với tạo từng bài, một transaction: một bài sai thì không bài nào được lưu. */
    record BatchRequest(@NotNull @Size(min = 1, max = 50) List<@Valid ActivityRequest> activities) {
    }

    @PostMapping("/lessons/{lessonId}/activities/batch")
    @ResponseStatus(HttpStatus.CREATED)
    CourseTreeService.CourseTree addActivities(@PathVariable UUID courseId, @PathVariable UUID lessonId, @Valid @RequestBody BatchRequest request) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return activities.createBatch(context.centerId(), courseId, lessonId, request.activities().stream()
                .map(a -> new ActivityService.NewActivity(a.type(), a.title(), a.points(), a.section(), a.content(), a.hintEnabled())).toList());
    }

    /** @param lessonId bỏ trống là cả khoá; có là chỉ bài học đó */
    record HintsRequest(@NotNull Boolean enabled, UUID lessonId) {
    }

    /** Bật hay tắt Auto-Hint cho mọi bài tập có gợi ý của khoá (hay của một bài học): nút "Bật gợi ý cho tất cả" ở Studio. Trả cây mới. */
    @PutMapping("/hints")
    CourseTreeService.CourseTree setHints(@PathVariable UUID courseId, @Valid @RequestBody HintsRequest request) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return activities.setHints(context.centerId(), courseId, request.lessonId(), request.enabled());
    }

    @PutMapping("/lessons/{lessonId}/activities/order")
    CourseTreeService.CourseTree reorderActivities(@PathVariable UUID courseId, @PathVariable UUID lessonId, @Valid @RequestBody OrderRequest request) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return activities.reorder(context.centerId(), courseId, lessonId, request.ids());
    }

    /** Thay toàn bộ nội dung. {@code type} trong body phải đúng loại hiện tại: loại không đổi được. */
    @PutMapping("/activities/{activityId}")
    CourseTreeService.CourseTree updateActivity(@PathVariable UUID courseId, @PathVariable UUID activityId, @Valid @RequestBody ActivityRequest request) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return activities.update(context.centerId(), courseId, activityId, request.type(), request.title(), request.points(), request.section(), request.content(), request.hintEnabled());
    }

    @DeleteMapping("/activities/{activityId}")
    CourseTreeService.CourseTree deleteActivity(@PathVariable UUID courseId, @PathVariable UUID activityId) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return activities.delete(context.centerId(), courseId, activityId, context.staffId());
    }

    @PostMapping("/publish")
    CoursePublishService.PublishResult publish(@PathVariable UUID courseId) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return publisher.publish(context.centerId(), courseId, context.staffId());
    }
}
