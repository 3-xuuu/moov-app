package com.moovpark.moovapp.student.internal;

import com.moovpark.moovapp.shared.crypto.PiiCipher;
import com.moovpark.moovapp.student.StudentProfiles;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
class StudentProfileService implements StudentProfiles {

    private static final Logger log = LoggerFactory.getLogger(StudentProfileService.class);

    private final JdbcClient jdbc;
    private final StudentProperties properties;
    private final PiiCipher pii;

    StudentProfileService(JdbcClient jdbc, StudentProperties properties, PiiCipher pii) {
        this.pii = pii;
        this.jdbc = jdbc;
        this.properties = properties;
    }

    @Override
    public String currentTermsVersion() {
        return properties.termsVersion();
    }

    @Override
    @Transactional(readOnly = true)
    public boolean hasAcceptedCurrentTerms(UUID studentId, UUID centerId) {
        return jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM student_center_profiles
                                        WHERE student_id = :student AND center_id = :center AND terms_version = :version)""")
                .param("student", studentId).param("center", centerId).param("version", properties.termsVersion())
                .query(Boolean.class).single();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void recordConsent(UUID studentId, UUID centerId) {
        jdbc.sql("""
                        INSERT INTO student_center_profiles (student_id, center_id, terms_version, terms_accepted_at)
                        VALUES (:student, :center, :version, now())
                        ON CONFLICT (student_id, center_id) DO UPDATE
                           SET terms_version = EXCLUDED.terms_version, terms_accepted_at = EXCLUDED.terms_accepted_at""")
                .param("student", studentId).param("center", centerId).param("version", properties.termsVersion())
                .update();
    }

    @Override
    @Transactional(readOnly = true)
    public Set<UUID> unlocked(Collection<UUID> studentIds) {
        if (studentIds.isEmpty()) {
            return Set.of();
        }
        return new HashSet<>(jdbc.sql("SELECT id FROM students WHERE id IN (:ids) AND disabled_at IS NULL").param("ids", studentIds).query(UUID.class).list());
    }

    @Override
    @Transactional(readOnly = true)
    public String localeOf(UUID studentId) {
        return jdbc.sql("SELECT locale FROM students WHERE id = :id").param("id", studentId).query(String.class).optional().orElse("vi");
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, String> localesOf(Collection<UUID> studentIds) {
        Map<UUID, String> out = new HashMap<>();
        if (studentIds.isEmpty()) {
            return out;
        }
        jdbc.sql("SELECT id, locale FROM students WHERE id IN (:ids)").param("ids", studentIds)
                .query((rs, i) -> out.put(rs.getObject("id", UUID.class), rs.getString("locale")))
                .list();
        return out;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<String> displayNameOf(UUID studentId) {
        byte[] enc = jdbc.sql("SELECT display_name_enc FROM students WHERE id = :id").param("id", studentId)
                .query((rs, i) -> Optional.ofNullable(rs.getBytes(1))).optional().flatMap(value -> value).orElse(null);
        if (enc == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(pii.decrypt(FamilyService.NAME_CONTEXT, enc));
        } catch (RuntimeException e) {
            // Tên hỏng (sai khoá sau khi khôi phục DB): chỉ mất phần điền sẵn. Không ghi nguyên nhân (có thể chứa dữ liệu).
            log.warn("Không giải mã được tên hồ sơ {}, bỏ qua", studentId);
            return Optional.empty();
        }
    }
}
