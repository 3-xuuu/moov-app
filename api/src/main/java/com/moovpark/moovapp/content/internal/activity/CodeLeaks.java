package com.moovpark.moovapp.content.internal.activity;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Chặn câu trả lời của AI Code Debugger lộ lời giải mẫu (B27, quy tắc 6 của AGENTS.md: không lộ đáp án, kể cả qua AI). AI chỉ được GIẢI THÍCH lỗi và chỉ ra dòng lỗi.
 *
 * <p>So sau khi chuẩn hoá mạnh tay: NFKC (dấu cách không ngắt, dạng chữ khác nhau), bỏ MỌI khoảng trắng ({@code total=sum(x)} và {@code total = sum( x )} là một), không phân biệt hoa
 * thường, và với lời giải thì bỏ chú thích cuối dòng ({@code # ...}, {@code // ...}). Coi là lộ khi câu trả lời chứa NGUYÊN lời giải (mọi dòng nối lại), hoặc chứa các dòng đáng kể
 * của nó: từ {@link #MIN_LINE} ký tự, không phải dòng chú thích, và KHÔNG có trong mã em đã gửi hay mã khởi đầu (AI trích lại dòng của em hay của đề để nói "dòng này sai" là chuyện
 * bình thường). Một dòng đơn lẻ không đủ khi lời giải còn nhiều dòng đáng kể: "đổi dòng này thành {@code a, b = map(int, input().split())}" là gợi ý, không phải lời giải, và chặn nó
 * sẽ hoàn credit gần như mọi lượt (lỗi hay gặp chính là gần giống một dòng của lời giải). Cần khớp ít nhất hai dòng và ít nhất một nửa số dòng đáng kể; lời giải chỉ có một dòng
 * thì khớp dòng đó là đủ.</p>
 */
public final class CodeLeaks {

    /** Dòng ngắn hơn mức này (đã bỏ khoảng trắng) quá chung chung để coi là lộ: {@code returnx}, {@code i+=1}, {@code print(x)}. */
    static final int MIN_LINE = 14;
    private static final Pattern SPACES = Pattern.compile("\\s+");
    private static final Pattern TRAILING_COMMENT = Pattern.compile("\\s*(#|//).*$");

    private CodeLeaks() {
    }

    private static String norm(String text) {
        return SPACES.matcher(Normalizer.normalize(text, Normalizer.Form.NFKC).replace('\u00A0', ' ')).replaceAll("").toLowerCase(Locale.ROOT);
    }

    /** Các dòng của mã đã chuẩn hoá, bỏ dòng trống và dòng chỉ có chú thích; chú thích cuối dòng bị cắt. */
    private static List<String> lines(String code) {
        List<String> out = new ArrayList<>();
        for (String raw : Normalizer.normalize(code == null ? "" : code, Normalizer.Form.NFKC).split("\\R")) {
            String stripped = raw.strip();
            if (stripped.isEmpty() || stripped.startsWith("#") || stripped.startsWith("//") || stripped.startsWith("/*") || stripped.startsWith("*")) {
                continue;
            }
            String line = norm(TRAILING_COMMENT.matcher(stripped).replaceAll(""));
            if (!line.isEmpty()) {
                out.add(line);
            }
        }
        return out;
    }

    /**
     * @param answer câu trả lời của AI; @param solution lời giải mẫu; @param studentCode mã em đã gửi; @param starterCode mã khởi đầu của bài (dòng của em và của đề không bị coi là lộ)
     */
    public static boolean leaks(String answer, String solution, String studentCode, String starterCode) {
        if (answer == null || answer.isBlank() || solution == null || solution.isBlank()) {
            return false;
        }
        String haystack = norm(answer);
        List<String> solutionLines = lines(solution);
        if (solutionLines.isEmpty()) {
            return false;
        }
        String known = norm(studentCode == null ? "" : studentCode) + "\n" + norm(starterCode == null ? "" : starterCode);
        List<String> knownLines = new ArrayList<>(lines(studentCode));
        knownLines.addAll(lines(starterCode));
        String whole = String.join("", solutionLines);
        if (whole.length() >= 6 && haystack.contains(whole) && !norm(studentCode == null ? "" : studentCode).contains(whole)) {
            return true;
        }
        List<String> significant = solutionLines.stream().filter(line -> line.length() >= MIN_LINE && !knownLines.contains(line) && !known.contains(line)).distinct().toList();
        long matched = significant.stream().filter(haystack::contains).count();
        if (significant.isEmpty() || matched == 0) {
            return false;
        }
        long total = solutionLines.stream().filter(line -> line.length() >= MIN_LINE).distinct().count();
        // Lời giải chỉ có MỘT dòng: khớp dòng đó là lộ. Nhiều dòng: một dòng đơn lẻ chỉ là gợi ý, cần khớp từ hai dòng và một nửa số dòng đáng kể.
        return solutionLines.size() == 1 ? matched == 1 : matched >= 2 && matched * 2 >= total;
    }
}
