package com.moovpark.moovapp.inbox.internal;

import com.moovpark.moovapp.shared.security.CurrentStaff;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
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

/** Moov admin gửi thông báo cho nhân sự các trung tâm. Quyền vào khu do {@code SecurityConfig} giữ. */
@RestController
@RequestMapping("/api/moov-admin/announcements")
class MoovAnnouncementController {

    private final CurrentStaff staff;
    private final AnnouncementService announcements;

    MoovAnnouncementController(CurrentStaff staff, AnnouncementService announcements) {
        this.staff = staff;
        this.announcements = announcements;
    }

    @GetMapping
    PageResponse<AnnouncementViews.MoovAnnouncementView> list(@RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        return announcements.moovList(Paging.of(page, size));
    }

    /** 201 cho bản mới, 200 khi gửi lặp cùng {@code requestId}. */
    @PostMapping
    ResponseEntity<AnnouncementViews.MoovAnnouncementView> send(@Valid @RequestBody AnnouncementViews.MoovAnnouncementRequest request) {
        AnnouncementService.Sent<AnnouncementViews.MoovAnnouncementView> sent = announcements.sendFromMoov(staff.requireId(), request);
        return ResponseEntity.status(sent.created() ? HttpStatus.CREATED : HttpStatus.OK).body(sent.view());
    }

    @PostMapping("/audience-count")
    AnnouncementViews.MoovAudienceCount audienceCount(@Valid @RequestBody AnnouncementViews.MoovAudienceRequest request) {
        return announcements.moovAudience(request);
    }

    @PostMapping("/{id}/withdraw")
    AnnouncementViews.MoovAnnouncementView withdraw(@PathVariable UUID id) {
        return announcements.withdrawFromMoov(staff.requireId(), id);
    }
}
