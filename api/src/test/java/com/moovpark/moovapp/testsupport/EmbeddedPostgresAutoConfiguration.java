package com.moovpark.moovapp.testsupport;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import javax.sql.DataSource;
import java.io.IOException;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Postgres thật cho mọi test có Spring context (copy từ moovpark-backend).
 *
 * <p>Một server nhúng cho cả JVM. Mỗi Spring context nhận một database riêng
 * ({@code moovapp_test_N}), Flyway dựng schema bằng đúng migration thật.</p>
 *
 * <p>Đăng ký qua {@code META-INF/spring/...AutoConfiguration.imports} (test classpath)
 * và chạy trước {@link DataSourceAutoConfiguration}, nên {@code spring.datasource.*}
 * không có tác dụng trong test.</p>
 */
@AutoConfiguration(before = DataSourceAutoConfiguration.class)
public class EmbeddedPostgresAutoConfiguration {

    private static final AtomicInteger DB_SEQ = new AtomicInteger();
    private static volatile EmbeddedPostgres SERVER;

    private static EmbeddedPostgres server() throws IOException {
        if (SERVER == null) {
            synchronized (EmbeddedPostgresAutoConfiguration.class) {
                if (SERVER == null) {
                    SERVER = EmbeddedPostgres.builder().start();
                }
            }
        }
        return SERVER;
    }

    @Bean
    @Primary
    public DataSource dataSource() throws IOException, SQLException {
        EmbeddedPostgres pg = server();
        String dbName = "moovapp_test_" + DB_SEQ.incrementAndGet();
        try (Connection c = pg.getPostgresDatabase().getConnection();
             Statement st = c.createStatement()) {
            st.execute("CREATE DATABASE " + dbName);
        }
        return pg.getDatabase("postgres", dbName);
    }
}
