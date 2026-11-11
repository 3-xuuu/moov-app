package com.moovpark.moovapp.student.internal;

import com.moovpark.moovapp.student.StudentStats;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class StudentStatsService implements StudentStats {

    private final JdbcClient jdbc;

    StudentStatsService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(readOnly = true)
    public long countStudents() {
        return jdbc.sql("SELECT count(*) FROM students").query(Long.class).single();
    }
}
