package com.moovpark.moovapp.content.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Soạn phần giới thiệu khoá ở Studio (V139): chủ đề và "sau chặng này" của từng chặng, cùng bốn danh sách của khoá (nhãn, kỹ năng, điều kiện chứng chỉ, tính năng
 * phụ huynh). Ngôn ngữ gốc ghi vào {@code courses}/{@code course_modules}; ngôn ngữ thêm ghi vào {@code course_texts}/{@code module_texts}. Hàng mới để trống tên: chép tên gốc vào thì AI dịch
 * tưởng tên đã dịch.
 * Chữ này không nằm trong bản xuất bản nên không đánh dấu "có thay đổi chưa xuất bản": sửa có hiệu lực ngay (đọc ở {@code CourseOverviews}). Ngoại lệ: mô tả khoá cũng sửa được ở đây, nhưng app
 * học sinh đọc nó từ bản xuất bản nên đổi mô tả thì đánh dấu khoá có thay đổi.
 */
@Service
class CourseOverviewService {

    record Item(String title, String body) {
    }

    record Stage(UUID id, String title, String theme, String outcome) {
    }

    record Lists(List<Item> badges, List<Item> skills, List<Item> certificate, List<Item> parentTools) {
        static final Lists EMPTY = new Lists(List.of(), List.of(), List.of(), List.of());

        /** Bốn danh sách theo tên khoá JSON, đúng thứ tự khai báo. */
        Map<String, List<Item>> byName() {
            Map<String, List<Item>> out = new LinkedHashMap<>();
            out.put("badges", badges);
            out.put("skills", skills);
            out.put("certificate", certificate);
            out.put("parentTools", parentTools);
            return out;
        }

        static Lists of(Map<String, List<Item>> byName) {
            return new Lists(byName.get("badges"), byName.get("skills"), byName.get("certificate"), byName.get("parentTools"));
        }
    }

    /** @param baseStages, baseLists bản gốc để đối chiếu khi sửa bản dịch (cùng giá trị với stages/lists khi language là ngôn ngữ gốc) */
    record View(String language, String baseLanguage, List<String> languages, List<Stage> stages, Lists lists, List<Stage> baseStages, Lists baseLists, List<String> placeholders, String description, String baseDescription) {
    }

    static final int TITLE_MAX = 120;
    /** Cùng trần với ô Mô tả ở Studio và màn dịch. */
    static final int DESCRIPTION_MAX = 2000;
    static final int BODY_MAX = 300;
    static final int THEME_MAX = 120;
    static final int OUTCOME_MAX = 240;
    static final int BADGES_MAX = 2;
    static final int SKILLS_MAX = 5;
    static final int CERT_MAX = 4;
    static final int PARENT_MAX = 4;
    /** Chỗ giữ chỗ server điền từ cây khoá và luật thi (xem {@code CourseOverviews}). */
    static final List<String> PLACEHOLDERS = List.of("lessonsTotal", "projectsTotal", "minLessons", "passScore", "maxAttempts", "waitHours");
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{(\\w+)}");

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final CourseTreeService tree;

    CourseOverviewService(JdbcClient jdbc, ObjectMapper json, CourseTreeService tree) {
        this.jdbc = jdbc;
        this.json = json;
        this.tree = tree;
    }

    @Transactional(readOnly = true)
    View get(UUID centerId, UUID courseId, String language) {
        String[] langs = languages(centerId, courseId, language);
        return view(courseId, langs, language);
    }

