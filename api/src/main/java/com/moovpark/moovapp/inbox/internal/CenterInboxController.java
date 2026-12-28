package com.moovpark.moovapp.inbox.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.notification.StaffInbox;
import com.moovpark.moovapp.shared.web.Paging;
import com.moovpark.moovapp.staff.CenterRole;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Hộp thư của người đang đăng nhập ở trung tâm của host (TEACHER trở lên). Người và trung tâm từ {@link CenterAccess}; dòng chỉ dành cho
 * chủ trung tâm bị ẩn với giáo viên.
 */
@RestController
@RequestMapping("/api/admin/notifications")
class CenterInboxController {

    private final CenterAccess access;
    private final StaffInbox inbox;

    CenterInboxController(CenterAccess access, StaffInbox inbox) {
        this.access = access;
        this.inbox = inbox;
    }

    @GetMapping
    InboxViews.InboxFeed feed(@RequestParam(defaultValue = "false") boolean unread, @RequestParam(required = false) Integer page,
                         @RequestParam(required = false) Integer size) {
        CenterAccess.Context center = access.require(CenterRole.TEACHER);
        StaffInbox.Page result = inbox.page(center.staffId(), center.centerId(), center.role() == CenterRole.OWNER, unread, Paging.of(page, size));
        return new InboxViews.InboxFeed(result.items().stream().map(item -> InboxViews.InboxItem.of(item, null)).toList(), result.page(), result.size(),
                result.total(), result.unread());
    }

    @GetMapping("/unread-count")
    InboxViews.UnreadCount unreadCount() {
        CenterAccess.Context center = access.require(CenterRole.TEACHER);
        return new InboxViews.UnreadCount(inbox.unread(center.staffId(), center.centerId(), center.role() == CenterRole.OWNER));
    }

    @PostMapping("/read")
    InboxViews.ReadResult read(@Valid @RequestBody(required = false) InboxViews.ReadRequest request) {
        CenterAccess.Context center = access.require(CenterRole.TEACHER);
        boolean owner = center.role() == CenterRole.OWNER;
        int marked = inbox.markRead(center.staffId(), center.centerId(), owner, request == null ? null : request.ids());
        return new InboxViews.ReadResult(marked, inbox.unread(center.staffId(), center.centerId(), owner));
    }
}
