package com.moovpark.moovapp.student.internal;

import com.moovpark.moovapp.student.StudentStats;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.ZoneOffset;

@Service
class StudentStatsService implements StudentStats {

    private final JdbcClient jdbc;

    StudentStatsService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(readOnly = true)
    public Counts countStudents(Instant since) {
        return jdbc.sql("SELECT count(*) AS total, count(*) FILTER (WHERE created_at >= :since) AS since FROM students")
                .param("since", since.atOffset(ZoneOffset.UTC))
                .query((rs, i) -> new Counts(rs.getLong("total"), rs.getLong("since")))
                .single();
    }
}
