package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.tenant.CurrentTenant;
import com.moovpark.moovapp.shared.web.Paging;
import com.moovpark.moovapp.student.CurrentStudent;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Sổ tay từ vựng (plan GĐ2 B14). Như {@link QuestsController}: chỉ cần đăng nhập, KHÔNG qua cổng "máy đang học" (xem và ôn sổ chưa phải là
 * đang học một bài). Học sinh từ token, trung tâm từ host; không có id học sinh hay trung tâm nào trong URL hay body.
 */
@RestController
@RequestMapping("/api/student/vocab")
class VocabController {

    record ReviewRequest(@NotNull UUID courseId, @NotBlank @Size(max = 300) String termKey, @NotNull Vocab.Result result) {
    }

    record AddRequest(@NotBlank @Size(max = Vocab.OWN_TERM_MAX) String term, @NotBlank @Size(max = Vocab.OWN_TEXT_MAX) String meaning, @Size(max = Vocab.OWN_TEXT_MAX) String example) {
    }

    private final CurrentStudent student;
    private final CurrentTenant tenant;
    private final CenterLookup centers;
    private final Vocab vocab;

    VocabController(CurrentStudent student, CurrentTenant tenant, CenterLookup centers, Vocab vocab) {
        this.student = student;
        this.tenant = tenant;
        this.centers = centers;
        this.vocab = vocab;
    }

    /** Tóm tắt theo khoá và một trang từ. {@code filter}: ALL (mặc định), WRONG (hay sai), MASTERED (đã thuộc). */
    @GetMapping
    Vocab.VocabBook book(@RequestParam(required = false) UUID courseId, @RequestParam(required = false) Vocab.Filter filter,
                         @RequestParam(required = false) String q, @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        return vocab.book(student.requireId(), centerId(), courseId, filter == null ? Vocab.Filter.ALL : filter, q, Paging.of(page, size));
    }

    /** Em ôn một từ: {@code REMEMBERED} (đã nhớ) hoặc {@code AGAIN} (ôn lại). */
    @PostMapping("/review")
    Vocab.VocabReview review(@Valid @RequestBody ReviewRequest request) {
        return vocab.review(student.requireId(), centerId(), request.courseId(), request.termKey(), request.result());
    }

    /** Em tự thêm (hay sửa) một từ vào sổ. */
    @PostMapping("/own")
    Vocab.VocabItem addOwn(@Valid @RequestBody AddRequest request) {
        return vocab.addOwn(student.requireId(), centerId(), request.term(), request.meaning(), request.example());
    }

    /** Em xoá một từ mình tự thêm. {@code termKey} ở query: khoá có thể chứa dấu cách và chữ có dấu. */
    @DeleteMapping("/own")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteOwn(@RequestParam String termKey) {
        vocab.deleteOwn(student.requireId(), centerId(), termKey);
    }

    private UUID centerId() {
        return centers.findBySlug(tenant.requireCenterSlug())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm."))
                .id();
    }
}
