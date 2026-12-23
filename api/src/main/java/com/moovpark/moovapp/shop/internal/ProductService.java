package com.moovpark.moovapp.shop.internal;

import com.moovpark.moovapp.center.CenterStatusGuard;
import com.moovpark.moovapp.content.CourseCatalog;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Sản phẩm của cửa hàng khoá (Nhóm 11, K1): một khoá (SINGLE) hoặc nhiều khoá (COMBO) với một giá và một thời hạn.
 * Chủ trung tâm (OWNER) tạo và sửa; phụ huynh chỉ thấy sản phẩm đang bán ({@code active}). Sửa sản phẩm không đổi đơn đã tạo
 * (đơn chụp giá, tên và danh sách khoá lúc tạo).
 */
@Service
class ProductService {

    static final Set<Integer> DURATIONS = Set.of(1, 3, 6, 9, 12);

    record ShopCourseRef(UUID id, String title) {
    }

    /**
     * @param courses   các khoá theo thứ tự; khoá đầu là khoá chính
     * @param countries nước mua được gói: phần chung của các khoá (V160); null là mọi nước, rỗng là không nước nào (không bán được)
     */
    record ShopProductView(UUID id, String sku, String kind, String name, String description, int durationMonths, long priceVnd, Long listPriceVnd,
                       Integer priceUsdCents, boolean active, int sortOrder, List<ShopCourseRef> courses, boolean aiBuddyIncluded, Integer aiBuddyDailyCap,
                       List<String> countries) {
    }

    record ProductInput(String sku, String kind, String name, String description, int durationMonths, long priceVnd, Long listPriceVnd,
                        Integer priceUsdCents, boolean active, int sortOrder, List<UUID> courseIds) {
    }

    private record Row(UUID id, String sku, String kind, String name, String description, int durationMonths, long priceVnd, Long listPriceVnd,
                       Integer priceUsdCents, boolean active, int sortOrder) {
    }

    private static final String COLUMNS =
            "id, sku, kind, name, description, duration_months, price_vnd, list_price_vnd, price_usd_cents, active, sort_order";

    private final JdbcClient jdbc;
    private final CenterStatusGuard centerStatus;
    private final CourseCatalog catalog;
    private final PlatformSettings settings;
    private final AuditLog audit;

    ProductService(JdbcClient jdbc, CenterStatusGuard centerStatus, CourseCatalog catalog, PlatformSettings settings, AuditLog audit) {
        this.jdbc = jdbc;
        this.centerStatus = centerStatus;
        this.catalog = catalog;
        this.settings = settings;
        this.audit = audit;
    }

    /** Gói đang bán như trang tìm khoá cần: trung tâm, khoá, giá và nước mua được ({@code null} là mọi nước). */
    record StoreProduct(UUID centerId, List<UUID> courseIds, long priceVnd, Integer priceUsdCents, int sortOrder, List<String> countries) {
    }

