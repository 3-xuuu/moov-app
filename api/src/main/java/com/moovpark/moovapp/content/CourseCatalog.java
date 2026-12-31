package com.moovpark.moovapp.content;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

/**
 * API công khai của module {@code content} cho module khác: khoá nào trung tâm được gắn mã, tên khoá để hiển thị.
 * Module khác không đọc bảng {@code courses} trực tiếp.
 */
@Service
public class CourseCatalog {

    /** Khoá của chính trung tâm. */
    public static final String SOURCE_OWN = "OWN";

    /** Khoá kho Moov trung tâm đã "Thêm vào app" (plan mục 4.8). */
    public static final String SOURCE_LIBRARY = "LIBRARY";

    /** @param source {@link #SOURCE_OWN} hoặc {@link #SOURCE_LIBRARY}: giá credit mỗi mã theo nguồn (setting {@code code.credit_cost}) */
    public record Course(UUID id, String title, String source) {
    }

    private final JdbcClient jdbc;

    CourseCatalog(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Khoá mà trung tâm này được phát mã: khoá của chính nó, hoặc khoá kho đã thêm vào app và chưa gỡ, và chưa lưu trữ (V85). Khoá
     * của trung tâm khác (kể cả khoá kho chưa thêm) trả rỗng, như không tồn tại. Cần nhìn cả khoá đã lưu trữ (báo cáo cũ của khoá):
     * {@link #findKnown}.
     */
    @Transactional(readOnly = true)
    public Optional<Course> findUsable(UUID centerId, UUID courseId) {
        return jdbc.sql("""
                        SELECT c.id, c.title, CASE WHEN c.center_id = :center THEN 'OWN' ELSE 'LIBRARY' END AS source
                          FROM courses c
                         WHERE c.id = :id AND c.removed_at IS NULL AND c.archived_at IS NULL
                           AND (c.center_id = :center
                                OR EXISTS (SELECT 1 FROM center_courses cc
                                            WHERE cc.center_id = :center AND cc.course_id = c.id AND cc.removed_at IS NULL))""")
                .param("id", courseId).param("center", centerId)
                .query((rs, i) -> new Course(rs.getObject("id", UUID.class), rs.getString("title"), rs.getString("source")))
                .optional();
    }

    /**
     * Trong các khoá này, khoá nào trung tâm dùng được (cùng luật {@link #findUsable}), bằng MỘT câu SELECT: cho danh sách sản phẩm công khai, nơi hỏi từng
     * khoá một sẽ chạy sản phẩm x khoá câu lệnh cho mỗi lượt đọc không đăng nhập.
     */
    @Transactional(readOnly = true)
    public java.util.Set<UUID> usableAmong(UUID centerId, java.util.Collection<UUID> courseIds) {
        if (courseIds.isEmpty()) {
            return java.util.Set.of();
        }
        return new java.util.HashSet<>(jdbc.sql("""
                        SELECT c.id FROM courses c
                         WHERE c.id IN (:ids) AND c.removed_at IS NULL AND c.archived_at IS NULL
                           AND (c.center_id = :center
                                OR EXISTS (SELECT 1 FROM center_courses cc
                                            WHERE cc.center_id = :center AND cc.course_id = c.id AND cc.removed_at IS NULL))""")
                .param("ids", courseIds).param("center", centerId).query(UUID.class).list());
    }

    /** Như {@link #findUsable} nhưng nhận cả khoá đã lưu trữ: để lọc báo cáo, xuất danh sách học sinh của khoá đã ẩn. */
    @Transactional(readOnly = true)
    public Optional<Course> findKnown(UUID centerId, UUID courseId) {
        return jdbc.sql("""
                        SELECT c.id, c.title, CASE WHEN c.center_id = :center THEN 'OWN' ELSE 'LIBRARY' END AS source
                          FROM courses c
                         WHERE c.id = :id AND c.removed_at IS NULL
                           AND (c.center_id = :center
                                OR EXISTS (SELECT 1 FROM center_courses cc
                                            WHERE cc.center_id = :center AND cc.course_id = c.id AND cc.removed_at IS NULL))""")
                .param("id", courseId).param("center", centerId)
                .query((rs, i) -> new Course(rs.getObject("id", UUID.class), rs.getString("title"), rs.getString("source")))
                .optional();
    }

    /**
     * Khoá còn sống (chưa bị Moov admin gỡ vì khiếu nại), KHÔNG xét việc trung tâm đã gỡ khoá khỏi app. Dùng cho mã đã
     * phát: trung tâm gỡ khoá khỏi app thì không tạo lô mới, nhưng mã đã bán vẫn kích hoạt được (plan mục 4.8, B1).
     */
    @Transactional(readOnly = true)
    public boolean isLive(UUID courseId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM courses WHERE id = :id AND removed_at IS NULL)")
                .param("id", courseId).query(Boolean.class).single();
    }

    /** Một bản xuất bản mới (từ bản thứ hai của khoá trở đi) cho job báo nội dung mới (B15). */
    public record PublishedVersion(UUID versionId, UUID courseId, int version, java.time.Instant publishedAt) {
    }

    /**
     * Các bản xuất bản từ {@code since} của khoá còn sống, từ bản thứ hai trở đi (bản đầu của khoá chưa có gì để gọi là "mới"), cũ nhất trước,
     * quét keyset theo (thời điểm xuất bản, id): {@code after} là {@link PublishedVersion} cuối của trang trước (null là trang đầu). Không
     * đọc snapshot: rẻ, để job lọc những bản đã xét rồi mới gọi {@link #newContent}. Quét hết khoảng thời gian chứ không cắt ở một trần cố
     * định: bản đã xét xếp trước không được che các bản mới hơn.
     */
    @Transactional(readOnly = true)
    public List<PublishedVersion> publishedSince(java.time.Instant since, PublishedVersion after, int limit) {
        return jdbc.sql("""
                        SELECT v.id, v.course_id, v.version, v.published_at FROM course_versions v
                          JOIN courses c ON c.id = v.course_id AND c.removed_at IS NULL
                         WHERE v.published_at >= :since AND v.version > 1
                           AND (CAST(:afterId AS uuid) IS NULL OR (v.published_at, v.id) > (CAST(:afterAt AS timestamptz), CAST(:afterId AS uuid)))
                         ORDER BY v.published_at, v.id LIMIT :limit""")
                .param("since", java.time.OffsetDateTime.ofInstant(since, java.time.ZoneOffset.UTC)).param("limit", limit)
                .param("afterId", after == null ? null : after.versionId())
                .param("afterAt", after == null ? null : java.time.OffsetDateTime.ofInstant(after.publishedAt(), java.time.ZoneOffset.UTC))
                .query((rs, i) -> new PublishedVersion(rs.getObject("id", UUID.class), rs.getObject("course_id", UUID.class), rs.getInt("version"),
                        rs.getObject("published_at", java.time.OffsetDateTime.class).toInstant()))
                .list();
    }

    /** Cái gì mới ở một bản xuất bản so với bản ngay trước nó: chặng và bài học có id chưa từng có ở bản trước. */
    public record NewContent(UUID versionId, UUID courseId, String title, int newModules, int newLessons) {
    }

    /**
     * Chặng và bài học mới của các bản xuất bản, so theo id với bản liền trước (đổi tên hay sắp xếp lại không tính là mới). Đọc snapshot
     * bằng jsonb trong SQL, không parse ở Java; số câu SQL cố định.
     */
    @Transactional(readOnly = true)
    public List<NewContent> newContent(Collection<UUID> versionIds) {
        if (versionIds.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("""
                        SELECT v.id, v.course_id, v.snapshot ->> 'title' AS title,
                               (SELECT count(*) FROM jsonb_array_elements(v.snapshot -> 'modules') m
                                 WHERE NOT EXISTS (SELECT 1 FROM jsonb_array_elements(p.snapshot -> 'modules') pm WHERE pm ->> 'id' = m ->> 'id')) AS new_modules,
                               (SELECT count(*) FROM jsonb_array_elements(v.snapshot -> 'modules') m, jsonb_array_elements(m -> 'lessons') l
                                 WHERE NOT EXISTS (SELECT 1 FROM jsonb_array_elements(p.snapshot -> 'modules') pm, jsonb_array_elements(pm -> 'lessons') pl
                                                    WHERE pl ->> 'id' = l ->> 'id')) AS new_lessons
                          FROM course_versions v
                          JOIN course_versions p ON p.course_id = v.course_id AND p.version = v.version - 1
                         WHERE v.id IN (:ids)""")
                .param("ids", versionIds)
                .query((rs, i) -> new NewContent(rs.getObject("id", UUID.class), rs.getObject("course_id", UUID.class), rs.getString("title"),
                        rs.getInt("new_modules"), rs.getInt("new_lessons")))
                .list();
    }

    /** Trong danh sách, những khoá còn sống (chưa bị gỡ): một câu SELECT. Id không tồn tại hay đã gỡ thì vắng. */
    @Transactional(readOnly = true)
    public java.util.Set<UUID> live(Collection<UUID> courseIds) {
        if (courseIds.isEmpty()) {
            return java.util.Set.of();
        }
        return new java.util.HashSet<>(jdbc.sql("SELECT id FROM courses WHERE removed_at IS NULL AND id IN (:ids)").param("ids", courseIds).query(UUID.class).list());
    }

    /** Chữ của một ngôn ngữ thêm đã xuất bản; ô nào chưa dịch là null. */
    public record Translation(String title, String description) {
    }

    /**
     * Tên và mô tả khoá ở mọi ngôn ngữ người xem được thấy. MỘT chỗ giữ luật chọn chữ, để thẻ khoá và trang khoá không lệch nhau: tiếng người xem,
     * rồi tiếng Anh, rồi chữ gốc ({@link PublishedCourses#preferredFor}), xét RIÊNG từng ô vì bản dịch có thể mới có mô tả mà chưa có tên.
     *
     * @param baseLanguage ngôn ngữ của chữ gốc ({@code courses.teaching_language})
     * @param translations theo ngôn ngữ, CHỈ ngôn ngữ thêm có trong bản xuất bản mới nhất: ngôn ngữ vừa thêm, còn dịch dở thì chưa hiện
     */
    public record Localized(String baseLanguage, String baseTitle, String baseDescription, Map<String, Translation> translations) {

        public String title(String locale) {
            return pick(locale, Translation::title, baseTitle);
        }

        public String description(String locale) {
            return pick(locale, Translation::description, baseDescription);
        }

        /**
         * Ngôn ngữ một học sinh đang đọc khoá này: ngôn ngữ em đã chọn cho khoá nếu khoá còn có, không thì ngôn ngữ app. Cùng thứ tự với {@code learning.StudentLanguages}, để chuông
         * và màn phụ huynh gọi tên khoá giống trang chủ của em. Đặt ở đây vì {@code code} không phụ thuộc {@code learning} được.
         *
         * @param chosen ngôn ngữ em đã chọn ({@code enrollments.language}), null nếu chưa chọn
         */
        public String studentLocale(String chosen, String appLocale) {
            return chosen != null && (chosen.equals(baseLanguage) || translations.containsKey(chosen)) ? chosen : appLocale;
        }

        /** Các ngôn ngữ thêm được xét trước chữ gốc cho người xem {@code locale}, theo thứ tự ưu tiên; rỗng là phát chữ gốc (null hay mã lạ cũng vậy). */
        public List<String> languagesFor(String locale) {
            List<String> out = new ArrayList<>();
            for (String candidate : PublishedCourses.preferredFor(locale)) {
                if (candidate == null) {
                    continue;
                }
                // Tới ngôn ngữ gốc thì dừng: chữ gốc đứng trước mọi ngôn ngữ xếp sau nó.
                if (candidate.equals(baseLanguage)) {
                    break;
                }
                if (translations.containsKey(candidate)) {
                    out.add(candidate);
                }
            }
            return out;
        }

        private String pick(String locale, Function<Translation, String> field, String base) {
            for (String language : languagesFor(locale)) {
                String text = field.apply(translations.get(language));
                if (text != null && !text.isBlank()) {
                    return text;
                }
            }
            return base;
        }
    }

    /**
     * Chữ mọi ngôn ngữ của các khoá, MỘT câu SELECT cho cả danh sách; id không tồn tại thì vắng. Tên và mô tả đọc thẳng như chữ gốc (sửa không cần xuất
     * bản lại); bản xuất bản mới nhất quyết định ngôn ngữ NÀO được hiện. Ngôn ngữ vừa gỡ ở Studio mà chưa xuất bản lại thì dùng chữ của bản xuất bản,
     * để trang khoá không nửa tiếng này nửa tiếng kia.
     */
    @Transactional(readOnly = true)
    public Map<UUID, Localized> localized(Collection<UUID> courseIds) {
        return localized(courseIds, """
                c.teaching_language AS base_language, c.title, COALESCE(c.description, '') AS description,
                CASE WHEN p.lang = ANY (c.extra_languages) THEN t.title ELSE v.snapshot -> 'texts' -> p.lang ->> 'title' END AS translated_title,
                CASE WHEN p.lang = ANY (c.extra_languages) THEN t.description ELSE v.snapshot -> 'texts' -> p.lang ->> 'description' END AS translated_description""");
    }

    /**
     * Như {@link #localized} nhưng chữ lấy từ bản xuất bản mới nhất, đúng tên học sinh thấy ở trang chủ: cho chuông, thư và màn của gia đình. Tên giáo viên đang sửa mà
     * chưa xuất bản không lọt ra ngoài. Khoá chưa xuất bản lần nào thì dùng chữ đang có.
     */
    @Transactional(readOnly = true)
    public Map<UUID, Localized> publishedTexts(Collection<UUID> courseIds) {
        return localized(courseIds, """
                COALESCE(v.snapshot -> 'languages' ->> 0, c.teaching_language) AS base_language,
                COALESCE(NULLIF(btrim(v.snapshot ->> 'title'), ''), c.title) AS title,
                COALESCE(CASE WHEN v.snapshot IS NULL THEN c.description ELSE v.snapshot ->> 'description' END, '') AS description,
                v.snapshot -> 'texts' -> p.lang ->> 'title' AS translated_title, v.snapshot -> 'texts' -> p.lang ->> 'description' AS translated_description""");
    }

    /** @param texts các cột chữ của câu SELECT (hằng trong lớp này, không phải dữ liệu người dùng) */
    private Map<UUID, Localized> localized(Collection<UUID> courseIds, String texts) {
        Map<UUID, Localized> out = new HashMap<>();
        if (courseIds.isEmpty()) {
            return out;
        }
        jdbc.sql("""
                        SELECT c.id, p.lang, %s
                          FROM courses c
                          LEFT JOIN LATERAL (
                              SELECT snapshot FROM course_versions cv WHERE cv.course_id = c.id ORDER BY cv.version DESC LIMIT 1
                          ) v ON true
                          LEFT JOIN LATERAL jsonb_array_elements_text(v.snapshot -> 'languages') AS p(lang) ON true
                          LEFT JOIN course_texts t ON t.course_id = c.id AND t.lang = p.lang
                         WHERE c.id IN (:ids)""".formatted(texts))
                .param("ids", courseIds)
                .query((rs, i) -> {
                    UUID id = rs.getObject("id", UUID.class);
                    Localized course = out.get(id);
                    if (course == null) {
                        course = new Localized(rs.getString("base_language"), rs.getString("title"), rs.getString("description"), new HashMap<>());
                        out.put(id, course);
                    }
                    String language = rs.getString("lang");
                    if (language != null && !language.equals(course.baseLanguage())) {
                        course.translations().put(language, new Translation(rs.getString("translated_title"), rs.getString("translated_description")));
                    }
                    return id;
                })
                .list();
        return out;
    }

    /** Như {@link #titles(Collection)} nhưng theo ngôn ngữ người đọc, cho chữ gửi ra ngoài (thư). Luật chọn ở {@link Localized}. */
    @Transactional(readOnly = true)
    public Map<UUID, String> titles(Collection<UUID> courseIds, String locale) {
        Map<UUID, String> titles = new HashMap<>();
        localized(courseIds).forEach((id, course) -> titles.put(id, course.title(locale)));
        return titles;
    }

    /**
     * Tên GỐC của khoá, một câu SELECT cho cả danh sách. Id không tồn tại thì vắng trong kết quả. Màn quản trị, báo cáo, file xuất, sổ, đơn hàng, hoá đơn
     * và chứng chỉ dùng hàm này: chúng phải giữ tên gốc.
     */
    @Transactional(readOnly = true)
    public Map<UUID, String> titles(Collection<UUID> courseIds) {
        Map<UUID, String> titles = new HashMap<>();
        if (courseIds.isEmpty()) {
            return titles;
        }
        jdbc.sql("SELECT id, title FROM courses WHERE id IN (:ids)")
                .param("ids", courseIds)
                .query((rs, i) -> titles.put(rs.getObject("id", UUID.class), rs.getString("title")))
                .list();
        return titles;
    }

    /** Tên các khoá nối bằng dấu phẩy, giữ thứ tự truyền vào và bỏ id trùng/khoá không còn; dùng cho thư nêu tên khoá học. */
    @Transactional(readOnly = true)
    public String joinedTitles(Collection<UUID> courseIds) {
        return join(courseIds, titles(courseIds));
    }

    /** Như {@link #joinedTitles(Collection)} theo ngôn ngữ người đọc. */
    @Transactional(readOnly = true)
    public String joinedTitles(Collection<UUID> courseIds, String locale) {
        return join(courseIds, titles(courseIds, locale));
    }

    private static String join(Collection<UUID> courseIds, Map<UUID, String> titles) {
        StringBuilder out = new StringBuilder();
        java.util.Set<UUID> seen = new java.util.HashSet<>();
        for (UUID id : courseIds) {
            if (!seen.add(id)) {
                continue;
            }
            String title = titles.get(id);
            if (title == null || title.isBlank()) {
                continue;
            }
            if (out.length() > 0) {
                out.append(", ");
            }
            out.append(title.strip());
        }
        return out.toString();
    }

    /**
     * Thế giới của các khoá, KỂ CẢ khoá đã bị gỡ (danh sách lô mã vẫn phải hiện ảnh khoá của lô cũ). Khoá chưa chọn thế giới hay không
     * có thì vắng trong kết quả.
     */
    @Transactional(readOnly = true)
    public Map<UUID, String> worlds(Collection<UUID> courseIds) {
        Map<UUID, String> worlds = new HashMap<>();
        if (courseIds.isEmpty()) {
            return worlds;
        }
        jdbc.sql("SELECT id, world FROM courses WHERE id IN (:ids) AND world IS NOT NULL")
                .param("ids", courseIds)
                .query((rs, i) -> worlds.put(rs.getObject("id", UUID.class), rs.getString("world")))
                .list();
        return worlds;
    }

    /** @param world thế giới trung tâm chọn ở Studio; null nếu chưa chọn (app tự chọn theo id khoá) */
    public record Summary(String title, String world) {
    }

    /** Tên và thế giới của các khoá CÒN SỐNG (chưa bị Moov admin gỡ), một câu SELECT. Id không tồn tại hay đã gỡ thì vắng trong kết quả. */
    @Transactional(readOnly = true)
    public Map<UUID, Summary> summaries(Collection<UUID> courseIds) {
        Map<UUID, Summary> summaries = new HashMap<>();
        if (courseIds.isEmpty()) {
            return summaries;
        }
        jdbc.sql("SELECT id, title, world FROM courses WHERE id IN (:ids) AND removed_at IS NULL")
                .param("ids", courseIds)
                .query((rs, i) -> summaries.put(rs.getObject("id", UUID.class), new Summary(rs.getString("title"), rs.getString("world"))))
                .list();
        return summaries;
    }

    /**
     * Số khoá của chính trung tâm có thay đổi chưa xuất bản (chưa từng xuất bản, hoặc sửa sau lần xuất bản gần nhất).
     * Khoá đã bị gỡ không tính.
     */
    @Transactional(readOnly = true)
    public long countUnpublished(UUID centerId) {
        return jdbc.sql("""
                        SELECT count(*) FROM courses
                         WHERE center_id = :center AND removed_at IS NULL AND archived_at IS NULL AND (published_at IS NULL OR updated_at > published_at)""")
                .param("center", centerId).query(Long.class).single();
    }

    /** Thông tin công khai của một khoá để trang bán/giới thiệu cho phụ huynh (không có đáp án, không có id học sinh). */
    public record PublicCourse(UUID id, String title, String description, String world, Integer ageMin, Integer ageMax, Integer durationWeeks,
                               int modules, int lessons, int activities) {
    }

    /**
     * Thông tin công khai của các khoá đã xuất bản mà trung tâm dùng được (cùng luật {@link #findUsable}). Dùng cho trang giới thiệu khoá học
     * của trung tâm: một câu SELECT, số chặng/bài/bài tập đếm từ bản xuất bản mới nhất.
     */
    @Transactional(readOnly = true)
    public Map<UUID, PublicCourse> publicDetails(UUID centerId, Collection<UUID> courseIds) {
        Map<UUID, PublicCourse> out = new HashMap<>();
        if (courseIds.isEmpty()) {
            return out;
        }
        List<PublicCourse> rows = jdbc.sql("""
                        SELECT c.id, c.title, COALESCE(c.description, '') AS description, c.world, c.age_min, c.age_max, c.duration_weeks,
                               COALESCE(jsonb_array_length(COALESCE(v.snapshot -> 'modules', '[]'::jsonb)), 0) AS modules,
                               COALESCE((SELECT sum(jsonb_array_length(COALESCE(m -> 'lessons', '[]'::jsonb)))
                                           FROM jsonb_array_elements(COALESCE(v.snapshot -> 'modules', '[]'::jsonb)) m), 0) AS lessons,
                               COALESCE((SELECT sum(jsonb_array_length(COALESCE(l -> 'activities', '[]'::jsonb)))
                                           FROM jsonb_array_elements(COALESCE(v.snapshot -> 'modules', '[]'::jsonb)) m
                                           CROSS JOIN LATERAL jsonb_array_elements(COALESCE(m -> 'lessons', '[]'::jsonb)) l), 0) AS activities
                          FROM courses c
                          LEFT JOIN LATERAL (
                              SELECT snapshot FROM course_versions cv WHERE cv.course_id = c.id ORDER BY cv.version DESC LIMIT 1
                          ) v ON true
                         WHERE c.id IN (:ids) AND c.removed_at IS NULL AND c.archived_at IS NULL AND c.published_at IS NOT NULL
                           AND (c.center_id = :center
                                OR EXISTS (SELECT 1 FROM center_courses cc
                                            WHERE cc.center_id = :center AND cc.course_id = c.id AND cc.removed_at IS NULL))""")
                .param("ids", courseIds).param("center", centerId)
                .query((rs, i) -> {
                    Integer ageMin = (Integer) rs.getObject("age_min");
                    Integer ageMax = (Integer) rs.getObject("age_max");
                    Integer weeks = (Integer) rs.getObject("duration_weeks");
                    return new PublicCourse(rs.getObject("id", UUID.class), rs.getString("title"), rs.getString("description"), rs.getString("world"),
                            ageMin, ageMax, weeks, rs.getInt("modules"), rs.getInt("lessons"), rs.getInt("activities"));
                })
                .list();
        for (PublicCourse row : rows) {
            out.put(row.id(), row);
        }
        return out;
    }

    public record CenterCourse(UUID centerId, UUID courseId) {
    }

    /** @param published đã từng xuất bản (chỉ khoá đã xuất bản được bày ở trang tìm khoá) */
    public record StoreCourse(CenterCourse key, boolean published, String world, Integer ageMin, Integer ageMax, int lessons, String subject) {
    }

    /**
     * Trong các cặp (trung tâm, khoá), những khoá trung tâm đó còn dùng được (cùng luật {@link #findUsable}), kèm thông tin bày ở trang tìm
     * khoá. MỘT câu SELECT cho mọi trung tâm; cặp không dùng được thì vắng.
     */
    @Transactional(readOnly = true)
    public Map<CenterCourse, StoreCourse> storeCourses(Collection<CenterCourse> pairs) {
        Map<CenterCourse, StoreCourse> out = new HashMap<>();
        if (pairs.isEmpty()) {
            return out;
        }
        jdbc.sql("""
                        SELECT p.center_id, c.id, c.world, c.age_min, c.age_max, c.subject,
                               c.published_at IS NOT NULL AS published,
                               COALESCE((SELECT sum(jsonb_array_length(COALESCE(m -> 'lessons', '[]'::jsonb)))
                                           FROM jsonb_array_elements(COALESCE(v.snapshot -> 'modules', '[]'::jsonb)) m), 0) AS lessons
                          FROM unnest(CAST(:centers AS uuid[]), CAST(:courses AS uuid[])) AS p(center_id, course_id)
                          JOIN courses c ON c.id = p.course_id AND c.removed_at IS NULL AND c.archived_at IS NULL
                          LEFT JOIN LATERAL (
                              SELECT snapshot FROM course_versions cv WHERE cv.course_id = c.id ORDER BY cv.version DESC LIMIT 1
                          ) v ON true
                         WHERE c.center_id = p.center_id
                            OR EXISTS (SELECT 1 FROM center_courses cc
                                        WHERE cc.center_id = p.center_id AND cc.course_id = c.id AND cc.removed_at IS NULL)""")
                .param("centers", pairs.stream().map(pair -> pair.centerId().toString()).toArray(String[]::new))
                .param("courses", pairs.stream().map(pair -> pair.courseId().toString()).toArray(String[]::new))
                .query((rs, i) -> {
                    CenterCourse key = new CenterCourse(rs.getObject("center_id", UUID.class), rs.getObject("id", UUID.class));
                    return out.put(key, new StoreCourse(key, rs.getBoolean("published"), rs.getString("world"), (Integer) rs.getObject("age_min"),
                            (Integer) rs.getObject("age_max"), rs.getInt("lessons"), rs.getString("subject")));
                })
                .list();
        return out;
    }

    /** Nước bán (V160) của những khoá CÓ giới hạn, một câu SELECT. Khoá bán ở mọi nước (hay không tồn tại) thì vắng. */
    @Transactional(readOnly = true)
    public Map<UUID, List<String>> saleCountries(Collection<UUID> courseIds) {
        Map<UUID, List<String>> out = new HashMap<>();
        if (courseIds.isEmpty()) {
            return out;
        }
        jdbc.sql("SELECT id, sale_countries FROM courses WHERE id IN (:ids) AND sale_countries IS NOT NULL")
                .param("ids", courseIds)
                .query((rs, i) -> out.put(rs.getObject("id", UUID.class), List.of((String[]) rs.getArray("sale_countries").getArray())))
                .list();
        return out;
    }

    /** Một chặng của trang giới thiệu: tên và tên các bài học thường (không có bài thi, dự án tốt nghiệp). */
    public record LandingChapter(String title, List<String> lessons) {
    }

    /**
     * Trang giới thiệu khoá cho phụ huynh, phần TỰ DỰNG từ bản xuất bản mới nhất: thông tin chung ({@link PublicCourse}), các chặng và tên bài học,
     * và khoá có bài thi chứng chỉ, dự án tốt nghiệp hay không. Chỉ tên, KHÔNG có nội dung bài, đáp án hay id học sinh.
     */
    public record Landing(PublicCourse course, List<LandingChapter> chapters, boolean hasCertificate, boolean hasCapstone) {
    }

    /**
     * Rỗng nếu khoá không dùng được ở trung tâm (cùng luật với {@link #publicDetails}: chưa xuất bản, đã gỡ hay lưu trữ, không của trung tâm). Tên, mô tả theo
     * ngôn ngữ người xem ({@link Localized}); tên chặng, bài lấy bản dịch trong bản xuất bản theo cùng thứ tự ngôn ngữ.
     */
    @Transactional(readOnly = true)
    public Optional<Landing> landing(UUID centerId, UUID courseId, String locale) {
        PublicCourse found = publicDetails(centerId, List.of(courseId)).get(courseId);
        if (found == null) {
            return Optional.empty();
        }
        Localized text = localized(List.of(courseId)).get(courseId);
        PublicCourse course = new PublicCourse(found.id(), text.title(locale), text.description(locale), found.world(), found.ageMin(), found.ageMax(),
                found.durationWeeks(), found.modules(), found.lessons(), found.activities());
        record Row(int module, String moduleTitle, String lessonTitle, String kind, String examRole, boolean capstone) {
        }
        List<Row> rows = jdbc.sql("""
                        SELECT m.ord::int AS module,
                               COALESCE((SELECT m.val -> 'texts' -> x.lang ->> 'title' FROM unnest(CAST(:langs AS text[])) WITH ORDINALITY AS x(lang, n)
                                          WHERE btrim(m.val -> 'texts' -> x.lang ->> 'title') <> '' ORDER BY x.n LIMIT 1), m.val ->> 'title') AS module_title,
                               COALESCE((SELECT l.val -> 'texts' -> x.lang ->> 'title' FROM unnest(CAST(:langs AS text[])) WITH ORDINALITY AS x(lang, n)
                                          WHERE btrim(l.val -> 'texts' -> x.lang ->> 'title') <> '' ORDER BY x.n LIMIT 1), l.val ->> 'title') AS lesson_title,
                               COALESCE(l.val ->> 'kind', '') AS kind, l.val ->> 'examRole' AS exam_role,
                               COALESCE((l.val ->> 'capstone')::boolean, false) AS capstone
                          FROM (SELECT snapshot FROM course_versions WHERE course_id = :id ORDER BY version DESC LIMIT 1) v
                          CROSS JOIN LATERAL jsonb_array_elements(COALESCE(v.snapshot -> 'modules', '[]'::jsonb)) WITH ORDINALITY AS m(val, ord)
                          CROSS JOIN LATERAL jsonb_array_elements(COALESCE(m.val -> 'lessons', '[]'::jsonb)) WITH ORDINALITY AS l(val, ord)
                         ORDER BY m.ord, l.ord""")
                .param("id", courseId).param("langs", text.languagesFor(locale).toArray(String[]::new))
                .query((rs, i) -> new Row(rs.getInt("module"), rs.getString("module_title"), rs.getString("lesson_title"), rs.getString("kind"),
                        rs.getString("exam_role"), rs.getBoolean("capstone")))
                .list();
        java.util.LinkedHashMap<Integer, String> titles = new java.util.LinkedHashMap<>();
        java.util.Map<Integer, List<String>> lessons = new HashMap<>();
        boolean cert = false;
        boolean capstone = false;
        for (Row row : rows) {
            titles.putIfAbsent(row.module(), row.moduleTitle());
            lessons.computeIfAbsent(row.module(), k -> new java.util.ArrayList<>());
            cert |= "CERT".equals(row.examRole());
            capstone |= row.capstone();
            // Bài thi (EXAM) và dự án tốt nghiệp không phải "bài học" của chặng.
            if (!"EXAM".equals(row.kind()) && !row.capstone() && row.lessonTitle() != null) {
                lessons.get(row.module()).add(row.lessonTitle());
            }
        }
        List<LandingChapter> chapters = titles.entrySet().stream()
                .map(e -> new LandingChapter(e.getValue(), lessons.getOrDefault(e.getKey(), List.of())))
                .filter(c -> !c.lessons().isEmpty())
                .toList();
        return Optional.of(new Landing(course, chapters, cert, capstone));
    }

    /** @param hasCourse có khoá riêng (chưa gỡ, chưa lưu trữ); @param hasPublished có khoá riêng đã xuất bản ít nhất một lần */
    public record OwnCourses(boolean hasCourse, boolean hasPublished) {
    }

    /** Hai bước "Bắt đầu" của Tổng quan (C2): có khoá riêng, đã xuất bản. Một câu SELECT. */
    @Transactional(readOnly = true)
    public OwnCourses ownCourses(UUID centerId) {
        return jdbc.sql("""
                        SELECT count(*) > 0 AS has_course, COALESCE(bool_or(published_at IS NOT NULL), false) AS has_published
                          FROM courses WHERE center_id = :center AND removed_at IS NULL AND archived_at IS NULL""")
                .param("center", centerId).query((rs, i) -> new OwnCourses(rs.getBoolean("has_course"), rs.getBoolean("has_published"))).single();
    }
}
