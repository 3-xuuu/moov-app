package com.moovpark.moovapp.content.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.content.PracticeSet;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Hệ thi của bài học ({@code lessons.practice_set}, Nhóm 15) và những chỗ đề luyện còn chưa soạn. Cùng khoá và kiểm trung tâm như cấu hình đề ({@link ExamConfigService}). */
@Service
class PracticeSetService {

    private final JdbcClient jdbc;
    private final CourseTreeService tree;
    private final ObjectMapper json;

    PracticeSetService(JdbcClient jdbc, CourseTreeService tree, ObjectMapper json) {
        this.jdbc = jdbc;
        this.tree = tree;
        this.json = json;
    }

    /** @return mọi trường null nếu giáo viên chưa đặt (web không phải phân biệt thân rỗng) */
    @Transactional(readOnly = true)
    PracticeSet get(UUID centerId, UUID courseId, UUID lessonId) {
        return jdbc.sql("SELECT practice_set::text AS practice FROM lessons WHERE id = :id AND course_id = :course AND center_id = :center")
                .param("id", lessonId).param("course", courseId).param("center", centerId)
                .query((rs, i) -> rs.getString("practice") == null ? none() : read(rs.getString("practice")))
                .optional().orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "LESSON_NOT_FOUND", "Không tìm thấy bài học."));
    }

    /**
     * @param set null, hay mọi trường null, là bỏ
     * @throws ApiException 400 {@code VALIDATION_FAILED}, 404 {@code COURSE_NOT_FOUND}, {@code LESSON_NOT_FOUND}
     */
    @Transactional
    PracticeSet put(UUID centerId, UUID courseId, UUID lessonId, PracticeSet set) {
        boolean clear = set == null || none().equals(set);
        String problem = clear ? null : set.problem();
        if (problem != null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", problem);
        }
        tree.lockCourse(centerId, courseId);
        tree.requireLesson(courseId, lessonId);
        // Lưu lại đúng giá trị cũ không được đánh dấu "có thay đổi chưa xuất bản".
        if (write(lessonId, clear ? null : set)) {
            tree.touch(courseId);
        }
        return clear ? none() : set;
    }

    /** Người gọi đã khoá khoá học và tự {@code touch}. @return có đổi gì không */
    boolean write(UUID lessonId, PracticeSet set) {
        String value;
        try {
            value = set == null ? null : json.writeValueAsString(set);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
        return jdbc.sql("UPDATE lessons SET practice_set = CAST(:set AS jsonb), updated_at = clock_timestamp() WHERE id = :id AND practice_set IS DISTINCT FROM CAST(:set AS jsonb)")
                .param("set", value).param("id", lessonId).update() > 0;
    }

    /** Các bài học đã đặt hệ của một khoá, cho bản xuất bản (một câu SELECT). */
    Map<UUID, PracticeSet> ofCourse(UUID courseId) {
        Map<UUID, PracticeSet> out = new LinkedHashMap<>();
        jdbc.sql("SELECT id, practice_set::text AS practice FROM lessons WHERE course_id = :course AND practice_set IS NOT NULL")
                .param("course", courseId)
                .query((rs, i) -> out.put(rs.getObject("id", UUID.class), read(rs.getString("practice")))).list();
        return out;
    }

    /** Từng chỗ còn thiếu của một bài học, theo thứ tự câu; một câu thiếu cả hai thì có hai dòng. */
    @Transactional(readOnly = true)
    List<PracticeGaps.Gap> gaps(UUID centerId, UUID courseId, UUID lessonId) {
        boolean practice = !none().equals(get(centerId, courseId, lessonId));
        List<PracticeGaps.Gap> gaps = new ArrayList<>();
        jdbc.sql("SELECT id, type, position, content::text AS content FROM activities WHERE lesson_id = :lesson AND center_id = :center ORDER BY position")
                .param("lesson", lessonId).param("center", centerId)
                .query((rs, i) -> {
                    try {
                        UUID id = rs.getObject("id", UUID.class);
                        int position = rs.getInt("position");
                        PracticeGaps.missing(rs.getString("type"), json.readTree(rs.getString("content")), practice)
                                .forEach(missing -> gaps.add(new PracticeGaps.Gap(id, position, missing)));
                    } catch (JsonProcessingException e) {
                        throw new IllegalStateException("Nội dung bài đã lưu không phải JSON", e);
                    }
                    return null;
                }).list();
        return gaps;
    }

    private static PracticeSet none() {
        return new PracticeSet(null, null, null);
    }

    private PracticeSet read(String value) {
        try {
            return json.readValue(value, PracticeSet.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Hệ thi đã lưu của bài học không đọc được", e);
        }
    }
}