    /**
     * Gói lẻ và Combo đang bán của nhiều trung tâm, cho trang tìm khoá: hai câu SELECT cho mọi trung tâm, không tra từng trung tâm. Chưa
     * lọc khoá trung tâm còn dùng được: người gọi hỏi {@code CourseCatalog} một lần cho cả danh sách.
     */
    @Transactional(readOnly = true)
    public List<StoreProduct> activeForStore(Collection<UUID> centerIds) {
        if (centerIds.isEmpty()) {
            return List.of();
        }
        record Head(UUID centerId, long priceVnd, Integer priceUsdCents, int sortOrder) {
        }
        Map<UUID, Head> heads = new LinkedHashMap<>();
        Map<UUID, List<UUID>> items = new LinkedHashMap<>();
        jdbc.sql("""
                        SELECT p.id, p.center_id, p.price_vnd, p.price_usd_cents, p.sort_order, i.course_id
                          FROM course_products p JOIN course_product_items i ON i.product_id = p.id
                         WHERE p.active AND p.kind <> 'TRIAL' AND p.center_id IN (:centers)
                         ORDER BY p.id, i.position""")
                .param("centers", centerIds)
                .query((rs, i) -> {
                    UUID id = rs.getObject("id", UUID.class);
                    heads.put(id, new Head(rs.getObject("center_id", UUID.class), rs.getLong("price_vnd"), (Integer) rs.getObject("price_usd_cents"),
                            rs.getInt("sort_order")));
                    return items.computeIfAbsent(id, k -> new ArrayList<>()).add(rs.getObject("course_id", UUID.class));
                })
                .list();
        Map<UUID, List<String>> restricted = catalog.saleCountries(items.values().stream().flatMap(List::stream).distinct().toList());
        return heads.entrySet().stream().map(e -> new StoreProduct(e.getValue().centerId(), items.get(e.getKey()), e.getValue().priceVnd(),
                e.getValue().priceUsdCents(), e.getValue().sortOrder(), SaleCountries.common(items.get(e.getKey()), restricted))).toList();
    }

    /** Sản phẩm phụ huynh có thể mua ngay: đang bán, mọi khoá của nó còn dùng được (không lưu trữ, không bị gỡ) và còn ít nhất một nước bán. */
    @Transactional(readOnly = true)
    List<ShopProductView> listBuyable(UUID centerId) {
        List<ShopProductView> all = list(centerId, true);
        Set<UUID> usable = catalog.usableAmong(centerId, all.stream().flatMap(p -> p.courses().stream()).map(ShopCourseRef::id).collect(java.util.stream.Collectors.toSet()));
        return all.stream().filter(p -> p.courses().stream().allMatch(c -> usable.contains(c.id())))
                .filter(p -> p.countries() == null || !p.countries().isEmpty()).toList();
    }

    @Transactional(readOnly = true)
    List<ShopProductView> list(UUID centerId, boolean activeOnly) {
        List<Row> rows = jdbc.sql("SELECT " + COLUMNS + " FROM course_products WHERE center_id = :center AND (NOT :activeOnly OR active)"
                        + " ORDER BY sort_order, created_at, id")
                .param("center", centerId).param("activeOnly", activeOnly)
                .query(ProductService::mapRow).list();
        return views(centerId, rows);
    }

    @Transactional(readOnly = true)
    ShopProductView get(UUID centerId, UUID productId) {
        return views(centerId, List.of(requireRow(centerId, productId))).getFirst();
    }

    @Transactional
    ShopProductView create(UUID centerId, ProductInput input, UUID actorStaffId) {
        centerStatus.lockActive(centerId);
        validate(centerId, input);
        long count = jdbc.sql("SELECT count(*) FROM course_products WHERE center_id = :center").param("center", centerId).query(Long.class).single();
        if (count >= settings.getInt("shop.max_products_per_center")) {
            throw new ApiException(HttpStatus.CONFLICT, "PRODUCT_LIMIT", "Trung tâm đã đạt số sản phẩm tối đa.");
        }
        UUID id;
        try {
            id = jdbc.sql("""
                            INSERT INTO course_products (center_id, sku, kind, name, description, duration_months, price_vnd, list_price_vnd,
                                                         price_usd_cents, active, sort_order, ai_buddy_included, ai_buddy_daily_cap)
                            VALUES (:center, :sku, :kind, :name, :description, :months, :price, :list, :usd, :active, :sort, :buddy, :buddyCap)
                            RETURNING id""")
                    .params(bind(centerId, input)).query(UUID.class).single();
        } catch (DuplicateKeyException e) {
            throw new ApiException(HttpStatus.CONFLICT, "SKU_TAKEN", "Mã sản phẩm này đã có.");
        }
        replaceItems(id, input.courseIds());
        audit.record(AuditLog.ACTOR_STAFF, actorStaffId, centerId, "shop.product_create", "course_product", id.toString(), summary(input));
        return get(centerId, id);
    }

