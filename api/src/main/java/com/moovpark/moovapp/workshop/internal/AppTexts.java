package com.moovpark.moovapp.workshop.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.moovpark.moovapp.shared.text.FreeTextPolicy;

import java.util.Iterator;
import java.util.Map;
import java.util.Set;

/**
 * Quét chữ trong dự án Xưởng App trước khi xuất bản thành app có link (E1). App của em có thể được chia sẻ bằng link, nên chữ trong đó không được mang liên hệ ra ngoài: số điện thoại, email,
 * đường dẫn, tên miền (luật {@link FreeTextPolicy#hasContact}, cùng luật bắt liên hệ với tên trung tâm hiện trong email của Moov). Dấu {@code /} đơn lẻ vô hại ("Thắng/Thua", "1/2");
 * "bit.ly/x" vẫn bị bắt vì đuôi tên miền. Nhãn chỉ có emoji hay dấu câu là ổn.
 *
 * <p>Hàm thuần, chạy trên dự án ĐÃ qua {@code AppProjects} (hình dạng đã được kiểm chặt): chỉ đọc các chỗ chữ tự do: thuộc tính chữ của thành phần ({@code Text}, {@code Hint}) và khối chữ
 * ({@code type = text}), cộng số trong khối ({@code type = num}: 9 chữ số trở lên giống số điện thoại) và chữ ghép sẵn bởi khối {@code join} của các phần HẰNG ({@code join(text "090", text "1234567")}).
 * Chữ do app TỰ GHÉP lúc chạy từ biến, ô nhập, danh sách hay phép tính thì không quét tĩnh được: đó là giới hạn có chủ đích (app LINK còn cần phụ huynh mở khoá và công tắc nền tảng, mặc định tắt).
 * Không đọc id thành phần; chữ chỉ gồm một UUID (id media đặt qua khối) bị bỏ qua vì dãy số của UUID không phải số điện thoại.</p>
 */
final class AppTexts {

    private static final java.util.regex.Pattern UUID_ONLY = java.util.regex.Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
    /** Thuộc tính của thành phần mang chữ tự do (xem {@code AppProjects.PROPS}: các thuộc tính kiểu TEXT và HINT). */
    private static final Set<String> TEXT_PROPS = Set.of("Text", "Hint");

    /** Chữ vi phạm: {@code where} chỉ chỗ để câu báo lỗi cho em biết sửa ở đâu. */
    record Violation(String where) {
    }

    private AppTexts() {
    }

    /** @return chỗ chữ đầu tiên không đạt, hoặc {@code null} nếu mọi chữ đều ổn */
    static Violation firstViolation(JsonNode design, JsonNode blocks) {
        JsonNode components = design == null ? null : design.get("components");
        if (components != null && components.isArray()) {
            for (JsonNode component : components) {
                JsonNode props = component.get("props");
                if (props == null || !props.isObject()) {
                    continue;
                }
                String id = component.path("id").asText("?");
                for (Iterator<Map.Entry<String, JsonNode>> it = props.fields(); it.hasNext(); ) {
                    Map.Entry<String, JsonNode> entry = it.next();
                    if (TEXT_PROPS.contains(entry.getKey()) && bad(entry.getValue())) {
                        return new Violation(id + "." + entry.getKey());
                    }
                }
            }
        }
        return blocks == null ? null : walk(blocks, "khối chữ");
    }

    private static Violation walk(JsonNode node, String where) {
        if (node.isObject()) {
            String type = node.path("type").asText();
            if ("text".equals(type) && bad(node.get("value"))) {
                return new Violation(where);
            }
            if ("num".equals(type) && node.path("value").isNumber() && FreeTextPolicy.hasContact(plain(node.get("value")))) {
                return new Violation("khối số");
            }
            if ("join".equals(type) && joinedConstantsBad(node.path("parts"))) {
                return new Violation("khối nối chữ");
            }
            for (Iterator<JsonNode> it = node.elements(); it.hasNext(); ) {
                Violation found = walk(it.next(), where);
                if (found != null) {
                    return found;
                }
            }
        } else if (node.isArray()) {
            for (JsonNode child : node) {
                Violation found = walk(child, where);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /** Nối các phần HẰNG liên tiếp của một khối {@code join} (chữ, số) rồi quét từng đoạn; phần không hằng (biến, thuộc tính...) cắt đoạn. */
    private static boolean joinedConstantsBad(JsonNode parts) {
        StringBuilder run = new StringBuilder();
        if (parts == null || !parts.isArray()) {
            return false;
        }
        for (JsonNode part : parts) {
            String type = part.path("type").asText();
            if ("text".equals(type) && part.path("value").isTextual() && !UUID_ONLY.matcher(part.path("value").asText().trim()).matches()) {
                run.append(part.path("value").asText());
            } else if ("num".equals(type) && part.path("value").isNumber()) {
                run.append(plain(part.get("value")));
            } else {
                if (FreeTextPolicy.hasContact(run.toString())) {
                    return true;
                }
                run.setLength(0);
            }
        }
        return FreeTextPolicy.hasContact(run.toString());
    }

    /** Số viết thường, không dạng khoa học ("1.2E10"): số nguyên là chuỗi chữ số. */
    private static String plain(JsonNode number) {
        return number.isIntegralNumber() ? Long.toString(number.asLong()) : number.decimalValue().toPlainString();
    }

    private static boolean bad(JsonNode value) {
        // Một khối chữ có thể mang id media (UUID) cho thuộc tính Picture hay Source: dãy số của UUID không phải số điện thoại.
        return value != null && value.isTextual() && !UUID_ONLY.matcher(value.asText().trim()).matches() && FreeTextPolicy.hasContact(value.asText());
    }
}
