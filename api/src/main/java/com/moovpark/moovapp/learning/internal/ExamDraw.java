package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.content.PublishedCourses;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * Bốc câu cho một lần thi (Nhóm 11, K5b), hàm thuần (nguồn ngẫu nhiên do người gọi đưa vào để test). Bài không có thẻ luôn có mặt; thẻ có luật "lấy n câu" thì bốc ngẫu nhiên n câu của nhóm;
 * thẻ không có luật thì lấy hết. Trả null khi đề không có luật bốc: lần thi dùng mọi bài của đề (như trước). Luật xuất bản đã bảo đảm mỗi nhóm đủ câu; nếu bản cũ lệch thì lấy hết nhóm đó.
 */
final class ExamDraw {

    private ExamDraw() {
    }

    /** @return các bài đã bốc (tập có thứ tự đề không bảo đảm: chỉ dùng để lọc), hay null nếu không có luật bốc */
    static Set<UUID> pick(PublishedCourses.ExamConfig config, List<UUID> allActivityIds, Random random) {
        PublishedCourses.ExamDraw draw = config.draw();
        if (draw != null && draw.all() != null) {
            // Bốc ngẫu nhiên cả đề (Nhóm 12): n câu bất kỳ, không cần thẻ.
            List<UUID> shuffled = new ArrayList<>(allActivityIds);
            Collections.shuffle(shuffled, random);
            return new LinkedHashSet<>(shuffled.subList(0, Math.min(draw.all(), shuffled.size())));
        }
        if (draw == null || draw.rules().isEmpty()) {
            return null;
        }
        Map<UUID, String> tags = draw.tags();
        Map<String, Integer> counts = new java.util.HashMap<>();
        draw.rules().forEach(rule -> counts.put(rule.tag(), rule.count()));
        Set<UUID> picked = new LinkedHashSet<>();
        Map<String, List<UUID>> pools = new java.util.LinkedHashMap<>();
        for (UUID id : allActivityIds) {
            String tag = tags.get(id);
            if (tag == null || !counts.containsKey(tag)) {
                picked.add(id);
            } else {
                pools.computeIfAbsent(tag, k -> new ArrayList<>()).add(id);
            }
        }
        pools.forEach((tag, pool) -> {
            List<UUID> shuffled = new ArrayList<>(pool);
            Collections.shuffle(shuffled, random);
            picked.addAll(shuffled.subList(0, Math.min(counts.get(tag), shuffled.size())));
        });
        return picked;
    }
}
