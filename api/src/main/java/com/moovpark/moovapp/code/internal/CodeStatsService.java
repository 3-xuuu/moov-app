package com.moovpark.moovapp.code.internal;

import com.moovpark.moovapp.code.CodeStats;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.ZoneOffset;

/** Đếm cho tổng quan Moov admin. Một câu SELECT, không tải mã nào về. */
@Service
class CodeStatsService implements CodeStats {

    private final JdbcClient jdbc;

    CodeStatsService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(readOnly = true)
    public Stats stats(Instant since) {
        // Quét cả bảng: chỉ Moov admin mở, vài lần mỗi ngày. Khi bảng lớn thì cộng dồn vào bảng thống kê.
        return jdbc.sql("""
                        SELECT (SELECT count(*) FROM code_batches) AS batches,
                               (SELECT count(*) FROM activation_codes) AS codes,
                               (SELECT COALESCE(SUM(quantity), 0) FROM code_batches WHERE created_at >= :since) AS codes_since,
                               (SELECT count(*) FROM activation_codes WHERE status = 'ACTIVATED') AS activated,
                               (SELECT count(DISTINCT student_id) FROM enrollments WHERE access_end > now()) AS learning""")
                .param("since", since.atOffset(ZoneOffset.UTC))
                .query((rs, i) -> new Stats(rs.getLong("batches"), rs.getLong("codes"), rs.getLong("codes_since"),
                        rs.getLong("activated"), rs.getLong("learning")))
                .single();
    }
}
