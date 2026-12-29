package com.moovpark.moovapp.center;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Đổi slug của host ra trung tâm, cho module phục vụ học sinh (kích hoạt mã, app học). API công khai của module
 * {@code center}: module khác không đọc bảng {@code centers} trực tiếp. Không trả số dư, thành viên hay thông tin quản trị.
 */
@Service
public class CenterLookup {

    /** @param status ACTIVE, SUSPENDED hoặc CLOSED */
    public record CenterRef(UUID id, String slug, String name, String status) {

        public boolean active() {
            return "ACTIVE".equals(status);
        }
    }

    /**
     * Điều kiện "đang lên danh bạ": trung tâm thuê đang hoạt động, đã tự bật và không bị Moov admin gỡ. Trung tâm MOOV, SUSPENDED, CLOSED
     * không bao giờ lộ. MỘT chỗ cho danh bạ, trang trung tâm và trang tìm khoá.
     */
    public static final String LISTED_IN_DIRECTORY = "kind = 'CENTER' AND status = 'ACTIVE' AND directory_listed AND NOT directory_blocked";

    /** @param name tên app đã chốt (tên app, hoặc tên trung tâm nếu chưa đặt), như trên thẻ danh bạ
     * @param customHost tên miền riêng ĐÃ xác minh, null nếu không có
     * @param shopCreditExempt trung tâm bán lẻ của Moov: bán qua cổng của Moov ({@link #shopCreditExempt}) */
    public record ListedCenter(UUID id, String slug, String name, String customHost, boolean shopCreditExempt) {
    }

    private final JdbcClient jdbc;

