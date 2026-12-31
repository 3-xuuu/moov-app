package com.moovpark.moovapp.student.internal;

import java.util.Locale;
import java.util.regex.Pattern;

/** Luật tên đăng nhập và mật khẩu của bé (Nhóm 19). */
final class ChildLoginPolicy {

    private static final Pattern USERNAME = Pattern.compile("[a-z][a-z0-9]{3,19}");
    /** 9 chữ số liền giống số điện thoại: tên đăng nhập hiện cho giáo viên và nằm trong thư. */
    private static final Pattern PHONE_LIKE = Pattern.compile("\\d{9,}");
    private static final Pattern PASSWORD = Pattern.compile("[0-9]{6}");

    private ChildLoginPolicy() {
    }

    static String normalize(String username) {
        return username == null ? "" : username.strip().toLowerCase(Locale.ROOT);
    }

    /** @param username đã qua {@link #normalize} */
    static boolean isValidUsername(String username) {
        return USERNAME.matcher(username).matches() && !PHONE_LIKE.matcher(username).find();
    }

    /**
     * Đúng 6 số và không phải số đoán ra ngay: dãy tăng hay giảm liền (kể cả vòng qua 0 như trên bàn phím số), lặp cặp (121212) hay lặp ba (123123). Sáu số giống nhau cũng là lặp cặp.
     */
    static boolean isStrongPassword(String password) {
        return password != null && PASSWORD.matcher(password).matches()
                && !"01234567890".contains(password) && !"09876543210".contains(password)
                && !password.substring(0, 2).repeat(3).equals(password) && !password.substring(0, 3).repeat(2).equals(password);
    }
}
