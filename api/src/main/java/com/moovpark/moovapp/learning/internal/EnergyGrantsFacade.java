package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.learning.EnergyGrants;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

/** Cửa vào công khai của thưởng năng lượng ngoài module: trần mỗi ngày rồi {@link EnergyLedger#apply}. */
@Service
class EnergyGrantsFacade implements EnergyGrants {

    private final JdbcClient jdbc;
    private final EnergyLedger ledger;
    private final CenterLookup centers;

    EnergyGrantsFacade(JdbcClient jdbc, EnergyLedger ledger, CenterLookup centers) {
        this.jdbc = jdbc;
        this.ledger = ledger;
        this.centers = centers;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public int grantCapped(UUID studentId, UUID centerId, Source source, String idempotencyKey, int energy, int dailyCap) {
        if (energy <= 0 || dailyCap <= 0) {
            return 0;
        }
        // Dòng thống kê phải có (EnergyLedger.apply cộng vào đó) và bị khoá tới hết transaction: hai thưởng cùng lúc của một em đi lần lượt, nên phép đếm trần bên dưới đúng.
        jdbc.sql("INSERT INTO student_stats (student_id, center_id) VALUES (:student, :center) ON CONFLICT (student_id, center_id) DO NOTHING")
                .param("student", studentId).param("center", centerId).update();
        jdbc.sql("SELECT 1 FROM student_stats WHERE student_id = :student AND center_id = :center FOR UPDATE").param("student", studentId).param("center", centerId).query(Integer.class).single();
        boolean already = jdbc.sql("SELECT EXISTS (SELECT 1 FROM energy_ledger WHERE student_id = :student AND center_id = :center AND idempotency_key = :key)")
                .param("student", studentId).param("center", centerId).param("key", idempotencyKey).query(Boolean.class).single();
        if (already) {
            return 0;
        }
        ZoneId zone = centers.learningSettings(centerId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm.")).zone();
        long today = jdbc.sql("""
                        SELECT COALESCE(sum(delta), 0) FROM energy_ledger
                         WHERE student_id = :student AND center_id = :center AND kind = :kind AND created_at >= :dayStart""")
                .param("student", studentId).param("center", centerId).param("kind", source.name()).param("dayStart", LocalDate.now(zone).atStartOfDay(zone).toOffsetDateTime())
                .query(Long.class).single();
        int grant = (int) Math.min(energy, Math.max(0, dailyCap - today));
        if (grant <= 0) {
            return 0;
        }
        ledger.apply(studentId, centerId, EnergyLedger.Kind.valueOf(source.name()), grant, idempotencyKey);
        return grant;
    }
}