    @Transactional
    ShopProductView update(UUID centerId, UUID productId, ProductInput input, UUID actorStaffId) {
        centerStatus.lockActive(centerId);
        // Khoá dòng sản phẩm: hai lần sửa song song không trộn danh sách khoá của nhau.
        Row before = jdbc.sql("SELECT " + COLUMNS + " FROM course_products WHERE id = :id AND center_id = :center FOR UPDATE")
                .param("id", productId).param("center", centerId).query(ProductService::mapRow).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "PRODUCT_NOT_FOUND", "Không tìm thấy sản phẩm."));
        validate(centerId, input);
        try {
            jdbc.sql("""
                            UPDATE course_products SET sku = :sku, kind = :kind, name = :name, description = :description, duration_months = :months,
                                   price_vnd = :price, list_price_vnd = :list, price_usd_cents = :usd, active = :active, sort_order = :sort,
                                   ai_buddy_included = :buddy, ai_buddy_daily_cap = :buddyCap, updated_at = now()
                             WHERE id = :id AND center_id = :center""")
                    .params(bind(centerId, input)).param("id", productId).update();
        } catch (DuplicateKeyException e) {
            throw new ApiException(HttpStatus.CONFLICT, "SKU_TAKEN", "Mã sản phẩm này đã có.");
        }
        replaceItems(productId, input.courseIds());
        Map<String, Object> payload = summary(input);
        payload.put("priceBefore", before.priceVnd());
        payload.put("activeBefore", before.active());
        audit.record(AuditLog.ACTOR_STAFF, actorStaffId, centerId, "shop.product_update", "course_product", productId.toString(), payload);
        return get(centerId, productId);
    }

    /** Sản phẩm đang bán của một trung tâm theo id; rỗng nếu không có, đã tắt hay của trung tâm khác. */
    @Transactional(readOnly = true)
    Optional<ShopProductView> findActive(UUID centerId, UUID productId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM course_products WHERE id = :id AND center_id = :center AND active")
                .param("id", productId).param("center", centerId).query(ProductService::mapRow).optional()
                .map(row -> views(centerId, List.of(row)).getFirst());
    }

    // ── Nội bộ ────────────────────────────────────────────────────────────────

    private void validate(UUID centerId, ProductInput in) {
        boolean trial = "TRIAL".equals(in.kind());
        if (!"SINGLE".equals(in.kind()) && !"COMBO".equals(in.kind()) && !trial) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_KIND", "Loại sản phẩm là SINGLE, COMBO hoặc TRIAL.");
        }
        if (!DURATIONS.contains(in.durationMonths())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_DURATION", "Thời hạn là 1, 3, 6, 9 hoặc 12 tháng.");
        }
        if (trial) {
            // Học thử miễn phí: giá 0, không giá niêm yết, không giá PayPal.
            if (in.priceVnd() != 0 || in.listPriceVnd() != null || in.priceUsdCents() != null) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PRICE", "Sản phẩm học thử có giá 0, không có giá niêm yết hay giá PayPal.");
            }
        } else if (in.priceVnd() < 5_000 || in.priceVnd() > 500_000_000L) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PRICE", "Giá bán từ 5.000đ đến 500.000.000đ.");
        }
        if (in.listPriceVnd() != null && in.listPriceVnd() < in.priceVnd()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_LIST_PRICE", "Giá niêm yết không được thấp hơn giá bán.");
        }
        if (in.priceUsdCents() != null && (in.priceUsdCents() < 100 || in.priceUsdCents() > 10_000_000)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PRICE", "Giá USD từ 1 đến 100.000 USD.");
        }
        List<UUID> courseIds = in.courseIds();
        if (courseIds == null || new HashSet<>(courseIds).size() != courseIds.size()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_COURSES", "Danh sách khoá không được rỗng hay trùng.");
        }
        if ("SINGLE".equals(in.kind()) || trial ? courseIds.size() != 1 : courseIds.size() < 2 || courseIds.size() > 10) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_COURSES", "Sản phẩm lẻ và học thử có đúng 1 khoá; Combo có từ 2 đến 10 khoá.");
        }
        for (UUID courseId : courseIds) {
            catalog.findUsable(centerId, courseId)
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Không tìm thấy khoá học."));
        }
    }

    private void replaceItems(UUID productId, List<UUID> courseIds) {
        jdbc.sql("DELETE FROM course_product_items WHERE product_id = :id").param("id", productId).update();
        for (int i = 0; i < courseIds.size(); i++) {
            jdbc.sql("INSERT INTO course_product_items (product_id, course_id, position) VALUES (:id, :course, :pos)")
                    .param("id", productId).param("course", courseIds.get(i)).param("pos", i).update();
        }
    }

    private static Map<String, Object> bind(UUID centerId, ProductInput in) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("center", centerId);
        p.put("sku", in.sku());
        p.put("kind", in.kind());
        p.put("name", in.name());
        p.put("description", in.description());
        p.put("months", in.durationMonths());
        p.put("price", in.priceVnd());
        p.put("list", in.listPriceVnd());
        p.put("usd", in.priceUsdCents());
        p.put("active", in.active());
        p.put("sort", in.sortOrder());
        p.put("buddy", false);
        p.put("buddyCap", null);
        return p;
    }

    private static Map<String, Object> summary(ProductInput in) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("sku", in.sku());
        payload.put("kind", in.kind());
        payload.put("priceVnd", in.priceVnd());
        payload.put("durationMonths", in.durationMonths());
        payload.put("active", in.active());
        payload.put("courses", in.courseIds().size());
        payload.put("aiBuddyIncluded", false);
        return payload;
    }

    private Row requireRow(UUID centerId, UUID productId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM course_products WHERE id = :id AND center_id = :center")
                .param("id", productId).param("center", centerId).query(ProductService::mapRow).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "PRODUCT_NOT_FOUND", "Không tìm thấy sản phẩm."));
    }

    /** Ba câu SELECT cố định cho cả danh sách (khoá của các sản phẩm, tên và nước bán của các khoá). */
    private List<ShopProductView> views(UUID centerId, List<Row> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<UUID, List<UUID>> items = new LinkedHashMap<>();
        jdbc.sql("SELECT product_id, course_id FROM course_product_items WHERE product_id IN (:ids) ORDER BY product_id, position")
                .param("ids", rows.stream().map(Row::id).toList())
                .query((rs, i) -> items.computeIfAbsent(rs.getObject("product_id", UUID.class), k -> new ArrayList<>()).add(rs.getObject("course_id", UUID.class)))
                .list();
        List<UUID> courseIds = items.values().stream().flatMap(List::stream).distinct().toList();
        Map<UUID, String> titles = catalog.titles(courseIds);
        Map<UUID, List<String>> restricted = catalog.saleCountries(courseIds);
        return rows.stream().map(r -> new ShopProductView(r.id(), r.sku(), r.kind(), r.name(), r.description(), r.durationMonths(), r.priceVnd(),
                r.listPriceVnd(), r.priceUsdCents(), r.active(), r.sortOrder(),
                items.getOrDefault(r.id(), List.of()).stream().map(c -> new ShopCourseRef(c, titles.get(c))).toList(), false, null,
                SaleCountries.common(items.getOrDefault(r.id(), List.of()), restricted))).toList();
    }

    private static Row mapRow(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        return new Row(rs.getObject("id", UUID.class), rs.getString("sku"), rs.getString("kind"), rs.getString("name"), rs.getString("description"),
                rs.getInt("duration_months"), rs.getLong("price_vnd"), (Long) rs.getObject("list_price_vnd"),
                (Integer) rs.getObject("price_usd_cents"), rs.getBoolean("active"), rs.getInt("sort_order"));
    }
}
