package com.moovpark.moovapp.learning.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.tenant.CurrentTenant;
import com.moovpark.moovapp.student.CurrentStudent;
import com.moovpark.moovapp.student.StudentDevices;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Làm bài thi của học sinh (plan mục 4.9, tuần 5). Mọi endpoint mở đầu bằng {@code StudentDevices.requireActive}: thi là đang
 * học nên giành chỗ "máy đang học", như làm bài thường. Học sinh và trung tâm lấy từ token và host; lần thi tra theo cả
 * ba (id lần thi, học sinh, trung tâm), nên id của học sinh khác hay trung tâm khác là 404 như không tồn tại.
 */
@RestController
@RequestMapping("/api/student")
class ExamController {

    private final StudentDevices devices;
    private final CurrentTenant tenant;
    private final CenterLookup centers;
    private final ExamService exams;
    private final StudyGate gate;
    private final CurrentStudent currentStudent;

    ExamController(StudentDevices devices, CurrentTenant tenant, CenterLookup centers, ExamService exams, StudyGate gate, CurrentStudent currentStudent) {
        this.currentStudent = currentStudent;
        this.devices = devices;
        this.tenant = tenant;
        this.centers = centers;
        this.exams = exams;
        this.gate = gate;
    }

    record AnswerRequest(@NotNull JsonNode answer) {
    }

    /** @param playId mã lượt do web đặt; @param started true lúc bắt đầu nghe, bỏ trống lúc nghe hết */
    record ListeningPlayRequest(@NotNull UUID playId, Boolean started) {
    }

    @PostMapping("/exams/{attemptId}/plays/{activityId}")
    ExamService.ListeningPlayCount play(HttpServletRequest request, @PathVariable UUID attemptId, @PathVariable UUID activityId, @Valid @RequestBody ListeningPlayRequest body) {
        UUID studentId = devices.requireActive(request);
        return exams.play(studentId, centerId(), attemptId, activityId, body.playId(), Boolean.TRUE.equals(body.started()));
    }

    /** Bắt đầu thi, hoặc mở lại lần đang làm (cùng giờ hết hạn, các câu đã lưu còn nguyên). */
    @PostMapping("/courses/{courseId}/lessons/{lessonId}/exam/start")
    ExamService.ExamState start(HttpServletRequest request, @PathVariable UUID courseId, @PathVariable UUID lessonId) {
        // Giới hạn của phụ huynh (B16) xét TRƯỚC requireActive (xem LearningController.lesson): chặn BẮT ĐẦU (hay mở lại) thi; lưu nháp và nộp bài vẫn được.
        gate.require(currentStudent.requireId(), centerId());
        UUID studentId = devices.requireActive(request);
        return exams.start(studentId, centerId(), courseId, lessonId);
    }

    @GetMapping("/exams/{attemptId}")
    ExamService.ExamState get(HttpServletRequest request, @PathVariable UUID attemptId) {
        UUID studentId = devices.requireActive(request);
        return exams.get(studentId, centerId(), attemptId);
    }

    /** Lưu nháp một câu (gọi lại để sửa). Không chấm, không trả đáp án. */
    @PutMapping("/exams/{attemptId}/answers/{activityId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void saveAnswer(HttpServletRequest request, @PathVariable UUID attemptId, @PathVariable UUID activityId, @Valid @RequestBody AnswerRequest body) {
        UUID studentId = devices.requireActive(request);
        exams.saveAnswer(studentId, centerId(), attemptId, activityId, body.answer());
    }

    /** Xoá câu trả lời nháp (học sinh bỏ hết lựa chọn): câu đó thành bỏ trống lúc nộp. */
    @DeleteMapping("/exams/{attemptId}/answers/{activityId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void clearAnswer(HttpServletRequest request, @PathVariable UUID attemptId, @PathVariable UUID activityId) {
        UUID studentId = devices.requireActive(request);
        exams.clearAnswer(studentId, centerId(), attemptId, activityId);
    }

    /** Đề chia phần: sang phần kế ngay (phần hiện tại khoá). Phần hết giờ tự khoá, không cần gọi. */
    @PostMapping("/exams/{attemptId}/sections/next")
    ExamService.ExamState nextSection(HttpServletRequest request, @PathVariable UUID attemptId) {
        UUID studentId = devices.requireActive(request);
        return exams.nextSection(studentId, centerId(), attemptId);
    }

    /**
     * Danh sách đề của học sinh ở trung tâm này (U16): đề của các khoá còn hạn, kèm lần thi gần nhất. Chỉ cần đăng nhập (mở danh sách chưa phải là đang học, như trang chủ), nên
     * không qua cổng "máy đang học".
     */
    @GetMapping("/exams")
    java.util.List<ExamService.ExamListItem> list() {
        return exams.list(currentStudent.requireId(), centerId());
    }

    /** Nộp cả đề và nhận kết quả (điểm theo phần, đáp án đúng). */
    @PostMapping("/exams/{attemptId}/submit")
    ExamService.ExamState submit(HttpServletRequest request, @PathVariable UUID attemptId) {
        UUID studentId = devices.requireActive(request);
        return exams.submit(studentId, centerId(), attemptId);
    }

    private UUID centerId() {
        return centers.findBySlug(tenant.requireCenterSlug())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm."))
                .id();
    }
}
