package com.moovpark.moovapp.inbox.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.notification.StaffInbox;
import com.moovpark.moovapp.shared.security.CurrentStaff;
import com.moovpark.moovapp.shared.web.Paging;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Hộp thư của khu Moov admin. Quyền {@code ROLE_MOOV_ADMIN} do SecurityConfig chặn cho cả {@code /api/moov-admin/**}. Tách khỏi hộp thư
 * trung tâm: Moov admin cũng là chủ trung tâm MOOV nên có hai hộp thư riêng.
 */
@RestController
@RequestMapping("/api/moov-admin/notifications")
class MoovInboxController {

    private final CurrentStaff staff;
    private final StaffInbox inbox;
    private final CenterLookup centers;

    MoovInboxController(CurrentStaff staff, StaffInbox inbox, CenterLookup centers) {
        this.staff = staff;
        this.inbox = inbox;
        this.centers = centers;
    }

    @GetMapping
    InboxViews.InboxFeed feed(@RequestParam(defaultValue = "false") boolean unread, @RequestParam(required = false) Integer page,
                         @RequestParam(required = false) Integer size) {
        StaffInbox.Page result = inbox.page(staff.requireId(), null, true, unread, Paging.of(page, size));
        // Tên trung tâm của cả trang lấy một lần: số câu truy vấn không tăng theo số dòng.
        Map<String, String> names = centers.brands(result.items().stream().map(MoovInboxController::centerId).filter(Objects::nonNull).distinct().toList())
                .values().stream().collect(Collectors.toMap(brand -> brand.id().toString(), CenterLookup.Brand::name));
        return new InboxViews.InboxFeed(result.items().stream()
                .map(item -> InboxViews.InboxItem.of(item, names.get(item.params().path("centerId").asText()))).toList(),
                result.page(), result.size(), result.total(), result.unread());
    }

    private static UUID centerId(StaffInbox.Item item) {
        return item.params().hasNonNull("centerId") ? UUID.fromString(item.params().get("centerId").asText()) : null;
    }

    @GetMapping("/unread-count")
    InboxViews.UnreadCount unreadCount() {
        return new InboxViews.UnreadCount(inbox.unread(staff.requireId(), null, true));
    }

    @PostMapping("/read")
    InboxViews.ReadResult read(@Valid @RequestBody(required = false) InboxViews.ReadRequest request) {
        UUID staffId = staff.requireId();
        int marked = inbox.markRead(staffId, null, true, request == null ? null : request.ids());
        return new InboxViews.ReadResult(marked, inbox.unread(staffId, null, true));
    }
}
