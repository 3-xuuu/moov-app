package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Sổ năng lượng của học sinh (V41, plan GĐ2 B12). Cùng kiểu với sổ credit của trung tâm ({@code credit.LedgerService}): số dư là cột
 * {@code student_stats.energy_balance}, chỉ đổi bằng MỘT câu {@code UPDATE ... WHERE energy_balance + delta >= 0 RETURNING} trong cùng
 * transaction với một dòng {@code energy_ledger} có {@code balance_after} và {@code idempotency_key}. Không đọc số dư rồi mới ghi.
 *
 * <p>Đây là chỗ DUY NHẤT được UPDATE {@code energy_balance}: thêm nguồn thu hay tiêu thì gọi {@link #apply}, đừng viết
 * câu UPDATE ở nơi khác. Sổ chỉ ghi thêm: không UPDATE, không DELETE.</p>
 */
@Service
class EnergyLedger {

    /** Nguồn của dòng sổ; trùng với {@code ck_energy_ledger_kind}. */
    enum Kind {
        QUEST, WEEK_CHEST, MODULE_CHEST, SHOP, ARENA, REFERRAL
    }

    private final JdbcClient jdbc;

    EnergyLedger(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Đổi số dư và ghi sổ. Người gọi phải đã chiếm được sự kiện gốc bằng câu có điều kiện (nhận thưởng một lần: {@code UPDATE ... WHERE
     * claimed_at IS NULL}, {@code INSERT ... ON CONFLICT DO NOTHING}) rồi mới gọi; {@code idempotencyKey} là chốt chặn cuối nếu chỗ đó lỡ.
     *
     * @param delta khác 0; âm là tiêu
     * @param idempotencyKey gắn với sự kiện gốc, duy nhất trong (học sinh, trung tâm)
     * @return số dư sau khi đổi
     * @throws ApiException 409 {@code ENERGY_INSUFFICIENT} khi số dư không đủ trừ (hoặc chưa có dòng thống kê mà đòi trừ)
     * @throws IllegalStateException cộng cho học sinh chưa có dòng thống kê ở trung tâm này
     */
    @Transactional(propagation = Propagation.MANDATORY)
    int apply(UUID studentId, UUID centerId, Kind kind, int delta, String idempotencyKey) {
        Integer balance = jdbc.sql("""
                        UPDATE student_stats SET energy_balance = energy_balance + :delta, updated_at = now()
                         WHERE student_id = :student AND center_id = :center AND energy_balance + :delta >= 0
                        RETURNING energy_balance""")
                .param("delta", delta).param("student", studentId).param("center", centerId)
                .query(Integer.class).optional().orElse(null);
        if (balance == null) {
            // Cộng mà không khớp dòng nào: học sinh chưa có dòng thống kê ở trung tâm này, lỗi của người gọi (mọi nguồn thưởng đều sinh ra
            // từ lần học nên dòng phải có), không phải "không đủ năng lượng". Chỉ trừ mà thiếu số dư mới là lỗi nghiệp vụ.
            if (delta > 0) {
                throw new IllegalStateException("Không có student_stats để cộng năng lượng: " + studentId + " ở " + centerId);
            }
            throw new ApiException(HttpStatus.CONFLICT, "ENERGY_INSUFFICIENT", "Không đủ năng lượng.");
        }
        jdbc.sql("""
                        INSERT INTO energy_ledger (student_id, center_id, kind, delta, balance_after, idempotency_key)
                        VALUES (:student, :center, :kind, :delta, :balance, :key)""")
                .param("student", studentId).param("center", centerId).param("kind", kind.name()).param("delta", delta)
                .param("balance", balance).param("key", idempotencyKey).update();
        return balance;
    }

    /** Số dư hiện tại; 0 nếu học sinh chưa có dòng thống kê ở trung tâm này. */
    @Transactional(readOnly = true)
    int balance(UUID studentId, UUID centerId) {
        return jdbc.sql("SELECT energy_balance FROM student_stats WHERE student_id = :student AND center_id = :center")
                .param("student", studentId).param("center", centerId).query(Integer.class).optional().orElse(0);
    }
}
