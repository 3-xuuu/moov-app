package com.moovpark.moovapp.shop.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.content.CourseCatalog;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Giá nâng cấp lẻ lên Combo của một em (Nhóm 11, K4a). Giá nâng cấp = giá Combo trừ số tiền ĐÃ TRẢ cho các gói lẻ mua qua cửa hàng của chính trung tâm
 * mà em đã kích hoạt và còn hạn. Chỉ tính đơn trả bằng VND (đơn PayPal là USD, không quy đổi); mỗi đơn lẻ được trừ cho MỘT đơn nâng cấp còn sống; mã do
 * trung tâm phát tay không qua cửa hàng thì không được tính. Phép tính nằm trong một câu SELECT cho mỗi ý, không vòng lặp theo đơn.
 */
@Service
class UpgradeService {

    /** Sàn của giá nâng cấp: bằng mức tối thiểu của giá sản phẩm, để cổng thanh toán nhận (VNPAY từ chối số tiền quá nhỏ). */
    static final long MIN_PAYABLE_VND = 5_000;

    /** @param credited các đơn lẻ được trừ; @param creditVnd tổng số tiền được trừ (đồng) */
    record Credit(List<UUID> credited, long creditVnd) {
    }

    /**
     * @param newCourses tên các khoá em CHƯA có (hoặc đã hết hạn) mà Combo này mở thêm
     * @param creditVnd  số tiền được trừ khỏi giá Combo (giá Combo trừ số phải trả)
     * @param payableVnd số tiền phải trả thêm
     */
    record Option(UUID productId, String name, int durationMonths, long priceVnd, long creditVnd, long payableVnd, List<String> newCourses) {
    }

    private final JdbcClient jdbc;
    private final ProductService products;
    private final ObjectMapper json;
    private final CourseCatalog catalog;

    UpgradeService(JdbcClient jdbc, ProductService products, ObjectMapper json, CourseCatalog catalog) {
        this.jdbc = jdbc;
        this.products = products;
        this.json = json;
        this.catalog = catalog;
    }

    /** Các đơn lẻ còn trừ được cho em này: đã trả bằng VND, mã do em kích hoạt, khoá của nó em còn hạn, chưa bị đơn nâng cấp khác giữ chỗ. */
    @Transactional(readOnly = true)
    Credit credit(UUID centerId, UUID studentId) {
        record Row(UUID id, long amountMinor) {
        }
        List<Row> rows = jdbc.sql("""
                        SELECT o.id, o.amount_minor FROM course_orders o
                          JOIN activation_codes c ON c.id = o.code_id AND c.center_id = o.center_id AND c.status = 'ACTIVATED' AND c.activated_by = :student
                          JOIN enrollments e ON e.student_id = :student AND e.center_id = o.center_id
                                            AND e.course_id = CAST(o.course_ids ->> 0 AS uuid) AND e.access_end > now()
                         WHERE o.center_id = :center AND o.status = 'PAID' AND o.kind = 'NEW' AND o.currency = 'VND'
                           AND jsonb_array_length(o.course_ids) = 1
                           AND NOT EXISTS (SELECT 1 FROM course_orders u
                                            WHERE u.center_id = o.center_id AND u.kind = 'UPGRADE'
                                              AND u.credited_order_ids @> to_jsonb(CAST(o.id AS text))
                                              AND (u.status = 'PAID' OR (u.status = 'PENDING' AND u.expires_at > now())))
                         ORDER BY o.paid_at""")
                .param("center", centerId).param("student", studentId)
                .query((rs, i) -> new Row(rs.getObject("id", UUID.class), rs.getLong("amount_minor"))).list();
        long total = rows.stream().mapToLong(r -> r.amountMinor() / 100).sum();
        return new Credit(rows.stream().map(Row::id).toList(), total);
    }

    /** Khoá em đang còn hạn ở trung tâm. */
    @Transactional(readOnly = true)
    Set<UUID> activeCourses(UUID centerId, UUID studentId) {
        return new HashSet<>(jdbc.sql("SELECT course_id FROM enrollments WHERE student_id = :student AND center_id = :center AND access_end > now()")
                .param("student", studentId).param("center", centerId).query(UUID.class).list());
    }

    /**
     * Các Combo đang bán mà em nâng lên được: có ít nhất một khoá em chưa có, và em có gói lẻ để trừ (không có gói lẻ nào thì không có "nâng cấp", em mua
     * Combo thường ở trang mua). Mỗi Combo kèm giá phải trả thêm.
     *
     * <p>Tên gói và tên khoá theo {@code lang} của người xem như ở trang mua; null là chữ gốc. Đơn tạo ra vẫn chụp tên gốc.</p>
     */
    @Transactional(readOnly = true)
    List<Option> options(UUID centerId, UUID studentId, String lang) {
        Credit credit = credit(centerId, studentId);
        if (credit.credited().isEmpty()) {
            return List.of();
        }
        Set<UUID> held = activeCourses(centerId, studentId);
        List<Option> options = new ArrayList<>();
        List<ProductService.ShopProductView> buyable = products.listBuyable(centerId);
        Map<UUID, String> titles = catalog.titles(buyable.stream().flatMap(p -> p.courses().stream()).map(ProductService.ShopCourseRef::id).distinct().toList(), lang);
        for (ProductService.ShopProductView p : buyable) {
            if (!"COMBO".equals(p.kind())) {
                continue;
            }
            List<String> fresh = p.courses().stream().filter(c -> !held.contains(c.id())).map(c -> titles.get(c.id())).toList();
            if (fresh.isEmpty()) {
                continue;
            }
            long payable = Math.max(p.priceVnd() - credit.creditVnd(), MIN_PAYABLE_VND);
            options.add(new Option(p.id(), p.nameFor(lang), p.durationMonths(), p.priceVnd(), p.priceVnd() - payable, payable, fresh));
        }
        return options;
    }

    /** Chuỗi JSON của danh sách đơn được trừ, để lưu vào {@code credited_order_ids}. */
    String creditedJson(List<UUID> ids) {
        try {
            return json.writeValueAsString(ids.stream().map(UUID::toString).toList());
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Trong các đơn này, đơn nào đã bị đơn nâng cấp khác giữ chỗ (gọi TRONG transaction đã khoá, để hai lượt song song không cùng trừ một đơn). */
    @Transactional(readOnly = true)
    int reserved(UUID centerId, List<UUID> orderIds) {
        if (orderIds.isEmpty()) {
            return 0;
        }
        return jdbc.sql("""
                        SELECT count(*) FROM course_orders o WHERE o.center_id = :center AND o.id IN (:ids)
                           AND EXISTS (SELECT 1 FROM course_orders u
                                        WHERE u.center_id = o.center_id AND u.kind = 'UPGRADE' AND u.credited_order_ids @> to_jsonb(CAST(o.id AS text))
                                          AND (u.status = 'PAID' OR (u.status = 'PENDING' AND u.expires_at > now())))""")
                .param("center", centerId).param("ids", orderIds).query(Integer.class).single();
    }
}
