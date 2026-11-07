package com.moovpark.moovapp.report.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.code.StudentEnrollments;
import com.moovpark.moovapp.content.CourseCatalog;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.storage.FileStorage;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Yêu cầu và xem job xuất báo cáo (plan mục 4.9, 4.12, tuần 6, lát B6b). Request chỉ ghi một dòng {@code export_jobs} PENDING: file do
 * {@link ExportProcessor} dựng nền, không bao giờ trong request. Mỗi trung tâm một job đang chờ hoặc chạy ({@code ux_export_jobs_active}).
 */
@Service
class ExportService {

    static final String KIND_STUDENT_REPORT = "STUDENT_REPORT";
    private static final Duration WINDOW = Duration.ofHours(1);
    // URL tải sống ngắn: ai có URL là tải được tới lúc hết hạn, và file có dữ liệu học sinh (liên hệ dạng che, điểm).
    private static final Duration DOWNLOAD_TTL = Duration.ofMinutes(10);

    /**
     * Một job xuất.
     *
     * @param courseId null là mọi khoá; @param filter ALL, ACTIVE hoặc EXPIRED
     * @param errorCode TOO_LARGE (lọc theo khoá cho gọn) hoặc FAILED; chỉ có khi FAILED
     * @param downloadUrl chỉ có khi DONE và chưa hết hạn; sống {@code 10 phút}, gọi lại để lấy URL mới
     */
    record ExportJob(UUID id, String kind, UUID courseId, String filter, String status, Integer rowCount, Long fileBytes, Instant createdAt,
                     Instant finishedAt, Instant expiresAt, String errorCode, String downloadUrl) {
    }

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final CourseCatalog catalog;
    private final RateLimiter limiter;
    private final PlatformSettings settings;
    private final AuditLog audit;
    private final FileStorage storage;

    ExportService(JdbcClient jdbc, ObjectMapper json, CourseCatalog catalog, RateLimiter limiter, PlatformSettings settings, AuditLog audit, FileStorage storage) {
        this.jdbc = jdbc;
        this.json = json;
        this.catalog = catalog;
        this.limiter = limiter;
        this.settings = settings;
        this.audit = audit;
        this.storage = storage;
    }

    /**
     * @param courseId null là mọi khoá; có thì phải là khoá trung tâm này dạy
     * @param filter {@link StudentEnrollments#ALL}, {@link StudentEnrollments#ACTIVE} hoặc {@link StudentEnrollments#EXPIRED}
     * @throws ApiException 404 {@code COURSE_NOT_FOUND}, 409 {@code EXPORT_IN_PROGRESS}, 429 {@code RATE_LIMITED}
     */
    @Transactional
    ExportJob request(UUID centerId, UUID staffId, UUID courseId, String filter) {
        if (courseId != null && catalog.findUsable(centerId, courseId).isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Không tìm thấy khoá học.");
        }
        // Có job đang chờ hoặc chạy thì báo ngay, TRƯỚC khi tính hạn mức: bộ đếm hạn mức commit riêng, nên bấm đúp hay hỏi lại trong lúc
        // một job chạy sẽ ăn hết hạn mức của trung tâm vì những yêu cầu không tạo ra gì. Chỉ mục duy nhất vẫn là chốt cuối khi hai
        // yêu cầu đến cùng lúc.
        if (jdbc.sql("SELECT EXISTS (SELECT 1 FROM export_jobs WHERE center_id = :center AND status IN ('PENDING', 'RUNNING'))").param("center", centerId).query(Boolean.class).single()) {
            throw new ApiException(HttpStatus.CONFLICT, "EXPORT_IN_PROGRESS", "Đang có một báo cáo được dựng. Đợi nó xong rồi yêu cầu tiếp.");
        }
        limiter.check(RateLimiter.key("report-export:center", centerId.toString()), settings.getInt("report.exports_per_hour"), WINDOW);
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("courseId", courseId);
        params.put("filter", filter);
        UUID id;
        try {
            id = jdbc.sql("INSERT INTO export_jobs (center_id, requested_by, kind, params) VALUES (:center, :staff, :kind, CAST(:params AS jsonb)) RETURNING id")
                    .param("center", centerId).param("staff", staffId).param("kind", KIND_STUDENT_REPORT).param("params", text(params)).query(UUID.class).single();
        } catch (DuplicateKeyException e) {
            throw new ApiException(HttpStatus.CONFLICT, "EXPORT_IN_PROGRESS", "Đang có một báo cáo được dựng. Đợi nó xong rồi yêu cầu tiếp.");
        }
        audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "report.export_request", "export_job", id.toString(), params);
        return get(centerId, id);
    }

    /** Các job gần đây của trung tâm, mới nhất trước (tối đa 20). */
    List<ExportJob> list(UUID centerId) {
        return jdbc.sql(SELECT + " WHERE center_id = :center ORDER BY created_at DESC LIMIT 20").param("center", centerId).query(this::map).list();
    }

    /** @throws ApiException 404 {@code EXPORT_NOT_FOUND} (không có, hoặc của trung tâm khác) */
    ExportJob get(UUID centerId, UUID jobId) {
        return jdbc.sql(SELECT + " WHERE center_id = :center AND id = :id").param("center", centerId).param("id", jobId).query(this::map).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "EXPORT_NOT_FOUND", "Không tìm thấy báo cáo."));
    }

    private static final String SELECT = """
            SELECT id, kind, params::text AS params, status, row_count, file_bytes, created_at, finished_at, expires_at, error_code, file_key
              FROM export_jobs""";

    private ExportJob map(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        JsonNode params = read(rs.getString("params"));
        OffsetDateTime finished = rs.getObject("finished_at", OffsetDateTime.class);
        OffsetDateTime expires = rs.getObject("expires_at", OffsetDateTime.class);
        String status = rs.getString("status");
        // URL ký dựng ở máy này, không gọi mạng: gọi cho cả danh sách được.
        String url = "DONE".equals(status) && expires != null && expires.toInstant().isAfter(Instant.now()) ? storage.signedUrl(rs.getString("file_key"), DOWNLOAD_TTL) : null;
        return new ExportJob(rs.getObject("id", UUID.class), rs.getString("kind"), params.hasNonNull("courseId") ? UUID.fromString(params.get("courseId").asText()) : null,
                params.path("filter").asText(StudentEnrollments.ALL), status, (Integer) rs.getObject("row_count"), (Long) rs.getObject("file_bytes"),
                rs.getObject("created_at", OffsetDateTime.class).toInstant(), finished == null ? null : finished.toInstant(), expires == null ? null : expires.toInstant(),
                rs.getString("error_code"), url);
    }

    private String text(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private JsonNode read(String text) {
        try {
            return json.readTree(text);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("params của job xuất không phải JSON", e);
        }
    }
}
