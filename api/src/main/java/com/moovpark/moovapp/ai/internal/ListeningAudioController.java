package com.moovpark.moovapp.ai.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.content.ListeningScripts;
import com.moovpark.moovapp.staff.CenterRole;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Âm thanh AI cho bài nghe ở Studio. Trung tâm lấy từ host. Giáo viên tạo được khi ký tự dư đủ trả; phải trả code thì chỉ OWNER. */
@RestController
@RequestMapping("/api/admin/ai/listening-audio")
class ListeningAudioController {

    record ListeningLineRequest(@NotNull @Pattern(regexp = "female|male") String voice, @NotBlank @Size(max = ListeningScripts.MAX_CHARS) String text) {
    }

    record ListeningAudioRequest(@NotNull UUID requestId, @NotNull @Pattern(regexp = "[a-z]{2,3}") String language,
                                 @NotEmpty @Size(max = ListeningScripts.MAX_LINES) List<@NotNull @Valid ListeningLineRequest> lines, @NotNull @PositiveOrZero Integer acceptedCredits) {
    }

    private final CenterAccess access;
    private final ListeningAudioService audio;

    ListeningAudioController(CenterAccess access, ListeningAudioService audio) {
        this.access = access;
        this.audio = audio;
    }

    @GetMapping("/quote")
    ListeningAudioService.ListeningAudioQuote quote(@RequestParam int chars) {
        CenterAccess.Context center = access.require(CenterRole.TEACHER);
        return audio.quote(center.centerId(), chars, center.role() == CenterRole.OWNER);
    }

    @PostMapping
    ListeningAudioService.ListeningAudioResult create(@Valid @RequestBody ListeningAudioRequest request) {
        CenterAccess.Context center = access.require(CenterRole.TEACHER);
        return audio.create(center.centerId(), center.staffId(), center.role() == CenterRole.OWNER, request.requestId(), request.language(),
                request.lines().stream().map(line -> new ListeningScripts.Line(line.voice(), line.text())).toList(), request.acceptedCredits());
    }
}
