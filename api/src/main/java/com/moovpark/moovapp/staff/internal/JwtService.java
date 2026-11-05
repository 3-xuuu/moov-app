package com.moovpark.moovapp.staff.internal;

import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

/** Ký access token. Token chỉ chứa id nhân sự: quyền theo trung tâm đọc từ DB mỗi request, không nhét vào token. */
@Component
class JwtService {

    /** Claim phân biệt token nhân sự với token học sinh sau này. */
    static final String TYPE_CLAIM = "typ";
    static final String TYPE_STAFF = "staff";
    /** Family của refresh token đi cùng phiên: đăng xuất hay đổi mật khẩu thu hồi family thì access token này vô hiệu ngay. */
    static final String SESSION_CLAIM = "sid";

    private final JwtEncoder encoder;
    private final StaffAuthProperties properties;

    JwtService(JwtEncoder encoder, StaffAuthProperties properties) {
        this.encoder = encoder;
        this.properties = properties;
    }

    String issueAccessToken(UUID staffUserId, UUID sessionId) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .subject(staffUserId.toString())
                .claim(TYPE_CLAIM, TYPE_STAFF)
                .claim(SESSION_CLAIM, sessionId.toString())
                .issuedAt(now)
                .expiresAt(now.plus(properties.accessTtl()))
                .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }
}
