package com.moovpark.moovapp.staff.internal;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.AbstractOAuth2TokenAuthenticationToken;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * Biến JWT hợp lệ thành người dùng đăng nhập, và hỏi DB mỗi request:
 * <ul>
 *   <li>Tài khoản không còn hoặc bị khoá thì token coi như vô hiệu ngay, không đợi token hết hạn (15 phút).</li>
 *   <li>Phiên (claim {@code sid}) bị thu hồi bởi đăng xuất hoặc đổi mật khẩu thì token vô hiệu ngay. Token không có {@code sid}
 *       (cấp trước khi có claim này) bị từ chối: trình duyệt tự refresh và nhận token mới.</li>
 *   <li>Quyền {@code ROLE_MOOV_ADMIN} lấy từ {@code platform_role} trong DB, không nằm trong token: thu quyền có tác dụng ngay.</li>
 * </ul>
 * Quyền theo từng trung tâm (OWNER, TEACHER) kiểm tra ở nơi dùng, vì phụ thuộc trung tâm của request.
 */
@Component
class StaffAuthenticationConverter implements Converter<Jwt, AbstractOAuth2TokenAuthenticationToken<Jwt>> {

    private final StaffUserRepository users;
    private final RefreshTokenService refreshTokens;

    StaffAuthenticationConverter(StaffUserRepository users, RefreshTokenService refreshTokens) {
        this.users = users;
        this.refreshTokens = refreshTokens;
    }

    @Override
    public JwtAuthenticationToken convert(Jwt jwt) {
        String session = jwt.getClaimAsString(JwtService.SESSION_CLAIM);
        UUID sessionId;
        try {
            sessionId = UUID.fromString(session);
        } catch (RuntimeException e) {
            throw new InvalidBearerTokenException("Phiên đăng nhập không hợp lệ.");
        }
        if (refreshTokens.isRevoked(sessionId)) {
            throw new InvalidBearerTokenException("Phiên đăng nhập đã kết thúc.");
        }
        StaffUser user = users.findById(UUID.fromString(jwt.getSubject()))
                .filter(found -> !found.isDisabled())
                .orElseThrow(() -> new InvalidBearerTokenException("Tài khoản không còn hiệu lực."));
        List<GrantedAuthority> authorities = "MOOV_ADMIN".equals(user.getPlatformRole())
                ? List.of(new SimpleGrantedAuthority("ROLE_MOOV_ADMIN"))
                : List.of();
        return new JwtAuthenticationToken(jwt, authorities, jwt.getSubject());
    }
}
