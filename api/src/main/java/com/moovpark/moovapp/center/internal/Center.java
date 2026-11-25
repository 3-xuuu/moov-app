package com.moovpark.moovapp.center.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Chỉ ánh xạ các cột thuộc module {@code center}. Cột credit thuộc module {@code credit} (AGENTS.md) nên không ánh xạ:
 * insert bỏ qua chúng và DB dùng giá trị mặc định. {@code timezone}, {@code created_at} cũng lấy mặc định của DB.
 */
@Entity
@Table(name = "centers")
class Center {

    static final String KIND_CENTER = "CENTER";
    static final String KIND_MOOV = "MOOV";

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private String kind;

    @Column(nullable = false)
    private String slug;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false)
    private String locale;

    @Column(name = "billing_country", nullable = false, length = 2)
    private String billingCountry;

    @Column(nullable = false)
    private String status;

    @Column(name = "terms_version")
    private String termsVersion;

    @Column(name = "terms_accepted_at")
    private Instant termsAcceptedAt;

    protected Center() {
    }

    Center(String slug, String name, String locale, String billingCountry, String termsVersion) {
        this.kind = KIND_CENTER;
        this.slug = slug;
        this.name = name;
        this.locale = locale;
        this.billingCountry = billingCountry;
        this.status = "ACTIVE";
        this.termsVersion = termsVersion;
        this.termsAcceptedAt = Instant.now();
    }

    /** Bản ghi của chính Moov, dùng Studio soạn kho giáo trình (plan mục 4.8). Chỉ có một (ux_centers_single_moov). */
    static Center moov() {
        Center moov = new Center("moov", "Moov", "vi", "VN", null);
        moov.kind = KIND_MOOV;
        moov.termsAcceptedAt = null;
        return moov;
    }

    UUID getId() {
        return id;
    }
}
