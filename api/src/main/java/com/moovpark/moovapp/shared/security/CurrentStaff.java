package com.moovpark.moovapp.shared.security;

import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Nhân sự đang đăng nhập (chủ trung tâm, giáo viên, Moov admin). Nằm trong {@code shared} (chỉ đọc SecurityContext) để
 * mọi module lấy được người thao tác mà không phải phụ thuộc module {@code staff}.
 *
 * <p>Id lấy từ {@code subject} của JWT. Subject là id, không phải email: email đổi được, id thì không.</p>
 */
@Component
public class CurrentStaff {

    public UUID requireId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof JwtAuthenticationToken jwt) {
            return UUID.fromString(jwt.getToken().getSubject());
        }
        throw new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Cần đăng nhập.");
    }
}
