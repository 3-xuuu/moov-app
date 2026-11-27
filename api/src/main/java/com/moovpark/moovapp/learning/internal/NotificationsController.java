package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.notification.InAppNotifications;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.tenant.CurrentTenant;
import com.moovpark.moovapp.shared.web.Paging;
import com.moovpark.moovapp.student.CurrentStudent;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Thông báo trong app (plan GĐ2 B15, Figma V2-06). Endpoint đọc nằm ở {@code learning} vì module {@code notification} không được phụ thuộc
 * {@code student} (học sinh lấy từ token ở đây). Như {@link QuestsController}: chỉ cần đăng nhập, KHÔNG qua cổng "máy đang học" (mở hộp
 * thư chưa phải là đang học). Học sinh từ token, trung tâm từ host; không có id học sinh hay trung tâm nào trong URL hay body.
 */
@RestController
@RequestMapping("/api/student/notifications")
class NotificationsController {

    /** @param ids vắng (không có trường, hay không có body) là đọc hết hộp thư; danh sách rỗng là không đọc gì; tối đa 100 id mỗi lần */
    record ReadRequest(@Size(max = 100) List<Long> ids) {
    }

    /**
     * @param weekChest rương tuần đang sẵn sàng để nhận (tính lúc đọc, không lưu thành thông báo); null nếu không có
     */
    record NotificationFeed(List<InAppNotifications.NotificationItem> items, int page, int size, long total, long unread, Chests.WeekChest weekChest) {
    }

    record ReadResult(int marked, long unread) {
    }

    record UnreadCount(long unread) {
    }

    private final CurrentStudent student;
    private final CurrentTenant tenant;
    private final CenterLookup centers;
    private final InAppNotifications notifications;
    private final Chests chests;

    NotificationsController(CurrentStudent student, CurrentTenant tenant, CenterLookup centers, InAppNotifications notifications, Chests chests) {
        this.student = student;
        this.tenant = tenant;
        this.centers = centers;
        this.notifications = notifications;
        this.chests = chests;
    }

    /** Hộp thư (mới nhất trước), số chưa đọc và rương tuần sẵn sàng. */
    @GetMapping
    NotificationFeed feed(@RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        UUID studentId = student.requireId();
        CenterLookup.CenterRef center = center();
        InAppNotifications.NotificationPage result = notifications.page(studentId, center.id(), Paging.of(page, size));
        LocalDate today = LocalDate.now(centers.learningSettings(center.id()).orElseThrow(LEARNING_NOT_FOUND).zone());
        Chests.WeekChest week = chests.week(studentId, center.id(), today);
        return new NotificationFeed(result.items(), result.page(), result.size(), result.total(), result.unread(), week.claimable() ? week : null);
    }

    /**
     * Chỉ số chưa đọc, cho chuông ở thanh trên: app hỏi mỗi phút ở mọi tab đang mở nên không đi qua {@link #feed}, nơi mỗi lần gọi còn
     * đếm tổng, đọc múi giờ trung tâm và tính rương tuần (nhiều câu SELECT). Một câu đếm trên chỉ mục chưa đọc.
     */
    @GetMapping("/unread-count")
    UnreadCount unreadCount() {
        return new UnreadCount(notifications.unread(student.requireId(), center().id()));
    }

    /** Đánh dấu đã đọc: các id trong body, hoặc cả hộp thư nếu không gửi {@code ids}. Id của người khác bị bỏ qua. */
    @PostMapping("/read")
    ReadResult read(@Valid @RequestBody(required = false) ReadRequest request) {
        UUID studentId = student.requireId();
        UUID centerId = center().id();
        int marked = notifications.markRead(studentId, centerId, request == null ? null : request.ids());
        return new ReadResult(marked, notifications.unread(studentId, centerId));
    }

    private static final java.util.function.Supplier<ApiException> LEARNING_NOT_FOUND =
            () -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm.");

    private CenterLookup.CenterRef center() {
        return centers.findBySlug(tenant.requireCenterSlug()).orElseThrow(LEARNING_NOT_FOUND);
    }
}
