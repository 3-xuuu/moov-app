package com.moovpark.moovapp.shop.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.AppUrls;
import com.moovpark.moovapp.shared.crypto.PiiCipher;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.text.FreeTextPolicy;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import com.moovpark.moovapp.staff.StaffMembers;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Đăng ký học / nhận tư vấn từ trang giới thiệu khoá cho phụ huynh ({@code course_inquiries}, V123). Phụ huynh không đăng nhập; trung tâm
 * lấy từ slug trong đường dẫn (trang nằm ở app.moovpark.com, không ở host của trung tâm), chỉ trung tâm ACTIVE.
 *
 * <p>Tên phụ huynh, số điện thoại và tên con mã hoá AES-GCM như dữ liệu học sinh (AGENTS.md, quy tắc 7); chỉ OWNER của trung tâm đọc bản rõ
 * (để gọi lại). Thư báo cho chủ trung tâm KHÔNG chứa dữ liệu nào của phụ huynh hay của con: chỉ tên khoá và link tới trang quản trị, nên
 * payload của outbox không giữ dữ liệu cá nhân. Thư có trần mỗi giờ mỗi trung tâm: kẻ phá đổi IP liên tục vẫn không làm ngập hộp thư.</p>
 */
@Service
class InquiryService {

    static final String TEMPLATE = "course-inquiry";
    private static final String PARENT_CONTEXT = "course_inquiries.parent_name";
    private static final String PHONE_CONTEXT = "course_inquiries.phone";
    private static final String CHILD_CONTEXT = "course_inquiries.child_name";
    private static final Pattern COURSE_KEY = Pattern.compile("[a-z0-9][a-z0-9-]{0,39}");
    /** Số di động Việt Nam sau khi chuẩn hoá: 10 chữ số, đầu 03, 05, 07, 08, 09. */
    private static final Pattern VN_MOBILE = Pattern.compile("0[35789][0-9]{8}");
    private static final Set<String> KINDS = Set.of("REGISTER", "CONSULT");
    private static final Set<String> STATUSES = Set.of("NEW", "CONTACTED", "CLOSED");
    private static final Duration HOUR = Duration.ofHours(1);
    private static final Duration DAY = Duration.ofDays(1);

    private final JdbcClient jdbc;
    private final PiiCipher cipher;
    private final CenterLookup centers;
    private final StaffMembers staff;
    private final EmailOutbox outbox;
    private final RateLimiter limiter;
    private final PlatformSettings settings;
    private final AuditLog audit;
    private final AppUrls urls;

    InquiryService(JdbcClient jdbc, PiiCipher cipher, CenterLookup centers, StaffMembers staff, EmailOutbox outbox, RateLimiter limiter,
                   PlatformSettings settings, AuditLog audit, AppUrls urls) {
        this.jdbc = jdbc;
        this.cipher = cipher;
        this.centers = centers;
        this.staff = staff;
        this.outbox = outbox;
        this.limiter = limiter;
        this.settings = settings;
        this.audit = audit;
        this.urls = urls;
    }

    record NewInquiry(String courseKey, String kind, String parentName, String phone, String childName, int childAge) {
    }

    record ShopInquiryView(UUID id, String courseKey, String kind, String parentName, String phone, String childName, int childAge, String status,
                           OffsetDateTime createdAt, OffsetDateTime updatedAt) {
    }

    /**
     * Kiểm đầu vào TRƯỚC các bộ đếm (lượt bị từ chối vì nhập sai không tốn hạn mức), rồi hạn mức theo IP và theo số điện thoại, rồi một
     * transaction: ghi dòng và xếp thư cho chủ trung tâm (nếu còn trong trần thư mỗi giờ).
     */
    @Transactional
    void create(String centerSlug, NewInquiry input, String clientIp) {
        CenterLookup.CenterRef center = centers.findBySlug(centerSlug).filter(CenterLookup.CenterRef::active)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không tìm thấy trung tâm."));
        String courseKey = input.courseKey() == null ? "" : input.courseKey().trim();
        if (!COURSE_KEY.matcher(courseKey).matches()) {
            throw invalid("COURSE_INVALID", "Khoá học không hợp lệ.");
        }
        if (!KINDS.contains(input.kind())) {
            throw invalid("INQUIRY_KIND_INVALID", "Loại đăng ký không hợp lệ.");
        }
        String parentName = FreeTextPolicy.accept(input.parentName(), 2, 80);
        if (parentName == null) {
            throw invalid("PARENT_NAME_INVALID", "Tên phụ huynh cần từ 2 đến 80 ký tự, không chứa số điện thoại hay đường dẫn.");
        }
        String childName = FreeTextPolicy.accept(input.childName(), 1, 40);
        if (childName == null) {
            throw invalid("CHILD_NAME_INVALID", "Tên của con cần từ 1 đến 40 ký tự, không chứa số điện thoại hay đường dẫn.");
        }
        if (input.childAge() < 3 || input.childAge() > 18) {
            throw invalid("CHILD_AGE_INVALID", "Tuổi của con cần từ 3 đến 18.");
        }
        String phone = normalizePhone(input.phone());
        if (phone == null) {
            throw invalid("PHONE_INVALID", "Số điện thoại di động Việt Nam gồm 10 chữ số, ví dụ 0912345678.");
        }

        limiter.check(RateLimiter.key("shop-inquiry:ip", clientIp), settings.getInt("shop.inquiries_per_hour_per_ip"), HOUR);
        String phoneBi = cipher.blindIndex(PHONE_CONTEXT, phone);
        limiter.check(RateLimiter.key("shop-inquiry:phone", phoneBi), settings.getInt("shop.inquiries_per_day_per_phone"), DAY);

        jdbc.sql("""
                        INSERT INTO course_inquiries (center_id, course_key, kind, parent_name_enc, phone_enc, phone_bi, child_name_enc, child_age)
                        VALUES (:center, :course, :kind, :parent, :phone, :phoneBi, :child, :age)""")
                .param("center", center.id()).param("course", courseKey).param("kind", input.kind())
                .param("parent", cipher.encrypt(PARENT_CONTEXT, parentName)).param("phone", cipher.encrypt(PHONE_CONTEXT, phone)).param("phoneBi", phoneBi)
                .param("child", cipher.encrypt(CHILD_CONTEXT, childName)).param("age", input.childAge())
                .update();

        StaffMembers.OwnerContact owner = staff.ownerContacts(List.of(center.id())).get(center.id());
        if (owner != null && limiter.tryAcquire(RateLimiter.key("shop-inquiry:mail", center.id().toString()),
                settings.getInt("shop.inquiry_emails_per_hour_per_center"), HOUR)) {
            outbox.enqueue(owner.email(), TEMPLATE, owner.locale(), Map.of(
                    "centerName", center.name(),
                    "courseKey", courseKey,
                    "register", "REGISTER".equals(input.kind()),
                    "adminUrl", urls.center(center.slug(), "/admin/shop/inquiries")));
        }
    }