    @Transactional
    View put(UUID centerId, UUID courseId, String language, List<Stage> stages, Lists lists, String description) {
        tree.lockCourse(centerId, courseId);
        String[] langs = languages(centerId, courseId, language);
        boolean base = language.equals(langs[0]);
        Lists clean = validate(lists);
        List<Stage> cleanStages = validateStages(stages);
        Set<UUID> moduleIds = Set.copyOf(jdbc.sql("SELECT id FROM course_modules WHERE course_id = :id").param("id", courseId).query(UUID.class).list());
        for (Stage stage : cleanStages) {
            if (!moduleIds.contains(stage.id())) {
                throw new ApiException(HttpStatus.NOT_FOUND, "MODULE_NOT_FOUND", "Không tìm thấy module.");
            }
        }
        if (!base) {
            sameShape(baseLists(courseId), clean);
        }
        putDescription(courseId, language, base, description);
        String overviewJson = write(clean);
        if (base) {
            jdbc.sql("UPDATE courses SET overview = CAST(:overview AS jsonb) WHERE id = :id").param("overview", overviewJson).param("id", courseId).update();
            for (Stage stage : cleanStages) {
                jdbc.sql("UPDATE course_modules SET theme = :theme, outcome = :outcome WHERE id = :id AND course_id = :course")
                        .param("theme", stage.theme()).param("outcome", stage.outcome()).param("id", stage.id()).param("course", courseId).update();
            }
        } else {
            upsertOverview(courseId, language, overviewJson);
            for (Stage stage : cleanStages) {
                upsertStage(stage.id(), language, stage.theme(), stage.outcome());
            }
            // Ô gửi trống ghi NULL vào hàng: dọn hàng không còn chữ nào, kể cả hàng vừa tạo.
            CourseTextService.deleteEmptyCourseText(jdbc, courseId, language);
            CourseTextService.deleteEmptyModuleTexts(jdbc, courseId, language);
        }
        return view(courseId, langs, language);
    }

    // ── AI dịch ───────────────────────────────────────────────────────────────

    /**
     * Ô giới thiệu chưa dịch: tiêu đề và mô tả của bốn danh sách ({@code o:<danh sách>:<thứ tự>:t|b}), chủ đề ({@code mt:<id chương>}) và "sau chặng này" ({@code mo:<id chương>}).
     * Chỉ ô có chữ gốc. Bản dịch có số mục khác bản gốc là của giáo viên đang làm dở hoặc bản gốc đã đổi: để nguyên cả danh sách.
     */
    List<CourseTextService.TextGap> translationGaps(UUID courseId, String language) {
        List<CourseTextService.TextGap> gaps = new ArrayList<>();
        Map<String, List<Item>> translated = translatedLists(courseId, language).byName();
        baseLists(courseId).byName().forEach((name, base) -> {
            List<Item> current = translated.get(name);
            if (!current.isEmpty() && current.size() != base.size()) {
                return;
            }
            for (int i = 0; i < base.size(); i++) {
                Item item = current.isEmpty() ? new Item("", "") : current.get(i);
                gap(gaps, itemKey(name, i) + ":t", base.get(i).title(), item.title(), TITLE_MAX);
                gap(gaps, itemKey(name, i) + ":b", base.get(i).body(), item.body(), BODY_MAX);
            }
        });
        Map<UUID, Stage> current = new LinkedHashMap<>();
        translatedStages(courseId, language).forEach(stage -> current.put(stage.id(), stage));
        for (Stage base : baseStages(courseId)) {
            Stage stage = current.get(base.id());
            gap(gaps, "mt:" + base.id(), base.theme(), stage.theme(), THEME_MAX);
            gap(gaps, "mo:" + base.id(), base.outcome(), stage.outcome(), OUTCOME_MAX);
        }
        return gaps;
    }

