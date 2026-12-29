package com.moovpark.moovapp.inbox.internal;

import com.moovpark.moovapp.shared.text.FreeTextPolicy;

import java.util.regex.Pattern;

/**
 * Chuẩn hoá và kiểm tiêu đề, nội dung của thông báo tự soạn (V187). Chữ này hiện cho trẻ em và mang uy tín của app.
 */
final class AnnouncementText {

    static final int TITLE_MIN = 3;
    static final int TITLE_MAX = 80;
    static final int BODY_MIN = 3;
    static final int BODY_MAX = 500;

    /** Chặn chữ dài bất thường trước khi chạy biểu thức chính quy (body tới 3MB qua được Caddy). */
    private static final int RAW_MAX = 2_000;
    private static final Pattern EDGE_SPACE = Pattern.compile("^[\\p{Z}\\s]+|[\\p{Z}\\s]+$");
    // Ký tự điều khiển (trừ xuống dòng), ký tự định dạng như U+202E đảo chiều chữ (trừ U+200D ghép emoji), nửa cặp surrogate, dấu ngắt
    // dòng và ngắt đoạn Unicode.
    private static final Pattern FORBIDDEN = Pattern.compile("[\\p{Cc}\\p{Cf}\\p{Cs}\\p{Zl}\\p{Zp}&&[^\\n\\u200D]]");
    private static final Pattern LETTER_OR_DIGIT = Pattern.compile("[\\p{L}\\p{N}]");
    // Số điện thoại bẻ làm hai dòng ("0901234\n567"): nối hai dòng khi dòng trên kết thúc và dòng dưới bắt đầu bằng chữ số.
    private static final Pattern SPLIT_NUMBER = Pattern.compile("(?<=\\p{Nd})[\\p{Z}\\s]*\\n[\\p{Z}\\s]*(?=\\p{Nd})");

    // Ngày viết "28/12" hay "28/12/2026" không được nối thành "số điện thoại" khi mỗi dòng một ngày.
    private static final Pattern DATE = Pattern.compile("\\p{Nd}{1,2}/\\p{Nd}{1,2}(/\\p{Nd}{2,4})?");

    private AnnouncementText() {
    }

    /**
     * @param multiline nội dung được xuống dòng, tiêu đề thì không
     * @param contactsAllowed true cho chữ của Moov (người gửi là nhân viên Moov): được có đường dẫn. Chữ của trung tâm thì từng dòng không
     *                        được có đường dẫn, email, số điện thoại ({@link FreeTextPolicy#hasContact}; một dấu "/" như "thứ 2/4/6" vẫn được)
     * @return chữ đã cắt khoảng trắng hai đầu, xuống dòng là {@code \n}; null nếu không đạt
     */
    static String clean(String raw, int min, int max, boolean multiline, boolean contactsAllowed) {
        if (raw == null || raw.length() > RAW_MAX) {
            return null;
        }
        String text = EDGE_SPACE.matcher(raw.replace("\r\n", "\n").replace('\r', '\n')).replaceAll("");
        int length = text.codePointCount(0, text.length());
        if (length < min || length > max || FORBIDDEN.matcher(text).find() || !LETTER_OR_DIGIT.matcher(text).find()
                || (!multiline && text.indexOf('\n') >= 0)) {
            return null;
        }
        if (!contactsAllowed && (anyLineHasContact(text)
                || anyLineHasContact(SPLIT_NUMBER.matcher(DATE.matcher(text).replaceAll("-")).replaceAll("")))) {
            return null;
        }
        return text;
    }

    private static boolean anyLineHasContact(String text) {
        return text.lines().anyMatch(FreeTextPolicy::hasContact);
    }
}
