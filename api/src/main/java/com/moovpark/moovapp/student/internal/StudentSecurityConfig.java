package com.moovpark.moovapp.student.internal;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

/**
 * Chain riêng cho {@code /api/student/**}, đứng trước chain nhân sự. Token học sinh và token nhân sự không dùng được ở khu
 * của nhau: mỗi chain có decoder chỉ nhận đúng loại của mình.
 */
@Configuration
class StudentSecurityConfig {

    /** Gửi và nhập OTP, làm mới phiên, đăng xuất. Mọi đường dẫn khác dưới /api/student cần đăng nhập. */
    static RequestMatcher publicPaths() {
        return new OrRequestMatcher(
                new AntPathRequestMatcher("/api/student/auth/otp"),
                new AntPathRequestMatcher("/api/student/auth/otp/verify"),
                new AntPathRequestMatcher("/api/student/auth/refresh"),
                // Bé đăng nhập bằng tên, quên mật khẩu, tạo tài khoản bằng mã thẻ (Nhóm 19).
                new AntPathRequestMatcher("/api/student/auth/login"),
                new AntPathRequestMatcher("/api/student/auth/password/forgot"),
                new AntPathRequestMatcher("/api/student/auth/password/reset"),
                new AntPathRequestMatcher("/api/student/auth/register"),
                // Chọn hồ sơ con và rời gia đình: xác thực bằng cookie phiên gia đình (moov_fs), chưa có phiên học (moov_st).
                new AntPathRequestMatcher("/api/student/auth/profiles"),
                new AntPathRequestMatcher("/api/student/auth/profiles/*/select"),
                new AntPathRequestMatcher("/api/student/auth/family/leave"),
                new AntPathRequestMatcher("/api/student/auth/logout"));
    }

    @Bean
    @Order(1)
    SecurityFilterChain studentFilterChain(HttpSecurity http, StudentJwt jwt, StudentCookies cookies,
                                           AuthenticationEntryPoint entryPoint, AccessDeniedHandler deniedHandler) throws Exception {
        RequestMatcher publicPaths = publicPaths();
        http
                .securityMatcher("/api/student/**")
                .csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a -> a
                        .requestMatchers(publicPaths).permitAll()
                        .anyRequest().authenticated())
                .oauth2ResourceServer(o -> o
                        // Bỏ qua đường dẫn công khai: cookie hết hạn còn sót lại không được làm chính request đăng nhập bị 401.
                        .bearerTokenResolver(request -> publicPaths.matches(request) ? null : cookies.read(request, StudentCookies.ACCESS).orElse(null))
                        .authenticationEntryPoint(entryPoint)
                        .jwt(j -> j.decoder(jwt.decoder())))
                .exceptionHandling(e -> e.authenticationEntryPoint(entryPoint).accessDeniedHandler(deniedHandler));
        return http.build();
    }
}
