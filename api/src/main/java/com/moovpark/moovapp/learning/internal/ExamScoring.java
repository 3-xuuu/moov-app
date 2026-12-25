package com.moovpark.moovapp.learning.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.content.PublishedCourses;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Điểm thang của đề IELTS/TOEIC (B25). Hàm thuần: nhận kết quả đã lưu của lần thi (điểm thô theo phần), cấu hình của đề và điểm bài viết do giáo viên chấm, trả khối {@code scale}.
 * Tính lúc ĐỌC (không lưu): giáo viên chấm bài viết sau khi học sinh nộp, nên điểm tổng đổi theo.
 *
 * <ul>
 *   <li>Phần có bảng quy đổi: điểm thô (tổng điểm bài tập chấm được của phần) nhận điểm thang của dòng có {@code min} lớn nhất không vượt điểm thô.</li>
 *   <li>Phần không có bảng nhưng có bài viết: điểm thang là trung bình điểm giáo viên chấm các bài viết của phần (bài viết bỏ trống tính 0); chưa chấm hết thì phần "chờ chấm".
 *       IELTS: phần có đúng hai bài viết thì bài soạn sau là Task 2, tính hệ số 2. TOEIC Writing: thang 0 đến 200, điểm phần làm tròn tới bội của 10.</li>
 *   <li>Phần còn lại (ví dụ Speaking, chỉ có điểm phát âm) không quy ra điểm thang và không vào điểm tổng.</li>
 *   <li>Tổng IELTS: trung bình các phần có điểm thang, làm tròn tới 0,5 (0,25 làm tròn lên 0,5; 0,75 lên 1,0). Tổng TOEIC: cộng các phần.
 *       Còn phần chờ chấm thì chưa có điểm tổng ({@code pendingWriting}).</li>
 *   <li>{@code TOEIC_RAW} (TOEIC Viết): điểm phần và tổng là CỘNG điểm thô giáo viên chấm từng câu, kèm {@code max} là tổng điểm tối đa các bài viết; không quy ra 0 đến 200. Phần không có bài viết
 *       không vào tổng.</li>
 * </ul>
 */
final class ExamScoring {

    /** TOEIC Writing: ETS báo điểm 0 đến 200, bước 10 (Listening và Reading là 5 đến 495, đi qua bảng quy đổi). */
    static final int TOEIC_WRITING_MAX = 200;
    static final int TOEIC_WRITING_STEP = 10;

    private ExamScoring() {
    }

    /** Điểm thang của một điểm thô theo bảng (dòng có {@code min} lớn nhất không vượt điểm thô); bảng rỗng thì null. */
    static Double lookup(List<PublishedCourses.ScoreRow> rows, int raw) {
        Double score = null;
        for (PublishedCourses.ScoreRow row : rows) {
            if (row.min() <= raw) {
                score = row.score();
            }
        }
        return score;
    }

    /** Làm tròn band IELTS tới 0,5: 6,25 thành 6,5 và 6,75 thành 7,0. */
    static double roundBand(double value) {
        return Math.floor(value * 2 + 0.5) / 2;
    }

    /**
     * @param result kết quả đã lưu của lần thi ({@code sections}: pointsEarned, pointsPossible; {@code activities}: id, type, section, answered)
     * @param grades điểm giáo viên đã chấm theo id bài viết
     * @return null nếu đề không có thang điểm
     */
    static ObjectNode scale(ObjectMapper json, PublishedCourses.ExamConfig config, JsonNode result, Map<UUID, Double> grades) {
        return scale(json, config, result, grades, Map.of());
    }

