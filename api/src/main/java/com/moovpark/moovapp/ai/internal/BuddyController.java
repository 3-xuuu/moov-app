package com.moovpark.moovapp.ai.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.tenant.CurrentTenant;
import com.moovpark.moovapp.shared.web.ClientIp;
import com.moovpark.moovapp.student.StudentDevices;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

/**
 * "Hỏi Buddy" (Nhóm 11, K12), cùng luật với gợi ý ({@link AiStudentController}): học sinh từ phiên, trung tâm từ host, "máy đang học" ({@link StudentDevices#requireActive}). Ba đường vào của cùng một
 * lượt ({@link BuddyService}): JSON cho dự án đã lưu trong app; multipart {@code file} (.sb3, .aia) và {@code image} (ảnh chụp) cho dự án làm ngoài app. Hai đường multipart KHÔNG khai
 * {@code @RequestParam} (Spring sẽ phân tích và ghi đĩa tạm trước các cổng): {@code requestId} và {@code question} đọc tay từ query string, file chỉ lấy trong {@link BuddyService} sau các cổng.
 */
@RestController
@RequestMapping("/api/student/courses/{courseId}/activities/{activityId}/buddy")
class BuddyController {

    private final StudentDevices devices;
    private final CurrentTenant tenant;
    private final CenterLookup centers;
    private final BuddyService buddy;
    private final ClientIp clientIp;

    BuddyController(StudentDevices devices, CurrentTenant tenant, CenterLookup centers, BuddyService buddy, ClientIp clientIp) {
        this.devices = devices;
        this.tenant = tenant;
        this.centers = centers;
        this.buddy = buddy;
        this.clientIp = clientIp;
    }

    /** Hỏi Buddy về bản dự án ĐÃ LƯU của em ở bài này. */
    @PostMapping
    AiStudentController.AiBuddyView ask(HttpServletRequest request, @PathVariable UUID courseId, @PathVariable UUID activityId, @Valid @RequestBody AiStudentController.AiBuddyBody body) {
        UUID studentId = devices.requireActive(request);
        return buddy.ask(request, BuddyService.Mode.PROJECT, studentId, centerId(), courseId, activityId, body.requestId(), body.question(), body.acceptedCost(), clientIp.of(request));
    }

    /** Hỏi Buddy về dự án làm ngoài app: thân multipart chỉ có phần {@code file} ({@code .sb3} cho Sân khấu Khối, {@code .aia} cho Xưởng App). File chỉ nằm trong bộ nhớ, không lưu. */
    @PostMapping("/upload")
    @Operation(parameters = {
            @Parameter(name = "requestId", in = ParameterIn.QUERY, required = true, description = "Mã do app sinh mỗi lần bấm (uuid)", schema = @Schema(type = "string", format = "uuid")),
            @Parameter(name = "question", in = ParameterIn.QUERY, required = true, description = "Câu hỏi của em", schema = @Schema(type = "string")),
            @Parameter(name = "acceptedCost", in = ParameterIn.QUERY, description = "Số Kim cương em đồng ý dùng khi hết lượt miễn phí", schema = @Schema(type = "integer", format = "int32"))})
    AiStudentController.AiBuddyView upload(HttpServletRequest request, @PathVariable UUID courseId, @PathVariable UUID activityId) {
        return file(request, BuddyService.Mode.FILE, courseId, activityId);
    }

    /** Hỏi Buddy kèm ảnh chụp màn hình (setting {@code ai.buddy_image_enabled}): thân multipart chỉ có phần {@code image} (PNG, JPEG). Ảnh được vẽ lại, không lưu, tính nhiều lượt. */
    @PostMapping("/image")
    @Operation(parameters = {
            @Parameter(name = "requestId", in = ParameterIn.QUERY, required = true, description = "Mã do app sinh mỗi lần bấm (uuid)", schema = @Schema(type = "string", format = "uuid")),
            @Parameter(name = "question", in = ParameterIn.QUERY, required = true, description = "Câu hỏi của em", schema = @Schema(type = "string")),
            @Parameter(name = "acceptedCost", in = ParameterIn.QUERY, description = "Số Kim cương em đồng ý dùng khi hết lượt miễn phí", schema = @Schema(type = "integer", format = "int32"))})
    AiStudentController.AiBuddyView image(HttpServletRequest request, @PathVariable UUID courseId, @PathVariable UUID activityId) {
        return file(request, BuddyService.Mode.IMAGE, courseId, activityId);
    }

    private AiStudentController.AiBuddyView file(HttpServletRequest request, BuddyService.Mode mode, UUID courseId, UUID activityId) {
        UUID studentId = devices.requireActive(request);
        Map<String, String> query = AiStudentController.query(request);
        UUID requestId = AiStudentController.uuid(query, "requestId", true);
        String question = query.get("question");
        if (question == null) {
            throw AiStudentController.badParam("question");
        }
        return buddy.ask(request, mode, studentId, centerId(), courseId, activityId, requestId, question, AiStudentController.acceptedCost(query), clientIp.of(request));
    }

    private UUID centerId() {
        return centers.findBySlug(tenant.requireCenterSlug())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm."))
                .id();
    }
}
