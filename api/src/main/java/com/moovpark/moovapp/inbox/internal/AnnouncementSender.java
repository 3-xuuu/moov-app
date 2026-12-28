package com.moovpark.moovapp.inbox.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.code.StudentEnrollments;
import com.moovpark.moovapp.notification.InAppNotifications;
import com.moovpark.moovapp.staff.StaffNotices;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Chép thông báo tự soạn vào hộp thư người nhận (V187). Mỗi transaction: khoá một bản ({@code FOR UPDATE SKIP LOCKED}, nên nhiều instance
 * không gửi trùng và không cần khoá advisory), ghi một mẻ tối đa {@link #BATCH} người sau con trỏ, rồi đẩy con trỏ. Chết giữa chừng thì
 * mẻ dở rollback, lượt sau đi tiếp từ con trỏ. Thu hồi khoá cùng dòng nên không mẻ nào ghi được sau khi thu hồi.
 */
@Component
class AnnouncementSender {

    private static final Logger log = LoggerFactory.getLogger(AnnouncementSender.class);

    static final int BATCH = 1_000;
    /** Lỗi liên tiếp chừng này lần (cách nhau 1, 2, 4, 8 phút) thì bỏ. */
    static final int MAX_ATTEMPTS = 5;
    private static final long TIME_BUDGET_MS = 8_000;

    private final AnnouncementStore store;
    private final AnnouncementService announcements;
    private final CenterLookup centers;
    private final StudentEnrollments enrollments;
    private final InAppNotifications studentInbox;
    private final StaffNotices notices;
    private final TransactionTemplate tx;
    private final boolean enabled;

    AnnouncementSender(AnnouncementStore store, AnnouncementService announcements, CenterLookup centers, StudentEnrollments enrollments,
                       InAppNotifications studentInbox, StaffNotices notices, TransactionTemplate tx,
                       @Value("${moovapp.announcement.sender-enabled:true}") boolean enabled) {
        this.store = store;
        this.announcements = announcements;
        this.centers = centers;
        this.enrollments = enrollments;
        this.studentInbox = studentInbox;
        this.notices = notices;
        this.tx = tx;
        this.enabled = enabled;
    }

    @Scheduled(fixedDelayString = "PT10S", initialDelayString = "PT30S")
    void scheduled() {
        if (!enabled) {
            return;
        }
        try {
            runOnce();
        } catch (RuntimeException e) {
            log.warn("Gửi thông báo tự soạn lỗi", e);
        }
    }

    /** Chạy các mẻ tới khi hết việc hay hết thời gian của lượt. */
    void runOnce() {
        long deadline = System.nanoTime() + TIME_BUDGET_MS * 1_000_000;
        boolean more = true;
        while (more && System.nanoTime() < deadline) {
            more = sendBatch();
        }
    }

    /** Một mẻ của một bản. @return false khi không còn bản nào tới lượt */
    boolean sendBatch() {
        AtomicReference<UUID> current = new AtomicReference<>();
        try {
            return Boolean.TRUE.equals(tx.execute(status -> {
                UUID id = store.claimDue().orElse(null);
                if (id == null) {
                    return false;
                }
                current.set(id);
                deliver(store.find(id).orElseThrow());
                return true;
            }));
        } catch (RuntimeException e) {
            UUID id = current.get();
            if (id == null) {
                throw e;
            }
            // Mẻ đã rollback. Ghi lần lỗi ở transaction riêng để bản này lùi lại và không chặn các bản khác.
            String after = store.recordFailure(id, MAX_ATTEMPTS).orElse(null);
            log.error("Gửi thông báo {} lỗi{}", id, "FAILED".equals(after) ? ", đã bỏ" : ", sẽ thử lại", e);
            return true;
        }
    }

    private void deliver(AnnouncementStore.Row row) {
        if (row.centerId() == null) {
            deliverToStaff(row);
        } else {
            deliverToStudents(row);
        }
    }

    private void deliverToStudents(AnnouncementStore.Row row) {
        // Trung tâm bị khoá hay đã ngừng sau khi soạn thì không gửi gì tới học sinh nữa.
        if (centers.findById(row.centerId()).filter(CenterLookup.CenterRef::active).isEmpty()) {
            log.info("Bỏ thông báo {}: trung tâm không còn hoạt động", row.id());
            store.giveUp(row.id());
            return;
        }
        // Theo đối tượng, không theo danh sách rỗng: gửi theo khoá mà thiếu khoá phải là lỗi, không phải gửi cả trung tâm.
        UUID courseId = AnnouncementService.COURSE_STUDENTS.equals(row.audience()) ? row.targets().get(0) : null;
        List<UUID> students = enrollments.activeStudents(row.centerId(), courseId, row.cursorId(), BATCH);
        int inserted = studentInbox.pushAll(students.stream().map(id -> new InAppNotifications.Target(id, row.centerId())).toList(),
                InAppNotifications.Kind.ANNOUNCEMENT,
                Map.of("announcementId", row.id().toString(), "title", row.title(), "body", row.body()),
                AnnouncementService.dedupeKey(row.id()));
        store.advance(row.id(), students.size() < BATCH, null, students.isEmpty() ? row.cursorId() : students.get(students.size() - 1), inserted);
    }

    private void deliverToStaff(AnnouncementStore.Row row) {
        StaffNotices.Member after = row.cursorId() == null ? null : new StaffNotices.Member(row.cursorCenterId(), row.cursorId());
        StaffNotices.Batch batch = notices.announce(announcements.recipientCenters(row.audience(), row.targets()), row.ownersOnly(), after, BATCH,
                Map.of("announcementId", row.id().toString(), "title", row.title(), "body", row.body(), "titleEn", row.titleEn(),
                        "bodyEn", row.bodyEn()),
                AnnouncementService.dedupeKey(row.id()));
        StaffNotices.Member last = batch.last() == null ? after : batch.last();
        store.advance(row.id(), batch.done(), last == null ? null : last.centerId(), last == null ? null : last.staffId(), batch.inserted());
    }
}
