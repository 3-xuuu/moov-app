package com.moovpark.moovapp.student;

import jakarta.servlet.http.HttpServletRequest;

import java.util.UUID;

/**
 * Cổng chế độ phụ huynh (B16). Mọi endpoint phụ huynh (module {@code family}, cài đặt) gọi {@link #requireUnlocked} ĐẦU TIÊN: phụ huynh đã nhập
 * PIN trên đúng máy này và phiên chưa hết hạn hay bị thu hồi. Phiên nằm ở DB (không phải JWT) nên đổi PIN hay bấm "Khoá" có tác dụng ngay.
 */
public interface ParentMode {

    /**
     * @return id học sinh đang đăng nhập (đã được xác thực bởi chain bảo mật học sinh)
     * @throws com.moovpark.moovapp.shared.error.ApiException 403 {@code PARENT_LOCKED} chưa mở khoá, phiên hết hạn hay đã thu hồi, hay khác máy
     */
    UUID requireUnlocked(HttpServletRequest request);
}
