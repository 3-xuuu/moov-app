package com.moovpark.moovapp.content;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * API công khai của {@code content} về mẫu khoá học (C2) cho module {@code ai} ("nhờ AI điền theo mẫu"): chỉ đọc mẫu ĐÃ XUẤT BẢN. Mẫu là khung trống do Moov admin soạn,
 * không có dữ liệu của trung tâm hay học sinh nào.
 */
public interface CourseTemplates {

    /** @param outline {@code title, description, modules[].lessons[] {title, objective, plan[] {type, topic}}}, đã qua {@link CourseOutlines#normalize} */
    record Template(UUID id, String title, String world, String teachingLanguage, String subject, List<String> levels, JsonNode outline) {
    }

    /** Rỗng nếu mẫu không có hay chưa xuất bản (mẫu ẩn là như không tồn tại). */
    Optional<Template> published(UUID templateId);
}
