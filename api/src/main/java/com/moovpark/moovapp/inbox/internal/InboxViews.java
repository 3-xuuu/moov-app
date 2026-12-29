package com.moovpark.moovapp.inbox.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.moovpark.moovapp.notification.StaffInbox;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;

/** DTO chung của hai khu hộp thư. */
final class InboxViews {

    /** @param centerName chỉ ở khu Moov admin, cho dòng có {@code params.centerId}: tên lấy lúc đọc, không lưu trong thông báo */
    record InboxItem(long id, String kind, JsonNode params, int count, Instant createdAt, Instant updatedAt, boolean read, String centerName) {

        static InboxItem of(StaffInbox.Item item, String centerName) {
            return new InboxItem(item.id(), item.kind(), item.params(), item.count(), item.createdAt(), item.updatedAt(), item.read(), centerName);
        }
    }

    record InboxFeed(List<InboxItem> items, int page, int size, long total, long unread) {
    }

    /** @param ids vắng (không có trường, hay không có body) là đọc hết hộp thư; danh sách rỗng là không đọc gì; tối đa 100 id mỗi lần */
    record ReadRequest(@Size(max = 100) List<Long> ids) {
    }

    record ReadResult(int marked, long unread) {
    }

    record UnreadCount(long unread) {
    }

    private InboxViews() {
    }
}