    /**
     * Ghi phần giới thiệu AI đã dịch, chỉ vào ô còn trống lúc này. Người gọi đã khoá khoá học. Không đánh dấu "có thay đổi": phần này không nằm trong bản xuất bản.
     *
     * <p>Luật danh sách. Trang hiển thị dùng TRỌN bản dịch khi đủ số mục như bản gốc, không bù từng ô bằng chữ gốc. Nên danh sách MỚI chỉ ghi khi số mục không đổi từ lúc nhận job và MỌI mục có
     * tiêu đề dùng được, kèm mô tả dùng được nếu bản gốc có mô tả; thiếu một là bỏ cả danh sách để phụ huynh thấy đủ bản gốc thay vì mục cụt. Danh sách giáo viên đã có: chỉ điền ô trống.</p>
     *
     * <p>Ô bị bỏ chưa chắc dịch lại là được: ai-service nhớ bản dịch theo chữ gốc nên lượt sau thường trả đúng chữ đó (ví dụ vẫn mất {@code {lessonsTotal}}). Khi đó giáo viên nhập tay.</p>
     *
     * @param byKey bản dịch AI theo khoá; @param sources chữ gốc đã gửi đi theo khoá, để bỏ bản dịch của chữ đã đổi
     * @return số ô đã ghi
     */
    int fillTranslation(UUID courseId, String language, Map<String, String> byKey, Map<String, String> sources) {
        int filled = 0;
        Map<String, List<Item>> translated = translatedLists(courseId, language).byName();
        Map<String, List<Item>> merged = new LinkedHashMap<>(translated);
        for (var entry : baseLists(courseId).byName().entrySet()) {
            String name = entry.getKey();
            List<Item> base = entry.getValue();
            List<Item> current = translated.get(name);
            boolean fresh = current.isEmpty();
            if (base.isEmpty() || (fresh ? !sameItems(sources, name, base.size()) : current.size() != base.size())) {
                continue;
            }
            List<Item> out = new ArrayList<>();
            int cells = 0;
            for (int i = 0; i < base.size(); i++) {
                Item item = fresh ? new Item("", "") : current.get(i);
                String title = item.title().isBlank() ? usable(byKey, sources, itemKey(name, i) + ":t", base.get(i).title(), TITLE_MAX) : null;
                String body = item.body().isBlank() ? usable(byKey, sources, itemKey(name, i) + ":b", base.get(i).body(), BODY_MAX) : null;
                if (fresh && (title == null || body == null && !base.get(i).body().isBlank())) {
                    break;
                }
                cells += (title == null ? 0 : 1) + (body == null ? 0 : 1);
                out.add(new Item(title == null ? item.title() : title, body == null ? item.body() : body));
            }
            if (out.size() == base.size() && cells > 0) {
                merged.put(name, out);
                filled += cells;
            }
        }
        if (filled > 0) {
            upsertOverview(courseId, language, write(Lists.of(merged)));
        }
        Map<UUID, Stage> current = new LinkedHashMap<>();
        translatedStages(courseId, language).forEach(stage -> current.put(stage.id(), stage));
        for (Stage base : baseStages(courseId)) {
            Stage stage = current.get(base.id());
            String theme = blank(stage.theme()) == null ? usable(byKey, sources, "mt:" + base.id(), base.theme(), THEME_MAX) : null;
            String outcome = blank(stage.outcome()) == null ? usable(byKey, sources, "mo:" + base.id(), base.outcome(), OUTCOME_MAX) : null;
            if (theme == null && outcome == null) {
                continue;
            }
            upsertStage(base.id(), language, theme == null ? stage.theme() : theme, outcome == null ? stage.outcome() : outcome);
            filled += (theme == null ? 0 : 1) + (outcome == null ? 0 : 1);
        }
        return filled;
    }

    /**
     * Bản AI dùng được cho một ô, null là bỏ (một ô hỏng không được làm hỏng cả lượt áp dụng): trống, chữ gốc đã đổi từ lúc nhận job, quá trần, hoặc bộ chỗ giữ chỗ (đếm cả số lần) khác
     * bản gốc: mất {@code {lessonsTotal}} thì trang hiện câu cụt.
     */
    static String usable(Map<String, String> byKey, Map<String, String> sources, String key, String base, int max) {
        String text = byKey.get(key);
        if (text == null || base == null || !base.equals(sources.get(key))) {
            return null;
        }
        text = text.strip();
        return text.isEmpty() || text.length() > max || !placeholdersOf(text).equals(placeholdersOf(base)) ? null : text;
    }

