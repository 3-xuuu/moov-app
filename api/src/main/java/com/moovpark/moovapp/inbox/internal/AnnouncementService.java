package com.moovpark.moovapp.inbox.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.center.CenterStatusGuard;
import com.moovpark.moovapp.code.StudentEnrollments;
import com.moovpark.moovapp.content.CourseCatalog;
import com.moovpark.moovapp.notification.InAppNotifications;
import com.moovpark.moovapp.notification.StaffInbox;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import com.moovpark.moovapp.staff.CenterRole;
import com.moovpark.moovapp.staff.StaffNotices;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Luật của thông báo tự soạn (plan Nhóm 17 lát N3). Gửi chỉ ghi một dòng PENDING; {@link AnnouncementSender} chép vào hộp thư.
 *
 * <p>Hạn mức ngày và {@code requestId} đúng cả khi nhiều request chạy cùng lúc vì mỗi người gửi đi lần lượt: trung tâm khoá dòng
 * {@code centers} ({@link CenterStatusGuard#lockActive}, đồng thời đòi trung tâm ACTIVE), Moov khoá tư vấn; tra {@code requestId}, đếm và
 * ghi đều sau khoá. {@code ux_announcements_request} là lớp chặn cuối.</p>
 */
@Service
class AnnouncementService {

    static final String CENTER_STUDENTS = "CENTER_STUDENTS";
    static final String COURSE_STUDENTS = "COURSE_STUDENTS";
    static final String ALL_CENTERS = "ALL_CENTERS";
    static final String CENTERS = "CENTERS";
    static final int MAX_CENTERS = 200;
    /** Ngày của hạn mức Moov (như Tổng quan Moov admin); trung tâm dùng múi giờ của họ. */
    private static final ZoneId PLATFORM_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    /** @param created false là gửi lặp: trả bản cũ */
    record Sent<T>(T view, boolean created) {
    }

    private final AnnouncementStore store;
    private final CenterStatusGuard centerGuard;
    private final CenterLookup centers;
    private final CourseCatalog courses;
    private final StudentEnrollments enrollments;
    private final StaffNotices notices;
    private final InAppNotifications studentInbox;
    private final StaffInbox staffInbox;
    private final PlatformSettings settings;
    private final AuditLog audit;

    AnnouncementService(AnnouncementStore store, CenterStatusGuard centerGuard, CenterLookup centers, CourseCatalog courses,
                        StudentEnrollments enrollments, StaffNotices notices, InAppNotifications studentInbox, StaffInbox staffInbox,
                        PlatformSettings settings, AuditLog audit) {
        this.store = store;
        this.centerGuard = centerGuard;
        this.centers = centers;
        this.courses = courses;
        this.enrollments = enrollments;
        this.notices = notices;
        this.studentInbox = studentInbox;
        this.staffInbox = staffInbox;
        this.settings = settings;
        this.audit = audit;
    }

    /** Khoá chống trùng ở cả hai hộp thư, cũng là thứ thu hồi xoá theo. */
    static String dedupeKey(UUID announcementId) {
        return "announcement:" + announcementId;
    }

    // ── Trung tâm gửi học sinh ────────────────────────────────────────────────

    @Transactional
    Sent<AnnouncementViews.CenterAnnouncementView> send(CenterAccess.Context center, AnnouncementViews.CenterAnnouncementRequest request) {
        requireAudienceRole(center, request.audience());
        centerGuard.lockActive(center.centerId());
        var existing = store.findByRequest(center.centerId(), request.requestId());
        if (existing.isPresent()) {
            return new Sent<>(views(center, List.of(existing.get())).get(0), false);
        }
        UUID courseId = course(center, request.audience(), request.courseId());
        String title = title(request.title(), false);
        String body = body(request.body(), false);
        requireUnderLimit(center.centerId(), "announcement.center_per_day", center.timezone());
        requireRecipients(enrollments.countActiveStudents(center.centerId(), courseId));
        UUID id = store.insert(new AnnouncementStore.Draft(center.centerId(), request.audience(), courseId == null ? List.of() : List.of(courseId),
                false, title, body, null, null, request.requestId(), center.staffId()));
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("audience", request.audience());
        if (courseId != null) {
            payload.put("courseId", courseId);
        }
        audit.record(AuditLog.ACTOR_STAFF, center.staffId(), center.centerId(), "announcement.send", "announcement", id.toString(), payload);
        return new Sent<>(views(center, List.of(store.find(id).orElseThrow())).get(0), true);
    }

    @Transactional(readOnly = true)
    AnnouncementViews.StudentAudienceCount audience(CenterAccess.Context center, AnnouncementViews.CenterAudienceRequest request) {
        requireAudienceRole(center, request.audience());
        UUID courseId = course(center, request.audience(), request.courseId());
        return new AnnouncementViews.StudentAudienceCount(enrollments.countActiveStudents(center.centerId(), courseId));
    }

    @Transactional(readOnly = true)
    PageResponse<AnnouncementViews.CenterAnnouncementView> list(CenterAccess.Context center, Paging paging) {
        return new PageResponse<>(views(center, store.page(center.centerId(), paging)), paging.page(), paging.size(), store.count(center.centerId()));
    }

    @Transactional
    AnnouncementViews.CenterAnnouncementView withdraw(CenterAccess.Context center, UUID id) {
        AnnouncementStore.Row row = store.lock(id, center.centerId()).orElseThrow(AnnouncementService::notFound);
        if (center.role() != CenterRole.OWNER && !row.createdBy().equals(center.staffId())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Giáo viên chỉ thu hồi được thông báo mình gửi.");
        }
        if (!AnnouncementStore.WITHDRAWN.equals(row.status())) {
            store.withdraw(id);
            int removed = studentInbox.withdrawAnnouncement(id, dedupeKey(id));
            audit.record(AuditLog.ACTOR_STAFF, center.staffId(), center.centerId(), "announcement.withdraw", "announcement", id.toString(),
                    Map.of("removed", removed));
        }
        return views(center, List.of(store.find(id).orElseThrow())).get(0);
    }

    // ── Moov gửi trung tâm ────────────────────────────────────────────────────

    @Transactional
    Sent<AnnouncementViews.MoovAnnouncementView> sendFromMoov(UUID staffId, AnnouncementViews.MoovAnnouncementRequest request) {
        store.lockMoovSender();
        var existing = store.findByRequest(null, request.requestId());
        if (existing.isPresent()) {
            return new Sent<>(moovViews(List.of(existing.get())).get(0), false);
        }
        List<UUID> targets = targets(request.audience(), request.centerIds());
        String title = title(request.title(), true);
        String body = body(request.body(), true);
        String titleEn = title(request.titleEn(), true);
        String bodyEn = body(request.bodyEn(), true);
        requireUnderLimit(null, "announcement.moov_per_day", PLATFORM_ZONE);
        requireRecipients(notices.announcementAudience(recipientCenters(request.audience(), targets), request.ownersOnly()).people());
        UUID id = store.insert(new AnnouncementStore.Draft(null, request.audience(), targets, request.ownersOnly(), title, body, titleEn, bodyEn,
                request.requestId(), staffId));
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("audience", request.audience());
        payload.put("ownersOnly", request.ownersOnly());
        if (!targets.isEmpty()) {
            payload.put("centerIds", targets);
        }
        audit.record(AuditLog.ACTOR_STAFF, staffId, null, "announcement.send", "announcement", id.toString(), payload);
        return new Sent<>(moovViews(List.of(store.find(id).orElseThrow())).get(0), true);
    }

    @Transactional(readOnly = true)
    AnnouncementViews.MoovAudienceCount moovAudience(AnnouncementViews.MoovAudienceRequest request) {
        List<UUID> targets = targets(request.audience(), request.centerIds());
        StaffNotices.Audience audience = notices.announcementAudience(recipientCenters(request.audience(), targets), request.ownersOnly());
        return new AnnouncementViews.MoovAudienceCount(audience.people(), audience.centers());
    }

    @Transactional(readOnly = true)
    PageResponse<AnnouncementViews.MoovAnnouncementView> moovList(Paging paging) {
        return new PageResponse<>(moovViews(store.page(null, paging)), paging.page(), paging.size(), store.count(null));
    }

    @Transactional
    AnnouncementViews.MoovAnnouncementView withdrawFromMoov(UUID staffId, UUID id) {
        AnnouncementStore.Row row = store.lock(id, null).orElseThrow(AnnouncementService::notFound);
        if (!AnnouncementStore.WITHDRAWN.equals(row.status())) {
            store.withdraw(id);
            int removed = staffInbox.withdrawAnnouncement(dedupeKey(id));
            audit.record(AuditLog.ACTOR_STAFF, staffId, null, "announcement.withdraw", "announcement", id.toString(), Map.of("removed", removed));
        }
        return moovViews(List.of(store.find(id).orElseThrow())).get(0);
    }

    /** Các trung tâm nhận của một bản Moov: danh sách đã chọn, hay mọi trung tâm khách hàng tại lúc hỏi. */
    List<UUID> recipientCenters(String audience, List<UUID> targets) {
        return ALL_CENTERS.equals(audience) ? centers.centerIds() : targets;
    }

    // ── Kiểm tra ──────────────────────────────────────────────────────────────

    private static void requireAudienceRole(CenterAccess.Context center, String audience) {
        if (center.role() != CenterRole.OWNER && !COURSE_STUDENTS.equals(audience)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Giáo viên chỉ gửi được theo một khoá.");
        }
    }

    /** @return null khi gửi cả trung tâm. Khoá lạ hay của trung tâm khác là lỗi, không lặng lẽ gửi cho không ai. */
    private UUID course(CenterAccess.Context center, String audience, UUID courseId) {
        if (CENTER_STUDENTS.equals(audience) && courseId == null) {
            return null;
        }
        if (!COURSE_STUDENTS.equals(audience) || courseId == null || courses.findKnown(center.centerId(), courseId).isEmpty()) {
            throw invalidAudience();
        }
        return courseId;
    }

    private List<UUID> targets(String audience, List<UUID> centerIds) {
        if (ALL_CENTERS.equals(audience) && (centerIds == null || centerIds.isEmpty())) {
            return List.of();
        }
        if (!CENTERS.equals(audience) || centerIds == null || centerIds.isEmpty() || centerIds.size() > MAX_CENTERS
                || centerIds.stream().anyMatch(Objects::isNull)) {
            throw invalidAudience();
        }
        List<UUID> distinct = centerIds.stream().distinct().toList();
        // brands chỉ trả trung tâm khách hàng: id lạ và trung tâm MOOV vắng mặt.
        if (centers.brands(distinct).size() != distinct.size()) {
            throw invalidAudience();
        }
        return distinct;
    }

    private static String title(String raw, boolean contactsAllowed) {
        String text = AnnouncementText.clean(raw, AnnouncementText.TITLE_MIN, AnnouncementText.TITLE_MAX, false, contactsAllowed);
        if (text == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "ANNOUNCEMENT_TITLE_INVALID", "Tiêu đề không hợp lệ.");
        }
        return text;
    }

    private static String body(String raw, boolean contactsAllowed) {
        String text = AnnouncementText.clean(raw, AnnouncementText.BODY_MIN, AnnouncementText.BODY_MAX, true, contactsAllowed);
        if (text == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "ANNOUNCEMENT_BODY_INVALID", "Nội dung không hợp lệ.");
        }
        return text;
    }

    /** Đếm mọi bản đã gửi từ 0 giờ hôm nay, kể cả bản đã thu hồi hay lỗi. */
    private void requireUnderLimit(UUID centerId, String setting, ZoneId zone) {
        Instant today = LocalDate.now(zone).atStartOfDay(zone).toInstant();
        if (store.countSince(centerId, today) >= settings.getInt(setting)) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "ANNOUNCEMENT_LIMIT", "Đã hết số thông báo được gửi hôm nay.");
        }
    }

    private static void requireRecipients(long count) {
        if (count == 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "ANNOUNCEMENT_NO_RECIPIENTS", "Không có ai để nhận thông báo này.");
        }
    }

    private static ApiException invalidAudience() {
        return new ApiException(HttpStatus.BAD_REQUEST, "ANNOUNCEMENT_AUDIENCE_INVALID", "Đối tượng nhận không hợp lệ.");
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "ANNOUNCEMENT_NOT_FOUND", "Không tìm thấy thông báo.");
    }

    // ── View ──────────────────────────────────────────────────────────────────

    private List<AnnouncementViews.CenterAnnouncementView> views(CenterAccess.Context center, List<AnnouncementStore.Row> rows) {
        Map<UUID, String> titles = courses.titles(rows.stream().flatMap(r -> r.targets().stream()).distinct().toList());
        return rows.stream().map(row -> {
            UUID courseId = row.targets().isEmpty() ? null : row.targets().get(0);
            boolean mine = row.createdBy().equals(center.staffId());
            boolean canWithdraw = !AnnouncementStore.WITHDRAWN.equals(row.status()) && (mine || center.role() == CenterRole.OWNER);
            return new AnnouncementViews.CenterAnnouncementView(row.id(), row.audience(), courseId, courseId == null ? null : titles.get(courseId),
                    row.title(), row.body(), row.status(), row.recipients(), mine, canWithdraw, row.createdAt(), row.sentAt(), row.withdrawnAt());
        }).toList();
    }

    private List<AnnouncementViews.MoovAnnouncementView> moovViews(List<AnnouncementStore.Row> rows) {
        Map<UUID, CenterLookup.Brand> brands = centers.brands(rows.stream().flatMap(r -> r.targets().stream()).distinct().toList());
        return rows.stream().map(row -> new AnnouncementViews.MoovAnnouncementView(row.id(), row.audience(),
                row.targets().stream().map(id -> new AnnouncementViews.AnnouncementCenter(id, brands.containsKey(id) ? brands.get(id).name() : null)).toList(),
                row.ownersOnly(), row.title(), row.body(), row.titleEn(), row.bodyEn(), row.status(), row.recipients(), row.createdAt(),
                row.sentAt(), row.withdrawnAt())).toList();
    }
}
