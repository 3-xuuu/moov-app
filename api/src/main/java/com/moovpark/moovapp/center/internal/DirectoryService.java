package com.moovpark.moovapp.center.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.shared.AppUrls;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.text.Normalizer;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Danh bạ trung tâm công khai cho phụ huynh trên app.moovpark.com. Trung tâm tự bật ({@code directory_listed}, V22);
 * điều kiện "được lên danh bạ" nằm ở MỘT chỗ ({@link #VISIBLE}) để danh sách, bộ lọc và số đếm không lệch nhau.
 */
@Service
class DirectoryService {

    /** Chỉ trung tâm thuê đang hoạt động, đã tự bật và không bị Moov admin gỡ. Trung tâm MOOV, SUSPENDED, CLOSED không bao giờ lộ. */
    private static final String VISIBLE = "kind = 'CENTER' AND status = 'ACTIVE' AND directory_listed AND NOT directory_blocked";

    static final String SETTING_MAX_SUBJECTS = "directory.max_subjects";
    /** Bộ lọc (quốc gia, môn) giống nhau cho mọi người xem và đổi chậm: tính lại tối đa một lần mỗi khoảng này. */
    private static final Duration FACETS_TTL = Duration.ofSeconds(60);

    /** Số môn tối đa đưa ra làm bộ lọc. */
    private static final int MAX_SUBJECT_FACETS = 40;

    private static final TypeReference<List<String>> STRINGS = new TypeReference<>() {
    };

    /**
     * Cấu hình của một trung tâm, cho màn quản trị. {@code description} null = chưa điền.
     *
     * @param country quốc gia của trung tâm (mã ISO, {@code billing_country}), chỉ để hiện: đổi ở mục Thương hiệu
     * @param blocked Moov admin đã gỡ trung tâm khỏi danh bạ: dù {@code listed} vẫn bật, thẻ không hiện
     * @param maxSubjects số môn tối đa (setting {@code directory.max_subjects}), để form báo lỗi trước khi gửi
     */
    record DirectorySettings(boolean listed, String description, String country, List<String> subjects, boolean blocked, int maxSubjects) {
    }

    /** Trạng thái danh bạ của một trung tâm, cho Moov admin. */
    record DirectoryModeration(boolean listed, boolean blocked) {
    }

    private record Facets(List<String> countries, List<String> subjects, Instant loadedAt) {
    }

    /** Một thẻ trên danh bạ: chỉ những gì ai mở trang cũng được thấy. {@code country} là mã ISO, web dịch ra tên nước. */
    record DirectoryEntry(String slug, String origin, String name, String logoUrl, String primaryColor, String description, String country, List<String> subjects) {
    }

    /** @param countries,subjects giá trị đang có trên toàn danh bạ, cho bộ lọc (không phụ thuộc bộ lọc đang chọn) */
    record DirectoryPage(List<DirectoryEntry> items, int total, int page, int size, List<String> countries, List<String> subjects) {
    }

    private final JdbcClient jdbc;
    private final AuditLog audit;
    private final ObjectMapper json;
    private final PlatformSettings settings;
    /** Cache trong bộ nhớ của MỘT tiến trình api (plan mục 4.2: một VM). Xoá khi có thay đổi làm đổi bộ lọc. */
    private final AtomicReference<Facets> facets = new AtomicReference<>();
    /** Tăng mỗi lần bỏ cache: lần đọc đã bắt đầu trước đó không được cất kết quả cũ lại vào cache. */
    private final AtomicLong facetsEpoch = new AtomicLong();
    private final AppUrls urls;

    DirectoryService(JdbcClient jdbc, AuditLog audit, ObjectMapper json, PlatformSettings settings, AppUrls urls) {
        this.urls = urls;
        this.jdbc = jdbc;
        this.audit = audit;
        this.json = json;
        this.settings = settings;
    }

    DirectorySettings get(UUID centerId) {
        int maxSubjects = settings.getInt(SETTING_MAX_SUBJECTS);
        return jdbc.sql("""
                        SELECT directory_listed, directory_description, billing_country, directory_subjects, directory_blocked
                          FROM centers WHERE id = :id""")
                .param("id", centerId)
                .query((rs, i) -> new DirectorySettings(rs.getBoolean("directory_listed"), rs.getString("directory_description"),
                        rs.getString("billing_country"), subjects(rs), rs.getBoolean("directory_blocked"), maxSubjects))
                .single();
    }

    /** @throws ApiException 404 {@code CENTER_NOT_FOUND} nếu không có trung tâm thuê với id này */
    DirectoryModeration moderation(UUID centerId) {
        return jdbc.sql("SELECT directory_listed, directory_blocked FROM centers WHERE id = :id AND kind = 'CENTER'")
                .param("id", centerId)
                .query((rs, i) -> new DirectoryModeration(rs.getBoolean("directory_listed"), rs.getBoolean("directory_blocked")))
                .optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không tìm thấy trung tâm."));
    }

    /** Moov admin gỡ trung tâm khỏi danh bạ, hoặc bỏ gỡ. Lựa chọn và nội dung của trung tâm giữ nguyên; bắt buộc ghi lý do. */
    @Transactional
    DirectoryModeration block(UUID centerId, boolean blocked, String reason, UUID actorStaffId) {
        // Khoá dòng: hai Moov admin đổi cùng lúc thì nhật ký ghi đúng "từ" của từng lần (như đổi trạng thái trung tâm).
        boolean before = jdbc.sql("SELECT directory_blocked FROM centers WHERE id = :id AND kind = 'CENTER' FOR UPDATE")
                .param("id", centerId)
                .query(Boolean.class)
                .optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không tìm thấy trung tâm."));
        jdbc.sql("UPDATE centers SET directory_blocked = :blocked, updated_at = now() WHERE id = :id")
                .param("blocked", blocked).param("id", centerId).update();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("from", before);
        payload.put("to", blocked);
        payload.put("reason", reason);
        audit.record(AuditLog.ACTOR_STAFF, actorStaffId, centerId, "center.directory_block", "center", centerId.toString(), payload);
        evictFacetsAfterCommit();
        return moderation(centerId);
    }

    /** Bật mà thiếu giới thiệu thì 400 {@code DIRECTORY_INCOMPLETE}; trung tâm MOOV không có app học sinh nên không bật được. */
    @Transactional
    DirectorySettings update(CenterAccess.Context center, boolean listed, String description, List<String> subjects) {
        DirectorySettings before = get(center.centerId());
        DirectorySettings next = new DirectorySettings(listed, clean(description), before.country(), cleanSubjects(subjects), before.blocked(),
                before.maxSubjects());
        if (next.subjects().size() > next.maxSubjects()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "DIRECTORY_TOO_MANY_SUBJECTS", "Tối đa " + next.maxSubjects() + " môn học.");
        }
        if (listed && next.description() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "DIRECTORY_INCOMPLETE", "Cần giới thiệu trước khi hiển thị công khai.");
        }
        // directory_region (V22) không còn dùng, nhưng bản web trước V159 lỗi cả trang danh bạ khi gặp giá trị null: chưa có thì
        // ghi mã nước để còn lùi bản được. Bỏ dòng này cùng lúc xoá cột.
        int updated = jdbc.sql("""
                        UPDATE centers SET directory_listed = :listed, directory_description = :description,
                               directory_region = COALESCE(directory_region, billing_country),
                               directory_subjects = CAST(:subjects AS jsonb), updated_at = now()
                         WHERE id = :id AND (NOT :listed OR kind = 'CENTER')""")
                .param("listed", next.listed())
                .param("description", next.description())
                .param("subjects", write(next.subjects()))
                .param("id", center.centerId())
                .update();
        if (updated == 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "DIRECTORY_NOT_AVAILABLE", "Trung tâm này không lên danh bạ được.");
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("listedFrom", before.listed());
        payload.put("listedTo", next.listed());
        audit.record(AuditLog.ACTOR_STAFF, center.staffId(), center.centerId(), "center.directory_update", "center",
                center.centerId().toString(), payload);
        evictFacetsAfterCommit();
        return next;
    }

    /**
     * @param q,country,subject null hoặc rỗng = không lọc; {@code country} là mã ISO. So khớp không phân biệt hoa thường, và việc hạ chữ thường làm ở
     *     Postgres cho cả hai vế (Java và Postgres hạ chữ có dấu khác nhau tuỳ locale của DB). {@code q} tìm trong tên
     *     phụ huynh nhìn thấy trên thẻ (tên app, chưa đặt thì tên trung tâm) và không cần gõ dấu ({@code vn_fold}, V25:
     *     "ha noi" ra "Hà Nội"); danh sách cũng xếp theo tên đó.
     */
    @Transactional(readOnly = true)
    DirectoryPage search(String q, String country, String subject, int page, int size) {
        String name = clean(q);
        String where = VISIBLE + " " + """
                AND (CAST(:q AS text) IS NULL OR vn_fold(COALESCE(app_name, name)) LIKE vn_fold(:q) ESCAPE '\\')
                AND (CAST(:country AS text) IS NULL OR billing_country = upper(:country))
                AND (CAST(:subject AS text) IS NULL
                     OR EXISTS (SELECT 1 FROM jsonb_array_elements_text(directory_subjects) s WHERE lower(s) = lower(:subject)))""";
        String like = name == null ? null : "%" + escapeLike(name) + "%";
        String countryKey = clean(country);
        String subjectKey = clean(subject);

        int total = jdbc.sql("SELECT count(*) FROM centers WHERE " + where)
                .param("q", like).param("country", countryKey).param("subject", subjectKey)
                .query(Integer.class).single();
        List<DirectoryEntry> items = jdbc.sql("""
                        SELECT slug, COALESCE(app_name, name) AS display_name, logo_url, primary_color, directory_description,
                               billing_country, directory_subjects,
                               (SELECT d.host FROM center_domains d WHERE d.center_id = centers.id AND d.status = 'VERIFIED') AS custom_host
                          FROM centers WHERE\s""" + where + " ORDER BY lower(COALESCE(app_name, name)), id LIMIT :size OFFSET :offset")
                .param("q", like).param("country", countryKey).param("subject", subjectKey)
                .param("size", size).param("offset", (long) page * size)
                .query((rs, i) -> new DirectoryEntry(rs.getString("slug"), urls.studentOrigin(rs.getString("slug"), rs.getString("custom_host")), rs.getString("display_name"), rs.getString("logo_url"),
                        rs.getString("primary_color"), rs.getString("directory_description"), rs.getString("billing_country"), subjects(rs)))
                .list();
        Facets current = facets();
        return new DirectoryPage(items, total, page, size, current.countries(), current.subjects());
    }

    /**
     * Một trung tâm theo slug, cùng điều kiện {@link #VISIBLE} với danh sách: chưa bật, bị gỡ, MOOV, SUSPENDED, CLOSED hay
     * không có slug này đều trả rỗng (cùng một kết quả, không cho dò trung tâm nào tồn tại nhưng đang ẩn).
     */
    @Transactional(readOnly = true)
    Optional<DirectoryEntry> find(String slug) {
        return jdbc.sql("""
                        SELECT slug, COALESCE(app_name, name) AS display_name, logo_url, primary_color, directory_description,
                               billing_country, directory_subjects,
                               (SELECT d.host FROM center_domains d WHERE d.center_id = centers.id AND d.status = 'VERIFIED') AS custom_host
                          FROM centers WHERE\s""" + VISIBLE + " AND slug = :slug")
                .param("slug", slug)
                .query((rs, i) -> new DirectoryEntry(rs.getString("slug"), urls.studentOrigin(rs.getString("slug"), rs.getString("custom_host")), rs.getString("display_name"), rs.getString("logo_url"),
                        rs.getString("primary_color"), rs.getString("directory_description"), rs.getString("billing_country"), subjects(rs)))
                .optional();
    }

    /**
     * Môn học là chữ tự do do trung tâm gõ: chỉ đưa ra các giá trị nhiều trung tâm dùng nhất, để vài trung tâm rác không làm
     * đầy trang công khai. Quốc gia là mã ISO nên không cần giới hạn; trung tâm đổi quốc gia ở mục Thương hiệu thì bộ lọc trễ
     * tối đa {@link #FACETS_TTL}. Hai luồng cùng thấy cache hết hạn thì cùng tính lại: kết quả như nhau, không cần khoá.
     */
    private Facets facets() {
        Facets cached = facets.get();
        if (cached != null && cached.loadedAt().plus(FACETS_TTL).isAfter(Instant.now())) {
            return cached;
        }
        long epoch = facetsEpoch.get();
        List<String> countries = jdbc.sql("SELECT billing_country FROM centers WHERE " + VISIBLE
                        + " GROUP BY billing_country ORDER BY count(*) DESC, billing_country")
                .query(String.class).list();
        List<String> subjects = jdbc.sql("SELECT min(s) FROM centers, jsonb_array_elements_text(directory_subjects) s WHERE " + VISIBLE
                        + " GROUP BY lower(s) ORDER BY count(*) DESC, lower(s) LIMIT " + MAX_SUBJECT_FACETS)
                .query(String.class).list();
        Facets fresh = new Facets(countries, subjects, Instant.now());
        // Có lần bỏ cache xen giữa lúc đọc thì kết quả này có thể đã cũ: trả cho người gọi nhưng không cất lại.
        if (facetsEpoch.get() == epoch) {
            facets.set(fresh);
        }
        return fresh;
    }

    /** Cho test và cho thay đổi không đi qua service này (đổi trạng thái trung tâm): bỏ cache, lần đọc sau tính lại. */
    void evictFacets() {
        facetsEpoch.incrementAndGet();
        facets.set(null);
    }

    /**
     * Bỏ cache SAU khi transaction commit: bỏ trước thì một lượt đọc xen vào sẽ tính lại từ dữ liệu chưa commit và giữ
     * kết quả cũ thêm 60 giây (nhãn của trung tâm vừa bị gỡ vẫn hiện ở bộ lọc).
     */
    private void evictFacetsAfterCommit() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    evictFacets();
                }
            });
        } else {
            evictFacets();
        }
    }

    private List<String> subjects(ResultSet rs) throws SQLException {
        try {
            return json.readValue(rs.getString("directory_subjects"), STRINGS);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("directory_subjects không phải mảng chuỗi", e);
        }
    }

    private String write(List<String> subjects) {
        try {
            return json.writeValueAsString(subjects);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Bỏ khoảng trắng thừa, dòng trống và môn trùng nhau (không phân biệt hoa thường), giữ thứ tự người dùng nhập. */
    private static List<String> cleanSubjects(List<String> subjects) {
        List<String> out = new ArrayList<>();
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        for (String subject : subjects == null ? List.<String>of() : subjects) {
            String value = clean(subject);
            if (value != null && seen.add(value.toLowerCase(Locale.ROOT))) {
                out.add(value);
            }
        }
        return out;
    }

    /**
     * Chữ người dùng gõ, trước khi lưu hoặc đem so: bỏ ký tự điều khiển (Postgres từ chối 0x00 trong text và jsonb), đưa
     * về dạng NFC (để "Hà Nội" gõ trên macOS và Windows là một giá trị), cắt khoảng trắng hai đầu. Rỗng thì null.
     */
    private static String clean(String value) {
        if (value == null) {
            return null;
        }
        String text = Normalizer.normalize(value.replaceAll("\\p{Cntrl}+", " "), Normalizer.Form.NFC).trim();
        return text.isEmpty() ? null : text;
    }

    /** {@code %} và {@code _} người dùng gõ là chữ thường, không phải ký tự đại diện. */
    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
