package com.moovpark.moovapp.content;

import com.fasterxml.jackson.databind.JsonNode;
import com.moovpark.moovapp.content.internal.activity.ActivityCodec;
import com.moovpark.moovapp.content.internal.activity.ActivityType;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

/**
 * API công khai của module {@code content} cho AI ở Studio (B19): thông tin bài học để dựng yêu cầu sinh bài, và kiểm tra nội dung bản nháp bằng đúng
 * {@code ActivityCodec} mà bài tạo tay phải qua. Module {@code ai} không đọc bảng {@code courses} hay {@code lessons} và không dùng codec trực tiếp.
 */
@Service
public class StudioDrafts {

    /**
     * Bài học của một khoá CỦA CHÍNH trung tâm (khoá kho Moov không sửa được).
     *
     * @param kind STANDARD hoặc EXAM; @param teachingLanguage {@code en} hoặc {@code vi}; @param level nhãn cấp độ đầu tiên của khoá, null nếu chưa đặt
     */
    public record LessonInfo(UUID lessonId, String lessonTitle, String kind, String courseTitle, String teachingLanguage, String level) {
    }

    private final JdbcClient jdbc;
    private final ActivityCodec codec;

    StudioDrafts(JdbcClient jdbc, ActivityCodec codec) {
        this.jdbc = jdbc;
        this.codec = codec;
    }

    /** Rỗng nếu khoá không phải của trung tâm, đã bị gỡ, hoặc bài học không thuộc khoá: như không tồn tại. */
    @Transactional(readOnly = true)
    public Optional<LessonInfo> lesson(UUID centerId, UUID courseId, UUID lessonId) {
        return jdbc.sql("""
                        SELECT l.id, l.title, l.kind, c.title AS course_title, c.teaching_language, c.levels[1] AS level
                          FROM lessons l JOIN courses c ON c.id = l.course_id
                         WHERE l.id = :lesson AND c.id = :course AND c.center_id = :center AND c.removed_at IS NULL""")
                .param("lesson", lessonId).param("course", courseId).param("center", centerId)
                .query((rs, i) -> new LessonInfo(rs.getObject("id", UUID.class), rs.getString("title"), rs.getString("kind"), rs.getString("course_title"),
                        rs.getString("teaching_language"), rs.getString("level")))
                .optional();
    }

    /**
     * Nội dung đã chuẩn hoá của một bản nháp, hoặc rỗng nếu {@code ActivityCodec} từ chối (sai định dạng, trùng đáp án...). Không lưu gì.
     * Kiểm tra media và hạn mức nằm ở lúc lưu ({@code activities/batch}), không ở đây.
     */
    public Optional<JsonNode> normalize(String type, JsonNode content) {
        ActivityType parsed;
        try {
            parsed = ActivityType.valueOf(type);
        } catch (IllegalArgumentException | NullPointerException e) {
            return Optional.empty();
        }
        try {
            return Optional.of(codec.parse(parsed, content).json());
        } catch (ApiException e) {
            return Optional.empty();
        }
    }
}
