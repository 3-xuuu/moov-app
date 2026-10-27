package com.moovpark.moovapp.testsupport;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.web.SecurityFilterChain;

/** Cho phép mọi người gọi {@code /api/test/**} (endpoint giả của test), để test không cần đăng nhập. */
@Configuration
public class TestSecurityConfig {

    @Bean
    @Order(0)
    SecurityFilterChain testEndpoints(HttpSecurity http) throws Exception {
        http.securityMatcher("/api/test/**")
                .csrf(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(a -> a.anyRequest().permitAll());
        return http.build();
    }
}
