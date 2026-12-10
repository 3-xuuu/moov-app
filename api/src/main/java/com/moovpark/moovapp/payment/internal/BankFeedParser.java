package com.moovpark.moovapp.payment.internal;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Phần THUẦN của K11: đọc thân webhook của SePay hay Casso thành danh sách giao dịch chuẩn, và tìm mã đơn trong nội dung chuyển khoản. Không đụng DB hay mạng nên test không
 * cần gì. Dữ liệu từ ngoài, không tin: trường thiếu hay sai kiểu thì bỏ giao dịch đó (không ném lỗi, để webhook không nổ 500 mãi vì một dòng hỏng).
 *
 * <p>SePay: một giao dịch mỗi lần gọi ({@code id}, {@code transferType} {@code in}/{@code out}, {@code transferAmount}, {@code content}, {@code accountNumber}).
 * Casso: {@code {"error":0,"data":...}} với {@code data} là một đối tượng (V2, V3) hay mảng (kiểu cũ); {@code id}, {@code amount}, {@code description}, {@code accountNumber}
 * (V2, V3; kiểu cũ không có số tài khoản, chỉ có {@code bank_sub_acc_id} nên không so tài khoản). Casso không có trường chiều tiền: số tiền DƯƠNG là tiền vào.</p>
 */
final class BankFeedParser {

    /** Một giao dịch đã chuẩn hoá. {@code accountNumber} null nếu dịch vụ không gửi. */
    record Tx(String id, long amountVnd, boolean incoming, String content, String accountNumber) {
    }

    /** Bảng chữ của mã đơn (trùng {@code OrderService.REF_ALPHABET}): không có 0, 1, I, O nên ngân hàng và người gõ khó nhầm. */
    private static final String REF = "[23456789A-HJ-NP-Z]{6}";
    /** Nội dung đã bỏ mọi ký tự không phải chữ số hay chữ cái, nên "MOOV AB23CD", "moov-ab23cd" đều khớp (ngân hàng hay đổi hoa thường, thêm bớt khoảng trắng). */
    private static final Pattern ORDER_REF = Pattern.compile("MOOV(" + REF + ")");
    private static final int MAX_ID = 64;
    private static final int MAX_CONTENT = 400;
    private static final int MAX_TXS = 50;

    private BankFeedParser() {
    }

    static List<Tx> sepay(JsonNode body) {
        List<Tx> out = new ArrayList<>();
        if (body != null && body.isObject()) {
            long sepayAmount = amount(body.get("transferAmount"));
            add(out, text(body.get("id")), sepayAmount, sepayAmount > 0 && "in".equalsIgnoreCase(text(body.get("transferType"))), content(body.get("content"), body.get("description")),
                    text(body.get("accountNumber")));
        }
        return out;
    }

    static List<Tx> casso(JsonNode body) {
        List<Tx> out = new ArrayList<>();
        JsonNode data = body == null ? null : body.get("data");
        if (data == null) {
            return out;
        }
        if (data.isArray()) {
            for (int i = 0; i < data.size() && i < MAX_TXS; i++) {
                casso(out, data.get(i));
            }
        } else if (data.isObject()) {
            casso(out, data);
        }
        return out;
    }

    private static void casso(List<Tx> out, JsonNode item) {
        if (item == null || !item.isObject()) {
            return;
        }
        long amount = amount(item.get("amount"));
        add(out, text(item.get("id")), Math.abs(amount), amount > 0, content(item.get("description"), null), text(item.get("accountNumber")));
    }

    private static void add(List<Tx> out, String id, long amountVnd, boolean incoming, String content, String account) {
        if (id == null || id.isBlank() || id.length() > MAX_ID) {
            return;
        }
        out.add(new Tx(id, amountVnd, incoming, content, account == null || account.isBlank() ? null : account.strip()));
    }

    /** Số nguyên dương hay số thập phân không phần lẻ; sai hay âm thì 0. Casso gửi tiền ra bằng số âm: giữ dấu để {@code casso} đọc chiều. */
    private static long amount(JsonNode node) {
        if (node == null || !node.isIntegralNumber() || !node.canConvertToLong()) {
            // Số có phần lẻ (VND không có xu) là dữ liệu lạ: không coi là tiền.
            return 0;
        }
        return node.asLong();
    }

    private static String text(JsonNode node) {
        if (node == null || node.isNull() || node.isContainerNode()) {
            return null;
        }
        return node.asText();
    }

    private static String content(JsonNode first, JsonNode second) {
        String value = text(first);
        if (value == null || value.isBlank()) {
            value = text(second);
        }
        if (value == null) {
            return "";
        }
        return value.length() > MAX_CONTENT ? value.substring(0, MAX_CONTENT) : value;
    }

    /** Mã đơn trong nội dung chuyển khoản, hoặc rỗng. Lấy mã đầu tiên. */
    static Optional<String> orderRef(String content) {
        if (content == null) {
            return Optional.empty();
        }
        Matcher matcher = ORDER_REF.matcher(content.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", ""));
        return matcher.find() ? Optional.of(matcher.group(1)) : Optional.empty();
    }
}
