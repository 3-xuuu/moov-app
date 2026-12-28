package com.moovpark.moovapp.center.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.net.URISyntaxException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Đọc và ghi `centers.privacy_policy_*` (V183). Như danh bạ, trung tâm SUSPENDED vẫn sửa và vẫn hiện: họ còn giữ dữ liệu học sinh. */
@Service
class PrivacyPolicyService {

    static final int MAX_URL = 500;
    static final int MAX_TEXT = 20_000;

    /** Nhiều nhất một trong `url`, `text` khác null; cả hai null (và `updatedAt` null) là trung tâm không có chính sách riêng. */
    record PrivacyPolicy(String url, String text, Instant updatedAt) {
    }

    private final JdbcClient jdbc;
    private final AuditLog audit;

    PrivacyPolicyService(JdbcClient jdbc, AuditLog audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    PrivacyPolicy get(UUID centerId) {
        return jdbc.sql("SELECT privacy_policy_url, privacy_policy_text, privacy_policy_updated_at FROM centers WHERE id = :id")
                .param("id", centerId)
                .query((rs, i) -> map(rs))
                .single();
    }

    /** @throws ApiException 404 {@code CENTER_NOT_FOUND}: không có trung tâm thuê với slug này (MOOV không có app học sinh) */
    PrivacyPolicy published(String slug) {
        return jdbc.sql("SELECT privacy_policy_url, privacy_policy_text, privacy_policy_updated_at FROM centers WHERE slug = :slug AND kind = 'CENTER'")
                .param("slug", slug)
                .query((rs, i) -> map(rs))
                .optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm."));
    }

    @Transactional
    PrivacyPolicy update(CenterAccess.Context center, String rawUrl, String rawText) {
        if ("MOOV".equals(center.kind())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "PRIVACY_POLICY_NOT_AVAILABLE", "Trung tâm này không có app học sinh.");
        }
        String url = rawUrl == null || rawUrl.isBlank() ? null : rawUrl.strip();
        String text = cleanText(rawText);
        if (url != null && text != null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "PRIVACY_POLICY_BOTH", "Chỉ chọn link hoặc văn bản, không gửi cả hai.");
        }
        if (url != null) {
            checkUrl(url);
        }
        boolean none = url == null && text == null;
        jdbc.sql("""
                        UPDATE centers SET privacy_policy_url = :url, privacy_policy_text = :text,
                               privacy_policy_updated_at = CASE WHEN :none THEN NULL ELSE now() END, updated_at = now()
                         WHERE id = :id""")
                .param("url", url).param("text", text).param("none", none).param("id", center.centerId())
                .update();
        // Nhật ký không chép cả văn bản: chỉ loại, link và độ dài.
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("mode", url != null ? "url" : text != null ? "text" : "none");
        if (url != null) {
            payload.put("url", url);
        }
        if (text != null) {
            payload.put("length", text.length());
        }
        audit.record(AuditLog.ACTOR_STAFF, center.staffId(), center.centerId(), "center.privacy_policy_update", "center", center.centerId().toString(), payload);
        return get(center.centerId());
    }

    /** Chữ thuần: giữ xuống dòng, bỏ ký tự điều khiển khác (Postgres từ chối 0x00), không nhận dấu ngoặc nhọn. Rỗng thì null. */
    private static String cleanText(String value) {
        if (value == null) {
            return null;
        }
        String text = value.replace("\r\n", "\n").replace('\r', '\n').replaceAll("[\\p{Cntrl}&&[^\n\t]]", "").strip();
        if (text.indexOf('<') >= 0 || text.indexOf('>') >= 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "PRIVACY_POLICY_TEXT_INVALID", "Văn bản thuần, không dùng dấu < hay >.");
        }
        if (text.codePointCount(0, text.length()) > MAX_TEXT) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "PRIVACY_POLICY_TEXT_TOO_LONG", "Văn bản tối đa 20.000 ký tự.");
        }
        return text.isEmpty() ? null : text;
    }

    /** Link đi thẳng vào thẻ {@code <a href>} ở trang của học sinh: chỉ https có tên máy, không kèm user:password. */
    private static void checkUrl(String url) {
        boolean valid = false;
        if (url.length() <= MAX_URL && url.chars().noneMatch(c -> Character.isWhitespace(c) || Character.isISOControl(c))) {
            try {
                URI uri = new URI(url);
                valid = "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null && uri.getRawUserInfo() == null;
            } catch (URISyntaxException e) {
                valid = false;
            }
        }
        if (!valid) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "PRIVACY_POLICY_URL_INVALID", "Link phải là địa chỉ https hợp lệ.");
        }
    }

    private static PrivacyPolicy map(ResultSet rs) throws SQLException {
        Timestamp at = rs.getTimestamp("privacy_policy_updated_at");
        return new PrivacyPolicy(rs.getString("privacy_policy_url"), rs.getString("privacy_policy_text"), at == null ? null : at.toInstant());
    }
}
