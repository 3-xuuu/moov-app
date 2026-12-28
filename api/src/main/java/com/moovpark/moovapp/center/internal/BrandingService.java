package com.moovpark.moovapp.center.internal;

import com.moovpark.moovapp.shared.text.UiLanguages;
import com.moovpark.moovapp.center.BillingCountryGuard;
import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.shared.IsoCountries;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.text.FreeTextPolicy;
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

    /** Font app học sinh chọn được (đều có tiếng Việt); trùng {@code ck_centers_font}. NULL là font mặc định của Moov. */
    static final java.util.Set<String> FONTS = java.util.Set.of("Lexend", "Be Vietnam Pro", "Nunito", "Quicksand", "Baloo 2");
    static final java.util.Set<String> CORNER_STYLES = java.util.Set.of("ROUNDED", "SOFT", "SQUARE");
    /** Hình nút bài trên bản đồ; trùng {@code ck_centers_map_node_shape} và `NODE_SHAPES` của web. NULL là nhân vật của từng thế giới. */
    static final java.util.Set<String> MAP_NODE_SHAPES = java.util.Set.of("ROUND", "HEX", "KEY");
    /** Linh vật mặc định: robot Moov (ngoài ra là slug của một thế giới). */
    static final String MASCOT_ROBOT = "robot";
    static final int GREETING_MAX = 80;

    /**
     * Giá trị riêng của trung tâm; null = chưa đặt (app dùng tên trung tâm, màu và font mặc định của Moov, không có logo, ảnh bìa, lời chào hay linh vật riêng).
     *
     * @param cornerStyle luôn có (mặc định ROUNDED); @param hideMoovBadge ẩn "Chạy trên Moov App" và dòng nhắc Moov trong email gửi học sinh, phụ huynh
     */
    record Branding(String appName, String primaryColor, String accentColor, String backgroundColor, String cornerStyle, String font, String coverUrl, String greeting, String mascot,
                    boolean hideMoovBadge, String logoUrl, String billingCountry, String locale, String mapNodeShape, String mapNodeColor) {
    }

    /**
     * Một lần sửa từ màn Thương hiệu: các trường trang trí là TOÀN BỘ trạng thái mong muốn (null là về mặc định); nước thanh toán và ngôn ngữ null là giữ nguyên.
     * Hai trường nút bản đồ (V169): null là GIỮ NGUYÊN, chuỗi rỗng là về mặc định, để tab mở từ trước khi có hai trường này lưu thì không xoá lựa chọn của trung tâm.
     */
    record Update(String appName, String primaryColor, String accentColor, String backgroundColor, String cornerStyle, String font, String greeting, String mascot, boolean hideMoovBadge,
                  String billingCountry, String locale, String mapNodeShape, String mapNodeColor) {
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
        return jdbc.sql("""
                        SELECT app_name, primary_color, accent_color, background_color, corner_style, font, cover_url, greeting, mascot, hide_moov_badge,
                               logo_url, billing_country, locale, map_node_shape, map_node_color
                          FROM centers WHERE id = :id""")
                .param("id", centerId)
                .query((rs, i) -> new Branding(rs.getString("app_name"), rs.getString("primary_color"), rs.getString("accent_color"), rs.getString("background_color"),
                        rs.getString("corner_style"), rs.getString("font"), rs.getString("cover_url"), rs.getString("greeting"), rs.getString("mascot"),
                        rs.getBoolean("hide_moov_badge"), rs.getString("logo_url"), rs.getString("billing_country"), rs.getString("locale"), rs.getString("map_node_shape"), rs.getString("map_node_color")))
                .single();
    }

    /**
     * @throws ApiException 400 {@code INVALID_COUNTRY}, {@code INVALID_LOCALE}, {@code INVALID_FONT}, {@code INVALID_CORNER_STYLE}, {@code GREETING_INVALID}, {@code MASCOT_INVALID},
     *                      {@code INVALID_MAP_NODE_SHAPE};
     *                      409 {@code BILLING_COUNTRY_LOCKED}
     */
    Branding update(CenterAccess.Context center, Update in) {
        String name = in.appName() == null || in.appName().isBlank() ? null : in.appName().trim();
        String color = lower(in.primaryColor());
        String accent = lower(in.accentColor());
        String background = lower(in.backgroundColor());
        // Trống là mặc định, như lời chào và linh vật: client nào gửi "" để đặt lại cũng được, không bị 400.
        String corner = in.cornerStyle() == null || in.cornerStyle().isBlank() ? "ROUNDED" : in.cornerStyle();
        if (!CORNER_STYLES.contains(corner)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_CORNER_STYLE", "Kiểu bo góc không hợp lệ.");
        }
        String font = in.font() == null || in.font().isBlank() ? null : in.font();
        if (font != null && !FONTS.contains(font)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_FONT", "Font không có trong danh sách.");
        }
        // Lời chào hiện ở trang chủ học sinh và có thể là chữ lừa đảo ("gọi 09xx"): cùng luật với tên trung tâm (không link, email, số điện thoại).
        String greeting = null;
        if (in.greeting() != null && !in.greeting().isBlank()) {
            greeting = FreeTextPolicy.accept(in.greeting(), 1, GREETING_MAX);
            if (greeting == null) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "GREETING_INVALID",
                        "Lời chào dài tối đa " + GREETING_MAX + " ký tự, không chứa đường dẫn, email hay số điện thoại.");
            }
        }
        String mascot = in.mascot() == null || in.mascot().isBlank() ? null : in.mascot();
        if (mascot != null && !MASCOT_ROBOT.equals(mascot)
                && !Boolean.TRUE.equals(jdbc.sql("SELECT EXISTS (SELECT 1 FROM worlds WHERE slug = :slug)").param("slug", mascot).query(Boolean.class).single())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "MASCOT_INVALID", "Linh vật không có trong danh sách.");
        }
        if (in.mapNodeShape() != null && !in.mapNodeShape().isBlank() && !MAP_NODE_SHAPES.contains(in.mapNodeShape())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_MAP_NODE_SHAPE", "Kiểu nút trên bản đồ không có trong danh sách.");
        }
        String finalGreeting = greeting;
        return tx.execute(status -> {
            // Khoá dòng centers TRƯỚC khi đọc nước hiện tại, như TopupService.create: đơn đang được tạo thì chờ, đơn vừa chèn thì thấy ở bước đếm,
            // và `before` là nước đã commit chứ không phải nước của lúc request tới.
            jdbc.sql("SELECT id FROM centers WHERE id = :id FOR UPDATE").param("id", center.centerId()).query(UUID.class).single();
            Branding before = get(center.centerId());
            String country = in.billingCountry() == null ? before.billingCountry() : in.billingCountry();
            if (!country.equals(before.billingCountry())) {
                // Nước thanh toán quyết định cổng (VN = VNPAY, còn lại = PayPal): chỉ nhận mã ISO 3166 thật, và không đổi giữa lúc còn đơn nạp
                // chờ thanh toán (đơn cũ giữ cổng cũ, đơn mới sang cổng khác làm sai đối soát).
                if (!IsoCountries.valid(country)) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_COUNTRY", "Mã quốc gia không hợp lệ.");
                }
                if (countryGuards.orderedStream().anyMatch(g -> g.hasPendingPayments(center.centerId()))) {
                    throw new ApiException(HttpStatus.CONFLICT, "BILLING_COUNTRY_LOCKED", "Còn đơn nạp chờ thanh toán: chờ chúng hoàn tất rồi đổi quốc gia.");
                }
            }
            // Ngôn ngữ app (C1): null là giữ nguyên. Chỉ ngôn ngữ app đã có; app học sinh theo ngôn ngữ này khi em chưa tự chọn.
            String language = in.locale() == null ? before.locale() : in.locale();
            if (!UiLanguages.isSupported(language)) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_LOCALE", "Ngôn ngữ chưa được hỗ trợ.");
            }
            String nodeShape = in.mapNodeShape() == null ? before.mapNodeShape() : in.mapNodeShape().isBlank() ? null : in.mapNodeShape();
            String nodeColor = in.mapNodeColor() == null ? before.mapNodeColor() : lower(in.mapNodeColor());
            jdbc.sql("""
                            UPDATE centers SET app_name = :name, primary_color = :color, accent_color = :accent, background_color = :background, corner_style = :corner, font = :font,
                                               greeting = :greeting, mascot = :mascot, hide_moov_badge = :hide, billing_country = :country, locale = :locale,
                                               map_node_shape = :nodeShape, map_node_color = :nodeColor, updated_at = now()
                             WHERE id = :id""")
                    .param("name", name).param("color", color).param("accent", accent).param("background", background).param("corner", corner).param("font", font)
                    .param("greeting", finalGreeting).param("mascot", mascot).param("hide", in.hideMoovBadge()).param("country", country).param("locale", language)
                    .param("nodeShape", nodeShape).param("nodeColor", nodeColor)
                    .param("id", center.centerId())
                    .update();
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("appName", change(before.appName(), name));
            payload.put("primaryColor", change(before.primaryColor(), color));
            payload.put("accentColor", change(before.accentColor(), accent));
            payload.put("backgroundColor", change(before.backgroundColor(), background));
            payload.put("cornerStyle", change(before.cornerStyle(), corner));
            payload.put("font", change(before.font(), font));
            payload.put("greeting", change(before.greeting(), finalGreeting));
            payload.put("mascot", change(before.mascot(), mascot));
            payload.put("hideMoovBadge", change(String.valueOf(before.hideMoovBadge()), String.valueOf(in.hideMoovBadge())));
            payload.put("billingCountry", change(before.billingCountry(), country));
            payload.put("locale", change(before.locale(), language));
            payload.put("mapNodeShape", change(before.mapNodeShape(), nodeShape));
            payload.put("mapNodeColor", change(before.mapNodeColor(), nodeColor));
            audit.record(AuditLog.ACTOR_STAFF, center.staffId(), center.centerId(), "center.branding_update", "center",
                    center.centerId().toString(), payload);
            return new Branding(name, color, accent, background, corner, font, before.coverUrl(), finalGreeting, mascot, in.hideMoovBadge(), before.logoUrl(), country, language, nodeShape, nodeColor);
        });
    }

    private static String lower(String color) {
        return color == null || color.isBlank() ? null : color.toLowerCase(Locale.ROOT);
    }

    /**
     * Đổi ảnh bìa: xử lý ảnh và tải lên storage làm NGOÀI transaction (như logo), chỉ khi xong mới đổi {@code cover_url}. Lỗi giữa chừng thì giữ ảnh bìa cũ.
     *
     * @throws ApiException 400 {@code INVALID_IMAGE}, 413 {@code IMAGE_TOO_LARGE}
     */
    Branding replaceCover(CenterAccess.Context center, byte[] upload) {
        CoverProcessor.Result image = CoverProcessor.process(upload);
        // Tên thư mục chứa hash ảnh gốc: ảnh mới ra URL mới, nên trình duyệt và điện thoại không giữ ảnh cũ.
        String coverUrl = storage.putPublic("centers/" + center.centerId() + "/" + image.hash() + "/cover.jpg", image.jpeg(), "image/jpeg");
        return setCover(center, coverUrl, image.hash());
    }

    /** Bỏ ảnh bìa (file cũ nằm lại trong bucket công khai: URL có hash, không ai trỏ tới). */
    Branding removeCover(CenterAccess.Context center) {
        return setCover(center, null, null);
    }

    private Branding setCover(CenterAccess.Context center, String url, String hash) {
        return tx.execute(status -> {
            jdbc.sql("UPDATE centers SET cover_url = :url, updated_at = now() WHERE id = :id").param("url", url).param("id", center.centerId()).update();
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("hash", hash);
            audit.record(AuditLog.ACTOR_STAFF, center.staffId(), center.centerId(), url == null ? "center.cover_remove" : "center.cover_update", "center", center.centerId().toString(), payload);
            return get(center.centerId());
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
