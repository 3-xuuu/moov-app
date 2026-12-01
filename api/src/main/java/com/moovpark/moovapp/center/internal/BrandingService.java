package com.moovpark.moovapp.center.internal;

import com.moovpark.moovapp.center.BillingCountryGuard;
import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.storage.FileStorage;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Tên app, màu chính, logo và icon của trung tâm (plan mục 4.10). Không đánh dấu {@code @Transactional}: xử lý ảnh và tải
 * lên storage (bản GCS là lời gọi HTTP) làm trước, ngoài transaction; DB chỉ cập nhật trong một transaction ngắn ở cuối.
 */
@Service
class BrandingService {

    /** Tên file trong thư mục của một lần tải logo. Các icon suy ra từ URL của logo: xem {@link IconUrls#of}. */
    static final String LOGO_FILE = "logo.png";

    /** Giá trị riêng của trung tâm; null = chưa đặt (app dùng tên trung tâm, màu mặc định, không có logo). */
    record Branding(String appName, String primaryColor, String logoUrl, String billingCountry, String locale) {
    }

    private final JdbcClient jdbc;
    private final FileStorage storage;
    private final AuditLog audit;
    private final TransactionTemplate tx;
    private final ObjectProvider<BillingCountryGuard> countryGuards;

    BrandingService(JdbcClient jdbc, FileStorage storage, AuditLog audit, TransactionTemplate tx, ObjectProvider<BillingCountryGuard> countryGuards) {
        this.countryGuards = countryGuards;
        this.jdbc = jdbc;
        this.storage = storage;
        this.audit = audit;
        this.tx = tx;
    }

    Branding get(UUID centerId) {
        return jdbc.sql("SELECT app_name, primary_color, logo_url, billing_country, locale FROM centers WHERE id = :id")
                .param("id", centerId)
                .query((rs, i) -> new Branding(rs.getString("app_name"), rs.getString("primary_color"), rs.getString("logo_url"),
                        rs.getString("billing_country"), rs.getString("locale")))
                .single();
    }

    /** @param appName null hoặc rỗng = dùng tên trung tâm. @param primaryColor null = màu mặc định, dạng {@code #rrggbb} */
    Branding update(CenterAccess.Context center, String appName, String primaryColor, String billingCountry, String locale) {
        String name = appName == null || appName.isBlank() ? null : appName.trim();
        String color = primaryColor == null ? null : primaryColor.toLowerCase(Locale.ROOT);
        return tx.execute(status -> {
            // Khoá dòng centers TRƯỚC khi đọc nước hiện tại, như TopupService.create: đơn đang được tạo thì chờ, đơn vừa chèn thì thấy ở bước đếm,
            // và `before` là nước đã commit chứ không phải nước của lúc request tới.
            jdbc.sql("SELECT id FROM centers WHERE id = :id FOR UPDATE").param("id", center.centerId()).query(UUID.class).single();
            Branding before = get(center.centerId());
            String country = billingCountry == null ? before.billingCountry() : billingCountry;
            if (!country.equals(before.billingCountry())) {
                // Nước thanh toán quyết định cổng (VN = VNPAY, còn lại = PayPal): chỉ nhận mã ISO 3166 thật, và không đổi giữa lúc còn đơn nạp
                // chờ thanh toán (đơn cũ giữ cổng cũ, đơn mới sang cổng khác làm sai đối soát).
                if (!BillingCountries.valid(country)) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_COUNTRY", "Mã quốc gia không hợp lệ.");
                }
                if (countryGuards.orderedStream().anyMatch(g -> g.hasPendingPayments(center.centerId()))) {
                    throw new ApiException(HttpStatus.CONFLICT, "BILLING_COUNTRY_LOCKED", "Còn đơn nạp chờ thanh toán: chờ chúng hoàn tất rồi đổi quốc gia.");
                }
            }
            // Ngôn ngữ app (C1): null là giữ nguyên. Chỉ ngôn ngữ app đã có; app học sinh theo ngôn ngữ này khi em chưa tự chọn.
            String language = locale == null ? before.locale() : locale;
            if (!CenterLanguages.SUPPORTED.contains(language)) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_LOCALE", "Ngôn ngữ chưa được hỗ trợ.");
            }
            jdbc.sql("UPDATE centers SET app_name = :name, primary_color = :color, billing_country = :country, locale = :locale, updated_at = now() WHERE id = :id")
                    .param("name", name)
                    .param("locale", language)
                    .param("color", color)
                    .param("country", country)
                    .param("id", center.centerId())
                    .update();
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("appName", change(before.appName(), name));
            payload.put("primaryColor", change(before.primaryColor(), color));
            payload.put("billingCountry", change(before.billingCountry(), country));
            payload.put("locale", change(before.locale(), language));
            audit.record(AuditLog.ACTOR_STAFF, center.staffId(), center.centerId(), "center.branding_update", "center",
                    center.centerId().toString(), payload);
            return new Branding(name, color, before.logoUrl(), country, language);
        });
    }

    /**
     * Đổi logo: sinh icon rồi tải cả bộ lên storage trước, chỉ khi xong hết mới đổi {@code logo_url}. Lỗi giữa chừng thì
     * trung tâm vẫn dùng logo cũ nguyên vẹn (file mồ côi trong storage không ai trỏ tới).
     */
    Branding replaceLogo(CenterAccess.Context center, byte[] upload) {
        LogoProcessor.Result images = LogoProcessor.process(upload);
        // Tên thư mục chứa hash ảnh gốc: logo mới ra URL mới, nên trình duyệt và điện thoại không giữ icon cũ.
        String dir = "centers/" + center.centerId() + "/" + images.hash() + "/";
        String logoUrl = storage.putPublic(dir + LOGO_FILE, images.logo(), "image/png");
        storage.putPublic(dir + IconUrls.ICON_192, images.icon192(), "image/png");
        storage.putPublic(dir + IconUrls.ICON_512, images.icon512(), "image/png");
        storage.putPublic(dir + IconUrls.MASKABLE_512, images.maskable512(), "image/png");
        storage.putPublic(dir + IconUrls.APPLE_TOUCH_180, images.appleTouch180(), "image/png");

        return tx.execute(status -> {
            jdbc.sql("UPDATE centers SET logo_url = :url, updated_at = now() WHERE id = :id")
                    .param("url", logoUrl)
                    .param("id", center.centerId())
                    .update();
            audit.record(AuditLog.ACTOR_STAFF, center.staffId(), center.centerId(), "center.logo_update", "center",
                    center.centerId().toString(), Map.of("hash", images.hash()));
            return get(center.centerId());
        });
    }

    /** Map.of không nhận null, mà "chưa đặt" là giá trị hợp lệ của cả hai trường. */
    private static Map<String, Object> change(String from, String to) {
        Map<String, Object> change = new LinkedHashMap<>();
        change.put("from", from);
        change.put("to", to);
        return change;
    }
}
