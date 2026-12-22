package com.moovpark.moovapp.certificate.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.storage.FileStorage;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/** Mẫu chứng chỉ của trung tâm: đọc, lưu, ảnh chữ ký và con dấu, chụp lúc cấp, nạp ảnh để dựng PDF. */
@Service
class CertificateTemplateService {

    static final Set<String> SLOTS = Set.of("signature", "stamp");
    private static final Pattern COLOR = Pattern.compile("#[0-9a-f]{6}");

    private final JdbcClient jdbc;
    private final FileStorage storage;
    private final CenterLookup centers;
    private final AuditLog audit;
    private final ObjectMapper json;
    private final TransactionTemplate tx;

    CertificateTemplateService(JdbcClient jdbc, FileStorage storage, CenterLookup centers, AuditLog audit, ObjectMapper json, TransactionTemplate tx) {
        this.tx = tx;
        this.jdbc = jdbc;
        this.storage = storage;
        this.centers = centers;
        this.audit = audit;
        this.json = json;
    }

    /** Mẫu đang lưu, null khi trung tâm chưa tuỳ chỉnh. */
    private CertificateTemplate stored(UUID centerId) {
        return jdbc.sql("SELECT title_en, title_vi, statement_en, statement_vi, primary_color, accent_color, show_logo, show_score, signer_name, signer_title, signature_key, stamp_key"
                        + " FROM certificate_templates WHERE center_id = :center")
                .param("center", centerId)
                .query((rs, i) -> new CertificateTemplate(rs.getString("title_en"), rs.getString("title_vi"), rs.getString("statement_en"), rs.getString("statement_vi"), rs.getString("primary_color"),
                        rs.getString("accent_color"), rs.getBoolean("show_logo"), rs.getBoolean("show_score"), rs.getString("signer_name"), rs.getString("signer_title"),
                        rs.getString("signature_key"), rs.getString("stamp_key"), null))
                .optional().orElse(null);
    }

    CertificateTemplate current(UUID centerId) {
        CertificateTemplate template = stored(centerId);
        return template == null ? CertificateTemplate.DEFAULT : template;
    }

    boolean hasLogo(UUID centerId) {
        return logoKey(centerId) != null;
    }

    /** {@code logo_url} là URL (dev: đường dẫn tương đối, prod: GCS); key trong bucket là phần từ {@code centers/<trung tâm>/}. */
    private String logoKey(UUID centerId) {
        CenterLookup.Brand brand = centers.brands(List.of(centerId)).get(centerId);
        if (brand == null || brand.logoUrl() == null) {
            return null;
        }
        int at = brand.logoUrl().indexOf("centers/" + centerId + "/");
        return at < 0 ? null : brand.logoUrl().substring(at);
    }

    /** Mẫu sẽ in: mẫu đang lưu kèm logo hiện tại. */
    CertificateTemplate withCurrentLogo(UUID centerId, CertificateTemplate template) {
        return template.showLogo() ? template.withLogo(logoKey(centerId)) : template;
    }

