package com.moovpark.moovapp.content.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.platform.PlatformSettings;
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
    static final List<String> SCALES = List.of("NONE", "IELTS_BAND", "TOEIC_SCALED", "TOEIC_RAW");

    record Row(int min, double score) {
    }

    /** Giờ làm của một phần; thứ tự trong danh sách là thứ tự làm bài. */
    record SectionTime(String name, int minutes) {
    }

    /** @param sections theo thứ tự làm bài (rỗng: một đồng hồ chung); @param scoreTable theo tên phần */
    record Config(List<SectionTime> sections, String scoreScale, Map<String, List<Row>> scoreTable, String role, ExamRuleSet rules, ExamDrawConfig draw) {

        Config(List<SectionTime> sections, String scoreScale, Map<String, List<Row>> scoreTable) {
            this(sections, scoreScale, scoreTable, null, null, null);
        }

        Config(List<SectionTime> sections, String scoreScale, Map<String, List<Row>> scoreTable, String role, ExamRuleSet rules) {
            this(sections, scoreScale, scoreTable, role, rules, null);
        }
    }

    /**
     * Luật bốc đề (K5b): {@code tags} là thẻ nhóm của từng bài tập; {@code rules} là "lấy {@code count} câu từ nhóm {@code tag}". {@code all} (Nhóm 12, E1): bốc {@code all} câu ngẫu nhiên từ
     * CẢ đề, không cần thẻ; loại trừ với {@code tags}/{@code rules}.
     */
    record ExamDrawConfig(Map<UUID, String> tags, List<ExamDrawRule> rules, Integer all) {

        ExamDrawConfig(Map<UUID, String> tags, List<ExamDrawRule> rules) {
            this(tags, rules, null);
        }
    }

    record ExamDrawRule(String tag, int count) {
    }

    static final int MAX_DRAW_TAGS = 500;
    static final int MAX_DRAW_ALL = 500;
    static final List<String> PASS_MODES = List.of("PERCENT", "CORRECT_COUNT");
    static final List<String> SHOW_ANSWERS = List.of("AFTER_SUBMIT", "AFTER_PASS", "AFTER_LAST_ATTEMPT", "NEVER");
    static final List<String> SCORE_COUNTS = List.of("BEST", "LAST");
    static final int MAX_DRAW_RULES = 20;
    private static final java.util.regex.Pattern TAG = java.util.regex.Pattern.compile("[A-Za-z0-9_-]{1,30}");

    /**
     * Luật thi của đề (K5a). {@code maxAttempts} và {@code minLessonsDone} null là không giới hạn; {@code waitHours} là giờ chờ giữa hai lần nộp; {@code requiresMock}: phải đã
     * nộp ít nhất một thi thử của khoá. {@code passScore} là phần trăm điểm đạt (1 đến 100).
     *
     * <p>Nhóm 12 (E1) thêm: {@code passMode} {@code PERCENT} (đạt khi điểm >= {@code passScore}) hay {@code CORRECT_COUNT} (đạt khi đúng >= {@code passCount} câu); {@code shuffleQuestions},
     * {@code shuffleOptions} (đảo thứ tự câu và đáp án MCQ, mỗi lần thi một thứ tự cố định); {@code showAnswers} lúc nào cho xem đáp án; {@code scoreCounts} lần nào tính (cao nhất hay lần cuối).
     * Luật lưu trước E1 thiếu các trường này: bộ dựng chuẩn hoá về mặc định (như trước E1).</p>
     */
    record ExamRuleSet(int passScore, Integer maxAttempts, int waitHours, Integer minLessonsDone, boolean requiresMock, String passMode, Integer passCount, boolean shuffleQuestions,
                       boolean shuffleOptions, String showAnswers, String scoreCounts) {

        ExamRuleSet {
            passMode = passMode == null ? "PERCENT" : passMode;
            showAnswers = showAnswers == null ? "AFTER_SUBMIT" : showAnswers;
            scoreCounts = scoreCounts == null ? "BEST" : scoreCounts;
        }

        ExamRuleSet(int passScore, Integer maxAttempts, int waitHours, Integer minLessonsDone, boolean requiresMock) {
            this(passScore, maxAttempts, waitHours, minLessonsDone, requiresMock, null, null, false, false, null, null);
        }
    }

    static final List<String> ROLES = List.of("CHECKPOINT", "MOCK", "CERT");

    private final JdbcClient jdbc;
    private final CourseTreeService tree;
    private final ObjectMapper json;
    private final PlatformSettings settings;

    ExamConfigService(JdbcClient jdbc, CourseTreeService tree, ObjectMapper json, PlatformSettings settings) {
        this.settings = settings;
        this.jdbc = jdbc;
        this.tree = tree;
        this.json = json;
    }

    @Transactional(readOnly = true)
    Config get(UUID centerId, UUID courseId, UUID lessonId) {
        return jdbc.sql("SELECT kind, section_minutes::text AS minutes, score_scale, score_table::text AS tbl, exam_role, exam_rules::text AS rules, exam_draw::text AS draw FROM lessons WHERE id = :id AND course_id = :course AND center_id = :center")
                .param("id", lessonId).param("course", courseId).param("center", centerId)
                .query((rs, i) -> {
                    if (!"EXAM".equals(rs.getString("kind"))) {
                        throw examOnly();
                    }
                    return read(rs.getString("minutes"), rs.getString("score_scale"), rs.getString("tbl"), rs.getString("exam_role"), rs.getString("rules"), rs.getString("draw"));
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
        Config clean = withDefaults(validate(config));
        Integer total = clean.sections().isEmpty() ? null : clean.sections().stream().mapToInt(SectionTime::minutes).sum();
        jdbc.sql("""
                        UPDATE lessons SET section_minutes = CAST(:minutes AS jsonb), score_scale = :scale, score_table = CAST(:tbl AS jsonb),
                                           exam_role = :role, exam_rules = CAST(:rules AS jsonb), exam_draw = CAST(:draw AS jsonb), time_limit_minutes = COALESCE(:total, time_limit_minutes), updated_at = clock_timestamp()
                         WHERE id = :id""")
                .param("minutes", clean.sections().isEmpty() ? null : write(clean.sections())).param("scale", clean.scoreScale())
                .param("tbl", clean.scoreTable().isEmpty() ? null : write(clean.scoreTable())).param("role", clean.role())
                .param("rules", clean.rules() == null ? null : write(clean.rules())).param("draw", clean.draw() == null ? null : write(clean.draw())).param("total", total).param("id", lessonId).update();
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
        if ("TOEIC_RAW".equals(scale) && !rawTable.isEmpty()) {
            throw invalid("thang TOEIC Viết điểm thô không quy đổi nên không có bảng quy đổi");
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
        String role = config.role() == null || config.role().isBlank() ? null : config.role();
        if (role != null && !ROLES.contains(role)) {
            throw invalid("vai trò của đề phải là CHECKPOINT, MOCK hoặc CERT");
        }
        ExamRuleSet rules = config.rules();
        if (rules != null) {
            // Từ Nhóm 12 luật thi dùng được ở MỌI đề, không cần vai trò (vai trò chỉ để khoá khung khoá bán lẻ: chứng chỉ, thi thử, chặng).
            if (rules.passScore() < 1 || rules.passScore() > 100) {
                throw invalid("điểm đạt từ 1 đến 100");
            }
            if (rules.maxAttempts() != null && (rules.maxAttempts() < 1 || rules.maxAttempts() > 20)) {
                throw invalid("số lần thi tối đa từ 1 đến 20");
            }
            if (rules.waitHours() < 0 || rules.waitHours() > 720) {
                throw invalid("giờ chờ giữa hai lần thi từ 0 đến 720");
            }
            if (rules.minLessonsDone() != null && (rules.minLessonsDone() < 0 || rules.minLessonsDone() > 200)) {
                throw invalid("số bài phải xong trước khi thi từ 0 đến 200");
            }
            if (!PASS_MODES.contains(rules.passMode())) {
                throw invalid("cách tính đạt phải là PERCENT hoặc CORRECT_COUNT");
            }
            if ("CORRECT_COUNT".equals(rules.passMode()) && (rules.passCount() == null || rules.passCount() < 1 || rules.passCount() > 1000)) {
                throw invalid("đạt theo số câu đúng thì phải đặt số câu đúng tối thiểu từ 1 đến 1000");
            }
            if (!SHOW_ANSWERS.contains(rules.showAnswers())) {
                throw invalid("lúc cho xem đáp án không hợp lệ");
            }
            if ("AFTER_LAST_ATTEMPT".equals(rules.showAnswers()) && rules.maxAttempts() == null) {
                throw invalid("xem đáp án sau lần thi cuối cần đặt số lần thi tối đa");
            }
            if (!SCORE_COUNTS.contains(rules.scoreCounts())) {
                throw invalid("lần thi được tính điểm phải là BEST hoặc LAST");
            }
        }
        return new Config(List.copyOf(minutes), scale, table, role, rules, validateDraw(config.draw()));
    }

    private static ExamDrawConfig validateDraw(ExamDrawConfig draw) {
        if (draw == null || draw.all() == null && (draw.tags() == null || draw.tags().isEmpty()) && (draw.rules() == null || draw.rules().isEmpty())) {
            return null;
        }
        if (draw.all() != null) {
            if (draw.all() < 1 || draw.all() > MAX_DRAW_ALL) {
                throw invalid("số câu bốc ngẫu nhiên từ " + 1 + " đến " + MAX_DRAW_ALL);
            }
            if (draw.rules() != null && !draw.rules().isEmpty()) {
                throw invalid("bốc ngẫu nhiên cả đề không đi cùng luật bốc theo nhóm: chọn một trong hai");
            }
            return new ExamDrawConfig(Map.of(), List.of(), draw.all());
        }
        Map<UUID, String> tags = new LinkedHashMap<>();
        if (draw.tags() != null) {
            if (draw.tags().size() > MAX_DRAW_TAGS) {
                throw invalid("tối đa " + MAX_DRAW_TAGS + " bài tập có thẻ nhóm");
            }
            draw.tags().forEach((id, tag) -> {
                if (id == null || tag == null || !TAG.matcher(tag.strip()).matches()) {
                    throw invalid("thẻ nhóm gồm chữ, số, gạch ngang hoặc gạch dưới, 1 đến 30 ký tự");
                }
                tags.put(id, tag.strip());
            });
        }
        List<ExamDrawRule> rules = new java.util.ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (ExamDrawRule rule : draw.rules() == null ? List.<ExamDrawRule>of() : draw.rules()) {
            if (rules.size() >= MAX_DRAW_RULES) {
                throw invalid("tối đa " + MAX_DRAW_RULES + " luật bốc");
            }
            String tag = rule.tag() == null ? "" : rule.tag().strip();
            if (!TAG.matcher(tag).matches() || !seen.add(tag)) {
                throw invalid("luật bốc trỏ tới thẻ nhóm không hợp lệ hoặc bị trùng");
            }
            if (!tags.containsValue(tag)) {
                throw invalid("luật bốc nhóm \"" + tag + "\" nhưng chưa có bài tập nào mang thẻ này");
            }
            if (rule.count() < 1 || rule.count() > 100) {
                throw invalid("số câu bốc từ 1 đến 100");
            }
            rules.add(new ExamDrawRule(tag, rule.count()));
        }
        return new ExamDrawConfig(Map.copyOf(tags), List.copyOf(rules), null);
    }

    /** Thi chứng chỉ chưa có luật thì lấy mặc định ở setting {@code exam.cert_*} (không hardcode: AGENTS.md quy tắc 8). Chỉ lúc LƯU: bản đã xuất bản giữ luật của nó. */
    private Config withDefaults(Config config) {
        if (!"CERT".equals(config.role()) || config.rules() != null) {
            return config;
        }
        ExamRuleSet rules = new ExamRuleSet(settings.getInt("exam.cert_pass_score"), settings.getInt("exam.cert_max_attempts"), settings.getInt("exam.cert_wait_hours"), null, false);
        return new Config(config.sections(), config.scoreScale(), config.scoreTable(), config.role(), rules, config.draw());
    }

    private static String name(String raw) {
        String name = raw == null ? "" : raw.strip();
        if (name.isEmpty() || name.length() > 60) {
            throw invalid("tên phần phải từ 1 đến 60 ký tự");
        }
        return name;
    }

    private Config read(String minutes, String scale, String table, String role, String rules, String draw) {
        try {
            List<SectionTime> m = minutes == null ? List.of() : json.readValue(minutes, new TypeReference<List<SectionTime>>() {
            });
            Map<String, List<Row>> t = table == null ? Map.of() : json.readValue(table, new TypeReference<LinkedHashMap<String, List<Row>>>() {
            });
            return new Config(m, scale, t, role, rules == null ? null : json.readValue(rules, ExamRuleSet.class), draw == null ? null : json.readValue(draw, ExamDrawConfig.class));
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
