package com.moovpark.moovapp.center.internal;

import com.moovpark.moovapp.notification.StaffInbox;
import com.moovpark.moovapp.staff.StaffNotices;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.staff.StaffOnboarding;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Map;

/**
 * Đăng ký trung tâm: tạo trung tâm + chủ trung tâm + email chào mừng trong MỘT transaction. Lỗi ở bước nào cũng
 * rollback cả khối, không để lại trung tâm không có chủ.
 *
 * <p>Slug và email trùng được phát hiện bằng ràng buộc UNIQUE của DB, không kiểm tra trước rồi mới ghi: kiểm tra trước
 * sẽ hở khi hai người đăng ký cùng lúc.</p>
 */
@Service
class CenterRegistrationService {

    record Command(String centerName, String ownerFullName, String ownerEmail, String billingCountry) {
    }

    /** Số lần thử slug trước khi bỏ cuộc: 1 gốc + 8 hậu tố số + vài hậu tố ngẫu nhiên. Hết số này thì gần như chắc chắn không phải ngẫu nhiên. */
    private static final int MAX_SLUG_ATTEMPTS = 14;

    private final CenterRepository centers;
    private final StaffOnboarding staff;
    private final StaffNotices notices;
    private final CenterProperties properties;
    private final TransactionTemplate tx;

    CenterRegistrationService(CenterRepository centers, StaffOnboarding staff, StaffNotices notices, CenterProperties properties, TransactionTemplate tx) {
        this.notices = notices;
        this.centers = centers;
        this.staff = staff;
        this.properties = properties;
        this.tx = tx;
    }

    /**
     * @return slug do hệ thống sinh từ tên trung tâm ({@link CenterSlugs}). Trùng slug (kể cả hai người đăng ký cùng lúc) thì thử ứng viên kế tiếp. Email đã
     * có tài khoản thì không tạo gì, gửi thư báo cho chủ email, và vẫn trả như đăng ký thành công: phản hồi không cho biết một email đã đăng ký hay chưa.
     * Ngôn ngữ app của trung tâm và của chủ trung tâm theo nước thanh toán ({@link CenterLanguages#forCountry}).
     */
    String register(Command command) {
        // Đã kiểm ở controller trước các bộ đếm; kiểm lại ở đây vì service là cửa duy nhất tạo trung tâm.
        String centerName = CenterNamePolicy.require(command.centerName());
        String ownerFullName = CenterNamePolicy.requirePerson(command.ownerFullName());
        String locale = CenterLanguages.forCountry(command.billingCountry());
        String base = CenterSlugs.base(centerName);
        for (int attempt = 0; attempt < MAX_SLUG_ATTEMPTS; attempt++) {
            String slug = SlugPolicy.validate(CenterSlugs.candidate(base, attempt));
            try {
                tx.executeWithoutResult(status -> {
                    Center center = centers.saveAndFlush(new Center(slug, centerName, locale, command.billingCountry(), properties.termsVersion()));
                    staff.registerOwner(new StaffOnboarding.OwnerRegistration(
                            center.getId(), slug, centerName, command.ownerEmail(), ownerFullName, locale));
                    // Tên trung tâm không lưu trong thông báo: khu Moov admin lấy theo centerId lúc đọc.
                    notices.toMoovAdmins(StaffInbox.Kind.CENTER_REGISTERED,
                            Map.of("centerId", center.getId(), "slug", slug, "billingCountry", command.billingCountry()), "center:" + center.getId());
                });
                return slug;
            } catch (DataIntegrityViolationException e) {
                String constraint = constraintName(e);
                if (constraint.contains("ux_centers_slug")) {
                    continue;
                }
                if (constraint.contains("ux_staff_users_email")) {
                    tx.executeWithoutResult(status -> staff.notifyAlreadyRegistered(command.ownerEmail(), locale));
                    return slug;
                }
                throw e;
            }
        }
        throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "SLUG_UNAVAILABLE", "Chưa tạo được địa chỉ cho trung tâm, thử lại sau ít phút.");
    }

    private static String constraintName(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause()) {
            if (t instanceof ConstraintViolationException violation && violation.getConstraintName() != null) {
                return violation.getConstraintName();
            }
        }
        return "";
    }
}