    /** Như trên; {@code maxes} là điểm tối đa của từng bài viết theo id, chỉ thang {@code TOEIC_RAW} dùng (thiếu thì khối trả về không có {@code max}). */
    static ObjectNode scale(ObjectMapper json, PublishedCourses.ExamConfig config, JsonNode result, Map<UUID, Double> grades, Map<UUID, Integer> maxes) {
        if ("NONE".equals(config.scoreScale())) {
            return null;
        }
        if ("TOEIC_RAW".equals(config.scoreScale())) {
            return raw(json, result, grades, maxes);
        }
        ObjectNode out = json.createObjectNode();
        out.put("kind", config.scoreScale());
        ArrayNode sections = out.putArray("sections");
        double sum = 0;
        int scored = 0;
        boolean pending = false;
        for (JsonNode section : result.path("sections")) {
            String name = section.path("name").isTextual() ? section.get("name").asText() : null;
            ObjectNode node = sections.addObject();
            if (name != null) {
                node.put("name", name);
            }
            int raw = section.path("pointsEarned").asInt();
            node.put("raw", raw);
            node.put("possible", section.path("pointsPossible").asInt());
            Double score = null;
            boolean sectionPending = false;
            List<PublishedCourses.ScoreRow> table = name == null ? null : config.scoreTable().get(name);
            if (table != null) {
                score = lookup(table, raw);
            } else if (name != null) {
                // Thứ tự trong result là thứ tự giáo viên soạn (đảo câu chỉ áp lúc phát đề), nên bài thứ hai của một cặp IELTS là Task 2.
                List<JsonNode> writings = new ArrayList<>();
                for (JsonNode activity : result.path("activities")) {
                    if ("WRITING".equals(activity.path("type").asText()) && name.equals(activity.path("section").asText(null))) {
                        writings.add(activity);
                    }
                }
                boolean ielts = "IELTS_BAND".equals(config.scoreScale());
                double total = 0;
                int weights = 0;
                for (int i = 0; i < writings.size(); i++) {
                    JsonNode activity = writings.get(i);
                    int weight = ielts && writings.size() == 2 && i == 1 ? 2 : 1;
                    weights += weight;
                    if (!activity.path("answered").asBoolean()) {
                        continue; // bỏ trống: 0 điểm, không cần chờ chấm
                    }
                    Double grade = grades.get(UUID.fromString(activity.path("id").asText()));
                    if (grade == null) {
                        sectionPending = true;
                    } else {
                        total += weight * grade;
                    }
                }
                if (!writings.isEmpty()) {
                    if (!ielts) {
                        node.put("max", TOEIC_WRITING_MAX);
                    }
                    if (!sectionPending) {
                        double mean = total / weights;
                        score = ielts ? roundBand(mean) : Math.floor(mean / TOEIC_WRITING_STEP + 0.5) * TOEIC_WRITING_STEP;
                    }
                }
            }
            if (sectionPending) {
                node.put("pending", true);
                pending = true;
            } else if (score != null) {
                node.put("score", score);
                sum += score;
                scored++;
            }
        }
        out.put("pendingWriting", pending);
        if (!pending && scored > 0) {
            out.put("overall", "IELTS_BAND".equals(config.scoreScale()) ? roundBand(sum / scored) : sum);
        }
        return out;
    }

    private static ObjectNode raw(ObjectMapper json, JsonNode result, Map<UUID, Double> grades, Map<UUID, Integer> maxes) {
        ObjectNode out = json.createObjectNode();
        out.put("kind", "TOEIC_RAW");
        ArrayNode sections = out.putArray("sections");
        double sum = 0;
        int max = 0;
        boolean any = false;
        boolean pending = false;
        for (JsonNode section : result.path("sections")) {
            String name = section.path("name").isTextual() ? section.get("name").asText() : null;
            ObjectNode node = sections.addObject();
            if (name != null) {
                node.put("name", name);
            }
            node.put("raw", section.path("pointsEarned").asInt());
            node.put("possible", section.path("pointsPossible").asInt());
            double total = 0;
            int sectionMax = 0;
            boolean writing = false;
            boolean sectionPending = false;
            for (JsonNode activity : result.path("activities")) {
                if (!"WRITING".equals(activity.path("type").asText()) || !Objects.equals(name, activity.path("section").asText(null))) {
                    continue;
                }
                writing = true;
                UUID id = UUID.fromString(activity.path("id").asText());
                sectionMax += maxes.getOrDefault(id, 0);
                if (activity.path("answered").asBoolean()) {
                    Double grade = grades.get(id);
                    if (grade == null) {
                        sectionPending = true;
                    } else {
                        total += grade;
                    }
                }
            }
            if (!writing) {
                continue;
            }
            any = true;
            max += sectionMax;
            if (sectionMax > 0) {
                node.put("max", sectionMax);
            }
            if (sectionPending) {
                node.put("pending", true);
                pending = true;
            } else {
                node.put("score", total);
                sum += total;
            }
        }
        out.put("pendingWriting", pending);
        if (max > 0) {
            out.put("max", max);
        }
        if (any && !pending) {
            out.put("overall", sum);
        }
        return out;
    }
}
