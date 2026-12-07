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
 * ({@code type = text}). Không đọc id thành phần; chữ chỉ gồm một UUID (id media đặt qua khối) bị bỏ qua vì dãy số của UUID không phải số điện thoại.</p>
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
            if ("text".equals(node.path("type").asText()) && bad(node.get("value"))) {
                return new Violation(where);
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

    private static boolean bad(JsonNode value) {
        // Một khối chữ có thể mang id media (UUID) cho thuộc tính Picture hay Source: dãy số của UUID không phải số điện thoại.
        return value != null && value.isTextual() && !UUID_ONLY.matcher(value.asText().trim()).matches() && FreeTextPolicy.hasContact(value.asText());
    }
}
