package com.moovpark.moovapp.center.internal;

import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.staff.StaffOnboarding;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Đăng ký trung tâm: tạo trung tâm + chủ trung tâm + email chào mừng trong MỘT transaction. Lỗi ở bước nào cũng
 * rollback cả khối, không để lại trung tâm không có chủ.
 *
 * <p>Slug và email trùng được phát hiện bằng ràng buộc UNIQUE của DB, không kiểm tra trước rồi mới ghi: kiểm tra trước
 * sẽ hở khi hai người đăng ký cùng lúc.</p>
 */
@Service
class CenterRegistrationService {

    record Command(String centerName, String slug, String ownerFullName, String ownerEmail, String locale, String billingCountry) {
    }

    private final CenterRepository centers;
    private final StaffOnboarding staff;
    private final CenterProperties properties;
    private final TransactionTemplate tx;

    CenterRegistrationService(CenterRepository centers, StaffOnboarding staff, CenterProperties properties, TransactionTemplate tx) {
        this.centers = centers;
        this.staff = staff;
        this.properties = properties;
        this.tx = tx;
    }

    /**
     * @return slug đã chuẩn hoá. Email đã có tài khoản thì không tạo gì, gửi thư báo cho chủ email, và vẫn trả như đăng ký
     * thành công: phản hồi không cho biết một email đã đăng ký hay chưa.
     */
    String register(Command command) {
        String slug = SlugPolicy.validate(command.slug());
        // Đã kiểm ở controller trước các bộ đếm; kiểm lại ở đây vì service là cửa duy nhất tạo trung tâm.
        String centerName = CenterNamePolicy.require(command.centerName());
        String ownerFullName = CenterNamePolicy.requirePerson(command.ownerFullName());
        try {
            tx.executeWithoutResult(status -> {
                Center center = centers.saveAndFlush(new Center(slug, centerName, command.locale(), command.billingCountry(), properties.termsVersion()));
                staff.registerOwner(new StaffOnboarding.OwnerRegistration(
                        center.getId(), slug, centerName, command.ownerEmail(), ownerFullName, command.locale()));
            });
        } catch (DataIntegrityViolationException e) {
            String constraint = constraintName(e);
            if (constraint.contains("ux_centers_slug")) {
                throw new ApiException(HttpStatus.CONFLICT, "SLUG_TAKEN", "Địa chỉ này đã có người dùng.");
            }
            if (constraint.contains("ux_staff_users_email")) {
                tx.executeWithoutResult(status -> staff.notifyAlreadyRegistered(command.ownerEmail(), command.locale()));
                return slug;
            }
            throw e;
        }
        return slug;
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
