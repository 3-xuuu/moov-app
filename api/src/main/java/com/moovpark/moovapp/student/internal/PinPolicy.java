package com.moovpark.moovapp.student.internal;

import java.util.regex.Pattern;

/** Luật PIN phụ huynh (B16): đúng 4 số, và không phải PIN yếu mà trẻ đoán được ngay (plan GĐ2: 0000, 1234, 4 số giống nhau, dãy liền). */
final class PinPolicy {

    private static final Pattern FORMAT = Pattern.compile("\\d{4}");

    private PinPolicy() {
    }

    static boolean isFormatValid(String pin) {
        return pin != null && FORMAT.matcher(pin).matches();
    }

    /** Yếu: 4 số giống nhau (kể cả 0000), hoặc dãy tăng hay giảm dần từng bậc một (0123, 1234, ..., 6789, 3210, ..., 9876). */
    static boolean isWeak(String pin) {
        int step = pin.charAt(1) - pin.charAt(0);
        if (step < -1 || step > 1) {
            return false;
        }
        for (int i = 1; i < pin.length(); i++) {
            if (pin.charAt(i) - pin.charAt(i - 1) != step) {
                return false;
            }
        }
        return true;
    }
}
