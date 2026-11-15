package com.moovpark.moovapp.testsupport;

import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Set;

/**
 * Đếm câu SQL theo thread, cho test "số query không tăng theo số dòng" (AGENTS.md, mục Truy vấn và N+1). Hibernate
 * {@code Statistics} không thấy câu chạy qua {@code JdbcClient}, nên bọc {@link DataSource} của mọi context test: mỗi lần
 * tạo statement trên thread đang đếm cộng 1. MockMvc chạy request trên chính thread của test, nên đếm được cả lượt đọc của
 * bộ lọc đăng nhập (cố định mỗi request) lẫn của endpoint.
 *
 * <p>Dùng: {@code int n = QueryCounter.count(() -> mvc.perform(...))}, rồi thêm dòng và so hai lần đếm.</p>
 */
@Component
public class QueryCounter implements BeanPostProcessor {

    private static final ThreadLocal<int[]> COUNT = new ThreadLocal<>();
    private static final Set<String> STATEMENTS = Set.of("prepareStatement", "createStatement", "prepareCall");

    @FunctionalInterface
    public interface Action {
        void run() throws Exception;
    }

    /** Số câu SQL mà {@code action} chạy trên thread này. */
    public static int count(Action action) throws Exception {
        COUNT.set(new int[1]);
        try {
            action.run();
            return COUNT.get()[0];
        } finally {
            COUNT.remove();
        }
    }

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) {
        if (bean instanceof DataSource dataSource && !(bean instanceof CountingDataSource)) {
            return new CountingDataSource(dataSource);
        }
        return bean;
    }

    private static final class CountingDataSource extends DelegatingDataSource {

        CountingDataSource(DataSource target) {
            super(target);
        }

        @Override
        public Connection getConnection() throws SQLException {
            return counting(super.getConnection());
        }

        @Override
        public Connection getConnection(String username, String password) throws SQLException {
            return counting(super.getConnection(username, password));
        }
    }

    private static Connection counting(Connection target) {
        return (Connection) Proxy.newProxyInstance(QueryCounter.class.getClassLoader(), new Class<?>[]{Connection.class},
                (proxy, method, args) -> {
                    int[] count = COUNT.get();
                    if (count != null && STATEMENTS.contains(method.getName())) {
                        count[0]++;
                    }
                    try {
                        return method.invoke(target, args);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
    }
}
