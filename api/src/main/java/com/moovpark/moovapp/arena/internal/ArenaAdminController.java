package com.moovpark.moovapp.arena.internal;

import com.moovpark.moovapp.shared.security.CurrentStaff;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import jakarta.validation.Valid;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Moov admin quản lý Đấu trường (A10): mùa, chủ đề, bộ câu hỏi. Quyền MOOV_ADMIN do {@code SecurityConfig} quy định (mọi đường dẫn dưới
 * {@code /api/moov-admin/**}), controller không kiểm lại. Đây là chỗ DUY NHẤT trả đáp án đúng ra ngoài (cho người soạn).
 */
@RestController
@RequestMapping("/api/moov-admin/arena")
class ArenaAdminController {

    record SeasonRequest(@NotBlank @Size(max = 60) String name, @NotNull Instant startsAt, @NotNull Instant endsAt) {
    }

    record TopicCreateRequest(@NotBlank @Pattern(regexp = "[a-z0-9-]{1,30}") String key, @NotBlank @Size(max = 60) String name) {
    }

    record TopicUpdateRequest(@Size(min = 1, max = 60) @Pattern(regexp = ".*\\S.*") String name, Boolean enabled, @Min(0) @Max(10_000) Integer sortOrder) {
    }

    /**
     * @param kind CHOICE (mặc định), ORDER, MATCH hay FILL (xem V130); @param options CHOICE 4 lựa chọn, ORDER các mục theo thứ tự đúng, MATCH vế phải đúng hàng với {@code lefts},
     * FILL kho từ (các từ đầu là đáp án theo thứ tự chỗ trống); @param correctIndex chỉ dùng cho CHOICE; @param slots chỉ dùng cho FILL: số chỗ trống ___ trong câu. Luật đầy đủ kiểm ở service.
     */
    record QuestionRequest(@NotBlank @Size(max = ArenaAdminService.PROMPT_MAX * 2) String prompt, @NotEmpty @Size(min = 3, max = 6) List<@NotNull @Size(max = ArenaAdminService.OPTION_MAX * 2) String> options,
                           @Min(0) @Max(3) int correctIndex, @Size(max = 6) String kind, @Size(max = 4) List<@NotNull @Size(max = ArenaAdminService.OPTION_MAX * 2) String> lefts, @Min(1) @Max(3) Integer slots) {
    }

    record QuestionUpdateRequest(@NotBlank @Size(max = ArenaAdminService.PROMPT_MAX * 2) String prompt, @NotEmpty @Size(min = 3, max = 6) List<@NotNull @Size(max = ArenaAdminService.OPTION_MAX * 2) String> options,
                                 @Min(0) @Max(3) int correctIndex, boolean enabled, @Size(max = 6) String kind, @Size(max = 4) List<@NotNull @Size(max = ArenaAdminService.OPTION_MAX * 2) String> lefts, @Min(1) @Max(3) Integer slots) {
    }

    /** Nội dung file CSV dạng chuỗi (trình duyệt đọc file rồi gửi JSON: không dùng multipart). */
    record ImportRequest(@NotNull @Size(max = ArenaAdminService.MAX_CSV_CHARS) String csv) {
    }

    private final ArenaAdminService admin;
    private final CurrentStaff staff;

    ArenaAdminController(ArenaAdminService admin, CurrentStaff staff) {
        this.admin = admin;
        this.staff = staff;
    }

    @GetMapping("/seasons")
    List<ArenaAdminService.SeasonAdmin> seasons() {
        return admin.seasons();
    }

    @PostMapping("/seasons")
    @ResponseStatus(HttpStatus.CREATED)
    ArenaAdminService.SeasonAdmin createSeason(@Valid @RequestBody SeasonRequest body) {
        return admin.createSeason(body.name().trim(), body.startsAt(), body.endsAt(), staff.requireId());
    }

    @PutMapping("/seasons/{id}")
    ArenaAdminService.SeasonAdmin updateSeason(@PathVariable UUID id, @Valid @RequestBody SeasonRequest body) {
        return admin.updateSeason(id, body.name().trim(), body.startsAt(), body.endsAt(), staff.requireId());
    }

    @DeleteMapping("/seasons/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteSeason(@PathVariable UUID id) {
        admin.deleteSeason(id, staff.requireId());
    }

    @GetMapping("/topics")
    List<ArenaAdminService.TopicAdmin> topics() {
        return admin.topics();
    }

    @PostMapping("/topics")
    @ResponseStatus(HttpStatus.CREATED)
    ArenaAdminService.TopicAdmin createTopic(@Valid @RequestBody TopicCreateRequest body) {
        return admin.createTopic(body.key(), body.name().trim(), staff.requireId());
    }

    @PatchMapping("/topics/{id}")
    ArenaAdminService.TopicAdmin updateTopic(@PathVariable UUID id, @Valid @RequestBody TopicUpdateRequest body) {
        return admin.updateTopic(id, body.name() == null ? null : body.name().trim(), body.enabled(), body.sortOrder(), staff.requireId());
    }

    @GetMapping("/topics/{id}/questions")
    PageResponse<ArenaAdminService.QuestionAdmin> questions(@PathVariable UUID id, @RequestParam(required = false) String q, @RequestParam(required = false) Integer page,
                                                            @RequestParam(required = false) Integer size) {
        Paging paging = Paging.of(page, size);
        return admin.questions(id, q, paging.page(), paging.size());
    }

    @PostMapping("/topics/{id}/questions")
    @ResponseStatus(HttpStatus.CREATED)
    ArenaAdminService.QuestionAdmin createQuestion(@PathVariable UUID id, @Valid @RequestBody QuestionRequest body) {
        return admin.createQuestion(id, body.kind(), body.prompt(), body.options(), body.correctIndex(), body.lefts(), body.slots(), staff.requireId());
    }

    @PostMapping("/topics/{id}/questions/import")
    ArenaAdminService.QuestionImportResult importQuestions(@PathVariable UUID id, @Valid @RequestBody ImportRequest body) {
        return admin.importQuestions(id, body.csv(), staff.requireId());
    }

    @PutMapping("/questions/{id}")
    ArenaAdminService.QuestionAdmin updateQuestion(@PathVariable UUID id, @Valid @RequestBody QuestionUpdateRequest body) {
        return admin.updateQuestion(id, body.kind(), body.prompt(), body.options(), body.correctIndex(), body.lefts(), body.slots(), body.enabled(), staff.requireId());
    }

    @DeleteMapping("/questions/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteQuestion(@PathVariable UUID id) {
        admin.deleteQuestion(id, staff.requireId());
    }
}
