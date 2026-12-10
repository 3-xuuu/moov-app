package com.moovpark.moovapp.ai.internal;

import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.text.FreeTextPolicy;
import org.springframework.http.HttpStatus;

import java.util.regex.Pattern;

/**
 * Bộ lọc câu hỏi "Hỏi Buddy" của em (K12). Câu hỏi là chữ tự do của một đứa trẻ và sẽ đi tới dịch vụ AI, nên: bỏ ký tự điều khiển và ký tự định dạng vô hình (không dùng chúng để lách bộ lọc), gộp khoảng
 * trắng, TỪ CHỐI câu mang cách liên hệ ra ngoài ({@link FreeTextPolicy#hasContact}: đường dẫn, email, tên miền, dãy số giống số điện thoại) và câu quá ngắn hay quá dài. Từ chối chứ không "xoá phần
 * nhạy cảm đi": em phải viết lại, và không có chữ nào của em tới AI khi chưa qua bộ lọc. Hàm thuần.
 *
 * <p>Cố ý chặt: {@code Button1.Click} cũng bị coi là tên miền (đuôi {@code .click}); thông báo lỗi bảo em bỏ dấu chấm. Chặn nhầm một câu hỏi tốt rẻ hơn để lọt một số điện thoại.</p>
 */
final class BuddyQuestions {

    static final int MIN_CHARS = 3;
    private static final Pattern HIDDEN = Pattern.compile("[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}]");
    private static final Pattern BLANKS = Pattern.compile("[\\s\\p{Z}]+");
    private static final Pattern LETTER_OR_DIGIT = Pattern.compile("[\\p{L}\\p{N}]");

    private BuddyQuestions() {
    }

    /**
     * @return câu hỏi đã làm sạch
     * @throws ApiException 400 {@code BUDDY_QUESTION_INVALID} (rỗng, quá ngắn hay quá dài), 400 {@code BUDDY_CONTACT_REFUSED} (có cách liên hệ)
     */
    static String clean(String raw, int maxChars) {
        if (raw == null) {
            throw invalid(maxChars);
        }
        // Xuống dòng và tab thành dấu cách TRƯỚC khi bỏ ký tự điều khiển, để "a\nb" không dính thành "ab".
        String text = BLANKS.matcher(HIDDEN.matcher(raw.replace('\n', ' ').replace('\r', ' ').replace('\t', ' ')).replaceAll("")).replaceAll(" ").strip();
        int length = text.codePointCount(0, text.length());
        if (length < MIN_CHARS || length > maxChars || !LETTER_OR_DIGIT.matcher(text).find()) {
            throw invalid(maxChars);
        }
        if (FreeTextPolicy.hasContact(text)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "BUDDY_CONTACT_REFUSED",
                    "Em đừng ghi số điện thoại, email hay đường link vào câu hỏi nhé. Hãy viết lại câu hỏi (viết Button1 Click thay vì Button1.Click).");
        }
        return text;
    }

    private static ApiException invalid(int maxChars) {
        return new ApiException(HttpStatus.BAD_REQUEST, "BUDDY_QUESTION_INVALID", "Câu hỏi cần từ " + MIN_CHARS + " đến " + maxChars + " ký tự.");
    }
}
