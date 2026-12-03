package com.moovpark.moovapp.student.internal;

import com.moovpark.moovapp.student.StudentProfiles;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
class StudentProfileService implements StudentProfiles {

    private final JdbcClient jdbc;
    private final StudentProperties properties;

    StudentProfileService(JdbcClient jdbc, StudentProperties properties) {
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
    public String localeOf(UUID studentId) {
        return jdbc.sql("SELECT locale FROM students WHERE id = :id").param("id", studentId).query(String.class).optional().orElse("vi");
    }
}
