package com.moovpark.moovapp.learning;

import java.util.Map;
import com.fasterxml.jackson.databind.JsonNode;
import com.moovpark.moovapp.content.WritingGuide;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** API công khai của module {@code learning}: bài viết đã nộp trong đề thi, cho module {@code ai} chấm nháp. */
public interface ExamWritings {

    /** @param studentId chỉ để xét cài đặt phụ huynh, KHÔNG gửi ra ngoài; @param prompt đề bài đã bỏ đáp án (null nếu không đọc được đề); @param text bài em viết; @param guide cài đặt AI chấm của bài, null nếu giáo viên chưa cài; @param siblingText câu viết còn lại của cùng em trong lần thi (Movers), null nếu không có đúng một câu; @param teacherPercent điểm giáo viên đã chấm, chỉ khi đề không đặt thang, tức điểm 0 đến 100 (kể cả điểm quy từ tiêu chí Cambridge; IELTS, TOEIC không so được) */
    record Writing(UUID studentId, JsonNode prompt, String text, WritingGuide guide, String siblingText, Double teacherPercent) {
    }

    /** Rỗng nếu lần thi của trung tâm khác, chưa nộp, hay bài không phải bài viết đã trả lời. */
    Optional<Writing> find(UUID centerId, UUID attemptId, UUID activityId);

    /**
     * Số bài viết chờ chấm chưa báo cho giáo viên, theo trung tâm; gọi là đánh dấu đã báo (mọi lần thi đã nộp, kể cả lần không có bài viết).
     * Gọi trong transaction của job gộp thư.
     */
    Map<UUID, Integer> claimUnannounced();

    /** Các bài viết đã trả lời của lần thi đã nộp mà giáo viên chưa chấm. */
    List<UUID> ungradedWritings(UUID centerId, UUID attemptId);
}
