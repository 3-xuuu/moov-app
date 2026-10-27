package com.moovpark.moovapp.center.internal;

import com.moovpark.moovapp.staff.StaffOnboarding;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

/**
 * Chuẩn bị sẵn phía Moov khi api khởi động (plan mục 4.5):
 * <ol>
 *   <li>Chưa có trung tâm loại MOOV thì tạo (slug {@code moov}).</li>
 *   <li>Chưa có Moov admin nào mà có {@code MOOV_BOOTSTRAP_ADMIN_EMAIL} thì tạo tài khoản đó và gửi link đặt mật khẩu.</li>
 * </ol>
 * Chạy lại bao nhiêu lần cũng được: mỗi bước chỉ làm khi chưa có. Nhiều instance khởi động cùng lúc thì chỉ một instance
 * giữ khoá advisory và làm, các instance khác bỏ qua.
 */
@Component
class MoovBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(MoovBootstrap.class);

    /** Khoá advisory cho việc bootstrap (chữ "MOOV"). Mỗi job dùng khoá riêng. */
    private static final long LOCK_KEY = 0x4D4F4F56L;

    private final TransactionTemplate tx;
    private final JdbcClient jdbc;
    private final CenterRepository centers;
    private final StaffOnboarding staff;
    private final MoovBootstrapProperties properties;

    MoovBootstrap(TransactionTemplate tx, JdbcClient jdbc, CenterRepository centers, StaffOnboarding staff,
                  MoovBootstrapProperties properties) {
        this.tx = tx;
        this.jdbc = jdbc;
        this.centers = centers;
        this.staff = staff;
        this.properties = properties;
    }

    @Override
    public void run(ApplicationArguments args) {
        bootstrap();
    }

    void bootstrap() {
        tx.executeWithoutResult(status -> {
            // xact lock: tự nhả khi transaction kết thúc, instance chết giữa chừng không giữ khoá mãi.
            boolean locked = Boolean.TRUE.equals(jdbc.sql("SELECT pg_try_advisory_xact_lock(:key)")
                    .param("key", LOCK_KEY).query(Boolean.class).single());
            if (!locked) {
                log.info("Instance khác đang chuẩn bị phía Moov, bỏ qua.");
                return;
            }
            UUID moovCenterId = ensureMoovCenter();
            ensureMoovAdmin(moovCenterId);
        });
    }

    private UUID ensureMoovCenter() {
        return centers.findByKind(Center.KIND_MOOV)
                .orElseGet(() -> {
                    log.info("Tạo trung tâm MOOV.");
                    return centers.saveAndFlush(Center.moov());
                })
                .getId();
    }

    private void ensureMoovAdmin(UUID moovCenterId) {
        if (staff.moovAdminExists()) {
            return;
        }
        String email = properties.adminEmail();
        if (email == null || email.isBlank()) {
            log.warn("Chưa có Moov admin. Đặt MOOV_BOOTSTRAP_ADMIN_EMAIL rồi khởi động lại để tạo tài khoản đầu tiên.");
            return;
        }
        if (!email.contains("@")) {
            log.error("MOOV_BOOTSTRAP_ADMIN_EMAIL không phải địa chỉ email, không tạo Moov admin.");
            return;
        }
        if (staff.accountExists(email)) {
            // Không tự nâng quyền một tài khoản có sẵn: người đó có thể là chủ một trung tâm khác.
            log.error("MOOV_BOOTSTRAP_ADMIN_EMAIL đã thuộc một tài khoản có sẵn, không tạo Moov admin. Dùng email chưa đăng ký.");
            return;
        }
        log.info("Tạo Moov admin đầu tiên, gửi link đặt mật khẩu.");
        staff.registerMoovAdmin(new StaffOnboarding.MoovAdminRegistration(
                moovCenterId, email, properties.adminName(), "vi"));
    }
}
