package com.moovpark.moovapp.center;

import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Chặn việc theo trạng thái trung tâm (plan mục 4.10: trung tâm CLOSED không tạo mã). Cột {@code status} thuộc module
 * {@code center}, nên module khác hỏi qua đây thay vì tự đọc bảng.
 */
@Service
public class CenterStatusGuard {

    private final JdbcClient jdbc;

    CenterStatusGuard(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Khoá dòng {@code centers} tới hết transaction của người gọi, rồi đòi trạng thái ACTIVE. Moov admin đổi trạng thái
     * cùng lúc thì phải đợi, nên lô mã không lọt qua khi trung tâm vừa bị khoá.
     *
     * <p>SUSPENDED cũng chặn: bước tạo lô ở plan mục 4.7 đòi trung tâm đang ACTIVE.</p>
     *
     * @throws ApiException 409 {@code CENTER_NOT_ACTIVE}, 404 {@code CENTER_NOT_FOUND} (kể cả trung tâm MOOV: kho giáo
     *                      trình không phát mã)
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockActive(UUID centerId) {
        String status = jdbc.sql("SELECT status FROM centers WHERE id = :id AND kind = 'CENTER' FOR UPDATE")
                .param("id", centerId).query(String.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không tìm thấy trung tâm."));
        if (!"ACTIVE".equals(status)) {
            throw new ApiException(HttpStatus.CONFLICT, "CENTER_NOT_ACTIVE", "Trung tâm đang tạm khoá hoặc đã ngừng nên không tạo được mã.");
        }
    }
}
