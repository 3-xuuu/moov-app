package com.moovpark.moovapp.ai.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.tenant.CurrentTenant;
import com.moovpark.moovapp.shared.web.ClientIp;
import com.moovpark.moovapp.student.CurrentStudent;
import com.moovpark.moovapp.student.StudentDevices;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Cầu nối AI cho bộ chạy Sân khấu Khối và Xưởng App (K9, xem {@link StageAiService}). Học sinh từ token, trung tâm từ host: không có id nào trong URL hay body. Hai lượt gọi qua
 * {@link StudentDevices#requireActive} như mọi tính năng AI của em (máy đang học); trạng thái chỉ cần đăng nhập. Cửa sổ cha của app học sinh là nơi DUY NHẤT gọi các endpoint này (iframe sandbox
 * không có cookie và không ra được mạng): nó chỉ chuyển {@code postMessage} của bộ chạy tới đây, không tự thêm quyền nào.
 */
@RestController
@RequestMapping("/api/student/stage")
class StageAiController {

    /** @param text chữ cần đọc hay dịch (trần thật là setting {@code stage_ai.max_chars}, kiểm ở service); @param language ngôn ngữ đọc hay ngôn ngữ ĐÍCH của bản dịch (mã hai chữ, {@code en-US} cũng được) */
    record StageAiBody(@NotNull @Size(max = 2_000) String text, @NotNull @Size(max = 16) String language) {
    }

    /** @param text bản dịch; @param language ngôn ngữ đích đã chuẩn hoá */
    record StageTranslationView(String text, String language) {
    }

    private final StageAiService service;
    private final StudentDevices devices;
    private final CurrentStudent currentStudent;
    private final CurrentTenant tenant;
    private final CenterLookup centers;
    private final ClientIp clientIp;

    StageAiController(StageAiService service, StudentDevices devices, CurrentStudent currentStudent, CurrentTenant tenant, CenterLookup centers, ClientIp clientIp) {
        this.service = service;
        this.devices = devices;
        this.currentStudent = currentStudent;
        this.tenant = tenant;
        this.centers = centers;
        this.clientIp = clientIp;
    }

    /** Hai công tắc (đã tính công tắc tổng, cổng và phụ huynh), trần chữ và ngôn ngữ nhận: cửa sổ cha trả lời bộ chạy ngay khi tắt, khỏi gọi vô ích. */
    @GetMapping("/ai-status")
    StageAiService.Status status() {
        return service.status(currentStudent.requireId());
    }

    /** Đọc to một câu. Trả BYTE audio ({@code audio/wav|mpeg|mp4} theo nội dung thật), không lưu ở đâu. */
    @PostMapping("/speech")
    ResponseEntity<byte[]> speech(HttpServletRequest request, @Valid @RequestBody StageAiBody body) {
        StageAiService.Speech speech = service.speech(devices.requireActive(request), centerId(), body.text(), body.language(), clientIp.of(request));
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(speech.contentType())).cacheControl(CacheControl.noStore()).header("X-Content-Type-Options", "nosniff").body(speech.bytes());
    }

    /** Dịch một câu ngắn sang {@code language}. */
    @PostMapping("/translate")
    StageTranslationView translate(HttpServletRequest request, @Valid @RequestBody StageAiBody body) {
        StageAiService.Translation translation = service.translate(devices.requireActive(request), centerId(), body.text(), body.language(), clientIp.of(request));
        return new StageTranslationView(translation.text(), translation.language());
    }

    private java.util.UUID centerId() {
        return centers.findBySlug(tenant.requireCenterSlug())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm."))
                .id();
    }
}
