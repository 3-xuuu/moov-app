package com.moovpark.moovapp.inbox.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import com.moovpark.moovapp.staff.CenterRole;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Trung tâm của host gửi thông báo cho học sinh của mình (TEACHER trở lên; giáo viên chỉ gửi theo khoá và chỉ thu hồi bản của mình).
 * Trung tâm MOOV không có học sinh nên không có các đường này.
 */
@RestController
@RequestMapping("/api/admin/announcements")
class CenterAnnouncementController {

    private final CenterAccess access;
    private final AnnouncementService announcements;

    CenterAnnouncementController(CenterAccess access, AnnouncementService announcements) {
        this.access = access;
        this.announcements = announcements;
    }

    @GetMapping
    PageResponse<AnnouncementViews.CenterAnnouncementView> list(@RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        return announcements.list(center(), Paging.of(page, size));
    }

    /** 201 cho bản mới, 200 khi gửi lặp cùng {@code requestId}. */
    @PostMapping
    ResponseEntity<AnnouncementViews.CenterAnnouncementView> send(@Valid @RequestBody AnnouncementViews.CenterAnnouncementRequest request) {
        AnnouncementService.Sent<AnnouncementViews.CenterAnnouncementView> sent = announcements.send(center(), request);
        return ResponseEntity.status(sent.created() ? HttpStatus.CREATED : HttpStatus.OK).body(sent.view());
    }

    @PostMapping("/audience-count")
    AnnouncementViews.StudentAudienceCount audienceCount(@Valid @RequestBody AnnouncementViews.CenterAudienceRequest request) {
        return announcements.audience(center(), request);
    }

    @PostMapping("/{id}/withdraw")
    AnnouncementViews.CenterAnnouncementView withdraw(@PathVariable UUID id) {
        return announcements.withdraw(center(), id);
    }

    private CenterAccess.Context center() {
        CenterAccess.Context center = access.require(CenterRole.TEACHER);
        if ("MOOV".equals(center.kind())) {
            throw new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Trung tâm này không có học sinh.");
        }
        return center;
    }
}
