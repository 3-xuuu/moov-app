package com.moovpark.moovapp.student.internal;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Cấu hình gửi OTP qua Zalo ZNS ({@code moovapp.otp.sender=zns}, plan mục 4.5). Đường dẫn và tên trường theo tài liệu ZNS
 * và OAuth v4 của Zalo; CHƯA chạy với Zalo thật, nên đều cấu hình được để chỉnh khi đối chiếu.
 *
 * @param appId                 id ứng dụng Zalo (Zalo for Developers) gắn với OA
 * @param appSecret             khoá bí mật của ứng dụng, gửi ở header {@code secret_key} khi làm mới token
 * @param otpTemplateId         id mẫu ZNS gửi OTP đã được Zalo duyệt
 * @param otpParam              tên tham số chứa mã trong mẫu
 * @param bootstrapRefreshToken refresh token OA đầu tiên, chỉ dùng khi bảng {@code zalo_oa_tokens} chưa có dòng
 * @param developmentMode       mẫu ở chế độ phát triển: Zalo chỉ gửi tới SĐT đã thêm làm người thử
 */
@ConfigurationProperties(prefix = "moovapp.otp.zns")
record ZnsProperties(String appId,
                     String appSecret,
                     String otpTemplateId,
                     @DefaultValue("otp") String otpParam,
                     String bootstrapRefreshToken,
                     @DefaultValue("https://business.openapi.zalo.me/message/template") String apiUrl,
                     @DefaultValue("https://oauth.zaloapp.com/v4/oa/access_token") String oauthUrl,
                     @DefaultValue("false") boolean developmentMode) {
}
