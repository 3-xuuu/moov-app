package com.moovpark.moovapp.shared.text;

import java.text.Normalizer;
import java.util.regex.Pattern;

/**
 * Kiểm tra văn bản tự do của người dùng sẽ hiện trong email gửi từ địa chỉ của Moov (tên trung tâm, tên người phụ trách, tên người
 * được mời; rà soát bảo mật 16/11). Email escape HTML nên không chèn được mã, nhưng một cái tên vẫn viết được câu lừa đảo
 * ("Moov: tài khoản bị khoá, gọi 0901...") mượn uy tín của người gửi. Ở đây chỉ nâng chi phí của việc đó: không đường dẫn, email,
 * tên miền, dãy số giống số điện thoại, hay ký tự ẩn. Không thể chặn hết mọi cách viết, nên email còn có dòng chú thích rằng tên
 * không được Moov xác minh.
 *
 * <p>Kiểm tra trên bản NFKC (chữ số và dấu chấm toàn chiều rộng "０９０１" thành ASCII), nhưng giữ nguyên chữ người dùng gõ.</p>
 */
public final class FreeTextPolicy {

    // Ký tự điều khiển (kể cả U+0085), ký tự định dạng như U+202E (đảo chiều chữ), và dấu ngắt dòng, ngắt đoạn Unicode.
    private static final Pattern INVISIBLE = Pattern.compile("[\\p{Cf}\\p{Zl}\\p{Zp}]");
    private static final Pattern HIDDEN = Pattern.compile("[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}]");
    // Đường dẫn, email, "/" và "\" (bit.ly/x), và tên miền đuôi thông dụng. Không bắt mọi dấu chấm: "Mr.Smith" là tên hợp lệ.
    private static final Pattern LINK_LIKE = Pattern.compile("(?i)(https?:|www\\.|@|[/\\\\]|"
            + "\\b[\\p{L}\\p{N}-]+\\.(com|net|org|vn|info|biz|xyz|me|io|app|edu|gov|co|tv|cc|ly|link|shop|store|online|site|top|club|vip|pro|dev|page|live|tech|click|ink|one)\\b)");
    // CỐ Ý chặt: nhãn viết liền như "Thắng.Thua/Hòa" cũng bị coi là liên kết (không phân biệt được với "Discord.GG/abc"); văn bản này hiện cho trẻ em, nên chấp nhận chặn nhầm và để người dùng thêm dấu cách.
    // "discord.gg/abc", "foo.ru/x": tên miền đuôi LẠ ngay trước dấu "/" hay "\\" vẫn là đường dẫn. Kiểm TRƯỚC khi đổi dấu gạch chéo thành khoảng trắng (nếu không "gg/abc" không còn dấu hiệu nào).
    private static final Pattern DOMAIN_PATH = Pattern.compile("[\\p{L}\\p{N}-]+(?:\\.[\\p{L}\\p{N}-]+)*\\.\\p{L}{2,}[/\\\\]");
    // Giữa các chữ số có dấu cách, chấm, phẩy, gạch, ngoặc...: "0901 234 567", "0901,234,567", "(090)1234567" vẫn là một số điện thoại.
    private static final Pattern DIGIT_SEPARATORS = Pattern.compile("(?<=\\p{Nd})[\\s.,;:'\\-–—_/\\\\()\\[\\]·•]+(?=\\p{Nd})");
    private static final Pattern PHONE_LIKE = Pattern.compile("\\p{Nd}{9,}");
    private static final Pattern EDGE_SPACE = Pattern.compile("^[\\p{Z}\\s]+|[\\p{Z}\\s]+$");
    private static final Pattern LETTER_OR_DIGIT = Pattern.compile("[\\p{L}\\p{N}]");

    private FreeTextPolicy() {
    }

    /**
     * Chữ có mang cách liên hệ ra ngoài không: đường dẫn, email, tên miền, dãy số giống số điện thoại (cùng luật và cùng cách chuẩn hoá NFKC với {@link #accept}). KHÔNG đòi có chữ cái và KHÔNG cấm ký tự
     * định dạng, nên nhãn chỉ có emoji hay dấu câu vẫn ổn: dùng cho chữ do em gõ trong app của em, nơi chỉ cần chặn đường liên lạc. Dấu {@code /} và {@code \} đơn lẻ không bị tính.
     */
    public static boolean hasContact(String raw) {
        if (raw == null) {
            return false;
        }
        // Bỏ ký tự định dạng vô hình (U+200B, U+2060, U+00AD...) và ngắt dòng Unicode TRƯỚC khi so: chèn chúng giữa các chữ số hay giữa tên miền ("0901\u200b234\u200b567", "bit.\u200bly") không được
        // qua mặt bộ lọc. Bỏ chứ không từ chối như `accept`, để chuỗi emoji ghép bằng ZWJ vẫn qua.
        String unslashed = INVISIBLE.matcher(Normalizer.normalize(raw, Normalizer.Form.NFKC)).replaceAll("").replace('。', '.');
        if (DOMAIN_PATH.matcher(unslashed).find()) {
            return true;
        }
        String checked = unslashed.replace('/', ' ').replace('\\', ' ');
        return LINK_LIKE.matcher(checked).find() || PHONE_LIKE.matcher(DIGIT_SEPARATORS.matcher(checked).replaceAll("")).find();
    }

    /** @return chữ đã cắt khoảng trắng đầu cuối (kể cả NBSP U+00A0 và U+3000), hoặc {@code null} nếu không đạt */
    public static String accept(String raw, int minLength, int maxLength) {
        if (raw == null) {
            return null;
        }
        // Cắt khoảng trắng đầu cuối kể cả NBSP (U+00A0) mà String.strip() giữ lại: \p{Z} là mọi ký tự phân cách Unicode.
        String text = EDGE_SPACE.matcher(raw).replaceAll("");
        int length = text.codePointCount(0, text.length());
        if (length < minLength || length > maxLength || !LETTER_OR_DIGIT.matcher(text).find()) {
            return null;
        }
        // U+3002 (dấu chấm CJK) không có dạng tương thích ASCII trong NFKC.
        String checked = Normalizer.normalize(text, Normalizer.Form.NFKC).replace('。', '.');
        if (HIDDEN.matcher(checked).find() || LINK_LIKE.matcher(checked).find()
                || PHONE_LIKE.matcher(DIGIT_SEPARATORS.matcher(checked).replaceAll("")).find()) {
            return null;
        }
        return text;
    }
}