    @Transactional(readOnly = true)
    PageResponse<ShopInquiryView> list(UUID centerId, String status, Paging paging) {
        String filter = status == null || status.isBlank() ? null : status;
        if (filter != null && !STATUSES.contains(filter)) {
            throw invalid("STATUS_INVALID", "Trạng thái không hợp lệ.");
        }
        long total = jdbc.sql("SELECT count(*) FROM course_inquiries WHERE center_id = :center AND (CAST(:status AS varchar) IS NULL OR status = :status)")
                .param("center", centerId).param("status", filter).query(Long.class).single();
        List<ShopInquiryView> items = jdbc.sql("""
                        SELECT id, course_key, kind, parent_name_enc, phone_enc, child_name_enc, child_age, status, created_at, updated_at
                        FROM course_inquiries
                        WHERE center_id = :center AND (CAST(:status AS varchar) IS NULL OR status = :status)
                        ORDER BY created_at DESC, id
                        LIMIT :limit OFFSET :offset""")
                .param("center", centerId).param("status", filter).param("limit", paging.size()).param("offset", paging.offset())
                .query((rs, i) -> new ShopInquiryView(rs.getObject("id", UUID.class), rs.getString("course_key"), rs.getString("kind"),
                        cipher.decrypt(PARENT_CONTEXT, rs.getBytes("parent_name_enc")), cipher.decrypt(PHONE_CONTEXT, rs.getBytes("phone_enc")),
                        cipher.decrypt(CHILD_CONTEXT, rs.getBytes("child_name_enc")), rs.getInt("child_age"), rs.getString("status"),
                        rs.getObject("created_at", OffsetDateTime.class), rs.getObject("updated_at", OffsetDateTime.class)))
                .list();
        return new PageResponse<>(items, paging.page(), paging.size(), total);
    }

    /** Đổi trạng thái (đã gọi, đã xong). Dòng của trung tâm khác là 404 như không có. Nhật ký không ghi dữ liệu của phụ huynh. */
    @Transactional
    void setStatus(UUID centerId, UUID id, String status, UUID staffId) {
        if (!STATUSES.contains(status)) {
            throw invalid("STATUS_INVALID", "Trạng thái không hợp lệ.");
        }
        int updated = jdbc.sql("UPDATE course_inquiries SET status = :status, updated_at = now(), updated_by = :staff WHERE id = :id AND center_id = :center")
                .param("status", status).param("staff", staffId).param("id", id).param("center", centerId).update();
        if (updated == 0) {
            throw new ApiException(HttpStatus.NOT_FOUND, "INQUIRY_NOT_FOUND", "Không tìm thấy đăng ký.");
        }
        audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "shop.inquiry_status", "course_inquiry", id.toString(), Map.of("status", status));
    }

    /**
     * Chuẩn hoá số di động Việt Nam: bỏ dấu cách, chấm, gạch, ngoặc; {@code +84}/{@code 84} thành {@code 0}. Chỉ nhận 10 chữ số đầu 03, 05,
     * 07, 08, 09: trang này dành cho phụ huynh ở Việt Nam, và luật chặt giữ rác ngoài bảng.
     *
     * @return số đã chuẩn hoá, hoặc {@code null} nếu không đạt
     */
    static String normalizePhone(String raw) {
        if (raw == null || raw.length() > 24) {
            return null;
        }
        String digits = raw.replaceAll("[\\s.\\-()]", "");
        if (digits.startsWith("+84")) {
            digits = "0" + digits.substring(3);
        } else if (digits.startsWith("84") && digits.length() == 11) {
            digits = "0" + digits.substring(2);
        }
        return VN_MOBILE.matcher(digits).matches() ? digits : null;
    }

    private static ApiException invalid(String code, String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, code, message);
    }
}
