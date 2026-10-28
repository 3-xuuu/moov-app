package com.moovpark.moovapp.student.internal;

import com.moovpark.moovapp.student.CurrentStudent;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

/**
 * Ký và kiểm tra access token của học sinh. Không khai báo {@code JwtEncoder}/{@code JwtDecoder} thành bean: chúng sẽ đụng
 * bean cùng kiểu của nhân sự. Token chỉ chứa id học sinh; việc máy nào đang học đọc từ DB.
 */
@Component
class StudentJwt {

    private final JwtEncoder encoder;
    private final JwtDecoder decoder;
    private final StudentProperties properties;

    StudentJwt(StudentProperties properties) {
        this.properties = properties;
        SecretKey key = new SecretKeySpec(properties.jwtSecret().getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        this.encoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
        NimbusJwtDecoder nimbus = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        OAuth2TokenValidator<Jwt> studentOnly = jwt -> CurrentStudent.TYPE_STUDENT.equals(jwt.getClaimAsString(CurrentStudent.TYPE_CLAIM))
                ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Không phải token học sinh.", null));
        nimbus.setJwtValidator(new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefault(), studentOnly));
        this.decoder = nimbus;
    }

    JwtDecoder decoder() {
        return decoder;
    }

    String issueAccessToken(UUID studentId) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .subject(studentId.toString())
                .claim(CurrentStudent.TYPE_CLAIM, CurrentStudent.TYPE_STUDENT)
                .issuedAt(now)
                .expiresAt(now.plus(properties.accessTtl()))
                .build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }
}
