package com.moovpark.moovapp.shop.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.content.CourseCatalog;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.text.FreeTextPolicy;
import com.moovpark.moovapp.storage.FileStorage;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Phần RIÊNG của trung tâm trên trang giới thiệu khoá cho phụ huynh ({@code course_landings}, {@code course_landing_images}, V124). Trang vẫn tự dựng từ dữ liệu khoá
 * ({@link CourseCatalog#landing}); đây chỉ thêm lời giới thiệu, liên hệ, giáo viên chấm bài, ảnh và cảm nhận. Chỉ OWNER sửa, trung tâm lấy từ host.
 *
 * <p>Chữ tự do đi qua {@link FreeTextPolicy} (không đường dẫn, số điện thoại): trang này công khai dưới tên trung tâm, nên là chỗ dễ dùng để lừa đảo. Liên hệ có ô riêng,
 * kiểm riêng (số điện thoại; Zalo chỉ nhận {@code https://zalo.me/...}). Cảm nhận là lời phụ huynh do trung tâm tự đăng và tự chịu trách nhiệm; Moov admin gỡ cả trang
 * bằng {@code blocked} (bước 3). Ảnh vào bucket công khai sau khi vẽ lại ({@link LandingImageProcessor}), NGOÀI transaction.</p>
 */
@Service
class LandingService {

    static final Set<String> SLOTS = Set.of("hero", "grader", "certificate", "activity1", "activity2", "activity3", "activity4");
    private static final Pattern PHONE = Pattern.compile("\\+?[0-9][0-9 .()-]{7,18}");
    private static final Pattern ZALO = Pattern.compile("https://zalo\\.me/[0-9A-Za-z._-]{3,60}");
    private static final int MAX_TESTIMONIALS = 6;

    private final JdbcClient jdbc;
    private final CourseCatalog catalog;
    private final FileStorage storage;
    private final AuditLog audit;
    private final ObjectMapper mapper;
    private final TransactionTemplate tx;

    LandingService(JdbcClient jdbc, CourseCatalog catalog, FileStorage storage, AuditLog audit, ObjectMapper mapper, TransactionTemplate tx) {
        this.tx = tx;
        this.jdbc = jdbc;
        this.catalog = catalog;
        this.storage = storage;
        this.audit = audit;
        this.mapper = mapper;
    }

    record Testimonial(String quote, String author) {
    }

    /** Phần riêng của trung tâm; mọi trường tuỳ chọn (null = chưa có, trang ẩn mục đó). */
    record ShopLandingContent(boolean enabled, String intro, String phone, String zaloUrl, String graderName, String graderBio, List<Testimonial> testimonials,
                              Map<String, String> images) {
    }

    /** Màn Studio: nội dung kèm tên khoá và cờ Moov admin đã gỡ. */
    record ShopLandingView(UUID courseId, String courseTitle, boolean blocked, String blockedReason, ShopLandingContent content) {
    }

    record ShopLandingInput(Boolean enabled, String intro, String phone, String zaloUrl, String graderName, String graderBio, List<Testimonial> testimonials) {
    }

    @Transactional(readOnly = true)
    ShopLandingView view(UUID centerId, UUID courseId) {
        CourseCatalog.Course course = requireCourse(centerId, courseId);
        var row = jdbc.sql("SELECT blocked, blocked_reason FROM course_landings WHERE center_id = :center AND course_id = :course")
                .param("center", centerId).param("course", courseId).query((rs, i) -> new Object[]{rs.getBoolean("blocked"), rs.getString("blocked_reason")}).optional();
        return new ShopLandingView(courseId, course.title(), row.map(r -> (Boolean) r[0]).orElse(false), row.map(r -> (String) r[1]).orElse(null), content(centerId, courseId));
    }

    /** Phần riêng đang lưu; chưa có dòng thì trang bật và trống. Dùng cho Studio và trang công khai. */
    @Transactional(readOnly = true)
    ShopLandingContent content(UUID centerId, UUID courseId) {
        Map<String, String> images = new LinkedHashMap<>();
        jdbc.sql("SELECT slot, url FROM course_landing_images WHERE center_id = :center AND course_id = :course ORDER BY slot")
                .param("center", centerId).param("course", courseId).query((rs, i) -> images.put(rs.getString("slot"), rs.getString("url"))).list();
        return jdbc.sql("""
                        SELECT enabled, intro, phone, zalo_url, grader_name, grader_bio, testimonials::text AS testimonials
                          FROM course_landings WHERE center_id = :center AND course_id = :course""")
                .param("center", centerId).param("course", courseId)
                .query((rs, i) -> new ShopLandingContent(rs.getBoolean("enabled"), rs.getString("intro"), rs.getString("phone"), rs.getString("zalo_url"),
                        rs.getString("grader_name"), rs.getString("grader_bio"), readTestimonials(rs.getString("testimonials")), images))
                .optional()
                .orElseGet(() -> new ShopLandingContent(true, null, null, null, null, null, List.of(), images));
    }

    /** Trang công khai có hiện không: trung tâm đã bật và Moov admin chưa gỡ. Chưa có dòng thì hiện. */
    @Transactional(readOnly = true)
    boolean visible(UUID centerId, UUID courseId) {
        return jdbc.sql("SELECT enabled AND NOT blocked FROM course_landings WHERE center_id = :center AND course_id = :course")
                .param("center", centerId).param("course", courseId).query(Boolean.class).optional().orElse(true);
    }

    @Transactional
    ShopLandingView save(UUID centerId, UUID courseId, UUID staffId, ShopLandingInput in) {
        requireCourse(centerId, courseId);
        String intro = text(in.intro(), 10, 300, "intro");
        String graderName = text(in.graderName(), 2, 80, "graderName");
        String graderBio = text(in.graderBio(), 5, 200, "graderBio");
        String phone = blank(in.phone()) ? null : in.phone().trim();
        if (phone != null && !PHONE.matcher(phone).matches()) {
            throw invalid("PHONE_INVALID", "Số điện thoại gồm 8 đến 19 chữ số, có thể bắt đầu bằng +.");
        }
        String zalo = blank(in.zaloUrl()) ? null : in.zaloUrl().trim();
        if (zalo != null && !ZALO.matcher(zalo).matches()) {
            throw invalid("ZALO_INVALID", "Link Zalo có dạng https://zalo.me/số-hoặc-tên.");
        }
        List<Testimonial> testimonials = new ArrayList<>();
        for (Testimonial t : in.testimonials() == null ? List.<Testimonial>of() : in.testimonials()) {
            if (t == null || (blank(t.quote()) && blank(t.author()))) {
                continue;
            }
            String quote = text(t.quote(), 10, 300, "testimonial");
            String author = text(t.author(), 2, 80, "testimonial");
            if (quote == null || author == null) {
                throw invalid("TESTIMONIAL_INVALID", "Mỗi cảm nhận cần nội dung (10 đến 300 ký tự) và tên người viết.");
            }
            testimonials.add(new Testimonial(quote, author));
        }
        if (testimonials.size() > MAX_TESTIMONIALS) {
            throw invalid("TESTIMONIAL_LIMIT", "Tối đa " + MAX_TESTIMONIALS + " cảm nhận.");
        }
        boolean enabled = in.enabled() == null || in.enabled();
        jdbc.sql("""
                        INSERT INTO course_landings (center_id, course_id, enabled, intro, phone, zalo_url, grader_name, grader_bio, testimonials, updated_by)
                        VALUES (:center, :course, :enabled, :intro, :phone, :zalo, :gname, :gbio, CAST(:testimonials AS jsonb), :staff)
                        ON CONFLICT (center_id, course_id) DO UPDATE SET enabled = EXCLUDED.enabled, intro = EXCLUDED.intro, phone = EXCLUDED.phone,
                            zalo_url = EXCLUDED.zalo_url, grader_name = EXCLUDED.grader_name, grader_bio = EXCLUDED.grader_bio,
                            testimonials = EXCLUDED.testimonials, updated_by = EXCLUDED.updated_by, updated_at = now()""")
                .param("center", centerId).param("course", courseId).param("enabled", enabled).param("intro", intro).param("phone", phone).param("zalo", zalo)
                .param("gname", graderName).param("gbio", graderBio).param("testimonials", json(testimonials)).param("staff", staffId).update();
        // Nhật ký chỉ ghi trường nào có, không ghi chữ (có tên phụ huynh).
        audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "shop.landing_update", "course", courseId.toString(),
                Map.of("enabled", enabled, "testimonials", testimonials.size(), "hasPhone", phone != null));
        return view(centerId, courseId);
    }

    /** Xử lý ảnh và tải lên NGOÀI transaction, rồi một câu UPSERT. Lỗi giữa chừng thì giữ ảnh cũ. */
    ShopLandingView putImage(UUID centerId, UUID courseId, String slot, byte[] upload, UUID staffId) {
        requireSlot(slot);
        requireCourse(centerId, courseId);
        LandingImageProcessor.Result image = LandingImageProcessor.process(upload);
        String url = storage.putPublic("centers/" + centerId + "/landings/" + courseId + "/" + image.hash() + "/" + slot + ".jpg", image.jpeg(), "image/jpeg");
        tx.executeWithoutResult(status -> {
            jdbc.sql("""
                            INSERT INTO course_landing_images (center_id, course_id, slot, url, hash) VALUES (:center, :course, :slot, :url, :hash)
                            ON CONFLICT (center_id, course_id, slot) DO UPDATE SET url = EXCLUDED.url, hash = EXCLUDED.hash, updated_at = now()""")
                    .param("center", centerId).param("course", courseId).param("slot", slot).param("url", url).param("hash", image.hash()).update();
            audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "shop.landing_image", "course", courseId.toString(), Map.of("slot", slot, "hash", image.hash()));
        });
        return view(centerId, courseId);
    }

    @Transactional
    ShopLandingView removeImage(UUID centerId, UUID courseId, String slot, UUID staffId) {
        requireSlot(slot);
        requireCourse(centerId, courseId);
        int removed = jdbc.sql("DELETE FROM course_landing_images WHERE center_id = :center AND course_id = :course AND slot = :slot")
                .param("center", centerId).param("course", courseId).param("slot", slot).update();
        if (removed > 0) {
            audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "shop.landing_image_remove", "course", courseId.toString(), Map.of("slot", slot));
        }
        return view(centerId, courseId);
    }

    private CourseCatalog.Course requireCourse(UUID centerId, UUID courseId) {
        return catalog.findUsable(centerId, courseId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Không tìm thấy khoá học."));
    }

    private static void requireSlot(String slot) {
        if (!SLOTS.contains(slot)) {
            throw invalid("SLOT_INVALID", "Vị trí ảnh không hợp lệ.");
        }
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    /** Trống thì null; có chữ mà không đạt luật (độ dài, đường dẫn, số điện thoại) là 400. */
    private static String text(String raw, int min, int max, String field) {
        if (blank(raw)) {
            return null;
        }
        String accepted = FreeTextPolicy.accept(raw, min, max);
        if (accepted == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "LANDING_TEXT_INVALID", "Chữ ở mục này cần từ " + min + " đến " + max + " ký tự, không chứa số điện thoại hay đường dẫn (" + field + ").",
                    Map.of("field", field));
        }
        return accepted;
    }

    private String json(List<Testimonial> testimonials) {
        try {
            return mapper.writeValueAsString(testimonials);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private List<Testimonial> readTestimonials(String raw) {
        try {
            return raw == null ? List.of() : mapper.readValue(raw, new TypeReference<List<Testimonial>>() {
            });
        } catch (JsonProcessingException e) {
            return List.of();
        }
    }

    private static ApiException invalid(String code, String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, code, message);
    }
}
