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

    // Thứ có chữ số mà trung tâm viết hằng ngày: ngày, giờ, năm học, số tiền. FreeTextPolicy nối mọi chữ số cách nhau bằng dấu nên "Nghỉ 28/12/2026 - 03/01/2027"
    // hay "18:00 - 19:30, 28/12" bị coi là số điện thoại. Chỉ nhận dạng chặt (ngày, tháng, giờ có thật; không dính thêm số), phần còn lại vẫn bị kiểm.
    private static final Pattern EVERYDAY_NUMBER = Pattern.compile(
            "(?<!\\d)(?<!\\d/)(0?[1-9]|[12]\\d|3[01])/(0?[1-9]|[12]\\d|3[01])(/(19|20)?\\d{2})?(?!\\d)(?!/\\d)" // 28/12, 28/12/2026 (hay 12/28)
                    + "|(?<!\\d)(?<!\\d-)(19|20)\\d{2}-(0[1-9]|1[0-2])-(0[1-9]|[12]\\d|3[01])(?!\\d)(?!-\\d)" // 2026-12-28
                    + "|(?<!\\d)(?<!\\d:)([01]?\\d|2[0-3]):[0-5]\\d(?!\\d)(?!:\\d)" // 18:00
                    + "|(?<!\\d)(?<!\\d-)(19|20)\\d{2}\\s?[-–]\\s?(19|20)\\d{2}(?!\\d)(?!-\\d)" // 2026-2027
                    + "|(?<!\\d)(?<!\\d[.,])[1-9]\\d{0,2}([.,]\\d{3}){0,2}[.,]000(?!\\d)(?![.,]\\d)"); // 1.200.000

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
        if (!contactsAllowed) {
            // Thay bằng một chữ cái (không phải khoảng trắng) để hai số hai bên không nối vào nhau, và "28/12.com" vẫn ra tên miền.
            String checked = EVERYDAY_NUMBER.matcher(text).replaceAll("x");
            if (anyLineHasContact(checked) || anyLineHasContact(SPLIT_NUMBER.matcher(checked).replaceAll(""))) {
                return null;
            }
        }
        return text;
    }

    private static boolean anyLineHasContact(String text) {
        return text.lines().anyMatch(FreeTextPolicy::hasContact);
    }
}
