package com.moovpark.moovapp.content.internal;

import com.moovpark.moovapp.shared.text.UiLanguages;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.content.ListeningScripts;
import com.moovpark.moovapp.content.internal.activity.ActivityCodec;
import com.moovpark.moovapp.content.internal.activity.ActivityContent;
import com.moovpark.moovapp.content.ProjectTexts;
import com.moovpark.moovapp.content.internal.activity.ActivitySkeletons;
import com.moovpark.moovapp.content.internal.activity.ActivityType;
import com.moovpark.moovapp.content.internal.activity.Block;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.text.FreeTextPolicy;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Khoá nhiều ngôn ngữ (V83): một khoá, cùng cấu trúc, chữ có thêm bản theo ngôn ngữ. Ngôn ngữ gốc là {@code courses.teaching_language}, các ngôn ngữ thêm ở
 * {@code courses.extra_languages}; bản chữ ở {@code course_texts}, {@code module_texts}, {@code lesson_texts}, {@code activity_texts}. Chữ thiếu thì phát bằng chữ gốc.
 *
 * <p>Bản dịch của một bài tập là nội dung ĐẦY ĐỦ qua {@link ActivityCodec} và phải CÙNG KHUNG với bài gốc ({@link ActivitySkeletons}): đáp án, id, điểm không đổi theo ngôn ngữ.
 * Sửa bài gốc làm bản dịch lệch khung thì đánh {@code stale} ({@link #refreshStale}): bản đó không phát, rơi về chữ gốc cho tới khi giáo viên sửa.</p>
 *
 * <p>Public chỉ để {@code StudioDrafts} (cho module {@code ai}) và các controller trong gói gọi.</p>
 */
@Service
public class CourseTextService {

    /** Ngôn ngữ app và khoá hỗ trợ (V35, V83). */
    public static final Set<String> LANGUAGES = Set.copyOf(UiLanguages.SUPPORTED);

    /** Tình trạng bản dịch của một bài tập: chưa có, lệch khung (cần sửa), hay đã có. */
    public static final String MISSING = "MISSING";
    public static final String STALE = "STALE";
    public static final String TRANSLATED = "TRANSLATED";

    public record NodeText(UUID id, String baseTitle, String title) {
    }

    public record ActivityStatus(UUID id, UUID lessonId, String type, String baseTitle, String title, String status) {
    }

    /**
     * Chữ của một khoá ở một ngôn ngữ thêm; {@code title}, {@code description} null là chưa dịch (phát chữ gốc). {@code baseIntro}: lời của các khung mở đầu bản gốc (Nhóm 13; null nếu khoá không có lời mở đầu),
     * {@code intro}: bản dịch theo cùng thứ tự khung (null là chưa dịch).
     */
    public record TextsView(String language, String baseLanguage, String baseTitle, String baseDescription, String title, String description, List<NodeText> modules, List<NodeText> lessons,
                            List<ActivityStatus> activities, List<String> baseIntro, List<String> intro) {
    }

    /** Bài tập ở một ngôn ngữ: bản dịch nếu có, không thì bản sao của bản gốc ({@code status} MISSING) để giáo viên dịch tại chỗ. */
    public record ActivityText(UUID id, String type, String title, JsonNode content, String status, String baseTitle) {
    }

    public record TitleEntry(UUID id, String title) {
    }

    /** Một bản dịch bài tập do AI trả, để {@link #applyTranslation}. */
    public record Translation(UUID activityId, String title, JsonNode content, boolean followsBase) {
    }

    public record TranslationResult(int applied, int skipped) {
    }

    private final JdbcClient jdbc;
    private final CourseTreeService tree;
    private final ActivityCodec codec;
    private final AuditLog audit;
    private final ObjectMapper json;
    private final CourseOverviewService overview;

    CourseTextService(JdbcClient jdbc, CourseTreeService tree, ActivityCodec codec, AuditLog audit, ObjectMapper json, CourseOverviewService overview) {
        this.overview = overview;
        this.jdbc = jdbc;
        this.tree = tree;
        this.codec = codec;
        this.audit = audit;
        this.json = json;
    }

    // ── Ngôn ngữ của khoá ─────────────────────────────────────────────────────

    private record Languages(String base, List<String> extras) {
    }

    private Languages languagesOf(UUID centerId, UUID courseId) {
        return jdbc.sql("SELECT teaching_language, extra_languages FROM courses WHERE id = :id AND center_id = :center AND removed_at IS NULL")
                .param("id", courseId).param("center", centerId)
                .query((rs, i) -> {
                    java.sql.Array array = rs.getArray("extra_languages");
                    try {
                        return new Languages(rs.getString("teaching_language"), List.of((String[]) array.getArray()));
                    } catch (java.sql.SQLException e) {
                        throw new IllegalStateException(e);
                    } finally {
                        try {
                            array.free();
                        } catch (java.sql.SQLException ignored) {
                            // không có gì để giải phóng
                        }
                    }
                }).optional().orElseThrow(CourseTreeService::courseNotFound);
    }

    private static String requireLanguage(String language) {
        if (language == null || !LANGUAGES.contains(language)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "LANGUAGE_INVALID", "Ngôn ngữ phải là " + String.join(", ", UiLanguages.SUPPORTED) + ".");
        }
        return language;
    }

    /** Ngôn ngữ thêm của khoá: 400 nếu là ngôn ngữ gốc, 404 nếu khoá chưa thêm ngôn ngữ đó. */
    private Languages requireExtra(UUID centerId, UUID courseId, String language) {
        requireLanguage(language);
        Languages languages = languagesOf(centerId, courseId);
        if (language.equals(languages.base())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "LANGUAGE_IS_BASE", "Đây là ngôn ngữ gốc của khoá: sửa trực tiếp ở trình soạn, không có bản dịch riêng.");
        }
        if (!languages.extras().contains(language)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "LANGUAGE_NOT_FOUND", "Khoá chưa có ngôn ngữ này.");
        }
        return languages;
    }

    /** Thêm một ngôn ngữ (chưa có chữ nào: mọi thứ phát bằng chữ gốc tới khi dịch). Thêm lại ngôn ngữ đã có không làm gì. */
    @Transactional
    public CourseTreeService.CourseTree addLanguage(UUID centerId, UUID courseId, String language, UUID staffId) {
        requireLanguage(language);
        tree.lockCourse(centerId, courseId);
        Languages languages = languagesOf(centerId, courseId);
        if (language.equals(languages.base())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "LANGUAGE_IS_BASE", "Đây là ngôn ngữ gốc của khoá.");
        }
        if (!languages.extras().contains(language)) {
            jdbc.sql("UPDATE courses SET extra_languages = array_append(extra_languages, :lang) WHERE id = :id").param("lang", language).param("id", courseId).update();
            tree.touch(courseId);
            audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "content.language_add", "course", courseId.toString(), Map.of("language", language));
        }
        return tree.load(centerId, courseId);
    }

    /** Gỡ một ngôn ngữ thêm cùng mọi bản chữ của nó. Ngôn ngữ gốc không gỡ được. */
    @Transactional
    public CourseTreeService.CourseTree removeLanguage(UUID centerId, UUID courseId, String language, UUID staffId) {
        tree.lockCourse(centerId, courseId);
        requireExtra(centerId, courseId, language);
        jdbc.sql("UPDATE courses SET extra_languages = array_remove(extra_languages, :lang) WHERE id = :id").param("lang", language).param("id", courseId).update();
        jdbc.sql("DELETE FROM course_texts WHERE course_id = :id AND lang = :lang").param("id", courseId).param("lang", language).update();
        jdbc.sql("DELETE FROM module_texts WHERE lang = :lang AND module_id IN (SELECT id FROM course_modules WHERE course_id = :id)").param("id", courseId).param("lang", language).update();
        jdbc.sql("DELETE FROM lesson_texts WHERE lang = :lang AND lesson_id IN (SELECT id FROM lessons WHERE course_id = :id)").param("id", courseId).param("lang", language).update();
        jdbc.sql("DELETE FROM activity_texts WHERE lang = :lang AND activity_id IN (SELECT id FROM activities WHERE course_id = :id)").param("id", courseId).param("lang", language).update();
        tree.touch(courseId);
        audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "content.language_remove", "course", courseId.toString(), Map.of("language", language));
        return tree.load(centerId, courseId);
    }

    // ── Chữ của khoá, chương, bài học ─────────────────────────────────────────

    @Transactional(readOnly = true)
    public TextsView texts(UUID centerId, UUID courseId, String language) {
        return view(centerId, courseId, language, requireExtra(centerId, courseId, language));
    }

    private TextsView view(UUID centerId, UUID courseId, String language, Languages languages) {
        record Head(String title, String description, String ctitle, String cdescription, List<String> baseIntro, List<String> intro) {
        }
        Head head = jdbc.sql("""
                        SELECT c.title, c.description, t.title AS ctitle, t.description AS cdescription, c.intro::text AS base_intro, t.intro::text AS intro
                          FROM courses c LEFT JOIN course_texts t ON t.course_id = c.id AND t.lang = :lang
                         WHERE c.id = :id AND c.center_id = :center""")
                .param("id", courseId).param("center", centerId).param("lang", language)
                .query((rs, i) -> new Head(rs.getString("title"), rs.getString("description"), rs.getString("ctitle"), rs.getString("cdescription"),
                        sayList(rs.getString("base_intro")), sayList(rs.getString("intro")))).single();
        List<NodeText> modules = jdbc.sql("""
                        SELECT m.id, m.title, t.title AS ttitle FROM course_modules m LEFT JOIN module_texts t ON t.module_id = m.id AND t.lang = :lang
                         WHERE m.course_id = :id ORDER BY m.position""")
                .param("id", courseId).param("lang", language).query((rs, i) -> new NodeText(rs.getObject("id", UUID.class), rs.getString("title"), rs.getString("ttitle"))).list();
        List<NodeText> lessons = jdbc.sql("""
                        SELECT l.id, l.title, t.title AS ttitle FROM lessons l JOIN course_modules m ON m.id = l.module_id LEFT JOIN lesson_texts t ON t.lesson_id = l.id AND t.lang = :lang
                         WHERE l.course_id = :id ORDER BY m.position, l.position""")
                .param("id", courseId).param("lang", language).query((rs, i) -> new NodeText(rs.getObject("id", UUID.class), rs.getString("title"), rs.getString("ttitle"))).list();
        List<ActivityStatus> activities = jdbc.sql("""
                        SELECT a.id, a.lesson_id, a.type, a.title, t.title AS ttitle, t.stale, (t.activity_id IS NOT NULL) AS has_text
                          FROM activities a JOIN lessons l ON l.id = a.lesson_id JOIN course_modules m ON m.id = l.module_id
                          LEFT JOIN activity_texts t ON t.activity_id = a.id AND t.lang = :lang
                         WHERE a.course_id = :id ORDER BY m.position, l.position, a.position""")
                .param("id", courseId).param("lang", language)
                .query((rs, i) -> new ActivityStatus(rs.getObject("id", UUID.class), rs.getObject("lesson_id", UUID.class), rs.getString("type"), rs.getString("title"), rs.getString("ttitle"),
                        !rs.getBoolean("has_text") ? MISSING : rs.getBoolean("stale") ? STALE : TRANSLATED)).list();
        return new TextsView(language, languages.base(), head.title(), head.description(), head.ctitle(), head.cdescription(), modules, lessons, activities, head.baseIntro(), head.intro());
    }

    /** Một ô chữ giới thiệu (lời mở đầu, giới thiệu khoá, chủ đề chặng) cần dịch: {@code key} riêng của ô, chữ gốc và trần độ dài của bản dịch. */
    public record TextGap(String key, String text, int max) {
    }

    /**
     * Những ô chữ CHƯA dịch ở một ngôn ngữ (tên khoá, mô tả, tên chương, tên bài học, lời mở đầu và giới thiệu khoá còn trống), kèm chữ gốc: phần chữ rời của lượt AI dịch khoá. Ô giáo viên đã dịch tay không có ở đây
     * nên AI không bao giờ ghi đè. Ngôn ngữ khoá chưa thêm: mọi ô (lượt dịch sẽ thêm ngôn ngữ đó).
     *
     * @param courseTitle chữ gốc của tên khoá, null nếu tên khoá đã dịch; @param description chữ gốc của mô tả, null nếu đã dịch hay khoá không có mô tả
     * @param texts lời mở đầu ({@code i:<thứ tự khung>}) và giới thiệu khoá ({@link CourseOverviewService#translationGaps})
     */
    public record TitleGap(String courseTitle, String description, List<NodeText> modules, List<NodeText> lessons, List<TextGap> texts) {

        public boolean isEmpty() {
            return courseTitle == null && description == null && modules.isEmpty() && lessons.isEmpty() && texts.isEmpty();
        }
    }

    @Transactional(readOnly = true)
    public TitleGap titleGaps(UUID centerId, UUID courseId, String language) {
        requireLanguage(language);
        Languages languages = languagesOf(centerId, courseId);
        if (language.equals(languages.base())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "LANGUAGE_IS_BASE", "Đây là ngôn ngữ gốc của khoá.");
        }
        TextsView view = view(centerId, courseId, language, languages);
        List<TextGap> extra = new java.util.ArrayList<>();
        // Lời mở đầu chỉ là ô trống khi chưa có bản dịch nào, và chỉ dịch khi dịch được đủ khung.
        if (view.intro() == null && view.baseIntro() != null && view.baseIntro().stream().noneMatch(String::isBlank)) {
            for (int i = 0; i < view.baseIntro().size(); i++) {
                extra.add(new TextGap("i:" + i, view.baseIntro().get(i), Block.MAX_SAY));
            }
        }
        extra.addAll(overview.translationGaps(courseId, language));
        return new TitleGap(view.title() == null ? view.baseTitle() : null,
                view.description() == null && view.baseDescription() != null && !view.baseDescription().isBlank() ? view.baseDescription() : null,
                view.modules().stream().filter(n -> n.title() == null).toList(), view.lessons().stream().filter(n -> n.title() == null).toList(), extra);
    }

    /**
     * Ghi các bản dịch chữ rời do AI trả, CHỈ vào ô còn trống lúc này (giáo viên có thể vừa dịch tay một ô trong lúc AI chạy): không ghi đè gì. Ô AI trả hỏng bị bỏ, không làm lỗi cả lượt.
     * Khoá của bản dịch: {@code course}, {@code description}, {@code m:<id chương>}, {@code l:<id bài học>}, {@code i:<thứ tự khung>} và các khoá giới thiệu
     * ({@link CourseOverviewService#translationGaps}).
     *
     * @param sources chữ gốc đã gửi đi theo khoá; lời mở đầu và giới thiệu chỉ ghi khi chữ gốc chưa đổi (job cũ không gửi các ô này nên không ghi gì thêm)
     * @return số ô đã ghi
     */
    @Transactional
    public int fillTitles(UUID centerId, UUID courseId, String language, Map<String, String> byKey, Map<String, String> sources) {
        tree.lockCourse(centerId, courseId);
        TextsView view = texts(centerId, courseId, language);
        int filled = 0;
        String title = view.title();
        if (title == null && name(byKey, "course", 200) != null) {
            title = name(byKey, "course", 200);
            filled++;
        }
        String description = view.description();
        if (description == null && name(byKey, "description", 2000) != null) {
            description = name(byKey, "description", 2000);
            filled++;
        }
        List<TitleEntry> modules = new java.util.ArrayList<>();
        for (NodeText node : view.modules()) {
            String text = name(byKey, "m:" + node.id(), 200);
            if (node.title() == null && text != null) {
                modules.add(new TitleEntry(node.id(), text));
                filled++;
            }
        }
        List<TitleEntry> lessons = new java.util.ArrayList<>();
        for (NodeText node : view.lessons()) {
            String text = name(byKey, "l:" + node.id(), 200);
            if (node.title() == null && text != null) {
                lessons.add(new TitleEntry(node.id(), text));
                filled++;
            }
        }
        List<String> intro = view.intro() == null ? translatedIntro(view.baseIntro(), byKey, sources) : null;
        if (intro != null) {
            filled += intro.size();
        }
        if (filled > 0) {
            putTitles(centerId, courseId, language, title, description, modules, lessons, intro);
        }
        return filled + overview.fillTranslation(courseId, language, byKey, sources);
    }

    /** Tên hay mô tả AI trả, null nếu trống hay quá trần ({@code putTitles} từ chối cả lượt nếu một ô quá dài). */
    private static String name(Map<String, String> byKey, String key, int max) {
        String text = byKey.get(key);
        return text == null || text.isBlank() || text.strip().length() > max ? null : text.strip();
    }

    /**
     * Lời mở đầu AI dịch: đủ mọi khung hoặc không ghi gì (một nửa tiếng này một nửa tiếng kia thì tệ hơn chữ gốc). null cả khi số khung hay chữ gốc đã đổi từ lúc nhận job, và khi có lời không qua
     * cùng luật với lời giáo viên nhập ({@link #introJson}).
     */
    private static List<String> translatedIntro(List<String> base, Map<String, String> byKey, Map<String, String> sources) {
        if (base == null || sources.keySet().stream().filter(key -> key.startsWith("i:")).count() != base.size()) {
            return null;
        }
        List<String> out = new java.util.ArrayList<>();
        for (int i = 0; i < base.size(); i++) {
            String text = CourseOverviewService.usable(byKey, sources, "i:" + i, base.get(i), Block.MAX_SAY);
            String accepted = text == null ? null : FreeTextPolicy.accept(text, 1, Block.MAX_SAY);
            if (accepted == null) {
                return null;
            }
            out.add(accepted);
        }
        return out;
    }

    /**
     * Ghi chữ khoá, chương, bài học ở một ngôn ngữ thêm. Tên rỗng chỉ xoá tên đã dịch (phát lại tên gốc): mô tả, lời mở đầu, giới thiệu, chủ đề chặng vẫn còn. {@code description}: {@code null} là giữ
     * nguyên, rỗng là xoá. Id chương hay bài học không thuộc khoá thì bỏ qua.
     */
    @Transactional
    public TextsView putTitles(UUID centerId, UUID courseId, String language, String title, String description, List<TitleEntry> modules, List<TitleEntry> lessons) {
        return putTitles(centerId, courseId, language, title, description, modules, lessons, null);
    }

    /**
     * Như {@link #putTitles(UUID, UUID, String, String, String, List, List)}, kèm bản dịch lời mở đầu của khoá (Nhóm 13): {@code intro} là lời của từng khung theo thứ tự khung của bản gốc (chỉ chữ; ảnh và
     * cảm xúc lấy từ bản gốc). {@code null} là giữ nguyên bản dịch hiện có, danh sách rỗng là xoá. Phải cùng số khung với bản gốc và qua cùng luật chữ với bản gốc (400 {@code INTRO_TRANSLATION_INVALID}).
     */
    @Transactional
    public TextsView putTitles(UUID centerId, UUID courseId, String language, String title, String description, List<TitleEntry> modules, List<TitleEntry> lessons, List<String> intro) {
        tree.lockCourse(centerId, courseId);
        requireExtra(centerId, courseId, language);
        String courseTitle = clean(title, 200);
        String introJson = intro == null || intro.isEmpty() ? null : introJson(courseId, intro);
        jdbc.sql("""
                        INSERT INTO course_texts (course_id, lang, title, description, intro) VALUES (:id, :lang, :title, :description, CAST(:intro AS jsonb))
                        ON CONFLICT (course_id, lang) DO UPDATE SET title = EXCLUDED.title,
                               description = CASE WHEN :setDescription THEN EXCLUDED.description ELSE course_texts.description END,
                               intro = CASE WHEN :setIntro THEN EXCLUDED.intro ELSE course_texts.intro END, updated_at = now()""")
                .param("id", courseId).param("lang", language).param("title", courseTitle).param("description", clean(description, 2000)).param("setDescription", description != null)
                .param("intro", introJson).param("setIntro", intro != null).update();
        deleteEmptyCourseText(jdbc, courseId, language);
        for (TitleEntry entry : modules == null ? List.<TitleEntry>of() : modules) {
            upsertNodeTitle("module_texts", "module_id", "course_modules", courseId, language, entry);
        }
        for (TitleEntry entry : lessons == null ? List.<TitleEntry>of() : lessons) {
            upsertNodeTitle("lesson_texts", "lesson_id", "lessons", courseId, language, entry);
        }
        deleteEmptyModuleTexts(jdbc, courseId, language);
        tree.touch(courseId);
        return texts(centerId, courseId, language);
    }

    /** Bản dịch lời mở đầu thành JSON {@code [{say}]}: đúng số khung của bản gốc, mỗi lời qua {@code FreeTextPolicy} và không quá 160 ký tự. */
    private String introJson(UUID courseId, List<String> intro) {
        String base = jdbc.sql("SELECT intro::text FROM courses WHERE id = :id").param("id", courseId).query(String.class).optional().orElse(null);
        List<String> baseSays = sayList(base);
        if (baseSays == null || baseSays.size() != intro.size()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INTRO_TRANSLATION_INVALID", "Bản dịch lời mở đầu phải có đúng " + (baseSays == null ? 0 : baseSays.size()) + " khung như bản gốc.");
        }
        com.fasterxml.jackson.databind.node.ArrayNode frames = json.createArrayNode();
        for (String say : intro) {
            String accepted = say == null ? null : FreeTextPolicy.accept(say, 1, Block.MAX_SAY);
            if (accepted == null) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "INTRO_TRANSLATION_INVALID", "Lời của mỗi khung từ 1 đến 160 ký tự, không có đường dẫn, email, số điện thoại hay ký tự ẩn.");
            }
            frames.addObject().put("say", accepted);
        }
        return frames.toString();
    }

    /** Lời ({@code say}) của từng khung trong JSON lời mở đầu; null nếu không có. */
    private List<String> sayList(String text) {
        if (text == null) {
            return null;
        }
        List<String> out = new java.util.ArrayList<>();
        read(text).forEach(frame -> out.add(frame.path("say").asText("")));
        return List.copyOf(out);
    }

    private void upsertNodeTitle(String table, String idColumn, String parentTable, UUID courseId, String language, TitleEntry entry) {
        String title = clean(entry.title(), 200);
        if (title == null) {
            // Hàng của chương còn chủ đề và "sau chặng này" nên chỉ bỏ tên; hàng của bài học chỉ có tên nên xoá.
            String clear = "module_texts".equals(table) ? "UPDATE module_texts SET title = NULL, updated_at = now()" : "DELETE FROM " + table;
            jdbc.sql(clear + " WHERE " + idColumn + " = :id AND lang = :lang AND " + idColumn + " IN (SELECT id FROM " + parentTable + " WHERE course_id = :course)")
                    .param("id", entry.id()).param("lang", language).param("course", courseId).update();
            return;
        }
        jdbc.sql("INSERT INTO " + table + " (" + idColumn + ", lang, title) SELECT id, :lang, :title FROM " + parentTable + " WHERE id = :id AND course_id = :course "
                        + "ON CONFLICT (" + idColumn + ", lang) DO UPDATE SET title = EXCLUDED.title, updated_at = now()")
                .param("id", entry.id()).param("lang", language).param("title", title).param("course", courseId).update();
    }

    /** Mọi ô đều được trống, nên xoá hàng khi không còn chữ nào: hàng rỗng không nói được gì mà vẫn đi vào bản xuất bản. Dùng chung với {@link CourseOverviewService}. */
    static void deleteEmptyCourseText(JdbcClient jdbc, UUID courseId, String language) {
        jdbc.sql("DELETE FROM course_texts WHERE course_id = :id AND lang = :lang AND title IS NULL AND description IS NULL AND intro IS NULL AND overview IS NULL")
                .param("id", courseId).param("lang", language).update();
    }

    /** Như {@link #deleteEmptyCourseText}, cho mọi chương của khoá. */
    static void deleteEmptyModuleTexts(JdbcClient jdbc, UUID courseId, String language) {
        jdbc.sql("DELETE FROM module_texts WHERE lang = :lang AND title IS NULL AND theme IS NULL AND outcome IS NULL AND module_id IN (SELECT id FROM course_modules WHERE course_id = :id)")
                .param("id", courseId).param("lang", language).update();
    }

    private static String clean(String text, int max) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String trimmed = text.strip();
        if (trimmed.length() > max) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Tối đa " + max + " ký tự.");
        }
        return trimmed;
    }

    // ── Bài tập ───────────────────────────────────────────────────────────────

    private record Base(UUID id, String type, String title, JsonNode content) {
    }

    private Base base(UUID centerId, UUID courseId, UUID activityId) {
        return jdbc.sql("SELECT id, type, title, content::text AS content FROM activities WHERE id = :id AND course_id = :course AND center_id = :center")
                .param("id", activityId).param("course", courseId).param("center", centerId)
                .query((rs, i) -> new Base(rs.getObject("id", UUID.class), rs.getString("type"), rs.getString("title"), read(rs.getString("content")))).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ACTIVITY_NOT_FOUND", "Không tìm thấy bài tập."));
    }

    /** Bài tập ở ngôn ngữ thêm: bản dịch nếu có, không thì bản sao của bài gốc để dịch tại chỗ. */
    @Transactional(readOnly = true)
    public ActivityText activity(UUID centerId, UUID courseId, UUID activityId, String language) {
        requireExtra(centerId, courseId, language);
        Base base = base(centerId, courseId, activityId);
        return jdbc.sql("SELECT title, content::text AS content, stale FROM activity_texts WHERE activity_id = :id AND lang = :lang").param("id", activityId).param("lang", language)
                .query((rs, i) -> new ActivityText(activityId, base.type(), rs.getString("title"), read(rs.getString("content")), rs.getBoolean("stale") ? STALE : TRANSLATED, base.title()))
                .optional().orElseGet(() -> new ActivityText(activityId, base.type(), base.title(), base.content(), MISSING, base.title()));
    }

    /**
     * Lưu bản dịch của một bài tập. Nội dung qua {@link ActivityCodec} và phải cùng khung với bài gốc.
     *
     * @throws ApiException 400 {@code ACTIVITY_INVALID}, {@code TRANSLATION_SKELETON_MISMATCH}
     */
    @Transactional
    public ActivityText putActivity(UUID centerId, UUID courseId, UUID activityId, String language, String title, JsonNode content, String source) {
        tree.lockCourse(centerId, courseId);
        requireExtra(centerId, courseId, language);
        Base base = base(centerId, courseId, activityId);
        String cleanTitle = clean(title, 200);
        if (cleanTitle == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Tên bài tập từ 1 đến 200 ký tự.");
        }
        boolean project = ProjectTexts.isProjectType(base.type());
        if (project && !ProjectTexts.sameShape(base.content().path("prompt"), content.path("prompt"))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "TRANSLATION_SKELETON_MISMATCH",
                    "Bản dịch phải giữ nguyên cấu trúc của bài gốc (số lựa chọn, đáp án đúng, id, đáp số, lưới, test...): chỉ đổi chữ.");
        }
        // Bài dự án (K9b): chỉ đề bài và lời giải thích dịch được; dự án mẫu, rubric, media luôn lấy từ bài gốc.
        ActivityCodec.Parsed parsed = codec.parse(ActivityType.valueOf(base.type()), project ? ProjectTexts.overlay(base.content(), content) : alignIds(base.type(), base.content(), content));
        parsed = alignListeningAudio(base, parsed);
        JsonNode normalized = parsed.json();
        if (!ActivitySkeletons.sameAs(normalizedBase(base), normalized)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "TRANSLATION_SKELETON_MISMATCH",
                    "Bản dịch phải giữ nguyên cấu trúc của bài gốc (số lựa chọn, đáp án đúng, id, đáp số, lưới, test...): chỉ đổi chữ và ảnh.");
        }
        if (!mediaBelongsToCenter(centerId, parsed)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "ACTIVITY_INVALID", "Nội dung bài không hợp lệ: ảnh hay âm thanh không có trong thư viện media của trung tâm.");
        }
        upsertActivity(activityId, language, cleanTitle, normalized, source, project);
        linkImages(activityId, parsed);
        tree.touch(courseId);
        return new ActivityText(activityId, base.type(), cleanTitle, normalized, TRANSLATED, base.title());
    }

    /** Bản dịch đang dùng file của bài gốc thì theo file mới của bài gốc, miễn lời băng vẫn khớp; file riêng của bản dịch giữ nguyên. */
    private void followListeningAudio(UUID activityId, String lang, JsonNode variant, JsonNode newBase, JsonNode previousBase) {
        if (!(variant instanceof com.fasterxml.jackson.databind.node.ObjectNode object) || !variant.path("audioMediaId").equals(previousBase.path("audioMediaId"))) {
            return;
        }
        com.fasterxml.jackson.databind.node.ObjectNode followed = object.deepCopy();
        followed.putNull("audioMediaId");
        followed.putNull("audioScriptHash");
        ListeningScripts.alignAudio(newBase, followed);
        if (!followed.equals(variant)) {
            jdbc.sql("UPDATE activity_texts SET content = CAST(:content AS jsonb), updated_at = now() WHERE activity_id = :id AND lang = :lang")
                    .param("content", followed.toString()).param("id", activityId).param("lang", lang).update();
        }
    }

    /** Bài nghe: file của bản dịch phải khớp lời băng của nó ({@link ListeningScripts#alignAudio}). */
    private ActivityCodec.Parsed alignListeningAudio(Base base, ActivityCodec.Parsed parsed) {
        if (!ListeningScripts.TYPE.equals(base.type())) {
            return parsed;
        }
        JsonNode aligned = parsed.json().deepCopy();
        ListeningScripts.alignAudio(normalizedBase(base), aligned);
        return codec.parse(ActivityType.LISTENING, aligned);
    }

    /**
     * Ảnh, âm thanh, video của bản dịch có thể khác bài gốc (có chữ hay tiếng theo ngôn ngữ), nhưng phải là media đúng loại của chính trung tâm chủ khoá: không dò được media trung tâm khác.
     */
    private boolean mediaBelongsToCenter(UUID centerId, ActivityCodec.Parsed parsed) {
        for (var ref : translatedRefs(parsed)) {
            boolean found = jdbc.sql("SELECT EXISTS (SELECT 1 FROM media_assets WHERE center_id = :center AND id = :id AND kind = :kind)")
                    .param("center", centerId).param("id", ref.id()).param("kind", ref.kind()).query(Boolean.class).single();
            if (!found) {
                return false;
            }
        }
        return true;
    }

    /** Mọi media của bản dịch: bản dịch đổi được file riêng của nó, file đó phải được kiểm và liên kết như file của bài gốc. */
    private static Set<ActivityContent.MediaRef> translatedRefs(ActivityCodec.Parsed parsed) {
        return new java.util.LinkedHashSet<>(parsed.content().mediaRefs());
    }

    /**
     * Media bản dịch dùng được ghi vào {@code activity_media} như media của bài gốc: bản xuất bản gom media từ đó ({@code course_version_media}) và việc xoá media bị chặn khi còn dùng.
     * Chỉ thêm, không bớt: ảnh cũ của bản dịch (đã đổi đi) còn dòng liên kết tới lần lưu bài gốc kế tiếp ({@code ActivityService#saveMediaRefs} dựng lại từ đầu).
     */
    private void linkImages(UUID activityId, ActivityCodec.Parsed parsed) {
        for (UUID mediaId : translatedRefs(parsed).stream().map(ActivityContent.MediaRef::id).toList()) {
            jdbc.sql("INSERT INTO activity_media (activity_id, media_id) VALUES (:activity, :media) ON CONFLICT DO NOTHING")
                    .param("activity", activityId).param("media", mediaId).update();
        }
    }

    /**
     * Bài gốc đã lưu từ trước có thể thiếu trường mà bộ kiểm mới thêm (ví dụ {@code minSprites} của rubric Sân khấu Khối, mặc định 0), còn bản dịch luôn đi qua bộ kiểm nên có trường đó:
     * so khung trực tiếp sẽ báo lệch oan với mọi bài cũ. Đưa bài gốc qua cùng bộ kiểm trước khi so.
     */
    private JsonNode normalizedBase(Base base) {
        return codec.parse(ActivityType.valueOf(base.type()), base.content()).json();
    }

    /**
     * Thẻ từ vựng không soạn id thì id suy từ MẶT TRƯỚC ({@code ActivityCodec#cardId}): bản dịch đổi mặt trước nên đổi id, mà id phải giữ nguyên theo khung (học sinh ôn lại thẻ theo id).
     * Cùng số thẻ thì mỗi thẻ dịch nhận id của thẻ gốc cùng vị trí.
     */
    private static JsonNode alignIds(String type, JsonNode base, JsonNode variant) {
        if (!"FLASHCARD".equals(type) || !variant.path("cards").isArray() || !base.path("cards").isArray() || variant.path("cards").size() != base.path("cards").size()) {
            return variant;
        }
        com.fasterxml.jackson.databind.node.ObjectNode copy = variant.deepCopy();
        for (int i = 0; i < copy.path("cards").size(); i++) {
            JsonNode baseId = base.path("cards").get(i).path("id");
            if (baseId.isTextual()) {
                ((com.fasterxml.jackson.databind.node.ObjectNode) copy.path("cards").get(i)).put("id", baseId.asText());
            }
        }
        return copy;
    }

    private void upsertActivity(UUID activityId, String language, String title, JsonNode content, String source, boolean followsBase) {
        jdbc.sql("""
                        INSERT INTO activity_texts (activity_id, lang, title, content, stale, source, follows_base) VALUES (:id, :lang, :title, CAST(:content AS jsonb), false, :source, :follows)
                        ON CONFLICT (activity_id, lang) DO UPDATE SET title = EXCLUDED.title, content = EXCLUDED.content, stale = false, source = EXCLUDED.source, follows_base = EXCLUDED.follows_base, updated_at = now()""")
                .param("id", activityId).param("lang", language).param("title", title).param("content", content.toString()).param("source", source).param("follows", followsBase).update();
    }

    /**
     * Ghi kết quả AI dịch (module {@code ai}): thêm ngôn ngữ nếu khoá chưa có rồi ghi từng bản dịch. Bản không qua {@link ActivityCodec} hay lệch khung với bài gốc (AI đổi đáp án,
     * thêm lựa chọn...) bị bỏ qua và tính vào {@code skipped}: bài đó phát chữ gốc. Gọi lại với cùng kết quả ghi đè cùng bản dịch, không nhân đôi gì.
     */
    @Transactional
    public TranslationResult applyTranslation(UUID centerId, UUID courseId, String language, List<Translation> items, UUID staffId) {
        tree.lockCourse(centerId, courseId);
        requireLanguage(language);
        Languages languages = languagesOf(centerId, courseId);
        if (language.equals(languages.base())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "LANGUAGE_IS_BASE", "Đây là ngôn ngữ gốc của khoá.");
        }
        if (!languages.extras().contains(language)) {
            jdbc.sql("UPDATE courses SET extra_languages = array_append(extra_languages, :lang) WHERE id = :id").param("lang", language).param("id", courseId).update();
        }
        int applied = 0;
        int skipped = 0;
        for (Translation item : items) {
            Base base;
            try {
                base = base(centerId, courseId, item.activityId());
            } catch (ApiException e) {
                skipped++;
                continue;
            }
            String title = item.title() == null || item.title().isBlank() ? base.title() : item.title().strip();
            // Bản dịch giáo viên đã sửa tay (còn khớp khung) không bị AI ghi đè khi dịch lại.
            if (jdbc.sql("SELECT EXISTS (SELECT 1 FROM activity_texts WHERE activity_id = :id AND lang = :lang AND source = 'TEACHER' AND NOT stale)")
                    .param("id", item.activityId()).param("lang", language).query(Boolean.class).single()) {
                skipped++;
                continue;
            }
            try {
                boolean project = ProjectTexts.isProjectType(base.type());
                if (project && !ProjectTexts.sameShape(base.content().path("prompt"), item.content().path("prompt"))) {
                    skipped++;
                    continue;
                }
                // Bài dự án (K9b): ghép lại chữ dịch vào bài gốc HIỆN TẠI (bỏ mọi trường khác), kể cả khi bài gốc đã đổi từ lúc job bắt đầu.
                ActivityCodec.Parsed parsed = codec.parse(ActivityType.valueOf(base.type()),
                        project ? ProjectTexts.overlay(base.content(), item.content()) : alignIds(base.type(), base.content(), item.content()));
                parsed = alignListeningAudio(base, parsed);
                JsonNode normalized = parsed.json();
                // AI trả id ảnh bừa thì không lọt qua khung (ảnh không còn bị so id): kiểm ảnh có thật của trung tâm.
                if (!ActivitySkeletons.sameAs(normalizedBase(base), normalized) || !mediaBelongsToCenter(centerId, parsed)) {
                    skipped++;
                    continue;
                }
                upsertActivity(item.activityId(), language, title.length() > 200 ? title.substring(0, 200) : title, normalized, "AI", project || item.followsBase());
                linkImages(item.activityId(), parsed);
                applied++;
            } catch (ApiException e) {
                skipped++;
            }
        }
        tree.touch(courseId);
        audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "content.language_translate", "course", courseId.toString(), Map.of("language", language, "applied", applied, "skipped", skipped));
        return new TranslationResult(applied, skipped);
    }

    /**
     * Gọi SAU khi nội dung bài gốc đổi (cùng transaction): bản dịch nào còn cùng khung thì giữ, lệch thì đánh {@code stale} (không phát, giáo viên sửa lại), và bản stale mà nay
     * khớp lại (giáo viên hoàn tác) thì bỏ stale.
     */
    void refreshStale(UUID activityId, String type, JsonNode newBaseContent, String previousBaseContent) {
        record Variant(String lang, JsonNode content, boolean stale, boolean followsBase) {
        }
        List<Variant> variants = jdbc.sql("SELECT lang, content::text AS content, stale, follows_base FROM activity_texts WHERE activity_id = :id").param("id", activityId)
                .query((rs, i) -> new Variant(rs.getString("lang"), read(rs.getString("content")), rs.getBoolean("stale"), rs.getBoolean("follows_base"))).list();
        for (Variant variant : variants) {
            if (variant.followsBase() && ProjectTexts.isProjectType(type)) {
                // Bài dự án (K9b): dự án mẫu, rubric, media LUÔN theo bài gốc; chỉ đề bài (khối chữ) và lời giải thích là của bản dịch. Đề đổi cấu trúc (thêm, bớt, đổi loại khối)
                // thì không ghép được từng khối: giữ đề gốc và đánh stale để giáo viên dịch lại.
                boolean aligned = ProjectTexts.sameShape(newBaseContent.path("prompt"), variant.content().path("prompt"));
                // Chữ mẫu trong design và blocks (V132 trở đi bản dịch có chữ mẫu riêng) chỉ giữ khi giáo viên không đụng tới dự án mẫu; đã sửa thì chữ gốc mới thắng, vì bản dịch cũ
                // không còn là bản dịch của chữ vừa sửa.
                JsonNode previousBase = read(previousBaseContent);
                boolean projectEdited = !previousBase.path("design").equals(newBaseContent.path("design")) || !previousBase.path("blocks").equals(newBaseContent.path("blocks"));
                JsonNode translated = variant.content();
                if (projectEdited && translated instanceof com.fasterxml.jackson.databind.node.ObjectNode object) {
                    translated = object.deepCopy().without(java.util.List.of("design", "blocks"));
                }
                com.fasterxml.jackson.databind.node.ObjectNode followed = ProjectTexts.overlay(newBaseContent, translated);
                if (!newBaseContent.path("explanation").isTextual()) {
                    followed.remove("explanation");
                }
                jdbc.sql("UPDATE activity_texts SET content = CAST(:content AS jsonb), stale = :stale, updated_at = now() WHERE activity_id = :id AND lang = :lang")
                        .param("content", followed.toString()).param("stale", !aligned).param("id", activityId).param("lang", variant.lang()).update();
                continue;
            }
            if (variant.followsBase()) {
                // Khoá ngoại ngữ: chữ em học là của bài gốc nên đi theo nó; chỉ lời giải thích là của bản dịch. Không bao giờ lệch khung.
                com.fasterxml.jackson.databind.node.ObjectNode followed = newBaseContent.deepCopy();
                JsonNode explanation = variant.content().path("explanation");
                if (explanation.isTextual() && !explanation.asText().isBlank()) {
                    followed.put("explanation", explanation.asText());
                } else {
                    followed.remove("explanation");
                }
                jdbc.sql("UPDATE activity_texts SET content = CAST(:content AS jsonb), stale = false, updated_at = now() WHERE activity_id = :id AND lang = :lang")
                        .param("content", followed.toString()).param("id", activityId).param("lang", variant.lang()).update();
                continue;
            }
            boolean stale = !ActivitySkeletons.sameAs(newBaseContent, variant.content());
            if (ListeningScripts.TYPE.equals(type) && !stale) {
                followListeningAudio(activityId, variant.lang(), variant.content(), newBaseContent, read(previousBaseContent));
            }
            if (stale != variant.stale()) {
                jdbc.sql("UPDATE activity_texts SET stale = :stale, updated_at = now() WHERE activity_id = :id AND lang = :lang").param("stale", stale).param("id", activityId).param("lang", variant.lang()).update();
            }
        }
    }

    /** Mọi chữ của khoá ở các ngôn ngữ thêm, cho bản xuất bản (snapshot 11): không bản stale. */
    Map<String, Object> snapshotTexts(UUID courseId) {
        Map<String, Object> out = new LinkedHashMap<>();
        // Mỗi loại một câu SELECT cho cả khoá, gom theo (loại, id, ngôn ngữ).
        Map<String, Map<UUID, Map<String, Object>>> byKind = new LinkedHashMap<>();
        jdbc.sql("SELECT lang, title, description, intro::text AS intro FROM course_texts WHERE course_id = :id").param("id", courseId)
                .query((rs, i) -> {
                    Map<String, Object> entry = new LinkedHashMap<>();
                    entry.put("title", rs.getString("title"));
                    entry.put("description", rs.getString("description"));
                    if (rs.getString("intro") != null) {
                        entry.put("intro", read(rs.getString("intro")));
                    }
                    byKind.computeIfAbsent("course", k -> new LinkedHashMap<>()).computeIfAbsent(courseId, k -> new LinkedHashMap<>()).put(rs.getString("lang"), entry);
                    return null;
                }).list();
        jdbc.sql("SELECT t.module_id, t.lang, t.title FROM module_texts t JOIN course_modules m ON m.id = t.module_id WHERE m.course_id = :id AND t.title IS NOT NULL").param("id", courseId)
                .query((rs, i) -> {
                    byKind.computeIfAbsent("module", k -> new LinkedHashMap<>()).computeIfAbsent(rs.getObject("module_id", UUID.class), k -> new LinkedHashMap<>()).put(rs.getString("lang"), Map.of("title", rs.getString("title")));
                    return null;
                }).list();
        jdbc.sql("SELECT t.lesson_id, t.lang, t.title FROM lesson_texts t JOIN lessons l ON l.id = t.lesson_id WHERE l.course_id = :id").param("id", courseId)
                .query((rs, i) -> {
                    byKind.computeIfAbsent("lesson", k -> new LinkedHashMap<>()).computeIfAbsent(rs.getObject("lesson_id", UUID.class), k -> new LinkedHashMap<>()).put(rs.getString("lang"), Map.of("title", rs.getString("title")));
                    return null;
                }).list();
        // Bài nghe: bản dịch chưa có file riêng (lời băng đã dịch) không vào bản xuất bản, em học bản gốc đủ cả lời, câu hỏi và âm thanh.
        jdbc.sql("""
                        SELECT t.activity_id, t.lang, t.title, t.content::text AS content FROM activity_texts t JOIN activities a ON a.id = t.activity_id
                         WHERE a.course_id = :id AND NOT t.stale AND NOT (a.type = 'LISTENING' AND t.content ->> 'audioMediaId' IS NULL)""").param("id", courseId)
                .query((rs, i) -> {
                    Map<String, Object> entry = new LinkedHashMap<>();
                    entry.put("title", rs.getString("title"));
                    entry.put("content", read(rs.getString("content")));
                    byKind.computeIfAbsent("activity", k -> new LinkedHashMap<>()).computeIfAbsent(rs.getObject("activity_id", UUID.class), k -> new LinkedHashMap<>()).put(rs.getString("lang"), entry);
                    return null;
                }).list();
        out.putAll(byKind);
        return out;
    }

    private JsonNode read(String text) {
        try {
            return json.readTree(text);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Nội dung đã lưu không phải JSON", e);
        }
    }
}
