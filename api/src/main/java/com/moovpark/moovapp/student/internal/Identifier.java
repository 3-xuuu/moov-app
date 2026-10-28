package com.moovpark.moovapp.student.internal;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * SĐT hoặc email học sinh đã chuẩn hoá (plan mục 4.5): SĐT về E.164, email về chữ thường. Cùng một người gõ
 * {@code 0912 345 678} hay {@code +84912345678} phải ra cùng một giá trị, nếu không blind index tra không ra tài khoản.
 */
record Identifier(Channel channel, String value) {

    enum Channel {PHONE, EMAIL}

    private static final Pattern EMAIL = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
    private static final Pattern E164 = Pattern.compile("^\\+[1-9][0-9]{7,14}$");
    /** Số Việt Nam sau +84: 9 chữ số, đầu số di động 3, 5, 7, 8, 9. */
    private static final Pattern VN_MOBILE = Pattern.compile("^\\+84[35789][0-9]{8}$");

    static Optional<Identifier> parse(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        String text = raw.trim();
        if (text.contains("@")) {
            String email = text.toLowerCase(Locale.ROOT);
            return email.length() <= 254 && EMAIL.matcher(email).matches() ? Optional.of(new Identifier(Channel.EMAIL, email)) : Optional.empty();
        }
        String digits = text.replaceAll("[\\s.\\-()]", "");
        String e164;
        if (digits.startsWith("+")) {
            e164 = digits;
        } else if (digits.startsWith("00")) {
            e164 = "+" + digits.substring(2);
        } else if (digits.startsWith("0")) {
            // Số nội địa Việt Nam: 0912345678 -> +84912345678.
            e164 = "+84" + digits.substring(1);
        } else if (digits.startsWith("84") && digits.length() == 11) {
            e164 = "+" + digits;
        } else {
            return Optional.empty();
        }
        if (!E164.matcher(e164).matches()) {
            return Optional.empty();
        }
        // Số +84 phải đúng dạng di động Việt Nam: chặn số gõ thiếu chữ số trước khi tốn một lượt gửi ZNS.
        if (e164.startsWith("+84") && !VN_MOBILE.matcher(e164).matches()) {
            return Optional.empty();
        }
        return Optional.of(new Identifier(Channel.PHONE, e164));
    }

    /** Dạng che để hiện cho chính học sinh: {@code +84•••••678}, {@code a•••@gmail.com}. */
    String masked() {
        if (channel == Channel.EMAIL) {
            int at = value.indexOf('@');
            return value.charAt(0) + "•••" + value.substring(at);
        }
        return value.substring(0, 3) + "•••••" + value.substring(value.length() - 3);
    }
}
