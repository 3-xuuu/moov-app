package com.moovpark.moovapp.shared.web;

import jakarta.servlet.DispatcherType;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.web.ServerProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.web.filter.ForwardedHeaderFilter;

/**
 * Thay bộ lọc {@code X-Forwarded-*} mặc định của Spring Boot ({@code server.forward-headers-strategy=framework}) bằng bản chỉ
 * tin {@code X-Forwarded-*} ({@link XForwardedOnlyFilter}). Boot tự lùi khi đã có một {@code FilterRegistrationBean} kiểu
 * {@code ForwardedHeaderFilter}; thứ tự và loại dispatcher giữ như bản của Boot.
 */
@Configuration(proxyBeanMethods = false)
// Như bản của Boot: chỉ có khi chiến lược là "framework" (đặt ở application.yml).
@ConditionalOnProperty(name = "server.forward-headers-strategy", havingValue = "framework")
class ForwardedHeadersConfig {

    @Bean
    FilterRegistrationBean<ForwardedHeaderFilter> forwardedHeaderFilter(ServerProperties server) {
        ForwardedHeaderFilter filter = new XForwardedOnlyFilter();
        // Giữ cấu hình chuyển hướng tương đối mà Boot áp cho bộ lọc của nó.
        filter.setRelativeRedirects(server.getTomcat().isUseRelativeRedirects());
        FilterRegistrationBean<ForwardedHeaderFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setDispatcherTypes(DispatcherType.REQUEST, DispatcherType.ASYNC, DispatcherType.ERROR);
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }
}
