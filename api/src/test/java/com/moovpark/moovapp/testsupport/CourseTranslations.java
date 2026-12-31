package com.moovpark.moovapp.testsupport;

import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Map;
import java.util.UUID;

/**
 * Dựng thẳng tên khoá đã dịch và ĐÃ XUẤT BẢN cho test chữ gửi ra ngoài (thư, chuông, màn phụ huynh, màn kích hoạt): luật chọn chữ chỉ cần {@code languages}, {@code texts} của bản xuất bản
 * mới nhất và {@code course_texts}, nên không phải đi qua AI dịch và trình soạn.
 */
public final class CourseTranslations {

    private CourseTranslations() {
    }

    /**
     * Cho khoá các ngôn ngữ thêm ở bản xuất bản mới nhất (chưa xuất bản lần nào thì dựng một bản rỗng). Gọi TRƯỚC khi có ai đọc bản đó: {@code PublishedCourses} nhớ bản đã parse.
     *
     * @param titles tên khoá theo ngôn ngữ thêm (khác ngôn ngữ gốc {@code vi})
     */
    public static void publish(JdbcTemplate jdbc, UUID course, Map<String, String> titles) {
        // Cột này mặc định là 'en': không đặt thì bản dịch tiếng Anh bị coi là chữ gốc.
        jdbc.update("UPDATE courses SET teaching_language = 'vi', extra_languages = CAST(? AS text[]) WHERE id = ?", "{" + String.join(",", titles.keySet()) + "}", course);
        String languages = "[\"vi\"" + titles.keySet().stream().map(lang -> ",\"" + lang + "\"").reduce("", String::concat) + "]";
        titles.forEach((lang, title) -> jdbc.update("INSERT INTO course_texts (course_id, lang, title) VALUES (?, ?, ?)", course, lang, title));
        // Bản chụp giữ cả chữ, như lúc xuất bản thật.
        String texts = jdbc.queryForObject("SELECT jsonb_object_agg(lang, jsonb_build_object('title', title))::text FROM course_texts WHERE course_id = ?", String.class, course);
        int updated = jdbc.update("""
                UPDATE course_versions SET snapshot = snapshot || jsonb_build_object('languages', CAST(? AS jsonb), 'texts', CAST(? AS jsonb))
                 WHERE course_id = ? AND version = (SELECT max(version) FROM course_versions WHERE course_id = ?)""", languages, texts, course, course);
        if (updated == 0) {
            jdbc.update("""
                    INSERT INTO course_versions (center_id, course_id, version, snapshot, published_by)
                    SELECT center_id, id, 1, jsonb_build_object('title', title, 'languages', CAST(? AS jsonb), 'texts', CAST(? AS jsonb), 'modules', CAST('[]' AS jsonb)), created_by FROM courses WHERE id = ?""", languages, texts, course);
        }
    }
}
