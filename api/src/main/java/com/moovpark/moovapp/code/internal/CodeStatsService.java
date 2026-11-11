package com.moovpark.moovapp.code.internal;

import com.moovpark.moovapp.code.CodeStats;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Đếm cho tổng quan Moov admin. Một câu SELECT, không tải mã nào về. */
@Service
class CodeStatsService implements CodeStats {

    private final JdbcClient jdbc;

    CodeStatsService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(readOnly = true)
    public Stats stats() {
        return jdbc.sql("""
                        SELECT (SELECT count(*) FROM code_batches) AS batches,
                               (SELECT count(*) FROM activation_codes) AS codes,
                               (SELECT count(*) FROM activation_codes WHERE status = 'ACTIVATED') AS activated""")
                .query((rs, i) -> new Stats(rs.getLong("batches"), rs.getLong("codes"), rs.getLong("activated")))
                .single();
    }
}
