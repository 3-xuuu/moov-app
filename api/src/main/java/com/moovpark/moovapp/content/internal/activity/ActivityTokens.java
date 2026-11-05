package com.moovpark.moovapp.content.internal.activity;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;
import java.util.UUID;

/**
 * Id "mờ" cho học sinh của các mục MATCH và ORDER. Id do giáo viên đặt (p1, i1...) KHÔNG được gửi cho học sinh: đáp án của
 * MATCH là "cặp nào đi với cặp nào", và nếu vế trái và vế phải cùng mang id của cặp thì học sinh nối theo id là đúng hết;
 * id của ORDER thì có thể được đặt theo thứ tự đúng.
 *
 * <p>Token = HMAC(khoá của server, mục đích | bản xuất bản | bài tập | id mục). Tính lại được ở server khi chấm điểm mà không
 * cần lưu gì (chạy được trên nhiều instance api). "Mục đích" khác nhau cho vế trái và vế phải của cùng một cặp, nên hai
 * token của một cặp không liên quan gì tới nhau. Khoá suy ra từ khoá ký JWT của api bằng một nhãn riêng, nên không phải
 * quản lý thêm một bí mật; đổi khoá chỉ làm các bài đang mở dở phải tải lại.</p>
 */
@Component
public class ActivityTokens {

    /** Mục đích của token: vế trái và vế phải của MATCH, mục của ORDER. */
    public static final String MATCH_LEFT = "ML";
    public static final String MATCH_RIGHT = "MR";
    public static final String ORDER_ITEM = "OI";

    private static final String KEY_LABEL = "moov-activity-tokens-v1";

    private final SecretKeySpec key;

    ActivityTokens(@Value("${moovapp.auth.jwt-secret}") String secret) {
        this.key = new SecretKeySpec(hmac(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"), KEY_LABEL), "HmacSHA256");
    }

    /** 16 ký tự (96 bit): đủ để không đoán được, ngắn để không làm phình dữ liệu bài. */
    public String token(String purpose, UUID versionId, UUID activityId, String itemId) {
        byte[] tag = hmac(key, purpose + "|" + versionId + "|" + activityId + "|" + itemId);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(tag).substring(0, 16);
    }

    private static byte[] hmac(SecretKeySpec key, String message) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(key);
            return mac.doFinal(message.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Không tính được HMAC", e);
        }
    }
}
