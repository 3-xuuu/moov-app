package com.moovpark.moovapp.staff.internal;

import com.moovpark.moovapp.shared.web.ProblemResponseWriter;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;

/**
 * Mặc định mọi đường dẫn cần đăng nhập; chỉ {@link #publicPaths()} là công khai.
 * Không phiên (stateless), không form login, không CSRF của Spring: CSRF do {@code OriginCheckFilter} lo.
 */
@Configuration
@EnableWebSecurity
class SecurityConfig {

    /** Đăng nhập, refresh, đăng xuất, quên/đặt mật khẩu, nhận lời mời, health, thông tin công khai của trung tâm, OpenAPI (chỉ có ở dev). */
    static RequestMatcher publicPaths() {
        return new OrRequestMatcher(
                new AntPathRequestMatcher("/api/health/**"),
                new AntPathRequestMatcher("/api/auth/login"),
                new AntPathRequestMatcher("/api/auth/refresh"),
                new AntPathRequestMatcher("/api/auth/logout"),
                new AntPathRequestMatcher("/api/auth/forgot-password"),
                new AntPathRequestMatcher("/api/auth/set-password"),
                new AntPathRequestMatcher("/api/auth/accept-invite"),
                new AntPathRequestMatcher("/api/public/**"),
                // Câu hỏi `ask` của Caddy cho tên miền riêng (C5): ngoài /api nên không tới từ internet, và controller tự chặn nguồn không nội bộ.
                new AntPathRequestMatcher("/internal/domains/ask"),
                new AntPathRequestMatcher("/v3/api-docs/**"));
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, CookieBearerTokenResolver tokenResolver,
                                            AuthenticationEntryPoint entryPoint, AccessDeniedHandler deniedHandler,
                                            JwtDecoder decoder, StaffAuthenticationConverter converter) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a -> a
                        .requestMatchers(publicPaths()).permitAll()
                        // Một chỗ duy nhất quy định ai vào được khu Moov admin; controller không tự kiểm tra lại.
                        .requestMatchers("/api/moov-admin/**").hasRole("MOOV_ADMIN")
                        .anyRequest().authenticated())
                .oauth2ResourceServer(o -> o
                        .bearerTokenResolver(tokenResolver)
                        .authenticationEntryPoint(entryPoint)
                        .jwt(j -> j.decoder(decoder).jwtAuthenticationConverter(converter)))
                .exceptionHandling(e -> e.authenticationEntryPoint(entryPoint).accessDeniedHandler(deniedHandler));
        return http.build();
    }

    @Bean
    AuthenticationEntryPoint authenticationEntryPoint(ProblemResponseWriter problems) {
        return (request, response, ex) ->
                problems.write(response, HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Cần đăng nhập.");
    }

    @Bean
    AccessDeniedHandler accessDeniedHandler(ProblemResponseWriter problems) {
        return (request, response, ex) ->
                problems.write(response, HttpStatus.FORBIDDEN, "FORBIDDEN", "Không đủ quyền.");
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    SecretKey jwtKey(StaffAuthProperties properties) {
        return new SecretKeySpec(properties.jwtSecret().getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    @Bean
    JwtEncoder jwtEncoder(SecretKey jwtKey) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(jwtKey));
    }

    @Bean
    JwtDecoder jwtDecoder(SecretKey jwtKey) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(jwtKey).macAlgorithm(MacAlgorithm.HS256).build();
        OAuth2TokenValidator<Jwt> staffOnly = jwt -> JwtService.TYPE_STAFF.equals(jwt.getClaimAsString(JwtService.TYPE_CLAIM))
                ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Không phải token nhân sự.", null));
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefault(), staffOnly));
        return decoder;
    }
}
