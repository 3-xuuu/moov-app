package com.moovpark.moovapp.student.internal;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Email học sinh đã chuẩn hoá (chữ thường, bỏ khoảng trắng hai đầu): cùng một người gõ hoa hay thường phải ra cùng một giá trị,
 * nếu không blind index tra không ra tài khoản.
 *
 * <p>Từ 19/11 học sinh chỉ đăng nhập bằng email (plan GĐ2, Lát 0). {@link Channel#PHONE} chỉ còn để đọc và che tài khoản cũ có
 * cột {@code students.phone_*}; không còn đường nào tạo tài khoản hay gửi OTP theo SĐT.</p>
 */
record Identifier(Channel channel, String value) {

    enum Channel {PHONE, EMAIL}

    private static final Pattern EMAIL = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");

    static Optional<Identifier> parseEmail(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        String email = raw.trim().toLowerCase(Locale.ROOT);
        return email.length() <= 254 && EMAIL.matcher(email).matches() ? Optional.of(new Identifier(Channel.EMAIL, email)) : Optional.empty();
    }

    /** Dạng che để hiện cho chính học sinh: {@code a•••@gmail.com}, tài khoản SĐT cũ {@code +84•••••678}. */
    String masked() {
        if (channel == Channel.EMAIL) {
            int at = value.indexOf('@');
            return value.charAt(0) + "•••" + value.substring(at);
        }
        return value.substring(0, 3) + "•••••" + value.substring(value.length() - 3);
    }
}