    CenterLookup(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Mọi trung tâm đang lên danh bạ ({@link #LISTED_IN_DIRECTORY}), một câu SELECT. */
    @Transactional(readOnly = true)
    public List<ListedCenter> listedCenters() {
        return jdbc.sql("""
                        SELECT id, slug, COALESCE(app_name, name) AS display_name, shop_credit_exempt,
                               (SELECT d.host FROM center_domains d WHERE d.center_id = centers.id AND d.status = 'VERIFIED') AS custom_host
                          FROM centers WHERE\s""" + LISTED_IN_DIRECTORY)
                .query((rs, i) -> new ListedCenter(rs.getObject("id", UUID.class), rs.getString("slug"), rs.getString("display_name"), rs.getString("custom_host"),
                        rs.getBoolean("shop_credit_exempt")))
                .list();
    }

    /** Id mọi trung tâm khách hàng (không tính trung tâm MOOV), mọi trạng thái: người nhận thông báo "tất cả trung tâm" của Moov. */
    @Transactional(readOnly = true)
    public List<UUID> centerIds() {
        return jdbc.sql("SELECT id FROM centers WHERE kind = 'CENTER'").query(UUID.class).list();
    }

    /** Trung tâm loại CENTER. Trung tâm MOOV là kho giáo trình, không có app học sinh nên không trả về. */
    @Transactional(readOnly = true)
    public Optional<CenterRef> findBySlug(String slug) {
        return jdbc.sql("SELECT id, slug, name, status FROM centers WHERE slug = :slug AND kind = 'CENTER'")
                .param("slug", slug)
                .query((rs, i) -> new CenterRef(rs.getObject("id", UUID.class), rs.getString("slug"), rs.getString("name"), rs.getString("status")))
                .optional();
    }

    /** Trung tâm bán lẻ của Moov: mã tạo từ đơn mua khoá không trừ credit (V95). false nếu không có trung tâm. */
    @Transactional(readOnly = true)
    public boolean shopCreditExempt(UUID id) {
        return jdbc.sql("SELECT shop_credit_exempt FROM centers WHERE id = :id AND kind = 'CENTER'")
                .param("id", id).query(Boolean.class).optional().orElse(false);
    }

    /** Nước thanh toán của trung tâm (VN là VNPAY/VND, nước khác là PayPal/USD); null nếu không có trung tâm. */
    @Transactional(readOnly = true)
    public Optional<String> billingCountry(UUID id) {
        return jdbc.sql("SELECT billing_country FROM centers WHERE id = :id").param("id", id).query(String.class).optional();
    }

    /** Như {@link #findBySlug}, theo id (tra Pass Code ở trang chủ ra trung tâm của mã). */
    @Transactional(readOnly = true)
    public Optional<CenterRef> findById(UUID id) {
        return jdbc.sql("SELECT id, slug, name, status FROM centers WHERE id = :id AND kind = 'CENTER'")
                .param("id", id)
                .query((rs, i) -> new CenterRef(rs.getObject("id", UUID.class), rs.getString("slug"), rs.getString("name"), rs.getString("status")))
                .optional();
    }

    /**
     * Thông tin hiển thị của trung tâm cho menu chuyển trung tâm của học sinh: không số dư, thành viên hay email.
     *
     * @param appName tên app đã chốt (tên app, hoặc tên trung tâm nếu chưa đặt)
     * @param logoUrl null nếu chưa có logo
     * @param customHost tên miền riêng ĐÃ xác minh của trung tâm ACTIVE (C5; null nếu không có hay trung tâm bị khoá: tên miền không phục vụ nữa nên link rơi về subdomain, nơi hiện thông báo khoá): app học sinh chạy ở đó thay vì subdomain
     * @param hideMoovBadge trung tâm ẩn "Chạy trên Moov App" (C4): email gửi học sinh và phụ huynh bỏ thanh và chân thư nhắc Moov
     */
    public record Brand(UUID id, String slug, String name, String appName, String primaryColor, String logoUrl, String status, boolean hideMoovBadge, String customHost) {
    }

    /** Trung tâm loại CENTER trong danh sách id, một câu SELECT. Id không có hoặc là trung tâm MOOV thì vắng trong kết quả. */
    @Transactional(readOnly = true)
    public Map<UUID, Brand> brands(Collection<UUID> centerIds) {
        Map<UUID, Brand> brands = new HashMap<>();
        if (centerIds.isEmpty()) {
            return brands;
        }
        jdbc.sql("""
                        SELECT c.id, c.slug, c.name, COALESCE(c.app_name, c.name) AS app_name, c.primary_color, c.logo_url, c.status, c.hide_moov_badge,
                               (SELECT d.host FROM center_domains d WHERE d.center_id = c.id AND d.status = 'VERIFIED' AND c.status = 'ACTIVE') AS custom_host
                          FROM centers c WHERE c.kind = 'CENTER' AND c.id IN (:ids)""")
                .param("ids", centerIds)
                .query((rs, i) -> brands.put(rs.getObject("id", UUID.class), new Brand(rs.getObject("id", UUID.class), rs.getString("slug"),
                        rs.getString("name"), rs.getString("app_name"), rs.getString("primary_color"), rs.getString("logo_url"), rs.getString("status"), rs.getBoolean("hide_moov_badge"), rs.getString("custom_host"))))
                .list();
        return brands;
    }

    /**
     * Cài đặt học tập của trung tâm cho module phục vụ học sinh: múi giờ (ngày của streak, tuần của bảng xếp hạng) và bảng xếp hạng
     * có bật không.
     */
    public record LearningSettings(java.time.ZoneId zone, boolean leaderboardEnabled) {
    }

    /** Một câu SELECT nhỏ mỗi lần gọi (múi giờ và công tắc đổi được, nên không cache trong RAM). Id lạ thì rỗng. */
    @Transactional(readOnly = true)
    public Optional<LearningSettings> learningSettings(UUID centerId) {
        return jdbc.sql("SELECT timezone, leaderboard_enabled FROM centers WHERE id = :id AND kind = 'CENTER'")
                .param("id", centerId)
                .query((rs, i) -> new LearningSettings(java.time.ZoneId.of(rs.getString("timezone")), rs.getBoolean("leaderboard_enabled")))
                .optional();
    }

    /** Số trung tâm khách hàng (không tính trung tâm MOOV) theo trạng thái, cho tổng quan Moov admin. */
    public record CenterCounts(long total, long active, long suspended, long closed) {
    }

    /** Một câu SELECT, không tải trung tâm nào về. */
    @Transactional(readOnly = true)
    public CenterCounts countCenters() {
        return jdbc.sql("""
                        SELECT count(*) AS total,
                               count(*) FILTER (WHERE status = 'ACTIVE') AS active,
                               count(*) FILTER (WHERE status = 'SUSPENDED') AS suspended,
                               count(*) FILTER (WHERE status = 'CLOSED') AS closed
                          FROM centers WHERE kind = 'CENTER'""")
                .query((rs, i) -> new CenterCounts(rs.getLong("total"), rs.getLong("active"), rs.getLong("suspended"),
                        rs.getLong("closed")))
                .single();
    }

    /** Trung tâm MOOV (kho giáo trình, plan mục 4.8): chỉ nó được đưa khoá vào kho, và nó không thêm khoá kho vào app. */
    @Transactional(readOnly = true)
    public boolean isMoov(UUID centerId) {
        return jdbc.sql("SELECT kind = 'MOOV' FROM centers WHERE id = :id").param("id", centerId).query(Boolean.class).optional().orElse(false);
    }

    /** Id của trung tâm MOOV (chỉ có một: {@code ux_centers_single_moov}); rỗng nếu chưa khởi tạo. Cho kho ảnh chung (C3): ảnh đã chia sẻ nằm ở trung tâm này. */
    @Transactional(readOnly = true)
    public java.util.Optional<UUID> moovCenterId() {
        return jdbc.sql("SELECT id FROM centers WHERE kind = 'MOOV'").query(UUID.class).optional();
    }

    /** Trung tâm này ẩn dòng nhắc Moov không (C4). Id lạ hay trung tâm MOOV là false. Cho email gửi học sinh và phụ huynh; một câu SELECT. */
    @Transactional(readOnly = true)
    public boolean hidesMoovBadge(UUID centerId) {
        return jdbc.sql("SELECT hide_moov_badge FROM centers WHERE id = :id AND kind = 'CENTER'").param("id", centerId).query(Boolean.class).optional().orElse(false);
    }

    /** Như {@link #hidesMoovBadge(UUID)} theo slug (host của request học sinh). */
    @Transactional(readOnly = true)
    public boolean hidesMoovBadge(String slug) {
        return jdbc.sql("SELECT hide_moov_badge FROM centers WHERE slug = :slug AND kind = 'CENTER'").param("slug", slug).query(Boolean.class).optional().orElse(false);
    }
}