    private static List<String> placeholdersOf(String text) {
        return PLACEHOLDER.matcher(text).results().map(MatchResult::group).sorted().toList();
    }

    private static void gap(List<CourseTextService.TextGap> gaps, String key, String base, String translated, int max) {
        if (base != null && !base.isBlank() && blank(translated) == null) {
            gaps.add(new CourseTextService.TextGap(key, base, max));
        }
    }

    private static String itemKey(String list, int index) {
        return "o:" + list + ":" + index;
    }

    /** Job đã gửi đúng tiêu đề của các mục {@code 0..size-1}: danh sách gốc không thêm, không bớt mục từ lúc đó. */
    private static boolean sameItems(Map<String, String> sources, String list, int size) {
        String prefix = "o:" + list + ":";
        long titles = sources.keySet().stream().filter(key -> key.startsWith(prefix) && key.endsWith(":t")).count();
        return titles == size && java.util.stream.IntStream.range(0, size).allMatch(i -> sources.containsKey(itemKey(list, i) + ":t"));
    }

    private void upsertOverview(UUID courseId, String language, String overviewJson) {
        jdbc.sql("""
                        INSERT INTO course_texts (course_id, lang, overview) VALUES (:id, :lang, CAST(:overview AS jsonb))
                        ON CONFLICT (course_id, lang) DO UPDATE SET overview = EXCLUDED.overview, updated_at = now()""")
                .param("lang", language).param("overview", overviewJson).param("id", courseId).update();
    }

    private void upsertStage(UUID moduleId, String language, String theme, String outcome) {
        jdbc.sql("""
                        INSERT INTO module_texts (module_id, lang, theme, outcome) VALUES (:id, :lang, :theme, :outcome)
                        ON CONFLICT (module_id, lang) DO UPDATE SET theme = EXCLUDED.theme, outcome = EXCLUDED.outcome, updated_at = now()""")
                .param("id", moduleId).param("lang", language).param("theme", theme).param("outcome", outcome).update();
    }

    private Lists baseLists(UUID courseId) {
        return readLists(jdbc.sql("SELECT overview::text FROM courses WHERE id = :id").param("id", courseId).query(String.class).optional().orElse(null));
    }

    private Lists translatedLists(UUID courseId, String language) {
        return readLists(jdbc.sql("SELECT overview::text FROM course_texts WHERE course_id = :id AND lang = :lang").param("id", courseId).param("lang", language)
                .query(String.class).optional().orElse(null));
    }

    private List<Stage> baseStages(UUID courseId) {
        return jdbc.sql("SELECT id, title, theme, outcome FROM course_modules WHERE course_id = :id ORDER BY position").param("id", courseId)
                .query((rs, i) -> new Stage(rs.getObject("id", UUID.class), rs.getString("title"), rs.getString("theme"), rs.getString("outcome"))).list();
    }

    /** Mọi chương theo thứ tự; tên là tên gốc, chủ đề và "sau chặng này" là bản dịch (null nếu chưa có). */
    private List<Stage> translatedStages(UUID courseId, String language) {
        return jdbc.sql("""
                        SELECT m.id, m.title, t.theme, t.outcome FROM course_modules m LEFT JOIN module_texts t ON t.module_id = m.id AND t.lang = :lang
                         WHERE m.course_id = :id ORDER BY m.position""").param("id", courseId).param("lang", language)
                .query((rs, i) -> new Stage(rs.getObject("id", UUID.class), rs.getString("title"), rs.getString("theme"), rs.getString("outcome"))).list();
    }

