package com.moovpark.moovapp.learning.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.content.PublishedCourses;

import java.time.Instant;
import java.util.UUID;

/** Đổi điểm một bài nói trong kết quả đã lưu rồi tính lại các số tổng, theo đúng cách {@code ExamStore.finalizeAttempt} dựng chúng. Hàm thuần. */
final class ExamSpeakingTotals {

    private ExamSpeakingTotals() {
    }

    static void apply(ObjectNode result, UUID activityId, int score, String comment, Instant at) {
        for (JsonNode activity : result.path("activities")) {
            if (!activity.path("id").asText().equals(activityId.toString())) {
                continue;
            }
            ObjectNode node = (ObjectNode) activity;
            double before = node.path("fraction").asDouble();
            int possible = node.path("pointsPossible").asInt();
            int earnedBefore = node.path("pointsEarned").asInt();
            int earned = Math.min(possible, (int) Math.round(possible * score / 100.0));
            if (!node.has("aiFraction")) {
                node.put("aiFraction", before);
            }
            node.put("fraction", score / 100.0);
            node.put("correct", score >= 100);
            node.put("pointsEarned", earned);
            ObjectNode teacher = node.putObject("teacher");
            teacher.put("score", score);
            if (comment != null) {
                teacher.put("comment", comment);
            }
            teacher.put("gradedAt", at.toString());

            String section = node.path("section").asText("");
            for (JsonNode entry : result.path("sections")) {
                if (entry.path("name").asText("").equals(section)) {
                    ((ObjectNode) entry).put("pointsEarned", entry.path("pointsEarned").asInt() + earned - earnedBefore);
                }
            }
            result.put("correctCount", result.path("correctCount").asInt() + (score >= 100 ? 1 : 0) - (before >= 1.0 ? 1 : 0));
            if (result.has("weighted")) {
                reweigh(result);
            } else {
                result.put("pointsEarned", result.path("pointsEarned").asInt() + earned - earnedBefore);
            }
            return;
        }
    }

    /** Đề có phần thực hành: tổng là phần trăm có trọng số, lưu theo thang 10000. */
    private static void reweigh(ObjectNode result) {
        int[] theory = new int[2];
        int[] practical = new int[2];
        for (JsonNode activity : result.path("activities")) {
            if (activity.path("graded").asBoolean()) {
                int[] totals = PublishedCourses.PROJECT_TYPES.contains(activity.path("type").asText()) ? practical : theory;
                totals[0] += activity.path("pointsEarned").asInt();
                totals[1] += activity.path("pointsPossible").asInt();
            }
        }
        ObjectNode weighted = (ObjectNode) result.get("weighted");
        int weight = weighted.path("practicalWeight").asInt();
        double theoryPercent = theory[1] == 0 ? 0 : 100.0 * theory[0] / theory[1];
        double practicalPercent = practical[1] == 0 ? 0 : 100.0 * practical[0] / practical[1];
        double percent = theory[1] == 0 ? practicalPercent : (100 - weight) / 100.0 * theoryPercent + weight / 100.0 * practicalPercent;
        weighted.put("theoryPercent", Math.round(theoryPercent * 100) / 100.0);
        weighted.put("percent", Math.round(percent * 100) / 100.0);
        result.put("pointsEarned", (int) Math.round(percent * 100));
    }
}
