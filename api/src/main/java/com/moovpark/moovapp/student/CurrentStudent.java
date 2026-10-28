package com.moovpark.moovapp.student;

import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Học sinh đang đăng nhập (đường dẫn {@code /api/student/**}). Chỉ nhận token loại {@code student}: chain bảo mật của khu
 * này từ chối token nhân sự, và ngược lại, nên một loại token không dùng được ở khu của loại kia.
 */
@Component
public class CurrentStudent {

    /** Claim phân biệt token học sinh với token nhân sự (staff/internal/JwtService.TYPE_CLAIM). */
    public static final String TYPE_CLAIM = "typ";
    public static final String TYPE_STUDENT = "student";

    public UUID requireId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof JwtAuthenticationToken jwt && TYPE_STUDENT.equals(jwt.getToken().getClaimAsString(TYPE_CLAIM))) {
            return UUID.fromString(jwt.getToken().getSubject());
        }
        throw new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Cần đăng nhập.");
    }
}
