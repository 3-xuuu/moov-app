package com.moovpark.moovapp.inbox.internal;

import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * DTO của thông báo tự soạn. Đối tượng nhận, tiêu đề, nội dung kiểm ở service (mã lỗi riêng của từng ô), không bằng Bean Validation.
 */
final class AnnouncementViews {

    /** @param audience CENTER_STUDENTS (chỉ OWNER) hay COURSE_STUDENTS; {@code courseId} chỉ đi với COURSE_STUDENTS */
    record CenterAnnouncementRequest(@NotNull UUID requestId, String audience, UUID courseId, String title, String body) {
    }

    record CenterAudienceRequest(String audience, UUID courseId) {
    }

    /**
     * @param status PENDING, SENDING, SENT, WITHDRAWN hay FAILED
     * @param recipients số hộp thư đã nhận thật (tăng dần khi đang gửi)
     * @param mine người đang xem là người soạn
     * @param canWithdraw người đang xem được thu hồi (OWNER, hay giáo viên soạn bản này) và bản chưa thu hồi
     */
    record CenterAnnouncementView(UUID id, String audience, UUID courseId, String courseTitle, String title, String body, String status,
                                  int recipients, boolean mine, boolean canWithdraw, Instant createdAt, Instant sentAt, Instant withdrawnAt) {
    }

    /** @param recipients số học sinh sẽ nhận nếu gửi bây giờ */
    record StudentAudienceCount(long recipients) {
    }

    /**
     * @param audience ALL_CENTERS hay CENTERS; {@code centerIds} chỉ đi với CENTERS (tối đa 200)
     * @param title bản tiếng Việt, cùng {@code body}; {@code titleEn}, {@code bodyEn} là bản cho mọi người khác
     */
    record MoovAnnouncementRequest(@NotNull UUID requestId, String audience, List<UUID> centerIds, @NotNull Boolean ownersOnly, String title,
                                   String body, String titleEn, String bodyEn) {
    }

    record MoovAudienceRequest(String audience, List<UUID> centerIds, @NotNull Boolean ownersOnly) {
    }

    record AnnouncementCenter(UUID id, String name) {
    }

    /** @param centers các trung tâm được chọn khi {@code audience} là CENTERS, rỗng khi gửi tất cả */
    record MoovAnnouncementView(UUID id, String audience, List<AnnouncementCenter> centers, boolean ownersOnly, String title, String body,
                                String titleEn, String bodyEn, String status, int recipients, Instant createdAt, Instant sentAt,
                                Instant withdrawnAt) {
    }

    /** @param recipients số hộp thư sẽ nhận (một người ở hai trung tâm tính hai); {@code centers} số trung tâm có người nhận */
    record MoovAudienceCount(long recipients, long centers) {
    }

    private AnnouncementViews() {
    }
}