    /** JSON chụp vào chứng chỉ lúc cấp; null khi trung tâm chưa tuỳ chỉnh. */
    String snapshot(UUID centerId) {
        CertificateTemplate template = stored(centerId);
        if (template == null) {
            return null;
        }
        try {
            return json.writeValueAsString(withCurrentLogo(centerId, template));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    CertificateTemplate parse(String snapshot) {
        if (snapshot == null) {
            return CertificateTemplate.DEFAULT;
        }
        try {
            return json.readValue(snapshot, CertificateTemplate.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Mẫu chụp của chứng chỉ không đọc được", e);
        }
    }

    CertificatePdf.Images images(CertificateTemplate template) {
        return new CertificatePdf.Images(template.showLogo() && template.logoKey() != null ? storage.readPublic(template.logoKey()).orElse(null) : null,
                read(template.signatureKey()), read(template.stampKey()));
    }

    private byte[] read(String key) {
        if (key == null) {
            return null;
        }
        try (InputStream in = storage.openPrivate(key).orElse(InputStream.nullInputStream())) {
            byte[] bytes = in.readAllBytes();
            return bytes.length == 0 ? null : bytes;
        } catch (IOException e) {
            throw new IllegalStateException("Không đọc được ảnh chứng chỉ", e);
        }
    }

    /**
     * Dựng mẫu từ form: cắt khoảng trắng, rỗng là null (dùng mặc định), màu {@code #rrggbb}. Ảnh giữ nguyên của {@code base}.
     *
     * @throws ApiException 400 {@code INVALID_REQUEST}
     */
    CertificateTemplate from(CertificateTemplate base, CertificateTemplateController.CertificateTemplateRequest r) {
        return new CertificateTemplate(clean(r.titleEn()), clean(r.titleVi()), clean(r.statementEn()), clean(r.statementVi()), color(r.primaryColor()), color(r.accentColor()), r.showLogo(),
                r.showScore(), clean(r.signerName()), clean(r.signerTitle()), base.signatureKey(), base.stampKey(), null);
    }

    private static String clean(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static String color(String value) {
        String color = clean(value);
        if (color == null) {
            return null;
        }
        color = color.toLowerCase(Locale.ROOT);
        if (!COLOR.matcher(color).matches()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Màu phải có dạng #rrggbb.");
        }
        return color;
    }

    @Transactional
    void save(UUID centerId, UUID staffId, CertificateTemplateController.CertificateTemplateRequest request) {
        CertificateTemplate t = from(CertificateTemplate.DEFAULT, request);
        jdbc.sql("""
                        INSERT INTO certificate_templates (center_id, title_en, title_vi, statement_en, statement_vi, primary_color, accent_color, show_logo, show_score, signer_name, signer_title)
                        VALUES (:center, :titleEn, :titleVi, :statementEn, :statementVi, :primary, :accent, :logo, :score, :signer, :signerTitle)
                        ON CONFLICT (center_id) DO UPDATE SET title_en = EXCLUDED.title_en, title_vi = EXCLUDED.title_vi, statement_en = EXCLUDED.statement_en, statement_vi = EXCLUDED.statement_vi,
                            primary_color = EXCLUDED.primary_color, accent_color = EXCLUDED.accent_color, show_logo = EXCLUDED.show_logo, show_score = EXCLUDED.show_score,
                            signer_name = EXCLUDED.signer_name, signer_title = EXCLUDED.signer_title, updated_at = now()""")
                .param("center", centerId).param("titleEn", t.titleEn()).param("titleVi", t.titleVi()).param("statementEn", t.statementEn()).param("statementVi", t.statementVi())
                .param("primary", t.primaryColor()).param("accent", t.accentColor()).param("logo", t.showLogo()).param("score", t.showScore()).param("signer", t.signerName())
                .param("signerTitle", t.signerTitle()).update();
        audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "certificate.template_set", "center", centerId.toString(), Map.of());
    }

    /** @param upload null để gỡ ảnh. File cũ KHÔNG xoá: chứng chỉ đã cấp còn trỏ tới. */
    void setImage(UUID centerId, UUID staffId, String slot, byte[] upload) {
        if (!SLOTS.contains(slot)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Không tìm thấy.");
        }
        String key = null;
        if (upload != null) {
            CertificateImageProcessor.Result image = CertificateImageProcessor.process(upload);
            key = "certificates/" + centerId + "/" + slot + "-" + image.hash() + ".png";
            storage.putPrivate(key, new ByteArrayInputStream(image.png()), image.png().length, "image/png");
        }
        // Tên cột ghép từ SLOTS (hằng), không từ chữ người dùng.
        String column = slot + "_key";
        String stored = key;
        // Ảnh đã xử lý và tải lên ở trên, ngoài transaction.
        tx.executeWithoutResult(status -> {
            jdbc.sql("INSERT INTO certificate_templates (center_id, " + column + ") VALUES (:center, :key) ON CONFLICT (center_id) DO UPDATE SET " + column + " = EXCLUDED." + column + ", updated_at = now()")
                    .param("center", centerId).param("key", stored, java.sql.Types.VARCHAR).update();
            audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "certificate.template_image", "center", centerId.toString(), Map.of("slot", slot, "removed", upload == null));
        });
    }
}
