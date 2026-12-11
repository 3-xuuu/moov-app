package com.moovpark.moovapp.learning.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.content.PublishedCourses;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.UUID;

/**
 * Đảo câu và đáp án của một lần thi (Nhóm 12, E1). Hạt giống là id lần thi (và id bài), nên MỞ LẠI lần thi (tải lại trang, đổi máy) ra đúng thứ tự cũ mà không cần lưu thứ tự;
 * mỗi lần thi mới là một thứ tự khác. Hàm thuần, chỉ đổi thứ tự, không đổi nội dung nào.
 */
final class ExamShuffle {

    private ExamShuffle() {
    }

    static long seed(UUID attemptId) {
        return attemptId.getMostSignificantBits() ^ Long.rotateLeft(attemptId.getLeastSignificantBits(), 17);
    }

    /** Thứ tự câu trong MỘT phần. */
    static List<PublishedCourses.ExamActivity> questions(List<PublishedCourses.ExamActivity> activities, UUID attemptId) {
        List<PublishedCourses.ExamActivity> copy = new ArrayList<>(activities);
        Collections.shuffle(copy, new Random(seed(attemptId)));
        return copy;
    }

    /** Đảo đáp án của câu MCQ (thứ tự phát ra là thứ tự giáo viên soạn); loại bài khác giữ nguyên. */
    static PublishedCourses.ExamActivity options(PublishedCourses.ExamActivity activity, UUID attemptId) {
        JsonNode options = activity.content().path("options");
        if (!"MCQ".equals(activity.type()) || !options.isArray() || options.size() < 2 || !(activity.content() instanceof ObjectNode content)) {
            return activity;
        }
        List<JsonNode> shuffled = new ArrayList<>();
        options.forEach(shuffled::add);
        Collections.shuffle(shuffled, new Random(seed(attemptId) ^ activity.id().getLeastSignificantBits()));
        ObjectNode copy = content.deepCopy();
        ArrayNode array = copy.putArray("options");
        shuffled.forEach(array::add);
        return new PublishedCourses.ExamActivity(activity.id(), activity.type(), activity.title(), activity.points(), activity.section(), copy);
    }
}
