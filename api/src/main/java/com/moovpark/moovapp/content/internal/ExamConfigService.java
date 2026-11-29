package com.moovpark.moovapp.content.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Cấu hình đề thi IELTS/TOEIC (B25, V68): giờ riêng từng phần, thang điểm và bảng quy đổi điểm thô sang điểm thang. Chỉ bài học EXAM. Cùng khoá và luật với mọi thao tác
 * sửa cây ({@link CourseTreeService#lockCourse}); "phần có trong đề" kiểm lúc xuất bản ({@link CoursePublishService}), vì lúc này bài tập có thể chưa soạn xong.
 */
@Service
class ExamConfigService {

    static final int MAX_SECTIONS = 10;
    static final int MAX_ROWS = 200;
    static final int MAX_MINUTES = 300;
    static final List<String> SCALES = List.of("NONE", "IELTS_BAND", "TOEIC_SCALED");

    record Row(int min, double score) {
    }

    /** Giờ làm của một phần; thứ tự trong danh sách là thứ tự làm bài. */
    record SectionTime(String name, int minutes) {
    }

    /** @param sections theo thứ tự làm bài (rỗng: một đồng hồ chung); @param scoreTable theo tên phần */
    record Config(List<SectionTime> sections, String scoreScale, Map<String, List<Row>> scoreTable) {
    }

    private final JdbcClient jdbc;
    private final CourseTreeService tree;
    private final ObjectMapper json;

    ExamConfigService(JdbcClient jdbc, CourseTreeService tree, ObjectMapper json) {
        this.jdbc = jdbc;
        this.tree = tree;
        this.json = json;
    }

    @Transactional(readOnly = true)
    Config get(UUID centerId, UUID courseId, UUID lessonId) {
        return jdbc.sql("SELECT kind, section_minutes::text AS minutes, score_scale, score_table::text AS tbl FROM lessons WHERE id = :id AND course_id = :course AND center_id = :center")
                .param("id", lessonId).param("course", courseId).param("center", centerId)
                .query((rs, i) -> {
                    if (!"EXAM".equals(rs.getString("kind"))) {
                        throw examOnly();
                    }
                    return read(rs.getString("minutes"), rs.getString("score_scale"), rs.getString("tbl"));
                }).optional().orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "LESSON_NOT_FOUND", "Không tìm thấy bài học."));
    }

    /**
     * Lưu cấu hình. Có giờ theo phần thì giờ làm bài của cả đề là TỔNG các phần (một số duy nhất để đồng hồ chung và danh sách đề dùng).
     *
     * @throws ApiException 404 {@code LESSON_NOT_FOUND}, 409 {@code EXAM_ONLY}, 400 {@code EXAM_CONFIG_INVALID}
     */
    @Transactional
    Config put(UUID centerId, UUID courseId, UUID lessonId, Config config) {
        tree.lockCourse(centerId, courseId);
        tree.requireLesson(courseId, lessonId);
        String kind = jdbc.sql("SELECT kind FROM lessons WHERE id = :id").param("id", lessonId).query(String.class).single();
        if (!"EXAM".equals(kind)) {
            throw examOnly();
        }
        Config clean = validate(config);
        Integer total = clean.sections().isEmpty() ? null : clean.sections().stream().mapToInt(SectionTime::minutes).sum();
        jdbc.sql("""
                        UPDATE lessons SET section_minutes = CAST(:minutes AS jsonb), score_scale = :scale, score_table = CAST(:tbl AS jsonb),
                                           time_limit_minutes = COALESCE(:total, time_limit_minutes), updated_at = clock_timestamp()
                         WHERE id = :id""")
                .param("minutes", clean.sections().isEmpty() ? null : write(clean.sections())).param("scale", clean.scoreScale())
                .param("tbl", clean.scoreTable().isEmpty() ? null : write(clean.scoreTable())).param("total", total).param("id", lessonId).update();
        tree.touch(courseId);
        return clean;
    }

    static Config validate(Config config) {
        List<SectionTime> minutes = new java.util.ArrayList<>();
        java.util.Set<String> names = new java.util.HashSet<>();
        List<SectionTime> raw = config.sections() == null ? List.of() : config.sections();
        if (raw.size() > MAX_SECTIONS) {
            throw invalid("tối đa " + MAX_SECTIONS + " phần");
        }
        int total = 0;
        for (SectionTime entry : raw) {
            String name = name(entry.name());
            if (entry.minutes() < 1 || entry.minutes() > MAX_MINUTES) {
                throw invalid("giờ của phần \"" + name + "\" phải từ 1 đến " + MAX_MINUTES + " phút");
            }
            if (!names.add(name)) {
                throw invalid("tên phần \"" + name + "\" bị trùng");
            }
            minutes.add(new SectionTime(name, entry.minutes()));
            total += entry.minutes();
        }
        if (total > MAX_MINUTES) {
            throw invalid("tổng giờ các phần không quá " + MAX_MINUTES + " phút");
        }
        String scale = config.scoreScale() == null ? "NONE" : config.scoreScale();
        if (!SCALES.contains(scale)) {
            throw invalid("thang điểm không hợp lệ");
        }
        Map<String, List<Row>> table = new LinkedHashMap<>();
        Map<String, List<Row>> rawTable = config.scoreTable() == null ? Map.of() : config.scoreTable();
        if ("NONE".equals(scale) && !rawTable.isEmpty()) {
            throw invalid("không có thang điểm thì không có bảng quy đổi");
        }
        if (rawTable.size() > MAX_SECTIONS) {
            throw invalid("bảng quy đổi tối đa " + MAX_SECTIONS + " phần");
        }
        for (Map.Entry<String, List<Row>> entry : rawTable.entrySet()) {
            String name = name(entry.getKey());
            List<Row> rows = entry.getValue();
            if (rows == null || rows.isEmpty() || rows.size() > MAX_ROWS) {
                throw invalid("bảng của phần \"" + name + "\" cần từ 1 đến " + MAX_ROWS + " dòng");
            }
            int previous = -1;
            for (Row row : rows) {
                if (row.min() < 0 || row.min() > 1000 || row.min() <= previous) {
                    throw invalid("điểm thô trong bảng của phần \"" + name + "\" phải tăng dần, từ 0 đến 1000");
                }
                previous = row.min();
                double score = row.score();
                boolean ok = "IELTS_BAND".equals(scale) ? score >= 0 && score <= 9 && score * 2 == Math.rint(score * 2) : score >= 0 && score <= 495 && score % 5 == 0;
                if (!ok) {
                    throw invalid("điểm thang \"" + score + "\" của phần \"" + name + "\" không hợp lệ cho thang này");
                }
            }
            if (rows.get(0).min() != 0) {
                throw invalid("dòng đầu của bảng phần \"" + name + "\" phải bắt đầu từ điểm thô 0");
            }
            if (table.put(name, List.copyOf(rows)) != null) {
                throw invalid("bảng của phần \"" + name + "\" bị trùng");
            }
        }
        return new Config(List.copyOf(minutes), scale, table);
    }

    private static String name(String raw) {
        String name = raw == null ? "" : raw.strip();
        if (name.isEmpty() || name.length() > 60) {
            throw invalid("tên phần phải từ 1 đến 60 ký tự");
        }
        return name;
    }

    private Config read(String minutes, String scale, String table) {
        try {
            List<SectionTime> m = minutes == null ? List.of() : json.readValue(minutes, new TypeReference<List<SectionTime>>() {
            });
            Map<String, List<Row>> t = table == null ? Map.of() : json.readValue(table, new TypeReference<LinkedHashMap<String, List<Row>>>() {
            });
            return new Config(m, scale, t);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cấu hình đề thi đã lưu không đọc được", e);
        }
    }

    private String write(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static ApiException examOnly() {
        return new ApiException(HttpStatus.CONFLICT, "EXAM_ONLY", "Chỉ đề thi (bài học loại EXAM) mới có cấu hình giờ và thang điểm.");
    }

    private static ApiException invalid(String detail) {
        return new ApiException(HttpStatus.BAD_REQUEST, "EXAM_CONFIG_INVALID", "Cấu hình đề thi không hợp lệ: " + detail + ".");
    }
}
