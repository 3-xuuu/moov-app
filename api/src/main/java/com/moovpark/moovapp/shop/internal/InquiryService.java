package com.moovpark.moovapp.shop.internal;

import com.moovpark.moovapp.notification.StaffInbox;
import com.moovpark.moovapp.staff.StaffNotices;
import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.AppUrls;
import com.moovpark.moovapp.shared.IsoCountries;
import com.moovpark.moovapp.shared.crypto.PiiCipher;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.text.FreeTextPolicy;
import com.moovpark.moovapp.shared.text.UiLanguages;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import com.moovpark.moovapp.staff.StaffMembers;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Types;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Đăng ký học / nhận tư vấn từ trang giới thiệu khoá cho phụ huynh ({@code course_inquiries}, V123). Phụ huynh không đăng nhập; trung tâm
 * lấy từ slug trong đường dẫn (trang nằm ở app.moovpark.com, không ở host của trung tâm), chỉ trung tâm ACTIVE.
 *
 * <p>Phụ huynh ở mọi nước: để lại email, số điện thoại hay cả hai (ít nhất một, V182); tên con, nước, ngôn ngữ trang đều tuỳ chọn.</p>
 *
 * <p>Tên phụ huynh, số điện thoại, email và tên con mã hoá AES-GCM như dữ liệu học sinh (AGENTS.md, quy tắc 7); chỉ OWNER của trung tâm đọc bản rõ
 * (để liên hệ lại). Thư báo cho chủ trung tâm KHÔNG chứa dữ liệu nào của phụ huynh hay của con: chỉ tên khoá và link tới trang quản trị, nên
 * payload của outbox không giữ dữ liệu cá nhân. Thư có trần mỗi giờ mỗi trung tâm: kẻ phá đổi IP liên tục vẫn không làm ngập hộp thư.</p>
 */
@Service
class InquiryService {

    static final String TEMPLATE = "course-inquiry";
    private static final String PARENT_CONTEXT = "course_inquiries.parent_name";
    private static final String PHONE_CONTEXT = "course_inquiries.phone";
    private static final String CHILD_CONTEXT = "course_inquiries.child_name";
    private static final String EMAIL_CONTEXT = "course_inquiries.email";
    private static final Pattern EMAIL = Pattern.compile("^[A-Za-z0-9._%+'-]{1,64}@[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)+$");
    private static final Pattern COURSE_KEY = Pattern.compile("[a-z0-9][a-z0-9-]{0,39}");
    /** E.164: {@code +}, chữ số đầu khác 0, tổng 8 đến 15 chữ số. */
    private static final Pattern E164 = Pattern.compile("\\+[1-9][0-9]{7,14}");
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
    private final StaffNotices notices;
    private final EmailOutbox outbox;
    private final RateLimiter limiter;
    private final PlatformSettings settings;
    private final AuditLog audit;
    private final AppUrls urls;

    InquiryService(JdbcClient jdbc, PiiCipher cipher, CenterLookup centers, StaffMembers staff, StaffNotices notices, EmailOutbox outbox,
                   RateLimiter limiter, PlatformSettings settings, AuditLog audit, AppUrls urls) {
        this.jdbc = jdbc;
        this.cipher = cipher;
        this.centers = centers;
        this.staff = staff;
        this.notices = notices;
        this.outbox = outbox;
        this.limiter = limiter;
        this.settings = settings;
        this.audit = audit;
        this.urls = urls;
    }

    record NewInquiry(String courseKey, String kind, String parentName, String phone, String email, String childName, int childAge, String country, String locale) {
    }

    record ShopInquiryView(UUID id, String courseKey, String kind, String parentName, String phone, String email, String childName, int childAge,
                           String country, String locale, String status, OffsetDateTime createdAt, OffsetDateTime updatedAt) {
    }