    /** @param description null là không đổi (màn chỉ gửi khi đã sửa); trống là xoá */
    private void putDescription(UUID courseId, String language, boolean base, String description) {
        if (description == null) {
            return;
        }
        String text = description.isBlank() ? null : description.strip();
        if (text != null && text.length() > DESCRIPTION_MAX) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Mô tả tối đa " + DESCRIPTION_MAX + " ký tự.");
        }
        int changed;
        if (base) {
            changed = jdbc.sql("UPDATE courses SET description = CAST(:text AS text) WHERE id = :id AND description IS DISTINCT FROM CAST(:text AS text)")
                    .param("text", text).param("id", courseId).update();
        } else if (text == null) {
            changed = jdbc.sql("UPDATE course_texts SET description = NULL, updated_at = now() WHERE course_id = :id AND lang = :lang AND description IS NOT NULL")
                    .param("id", courseId).param("lang", language).update();
        } else {
            changed = jdbc.sql("""
                            INSERT INTO course_texts (course_id, lang, description) VALUES (:id, :lang, :text)
                            ON CONFLICT (course_id, lang) DO UPDATE SET description = EXCLUDED.description, updated_at = now()""")
                    .param("lang", language).param("text", text).param("id", courseId).update();
        }
        if (changed > 0) {
            tree.touch(courseId);
        }
    }

    /** [ngôn ngữ gốc, ...ngôn ngữ thêm]; 404 nếu khoá không thuộc trung tâm, 400 nếu {@code language} không phải ngôn ngữ của khoá. */
    private String[] languages(UUID centerId, UUID courseId, String language) {
        record Row(String base, List<String> extras) {
        }
        Row row = jdbc.sql("SELECT teaching_language, extra_languages FROM courses WHERE id = :id AND center_id = :center AND removed_at IS NULL")
                .param("id", courseId).param("center", centerId)
                .query((rs, i) -> {
                    java.sql.Array array = rs.getArray("extra_languages");
                    try {
                        return new Row(rs.getString("teaching_language"), array == null ? List.of() : List.of((String[]) array.getArray()));
                    } catch (java.sql.SQLException e) {
                        throw new IllegalStateException(e);
                    }
                }).optional().orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Không tìm thấy khoá học."));
        List<String> all = new ArrayList<>();
        all.add(row.base());
        all.addAll(row.extras());
        if (language == null || !all.contains(language)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "LANGUAGE_NOT_IN_COURSE", "Khoá không có ngôn ngữ này.");
        }
        return all.toArray(new String[0]);
    }

    private View view(UUID courseId, String[] langs, String language) {
        boolean base = language.equals(langs[0]);
        List<Stage> baseStages = baseStages(courseId);
        Lists baseLists = baseLists(courseId);
        List<Stage> stages = base ? baseStages : translatedStages(courseId, language);
        Lists lists = base ? baseLists : translatedLists(courseId, language);
        String baseDescription = jdbc.sql("SELECT description FROM courses WHERE id = :id").param("id", courseId).query(String.class).optional().orElse(null);
        String description = base ? baseDescription
                : jdbc.sql("SELECT description FROM course_texts WHERE course_id = :id AND lang = :lang").param("id", courseId).param("lang", language).query(String.class).optional().orElse(null);
        return new View(language, langs[0], List.of(langs), stages, lists, baseStages, baseLists, PLACEHOLDERS, description, baseDescription);
    }

    private Lists readLists(String text) {
        if (text == null) {
            return Lists.EMPTY;
        }
        try {
            JsonNode node = json.readTree(text);
            return new Lists(items(node.get("badges")), items(node.get("skills")), items(node.get("certificate")), items(node.get("parentTools")));
        } catch (JsonProcessingException e) {
            return Lists.EMPTY;
        }
    }

    private static List<Item> items(JsonNode array) {
        List<Item> out = new ArrayList<>();
        if (array != null && array.isArray()) {
            for (JsonNode node : array) {
                out.add(new Item(node.path("title").asText(""), node.path("body").asText("")));
            }
        }
        return out;
    }

    /** null nếu cả bốn danh sách rỗng (khoá không có phần giới thiệu). */
    private String write(Lists lists) {
        ObjectNode node = json.createObjectNode();
        put(node, "badges", lists.badges());
        put(node, "skills", lists.skills());
        put(node, "certificate", lists.certificate());
        put(node, "parentTools", lists.parentTools());
        return node.isEmpty() ? null : node.toString();
    }

    private void put(ObjectNode node, String key, List<Item> items) {
        if (items.isEmpty()) {
            return;
        }
        var array = node.putArray(key);
        for (Item item : items) {
            array.addObject().put("title", item.title()).put("body", item.body());
        }
    }

    /** Bản dịch dùng được khi cùng số phần tử với bản gốc (xem {@code CourseOverviews}); rỗng là chưa dịch. */
    static void sameShape(Lists base, Lists translated) {
        check("badges", base.badges(), translated.badges());
        check("skills", base.skills(), translated.skills());
        check("certificate", base.certificate(), translated.certificate());
        check("parentTools", base.parentTools(), translated.parentTools());
    }

    private static void check(String name, List<Item> base, List<Item> translated) {
        if (!translated.isEmpty() && translated.size() != base.size()) {
            throw bad("Bản dịch mục \"" + name + "\" phải có " + base.size() + " phần tử như bản gốc (đang có " + translated.size() + ").");
        }
    }

    static Lists validate(Lists lists) {
        return new Lists(clean("badges", lists.badges(), BADGES_MAX), clean("skills", lists.skills(), SKILLS_MAX),
                clean("certificate", lists.certificate(), CERT_MAX), clean("parentTools", lists.parentTools(), PARENT_MAX));
    }

    private static List<Item> clean(String name, List<Item> items, int max) {
        List<Item> in = items == null ? List.of() : items;
        if (in.size() > max) {
            throw bad("Mục \"" + name + "\" tối đa " + max + " phần tử.");
        }
        List<Item> out = new ArrayList<>();
        for (Item item : in) {
            String title = item.title() == null ? "" : item.title().trim();
            String body = item.body() == null ? "" : item.body().trim();
            if (title.isEmpty()) {
                throw bad("Mỗi phần tử của \"" + name + "\" cần tiêu đề.");
            }
            if (title.length() > TITLE_MAX || body.length() > BODY_MAX) {
                throw bad("Tiêu đề tối đa " + TITLE_MAX + " ký tự, mô tả tối đa " + BODY_MAX + ".");
            }
            placeholders(title);
            placeholders(body);
            out.add(new Item(title, body));
        }
        return out;
    }

    static List<Stage> validateStages(List<Stage> stages) {
        List<Stage> out = new ArrayList<>();
        for (Stage stage : stages == null ? List.<Stage>of() : stages) {
            String theme = blank(stage.theme());
            String outcome = blank(stage.outcome());
            if ((theme != null && theme.length() > THEME_MAX) || (outcome != null && outcome.length() > OUTCOME_MAX)) {
                throw bad("Chủ đề tối đa " + THEME_MAX + " ký tự, \"sau chặng này\" tối đa " + OUTCOME_MAX + ".");
            }
            placeholders(theme);
            placeholders(outcome);
            out.add(new Stage(stage.id(), null, theme, outcome));
        }
        return out;
    }

    /** Chỉ chấp nhận chỗ giữ chỗ server biết điền: chữ lạ sẽ làm phần tử bị ẩn ở trang. */
    private static void placeholders(String text) {
        if (text == null) {
            return;
        }
        Matcher matcher = PLACEHOLDER.matcher(text);
        Set<String> known = Set.copyOf(PLACEHOLDERS);
        while (matcher.find()) {
            if (!known.contains(matcher.group(1))) {
                throw bad("Chỗ giữ chỗ {" + matcher.group(1) + "} không hợp lệ. Dùng: " + String.join(", ", PLACEHOLDERS) + ".");
            }
        }
    }

    private static String blank(String text) {
        return text == null || text.isBlank() ? null : text.trim();
    }

    private static ApiException bad(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", message);
    }
}
