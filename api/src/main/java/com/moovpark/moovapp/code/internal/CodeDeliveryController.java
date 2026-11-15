package com.moovpark.moovapp.code.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.staff.CenterRole;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Gửi mã kích hoạt cho phụ huynh qua email (B7). Trung tâm lấy từ host ({@link CenterAccess}).
 *
 * <p>TEACHER gửi được: giáo viên vốn đã xem được mã để phát cho phụ huynh, gửi email chỉ là một cách phát (và không tiêu
 * credit). Mặc định này chờ sếp xác nhận (plan mục 4.10).</p>
 */
@RestController
@RequestMapping("/api/admin")
class CodeDeliveryController {

    private final CenterAccess access;
    private final CodeDeliveryService delivery;

    CodeDeliveryController(CenterAccess access, CodeDeliveryService delivery) {
        this.access = access;
        this.delivery = delivery;
    }

    /**
     * Không đặt ràng buộc cho từng dòng: dòng sai (email rỗng, quá dài, sai dạng, số mã không có) chỉ hỏng kết quả của chính nó
     * ({@code INVALID_EMAIL}, {@code NOT_FOUND}), 99 dòng còn lại vẫn đi. Độ dài tối đa của cả body do Caddy và Spring chặn.
     */
    record SendItem(int seq, String email) {
    }

    /** @param items trần số dòng là setting {@code code.send_max_per_request}; 1.000 ở đây chỉ chặn giá trị vô lý */
    record SendBatchRequest(@NotEmpty @Size(max = 1000) List<@Valid SendItem> items) {
    }

    record SendOneRequest(@NotBlank @Size(max = 254) String email) {
    }

    record SendBatchResponse(List<CodeDeliveryService.Result> results) {
    }

    /**
     * Dán danh sách: mỗi dòng gửi mã số {@code seq} của lô tới một địa chỉ. Luôn trả 200 kèm kết quả từng dòng; hạn mức theo
     * trung tâm hết thì các dòng còn lại là {@code RATE_LIMITED}, dòng đã gửi vẫn đi.
     */
    @PostMapping("/code-batches/{batchId}/send")
    SendBatchResponse sendBatch(@PathVariable UUID batchId, @Valid @RequestBody SendBatchRequest request) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        List<CodeDeliveryService.Item> items = request.items().stream().map(i -> new CodeDeliveryService.Item(i.seq(), i.email())).toList();
        return new SendBatchResponse(delivery.sendBatch(context, batchId, items));
    }

    /** Mã chưa gửi lần nào để gán cho danh sách phụ huynh, kèm trần mỗi lần gửi (màn gửi mã, A3). */
    @GetMapping("/code-batches/{batchId}/send-plan")
    CodeDeliveryService.SendPlan sendPlan(@PathVariable UUID batchId) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return delivery.plan(context, batchId);
    }

    /** Gửi (hoặc gửi lại) một mã. Mã đã kích hoạt, đã huỷ hay hết hạn: 409 {@code CODE_NOT_SENDABLE}. */
    @PostMapping("/codes/{codeId}/send")
    CodeDeliveryService.Result sendOne(@PathVariable UUID codeId, @Valid @RequestBody SendOneRequest request) {
        CenterAccess.Context context = access.require(CenterRole.TEACHER);
        return delivery.sendOne(context, codeId, request.email());
    }
}