    /**
     * Kiểm đầu vào TRƯỚC các bộ đếm (lượt bị từ chối vì nhập sai không tốn hạn mức), rồi hạn mức theo IP, theo số điện thoại và theo email, rồi một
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
        String childName = blank(input.childName()) ? null : FreeTextPolicy.accept(input.childName(), 1, 40);
        if (childName == null && !blank(input.childName())) {
            throw invalid("CHILD_NAME_INVALID", "Tên của con cần từ 1 đến 40 ký tự, không chứa số điện thoại hay đường dẫn.");
        }
        if (input.childAge() < 3 || input.childAge() > 18) {
            throw invalid("CHILD_AGE_INVALID", "Tuổi của con cần từ 3 đến 18.");
        }
        if (blank(input.phone()) && blank(input.email())) {
            throw invalid("INQUIRY_CONTACT_REQUIRED", "Cần email hoặc số điện thoại để trung tâm liên hệ lại.");
        }
        String email = blank(input.email()) ? null : input.email().trim().toLowerCase(Locale.ROOT);
        if (email != null && (email.length() > 254 || !EMAIL.matcher(email).matches())) {
            throw invalid("INQUIRY_EMAIL_INVALID", "Địa chỉ email không hợp lệ.");
        }
        String phone = blank(input.phone()) ? null : normalizePhone(input.phone());
        if (phone == null && !blank(input.phone())) {
            throw invalid("PHONE_INVALID", "Số điện thoại cần có mã nước (ví dụ +33612345678), hoặc là số di động Việt Nam như 0912345678.");
        }
        String country = blank(input.country()) ? null : input.country();
        String locale = blank(input.locale()) ? null : input.locale();
        if (country != null && !IsoCountries.valid(country) || locale != null && !UiLanguages.isSupported(locale)) {
            throw invalid("VALIDATION_FAILED", "Dữ liệu không hợp lệ.");
        }

        limiter.check(RateLimiter.key("shop-inquiry:ip", clientIp), settings.getInt("shop.inquiries_per_hour_per_ip"), HOUR);
        int perDay = settings.getInt("shop.inquiries_per_day_per_phone");
        String phoneBi = phone == null ? null : cipher.blindIndex(PHONE_CONTEXT, phone);
        if (phoneBi != null) {
            limiter.check(RateLimiter.key("shop-inquiry:phone", phoneBi), perDay, DAY);
        }
        String emailBi = email == null ? null : cipher.blindIndex(EMAIL_CONTEXT, email);
        if (emailBi != null) {
            limiter.check(RateLimiter.key("shop-inquiry:email", emailBi), perDay, DAY);
        }

        jdbc.sql("""
                        INSERT INTO course_inquiries (center_id, course_key, kind, parent_name_enc, phone_enc, phone_bi, email_enc, email_bi, child_name_enc, child_age,
                                                      country, locale)
                        VALUES (:center, :course, :kind, :parent, :phone, :phoneBi, :email, :emailBi, :child, :age, :country, :locale)""")
                .param("center", center.id()).param("course", courseKey).param("kind", input.kind())
                .param("parent", cipher.encrypt(PARENT_CONTEXT, parentName))
                .param("phone", encrypt(PHONE_CONTEXT, phone), Types.BINARY).param("phoneBi", phoneBi, Types.VARCHAR)
                .param("email", encrypt(EMAIL_CONTEXT, email), Types.BINARY).param("emailBi", emailBi, Types.VARCHAR)
                .param("child", encrypt(CHILD_CONTEXT, childName), Types.BINARY).param("age", input.childAge())
                .param("country", country, Types.VARCHAR).param("locale", locale, Types.VARCHAR)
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
        // Chuông không bị trần thư: mọi đăng ký cộng vào một dòng gộp. Đặt cuối để giữ khoá dòng gộp ngắn nhất.
        notices.toOwnerGrouped(center.id(), StaffInbox.Kind.INQUIRY_NEW, 1);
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
                        SELECT id, course_key, kind, parent_name_enc, phone_enc, email_enc, child_name_enc, child_age, country, locale, status, created_at, updated_at
                        FROM course_inquiries
                        WHERE center_id = :center AND (CAST(:status AS varchar) IS NULL OR status = :status)
                        ORDER BY created_at DESC, id
                        LIMIT :limit OFFSET :offset""")
                .param("center", centerId).param("status", filter).param("limit", paging.size()).param("offset", paging.offset())
                .query((rs, i) -> new ShopInquiryView(rs.getObject("id", UUID.class), rs.getString("course_key"), rs.getString("kind"),
                        cipher.decrypt(PARENT_CONTEXT, rs.getBytes("parent_name_enc")), decrypt(PHONE_CONTEXT, rs.getBytes("phone_enc")),
                        decrypt(EMAIL_CONTEXT, rs.getBytes("email_enc")), decrypt(CHILD_CONTEXT, rs.getBytes("child_name_enc")), rs.getInt("child_age"),
                        rs.getString("country"), rs.getString("locale"), rs.getString("status"),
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
     * Chuẩn hoá số điện thoại như web: bỏ dấu cách, chấm, gạch, ngoặc; {@code 00} đầu thành {@code +}. Số Việt Nam ({@code +84}, {@code 84}, {@code 0})
     * lưu dạng {@code 0...} như trước, để hạn mức và blind index cũ vẫn khớp; số nước khác phải là E.164.
     *
     * @return số đã chuẩn hoá, hoặc {@code null} nếu không đạt
     */
    static String normalizePhone(String raw) {
        if (raw == null || raw.length() > 24) {
            return null;
        }
        String digits = raw.replaceAll("[\\s\\p{Z}.\\-()]", "").replaceFirst("^00", "+");
        if (digits.startsWith("+84")) {
            String national = "0" + digits.substring(3);
            if (VN_MOBILE.matcher(national).matches()) {
                return national;
            }
            // "+84 0912..." là gõ thừa số 0: không nhận, kẻo cùng một số có hai blind index.
            return !national.startsWith("00") && E164.matcher(digits).matches() ? digits : null;
        }
        if (digits.startsWith("+")) {
            return E164.matcher(digits).matches() ? digits : null;
        }
        if (digits.startsWith("84") && digits.length() == 11) {
            digits = "0" + digits.substring(2);
        }
        return VN_MOBILE.matcher(digits).matches() ? digits : null;
    }

    private byte[] encrypt(String context, String value) {
        return value == null ? null : cipher.encrypt(context, value);
    }

    private String decrypt(String context, byte[] value) {
        return value == null ? null : cipher.decrypt(context, value);
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private static ApiException invalid(String code, String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, code, message);
    }
}
