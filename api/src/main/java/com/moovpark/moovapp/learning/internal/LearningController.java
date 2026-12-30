package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.shared.text.UiLanguages;
import com.fasterxml.jackson.databind.JsonNode;
import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.tenant.CurrentTenant;
import com.moovpark.moovapp.student.CurrentStudent;
import com.moovpark.moovapp.student.StudentDevices;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * API học bài của học sinh. Endpoint nào cũng bắt đầu bằng {@link StudentDevices#requireActive}: máy phải đã đăng ký và là
 * máy đang học (plan mục 4.6), và đó cũng là chỗ lấy id học sinh từ token. Trung tâm lấy từ host.
 */
@RestController
@RequestMapping("/api/student")
class LearningController {

    private final StudentDevices devices;
    private final CurrentTenant tenant;
    private final CenterLookup centers;
    private final LearningService learning;
    private final StudyGate gate;
    private final CurrentStudent currentStudent;
    private final PracticeService practice;

    LearningController(StudentDevices devices, CurrentTenant tenant, CenterLookup centers, LearningService learning, StudyGate gate, CurrentStudent currentStudent, PracticeService practice) {
        this.practice = practice;
        this.currentStudent = currentStudent;
        this.devices = devices;
        this.tenant = tenant;
        this.centers = centers;
        this.learning = learning;
        this.gate = gate;
    }

    /**
     * @param clientAttemptId uuid do app sinh cho mỗi lần nộp; gửi lại cùng id thì trả kết quả cũ, không tính thêm lần nào
     * @param language tuỳ chọn: ngôn ngữ chữ của bài em đang làm (`LessonView.language`), để chấm đúng bản đã phát
     * @param activeMs tuỳ chọn: mili giây app đo lúc em đang mở bài tập (dừng khi rời tab); server chặn trong khoảng cho phép
     */
    record AttemptRequest(@NotNull UUID clientAttemptId, @NotNull JsonNode answer, Integer activeMs, @Pattern(regexp = UiLanguages.PATTERN) String language) {
    }

    /** @param language ngôn ngữ chữ em chọn cho khoá; khoá phải có ngôn ngữ đó (400 {@code LANGUAGE_NOT_AVAILABLE}) */
    record LanguageRequest(@NotNull @Pattern(regexp = UiLanguages.PATTERN, message = "Ngôn ngữ không được hỗ trợ.") String language) {
    }

    @GetMapping("/courses")
    List<LearningService.CourseSummary> courses(HttpServletRequest request) {
        UUID studentId = devices.requireActive(request);
        return learning.courses(studentId, centerId());
    }

    @GetMapping("/courses/{courseId}")
    LearningService.CourseState course(HttpServletRequest request, @PathVariable UUID courseId) {
        UUID studentId = devices.requireActive(request);
        return learning.course(studentId, centerId(), courseId);
    }

    /** Đọc đề cương của khoá đã kích hoạt mà không giành chỗ thiết bị đang học. */
    @GetMapping("/courses/{courseId}/overview")
    LearningService.CourseState overview(@PathVariable UUID courseId) {
        return learning.course(currentStudent.requireId(), centerId(), courseId, true);
    }

    @GetMapping("/courses/{courseId}/lessons/{lessonId}")
    LearningService.LessonView lesson(HttpServletRequest request, @PathVariable UUID courseId, @PathVariable UUID lessonId) {
        // Giới hạn của phụ huynh (B16) xét TRƯỚC requireActive: requireActive giành chỗ "máy đang học" và đánh dấu máy đã học (tính vào hạn mức tự xoá máy), mà
        // lần mở bị chặn thì chưa học gì. Chặn MỞ bài, không chặn nộp bài (submit) để không mất câu trả lời đang làm.
        gate.require(currentStudent.requireId(), centerId());
        UUID studentId = devices.requireActive(request);
        return learning.lesson(studentId, centerId(), courseId, lessonId);
    }

    /**
     * Xem lại bài đã làm (Nhóm 13): cùng cổng thiết bị và giờ học với GET bài học. Bài chưa nộp không có phản hồi (không lộ đáp án trước khi nộp); đề thi là 404 {@code REVIEW_NOT_AVAILABLE}.
     */
    @GetMapping("/courses/{courseId}/lessons/{lessonId}/review")
    LearningService.ReviewView review(HttpServletRequest request, @PathVariable UUID courseId, @PathVariable UUID lessonId) {
        gate.require(currentStudent.requireId(), centerId());
        UUID studentId = devices.requireActive(request);
        return learning.review(studentId, centerId(), courseId, lessonId);
    }

    /** Nộp một bài tập. Trả kết quả chấm kèm đáp án đúng và lời giải: chỉ lộ SAU khi đã nộp. */
    @PostMapping("/courses/{courseId}/activities/{activityId}/attempts")
    LearningService.AttemptResult submit(HttpServletRequest request, @PathVariable UUID courseId, @PathVariable UUID activityId,
                                         @Valid @RequestBody AttemptRequest body) {
        UUID studentId = devices.requireActive(request);
        return learning.submit(studentId, centerId(), courseId, activityId, body.clientAttemptId(), body.answer(), body.activeMs(), body.language());
    }

    /**
     * Đổi ngôn ngữ học của khoá (V84). Chỉ cần đăng nhập và có quyền học khoá này, KHÔNG qua cổng "máy đang học" (đổi cài đặt, không phải học). Tiến độ giữ nguyên.
     */
    @PutMapping("/courses/{courseId}/language")
    LearningService.CourseSummary language(@PathVariable UUID courseId, @Valid @RequestBody LanguageRequest body) {
        return learning.setLanguage(currentStudent.requireId(), centerId(), courseId, body.language());
    }

    private UUID centerId() {
        return centers.findBySlug(tenant.requireCenterSlug())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm."))
                .id();
    }

    @GetMapping("/practice/mistakes/session")
    java.util.List<PracticeService.ReviewEntry> mistakes(HttpServletRequest request) {
        gate.require(currentStudent.requireId(), centerId());
        return practice.session(devices.requireActive(request), centerId(), false);
    }

    @GetMapping("/practice/daily/session")
    java.util.List<PracticeService.ReviewEntry> daily(HttpServletRequest request) {
        gate.require(currentStudent.requireId(), centerId());
        return practice.session(devices.requireActive(request), centerId(), true);
    }
}
