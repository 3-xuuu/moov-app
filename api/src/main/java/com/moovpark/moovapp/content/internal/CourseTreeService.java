package com.moovpark.moovapp.content.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.center.CenterStatusGuard;
import com.moovpark.moovapp.content.internal.activity.Block;
import com.moovpark.moovapp.shared.text.FreeTextPolicy;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Cây nháp của một khoá: Course > Module > Lesson (plan mục 4.8). Mọi thao tác ghi đều bắt đầu bằng {@link #lockCourse}:
 * khoá dòng khoá học nên hai người cùng sửa một khoá, hay sửa lúc đang xuất bản, đi lần lượt. Nhờ vậy số thứ tự
 * (position) và "có thay đổi chưa xuất bản" không bao giờ lệch.
 *
 * <p>Mọi câu SQL đều lọc theo {@code center_id} lấy từ host (AGENTS.md, quy tắc 3): id module, lesson trong URL thuộc
 * trung tâm khác thì trả 404 như không tồn tại.</p>
 */
@Service
class CourseTreeService {

    /** Tóm tắt một bài tập cho sườn khoá; nội dung đầy đủ (có đáp án) lấy riêng ở {@code GET /activities/{id}}. */
    record ActivityNode(UUID id, String type, String title, int points, String section, int position, boolean hintEnabled) {
    }

    /** Gợi ý của mẫu khoá học (C2): loại bài tập và chủ đề nên làm trong bài học. Chỉ Studio thấy; không vào snapshot xuất bản. */
    record PlanEntry(String type, String topic) {
    }

    /**
     * @param timeLimitMinutes giờ làm bài của đề thi (EXAM); null với bài học thường
     * @param plan gợi ý từ mẫu khoá học ("Làm theo mẫu"), rỗng nếu bài học không dựng từ mẫu
     */
    record LessonNode(UUID id, String title, String kind, Integer timeLimitMinutes, int position, List<PlanEntry> plan, List<ActivityNode> activities) {
    }

    record ModuleNode(UUID id, String title, int position, List<LessonNode> lessons) {
    }

    /**
     * @param publishedVersion null nếu chưa xuất bản lần nào
     * @param hasUnpublishedChanges cây nháp khác bản đã xuất bản (hoặc chưa xuất bản lần nào)
     * @param library khoá đang nằm trong kho Moov (chỉ khoá của trung tâm MOOV, plan mục 4.8)
     */
    /**
     * @param world            thế giới hiển thị trong app học sinh (V27); null: app tự chọn theo id khoá
     * @param customWorldId    thế giới riêng của trung tâm dùng cho bản đồ khoá (V87); null: dùng cảnh mẫu của {@code world}
     * @param teachingLanguage {@code en} hoặc {@code vi} (V35, thông tin mô tả, chưa vào bản xuất bản)
     * @param levels           nhãn cấp độ hiển thị, tối đa 6 (V35, như trên)
     * @param archivedAt       lúc trung tâm lưu trữ khoá (V85); null là khoá đang dùng. Khoá lưu trữ đọc được nhưng không sửa được
     * @param ageMin           độ tuổi của khoá (V120, Nhóm 13), cùng {@code ageMax}; null là không ghi. @param durationWeeks thời lượng gợi ý, tuần; null là không ghi
     * @param intro            lời mở đầu kể chuyện 1 đến 4 khung (V120); null là khoá dùng lời mở đầu chung của thế giới ở app
     */
    record CourseTree(UUID id, String title, String description, String world, UUID customWorldId, String teachingLanguage, String subject, List<String> languages, List<String> levels,
                      Integer ageMin, Integer ageMax, Integer durationWeeks, List<IntroFrame> intro, Integer publishedVersion, Instant publishedAt, boolean hasUnpublishedChanges, boolean library, Instant archivedAt, List<ModuleNode> modules) {
    }

    /**
     * Một khung của lời mở đầu khoá (V120): {@code say} chữ thuần của robot (≤ 160 ký tự, đã qua {@code FreeTextPolicy}), {@code imageMediaId} ảnh của thư viện media (tuỳ chọn), {@code mood} cảm xúc
     * của robot (vắng là {@code HAPPY}).
     */
    record IntroFrame(@NotBlank @Size(max = Block.MAX_SAY) String say, UUID imageMediaId, Block.Mood mood) {

        IntroFrame {
            say = say == null ? null : say.strip();
            mood = mood == null ? Block.Mood.HAPPY : mood;
        }
    }

    private final JdbcClient jdbc;
    private final CenterStatusGuard centerStatus;
    private final PlatformSettings settings;
    private final AuditLog audit;
    private final WorldService worlds;
    private final ObjectMapper json;

    CourseTreeService(JdbcClient jdbc, CenterStatusGuard centerStatus, PlatformSettings settings, AuditLog audit, WorldService worlds, ObjectMapper json) {
        this.json = json;
        this.jdbc = jdbc;
        this.centerStatus = centerStatus;
        this.settings = settings;
        this.audit = audit;
        this.worlds = worlds;
    }

    // ── Đọc ───────────────────────────────────────────────────────────────────

    /** Ba câu SELECT cố định dù cây có bao nhiêu bài (AGENTS.md, mục Truy vấn). */
    @Transactional(readOnly = true)
    CourseTree get(UUID centerId, UUID courseId) {
        return load(centerId, courseId);
    }

    /** Dùng chung với việc xuất bản, nên không đóng gói thêm transaction. */
    CourseTree load(UUID centerId, UUID courseId) {
        record Head(String title, String description, String world, UUID customWorldId, String teachingLanguage, String subject, List<String> extraLanguages, List<String> levels, Instant publishedAt, boolean changed,
                    Integer version, boolean library, Instant archivedAt, Details details) {
        }
        Head head = jdbc.sql("""
                        SELECT c.title, c.description, c.world, c.custom_world_id, c.teaching_language, c.subject, c.extra_languages, c.levels, c.published_at, c.is_library, c.archived_at,
                               c.age_min, c.age_max, c.duration_weeks, c.intro::text AS intro,
                               (c.published_at IS NULL OR c.updated_at > c.published_at) AS changed,
                               (SELECT max(v.version) FROM course_versions v WHERE v.course_id = c.id) AS version
                          FROM courses c WHERE c.id = :id AND c.center_id = :center AND c.removed_at IS NULL""")
                .param("id", courseId).param("center", centerId)
                .query((rs, i) -> {
                    OffsetDateTime publishedAt = rs.getObject("published_at", OffsetDateTime.class);
                    return new Head(rs.getString("title"), rs.getString("description"), rs.getString("world"), rs.getObject("custom_world_id", UUID.class), rs.getString("teaching_language"), rs.getString("subject"), textArray(rs, "extra_languages"),
                            levelsOf(rs), publishedAt == null ? null : publishedAt.toInstant(), rs.getBoolean("changed"),
                            (Integer) rs.getObject("version"), rs.getBoolean("is_library"),
                            rs.getObject("archived_at", OffsetDateTime.class) == null ? null : rs.getObject("archived_at", OffsetDateTime.class).toInstant(), details(rs));
                })
                .optional()
                .orElseThrow(CourseTreeService::courseNotFound);

        Map<UUID, ModuleNode> modules = new LinkedHashMap<>();
        jdbc.sql("SELECT id, title, position FROM course_modules WHERE course_id = :course AND center_id = :center ORDER BY position")
                .param("course", courseId).param("center", centerId)
                .query((rs, i) -> new ModuleNode(rs.getObject("id", UUID.class), rs.getString("title"), rs.getInt("position"), new ArrayList<>()))
                .list()
                .forEach(m -> modules.put(m.id(), m));
        Map<UUID, LessonNode> lessons = new LinkedHashMap<>();
        jdbc.sql("SELECT id, module_id, title, kind, time_limit_minutes, position, plan::text AS plan FROM lessons WHERE course_id = :course AND center_id = :center ORDER BY position")
                .param("course", courseId).param("center", centerId)
                .query((rs, i) -> Map.entry(rs.getObject("module_id", UUID.class), lesson(rs)))
                .list()
                .forEach(e -> {
                    modules.get(e.getKey()).lessons().add(e.getValue());
                    lessons.put(e.getValue().id(), e.getValue());
                });
        jdbc.sql("SELECT id, lesson_id, type, title, points, section, position, hint_enabled FROM activities WHERE course_id = :course AND center_id = :center ORDER BY position")
                .param("course", courseId).param("center", centerId)
                .query((rs, i) -> Map.entry(rs.getObject("lesson_id", UUID.class),
                        new ActivityNode(rs.getObject("id", UUID.class), rs.getString("type"), rs.getString("title"), rs.getInt("points"), rs.getString("section"), rs.getInt("position"), rs.getBoolean("hint_enabled"))))
                .list()
                .forEach(e -> lessons.get(e.getKey()).activities().add(e.getValue()));

        return new CourseTree(courseId, head.title(), head.description(), head.world(), head.customWorldId(), head.teachingLanguage(), head.subject(), languagesOf(head.teachingLanguage(), head.extraLanguages()), head.levels(),
                head.details().ageMin(), head.details().ageMax(), head.details().durationWeeks(), head.details().intro(), head.version(),
                head.publishedAt(), head.changed(), head.library(), head.archivedAt(), List.copyOf(modules.values()));
    }

    /** Độ tuổi, thời lượng, lời mở đầu của khoá (V120). */
    private record Details(Integer ageMin, Integer ageMax, Integer durationWeeks, List<IntroFrame> intro) {
    }

    private Details details(ResultSet rs) throws SQLException {
        String intro = rs.getString("intro");
        try {
            return new Details((Integer) rs.getObject("age_min"), (Integer) rs.getObject("age_max"), (Integer) rs.getObject("duration_weeks"),
                    intro == null ? null : json.readValue(intro, new TypeReference<List<IntroFrame>>() {
                    }));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Lời mở đầu đã lưu của khoá không đọc được", e);
        }
    }

    /** Ngôn ngữ của khoá: ngôn ngữ gốc trước, rồi các ngôn ngữ thêm (V83). */
    static List<String> languagesOf(String base, List<String> extras) {
        List<String> languages = new ArrayList<>();
        languages.add(base);
        languages.addAll(extras);
        return List.copyOf(languages);
    }

    private static List<String> textArray(ResultSet rs, String column) throws SQLException {
        java.sql.Array array = rs.getArray(column);
        try {
            return List.of((String[]) array.getArray());
        } finally {
            array.free();
        }
    }

    /** Cột `levels` là `text[]` NOT NULL; trả `java.sql.Array` về cho driver sau khi đọc. */
    private static List<String> levelsOf(java.sql.ResultSet rs) throws java.sql.SQLException {
        java.sql.Array array = rs.getArray("levels");
        try {
            return List.of((String[]) array.getArray());
        } finally {
            array.free();
        }
    }

    // ── Khoá học ──────────────────────────────────────────────────────────────

    /**
     * Thông tin hành trình của khoá (V120, Nhóm 13), mỗi phần tuỳ chọn: {@code null} là giữ nguyên.
     *
     * @param ageMin       tuổi nhỏ nhất; phải đi cùng {@code ageMax}, 3 đến 18, không lớn hơn {@code ageMax}
     * @param clearAge     true: bỏ cả độ tuổi (không đi kèm {@code ageMin}, {@code ageMax})
     * @param durationWeeks số tuần gợi ý, 1 đến 104; @param clearDuration true: bỏ thời lượng (không đi kèm {@code durationWeeks})
     * @param intro        lời mở đầu 1 đến 4 khung; danh sách rỗng là bỏ lời mở đầu
     */
    record JourneyInfo(Integer ageMin, Integer ageMax, boolean clearAge, Integer durationWeeks, boolean clearDuration, List<IntroFrame> intro) {
        static final JourneyInfo KEEP = new JourneyInfo(null, null, false, null, false, null);
    }

    @Transactional
    CourseTree updateCourse(UUID centerId, UUID courseId, String title, String description, String world, String teachingLanguage, String subject,
                            List<String> levels, UUID customWorldId, boolean clearCustomWorld, JourneyInfo journey) {
        lockCourse(centerId, courseId);
        if (world != null && !worlds.isActive(world)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "WORLD_UNAVAILABLE", "Thế giới không tồn tại hoặc đang ẩn.");
        }
        boolean customChanged = false;
        if (clearCustomWorld || customWorldId != null) {
            if (clearCustomWorld && customWorldId != null) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Chọn một thế giới riêng hoặc gỡ nó, không cả hai.");
            }
            customChanged = setCustomWorld(centerId, courseId, world, customWorldId);
        }
        // Thế giới riêng được chép từ MỘT mẫu gốc và `courses.world` phải còn là mẫu đó (theme, hành tinh, danh mục đồ sưu tầm theo nó): đổi sang mẫu khác thì cảnh riêng không còn khớp.
        // Từ chối (409) thay vì lặng lẽ gỡ cảnh riêng: giáo viên chọn lại ở Studio.
        if (world != null && jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM courses c JOIN center_worlds w ON w.id = c.custom_world_id AND w.center_id = c.center_id
                                        WHERE c.id = :id AND w.base_world <> :world)""")
                .param("id", courseId).param("world", world).query(Boolean.class).single()) {
            throw new ApiException(HttpStatus.CONFLICT, "COURSE_WORLD_MISMATCH", "Khoá đang dùng thế giới riêng của một thế giới mẫu khác: bỏ thế giới riêng trước khi đổi thế giới.");
        }
        // Chỉ tên, mô tả và thế giới nằm trong bản xuất bản; ngôn ngữ dạy và cấp độ thì chưa (V35). Đổi riêng hai thứ sau, hay lưu lại đúng
        // giá trị cũ, không được đánh dấu "có thay đổi chưa xuất bản": xuất bản lại sẽ ra đúng bản cũ.
        boolean publishedFieldsChanged = customChanged || jdbc.sql("""
                        SELECT title IS DISTINCT FROM :title OR description IS DISTINCT FROM :description
                               OR (CAST(:world AS varchar) IS NOT NULL AND world IS DISTINCT FROM :world)
                          FROM courses WHERE id = :id""")
                .param("title", title).param("description", description).param("world", world).param("id", courseId)
                .query(Boolean.class).single();
        // Đổi ngôn ngữ GỐC khi khoá đã có bản dịch làm mọi bản dịch sai nghĩa: gỡ các ngôn ngữ thêm trước (V83).
        if (teachingLanguage != null && jdbc.sql("SELECT teaching_language IS DISTINCT FROM :language AND cardinality(extra_languages) > 0 FROM courses WHERE id = :id")
                .param("language", teachingLanguage).param("id", courseId).query(Boolean.class).single()) {
            throw new ApiException(HttpStatus.CONFLICT, "COURSE_HAS_TRANSLATIONS", "Khoá đã có ngôn ngữ thêm: gỡ chúng trước khi đổi ngôn ngữ gốc.");
        }
        // world, teachingLanguage, levels null = giữ nguyên (giao diện không gửi trường đó). Không có cách bỏ chọn thế giới vì app luôn
        // cần một thế giới; bỏ hết cấp độ thì gửi danh sách rỗng.
        jdbc.sql("""
                        UPDATE courses SET title = :title, description = :description, world = COALESCE(:world, world),
                               teaching_language = COALESCE(:language, teaching_language), subject = COALESCE(:subject, subject),
                               levels = CASE WHEN :setLevels THEN CAST(:levels AS text[]) ELSE levels END
                         WHERE id = :id""")
                .param("title", title).param("description", description).param("world", world).param("language", teachingLanguage).param("subject", subject)
                .param("setLevels", levels != null).param("levels", levels == null ? new String[0] : levels.toArray(String[]::new))
                .param("id", courseId).update();
        boolean journeyChanged = updateJourney(centerId, courseId, journey);
        if (publishedFieldsChanged || journeyChanged) {
            touch(courseId);
        }
        return load(centerId, courseId);
    }

    /**
     * Ghi độ tuổi, thời lượng, lời mở đầu (V120). Luật kiểm ở đây (và CHECK của DB giữ lại): tuổi đủ cặp, thời lượng trong khoảng, 1 đến 4 khung, chữ qua {@code FreeTextPolicy} (hiện cho trẻ em), ảnh là ảnh
     * của thư viện media của chính trung tâm. Cả ba phần đều nằm trong bản xuất bản (snapshot 17) nên đổi thật sự mới đánh dấu "có thay đổi chưa xuất bản".
     *
     * @return có đổi gì không
     */
    private boolean updateJourney(UUID centerId, UUID courseId, JourneyInfo journey) {
        if (journey.equals(JourneyInfo.KEEP)) {
            return false;
        }
        if (journey.clearAge() && (journey.ageMin() != null || journey.ageMax() != null) || journey.clearDuration() && journey.durationWeeks() != null) {
            throw invalidJourney("Chọn giá trị mới hoặc bỏ nó, không cả hai.");
        }
        Details current = jdbc.sql("SELECT age_min, age_max, duration_weeks, intro::text AS intro FROM courses WHERE id = :id").param("id", courseId).query((rs, i) -> details(rs)).single();
        Integer ageMin = current.ageMin();
        Integer ageMax = current.ageMax();
        if (journey.clearAge()) {
            ageMin = null;
            ageMax = null;
        } else if (journey.ageMin() != null || journey.ageMax() != null) {
            if (journey.ageMin() == null || journey.ageMax() == null || journey.ageMin() < 3 || journey.ageMax() > 18 || journey.ageMin() > journey.ageMax()) {
                throw invalidJourney("Độ tuổi phải có cả hai đầu, từ 3 đến 18, đầu dưới không lớn hơn đầu trên.");
            }
            ageMin = journey.ageMin();
            ageMax = journey.ageMax();
        }
        Integer weeks = journey.clearDuration() ? null : journey.durationWeeks() != null ? journey.durationWeeks() : current.durationWeeks();
        if (weeks != null && (weeks < 1 || weeks > 104)) {
            throw invalidJourney("Thời lượng từ 1 đến 104 tuần.");
        }
        List<IntroFrame> intro = current.intro();
        if (journey.intro() != null) {
            intro = journey.intro().isEmpty() ? null : checkIntro(centerId, journey.intro());
        }
        boolean changed = !java.util.Objects.equals(ageMin, current.ageMin()) || !java.util.Objects.equals(ageMax, current.ageMax())
                || !java.util.Objects.equals(weeks, current.durationWeeks()) || !java.util.Objects.equals(intro, current.intro());
        if (changed) {
            String introJson;
            try {
                introJson = intro == null ? null : json.writeValueAsString(intro);
            } catch (JsonProcessingException e) {
                throw new IllegalStateException("Không ghi được lời mở đầu", e);
            }
            jdbc.sql("UPDATE courses SET age_min = :min, age_max = :max, duration_weeks = :weeks, intro = CAST(:intro AS jsonb) WHERE id = :id")
                    .param("min", ageMin).param("max", ageMax).param("weeks", weeks).param("intro", introJson).param("id", courseId).update();
        }
        return changed;
    }

    private List<IntroFrame> checkIntro(UUID centerId, List<IntroFrame> frames) {
        if (frames.size() > 4) {
            throw invalidJourney("Lời mở đầu tối đa 4 khung.");
        }
        List<IntroFrame> out = new ArrayList<>();
        for (IntroFrame frame : frames) {
            String say = frame.say() == null ? null : FreeTextPolicy.accept(frame.say(), 1, Block.MAX_SAY);
            if (say == null) {
                throw invalidJourney("Lời của mỗi khung từ 1 đến 160 ký tự, không có đường dẫn, email, số điện thoại hay ký tự ẩn.");
            }
            out.add(new IntroFrame(say, frame.imageMediaId(), frame.mood()));
        }
        Set<UUID> images = out.stream().map(IntroFrame::imageMediaId).filter(java.util.Objects::nonNull).collect(Collectors.toCollection(java.util.LinkedHashSet::new));
        if (!images.isEmpty()) {
            // Ảnh phải là IMAGE của chính trung tâm; khoá SHARE như ActivityService.checkMedia: xoá ảnh cùng lúc phải chờ lần lưu này. Trung tâm khác và không tồn tại cùng một câu.
            long found = jdbc.sql("SELECT count(*) FROM (SELECT id FROM media_assets WHERE center_id = :center AND kind = 'IMAGE' AND id IN (:ids) FOR SHARE) m")
                    .param("center", centerId).param("ids", images).query(Long.class).single();
            if (found != images.size()) {
                throw invalidJourney("Ảnh của lời mở đầu không có trong thư viện media của trung tâm.");
            }
        }
        return List.copyOf(out);
    }

    private static ApiException invalidJourney(String detail) {
        return new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", detail);
    }

    /**
     * Gắn (hay gỡ, {@code worldId} null) thế giới riêng của khoá (V87). Thế giới phải của chính trung tâm, đã xuất bản, chưa lưu trữ (ba lý do cùng một lỗi 400 để không dò được thế giới của trung tâm khác) và
     * được chép từ ĐÚNG thế giới mẫu mà khoá đang dùng (sau lần PATCH này): theme, hành tinh, đồ mặc và danh mục đồ sưu tầm theo {@code courses.world}.
     *
     * @param newWorld thế giới mẫu mới của lần PATCH này; null là giữ thế giới hiện tại
     * @return có đổi gì không (để đánh dấu "có thay đổi chưa xuất bản": id thế giới nằm trong snapshot)
     */
    private boolean setCustomWorld(UUID centerId, UUID courseId, String newWorld, UUID worldId) {
        if (worldId != null) {
            // FOR SHARE: lưu trữ thế giới khoá dòng này (FOR UPDATE) rồi đếm khoá dùng nó, nên không lọt qua giữa chừng.
            String base = jdbc.sql("""
                            SELECT base_world FROM center_worlds
                             WHERE id = :id AND center_id = :center AND published_scene IS NOT NULL AND archived_at IS NULL FOR SHARE""")
                    .param("id", worldId).param("center", centerId).query(String.class).optional()
                    .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "WORLD_UNAVAILABLE", "Thế giới riêng không tồn tại, chưa xuất bản hoặc đã lưu trữ."));
            String effective = newWorld != null ? newWorld : jdbc.sql("SELECT world FROM courses WHERE id = :id").param("id", courseId).query(String.class).single();
            if (!base.equals(effective)) {
                throw new ApiException(HttpStatus.CONFLICT, "COURSE_WORLD_MISMATCH", "Thế giới riêng được chép từ một thế giới mẫu khác với thế giới của khoá: đổi thế giới của khoá cho khớp.");
            }
        }
        return jdbc.sql("UPDATE courses SET custom_world_id = CAST(:world AS uuid) WHERE id = :id AND custom_world_id IS DISTINCT FROM CAST(:world AS uuid)")
                .param("world", worldId).param("id", courseId).update() > 0;
    }

    // ── Module ────────────────────────────────────────────────────────────────

    @Transactional
    CourseTree addModule(UUID centerId, UUID courseId, String title) {
        lockCourse(centerId, courseId);
        insertModule(centerId, courseId, title);
        touch(courseId);
        return load(centerId, courseId);
    }

    /**
     * Thêm chương KHÔNG đọc lại cả cây và không {@link #touch}: cho bộ dựng cả khoá ({@code CourseImportBuilder}), nơi đọc lại sau mỗi chương là O(n²). Người gọi đã
     * {@link #lockCourse} và tự {@code touch} một lần ở cuối.
     *
     * @return id chương mới
     */
    UUID insertModule(UUID centerId, UUID courseId, String title) {
        int max = settings.getInt("content.max_modules_per_course");
        int count = jdbc.sql("SELECT count(*) FROM course_modules WHERE course_id = :course")
                .param("course", courseId).query(Integer.class).single();
        if (count >= max) {
            throw new ApiException(HttpStatus.CONFLICT, "MODULE_LIMIT", "Mỗi khoá tối đa " + max + " module.");
        }
        return jdbc.sql("""
                        INSERT INTO course_modules (center_id, course_id, title, position)
                        VALUES (:center, :course, :title,
                                (SELECT COALESCE(max(position), 0) + 1 FROM course_modules WHERE course_id = :course))
                        RETURNING id""")
                .param("center", centerId).param("course", courseId).param("title", title).query(UUID.class).single();
    }

    @Transactional
    CourseTree renameModule(UUID centerId, UUID courseId, UUID moduleId, String title) {
        lockCourse(centerId, courseId);
        requireModule(courseId, moduleId);
        jdbc.sql("UPDATE course_modules SET title = :title, updated_at = clock_timestamp() WHERE id = :id")
                .param("title", title).param("id", moduleId).update();
        touch(courseId);
        return load(centerId, courseId);
    }

    /** Xoá cả các bài trong module. Chỉ xoá bản nháp: bản đã xuất bản nằm trong {@code course_versions}, không đổi. */
    @Transactional
    CourseTree deleteModule(UUID centerId, UUID courseId, UUID moduleId, UUID actorStaffId) {
        lockCourse(centerId, courseId);
        requireModule(courseId, moduleId);
        // Bài tập của các bài trong module đi trước (activity_media xoá theo bằng ON DELETE CASCADE).
        jdbc.sql("DELETE FROM activities WHERE lesson_id IN (SELECT id FROM lessons WHERE module_id = :id)").param("id", moduleId).update();
        int lessons = jdbc.sql("DELETE FROM lessons WHERE module_id = :id").param("id", moduleId).update();
        jdbc.sql("DELETE FROM course_modules WHERE id = :id").param("id", moduleId).update();
        touch(courseId);
        audit.record(AuditLog.ACTOR_STAFF, actorStaffId, centerId, "content.module_delete", "course_module", moduleId.toString(),
                Map.of("courseId", courseId, "lessonsDeleted", lessons));
        return load(centerId, courseId);
    }

    @Transactional
    CourseTree reorderModules(UUID centerId, UUID courseId, List<UUID> orderedIds) {
        lockCourse(centerId, courseId);
        Set<UUID> current = jdbc.sql("SELECT id FROM course_modules WHERE course_id = :course")
                .param("course", courseId).query((rs, i) -> rs.getObject("id", UUID.class)).set();
        requireSameSet("module", current, orderedIds);
        renumber("course_modules", orderedIds);
        touch(courseId);
        return load(centerId, courseId);
    }

    // ── Lesson ────────────────────────────────────────────────────────────────

    /**
     * Giờ làm bài lưu trong DB: EXAM luôn có (giá trị gửi lên, hoặc giá trị đang có, hoặc setting {@code exam.default_minutes}),
     * STANDARD luôn null. Gửi giờ cho bài học thường là lỗi chứ không lặng lẽ bỏ qua.
     *
     * @throws ApiException 400 {@code LESSON_INVALID}
     */
    private Integer examMinutes(String kind, Integer requested, Integer existing) {
        if (!"EXAM".equals(kind)) {
            if (requested != null) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "LESSON_INVALID", "Chỉ đề thi (EXAM) mới có giờ làm bài.");
            }
            return null;
        }
        if (requested != null) {
            return requested;
        }
        return existing != null ? existing : settings.getInt("exam.default_minutes");
    }

    @Transactional
    CourseTree addLesson(UUID centerId, UUID courseId, UUID moduleId, String title, String kind, Integer timeLimitMinutes) {
        lockCourse(centerId, courseId);
        placeByCert(moduleId, insertLesson(centerId, courseId, moduleId, title, kind, timeLimitMinutes));
        touch(courseId);
        return load(centerId, courseId);
    }

    /**
     * Giữ thứ tự cuối khoá khi thêm bài vào chương (đề AI, bài thêm tay): bài mới chen TRƯỚC đề chứng chỉ, đề chứng chỉ mới chen TRƯỚC dự án tốt nghiệp. Không thì lần xuất bản kế bị
     * {@code CERT_NOT_LAST}. Vị trí là UNIQUE hoãn kiểm nên dời trong một transaction là đủ.
     */
    void placeByCert(UUID moduleId, UUID added) {
        jdbc.sql("""
                        SELECT min(o.position) FROM lessons o JOIN lessons a ON a.module_id = o.module_id
                         WHERE a.id = :added AND o.module_id = :module AND o.id <> a.id AND o.position < a.position
                           AND CASE WHEN a.exam_role = 'CERT' THEN o.capstone ELSE o.exam_role = 'CERT' END""")
                .param("added", added).param("module", moduleId).query(Integer.class).optional().ifPresent(anchor -> {
                    jdbc.sql("UPDATE lessons SET position = position + 1 WHERE module_id = :module AND position >= :anchor AND id <> :added")
                            .param("module", moduleId).param("anchor", anchor).param("added", added).update();
                    jdbc.sql("UPDATE lessons SET position = :anchor WHERE id = :added").param("anchor", anchor).param("added", added).update();
                });
    }

    /**
     * Các bài vừa thêm vào cuối một chương có sẵn đứng TRƯỚC bài kiểm tra cuối chương đang có (đề CHECKPOINT không còn bài học thường nào đứng sau). Chương không có thì không đổi.
     *
     * @param added id các bài vừa thêm, đúng thứ tự
     */
    void placeBeforeCheck(UUID moduleId, List<UUID> added) {
        jdbc.sql("""
                        SELECT min(c.position) FROM lessons c
                         WHERE c.module_id = :module AND c.exam_role = 'CHECKPOINT' AND c.id NOT IN (:added)
                           AND NOT EXISTS (SELECT 1 FROM lessons r WHERE r.module_id = c.module_id AND r.id NOT IN (:added) AND r.kind <> 'EXAM' AND NOT r.capstone AND r.position > c.position)""")
                .param("module", moduleId).param("added", added).query(Integer.class).optional().ifPresent(anchor -> {
                    jdbc.sql("UPDATE lessons SET position = position + :n WHERE module_id = :module AND position >= :anchor AND id NOT IN (:added)")
                            .param("n", added.size()).param("module", moduleId).param("anchor", anchor).param("added", added).update();
                    for (int i = 0; i < added.size(); i++) {
                        jdbc.sql("UPDATE lessons SET position = :position WHERE id = :id").param("position", anchor + i).param("id", added.get(i)).update();
                    }
                });
    }

    /**
     * Như {@link #placeByCert} cho chương vừa thêm ở cuối khoá: chen TRƯỚC chương chứa đề chứng chỉ khi chương đó chỉ có đề chứng chỉ và dự án tốt nghiệp. Chương đó còn bài học thường thì để
     * chương mới ở cuối (không đảo thứ tự bài dạy); lần xuất bản sau báo {@code CERT_NOT_LAST} kèm tên bài để giáo viên dời đề.
     */
    void placeModuleByCert(UUID courseId, UUID added) {
        jdbc.sql("""
                        SELECT m.position FROM course_modules m
                         WHERE m.course_id = :course AND m.id <> :added AND EXISTS (SELECT 1 FROM lessons l WHERE l.module_id = m.id AND l.exam_role = 'CERT')
                           AND NOT EXISTS (SELECT 1 FROM lessons l WHERE l.module_id = m.id AND l.exam_role IS DISTINCT FROM 'CERT' AND NOT l.capstone)
                         ORDER BY m.position LIMIT 1""")
                .param("course", courseId).param("added", added).query(Integer.class).optional().ifPresent(anchor -> {
                    jdbc.sql("UPDATE course_modules SET position = position + 1 WHERE course_id = :course AND position >= :anchor AND id <> :added")
                            .param("course", courseId).param("anchor", anchor).param("added", added).update();
                    jdbc.sql("UPDATE course_modules SET position = :anchor WHERE id = :added").param("anchor", anchor).param("added", added).update();
                });
    }

    /** Như {@link #insertModule} cho bài học: không đọc lại cây, không {@code touch}, người gọi đã khoá khoá học. @return id bài học mới */
    UUID insertLesson(UUID centerId, UUID courseId, UUID moduleId, String title, String kind, Integer timeLimitMinutes) {
        requireModule(courseId, moduleId);
        int max = settings.getInt("content.max_lessons_per_module");
        int count = jdbc.sql("SELECT count(*) FROM lessons WHERE module_id = :module")
                .param("module", moduleId).query(Integer.class).single();
        if (count >= max) {
            throw new ApiException(HttpStatus.CONFLICT, "LESSON_LIMIT", "Mỗi module tối đa " + max + " bài học.");
        }
        int perCourse = settings.getInt("content.max_lessons_per_course");
        if (jdbc.sql("SELECT count(*) FROM lessons WHERE course_id = :course").param("course", courseId).query(Integer.class).single() >= perCourse) {
            throw new ApiException(HttpStatus.CONFLICT, "COURSE_LESSON_LIMIT", "Mỗi khoá tối đa " + perCourse + " bài học.");
        }
        return jdbc.sql("""
                        INSERT INTO lessons (center_id, course_id, module_id, title, kind, time_limit_minutes, position)
                        VALUES (:center, :course, :module, :title, :kind, :limit,
                                (SELECT COALESCE(max(position), 0) + 1 FROM lessons WHERE module_id = :module))
                        RETURNING id""")
                .param("center", centerId).param("course", courseId).param("module", moduleId)
                .param("title", title).param("kind", kind).param("limit", examMinutes(kind, timeLimitMinutes, null)).query(UUID.class).single();
    }

    @Transactional
    CourseTree updateLesson(UUID centerId, UUID courseId, UUID lessonId, String title, String kind, Integer timeLimitMinutes) {
        lockCourse(centerId, courseId);
        requireLesson(courseId, lessonId);
        record Current(String kind, Integer timeLimit, int activities) {
        }
        Current current = jdbc.sql("""
                        SELECT kind, time_limit_minutes, (SELECT count(*) FROM activities WHERE lesson_id = lessons.id) AS activities
                          FROM lessons WHERE id = :id""")
                .param("id", lessonId)
                .query((rs, i) -> new Current(rs.getString("kind"), (Integer) rs.getObject("time_limit_minutes"), rs.getInt("activities"))).single();
        // Đổi loại bài học khi đã có bài tập thì phần của bài tập (chỉ có ở đề thi) và bài viết (chỉ ở đề thi) thành sai chỗ.
        if (!current.kind().equals(kind) && current.activities() > 0) {
            throw new ApiException(HttpStatus.CONFLICT, "LESSON_NOT_EMPTY", "Bài học đã có bài tập nên không đổi loại được. Tạo bài học mới hoặc xoá hết bài tập trước.");
        }
        // Cấu hình thi (V68) chỉ có ở EXAM: đổi sang loại khác (bài học rỗng) thì xoá, không thì vi phạm ck_lessons_exam_config. Đề có giờ theo phần thì tổng giờ do các phần quyết định,
        // không do :limit, để deadline của lần thi luôn là lúc hết giờ phần cuối.
        jdbc.sql("""
                        UPDATE lessons SET title = :title, kind = :kind,
                                           time_limit_minutes = CASE WHEN kind = 'EXAM' AND :kind = 'EXAM' AND section_minutes IS NOT NULL
                                                                     THEN (SELECT sum((s ->> 'minutes')::int) FROM jsonb_array_elements(section_minutes) s) ELSE :limit END,
                                           section_minutes = CASE WHEN :kind = 'EXAM' THEN section_minutes END,
                                           score_table = CASE WHEN :kind = 'EXAM' THEN score_table END,
                                           exam_role = CASE WHEN :kind = 'EXAM' THEN exam_role END,
                                           exam_rules = CASE WHEN :kind = 'EXAM' THEN exam_rules END,
                                           exam_draw = CASE WHEN :kind = 'EXAM' THEN exam_draw END,
                                           capstone = CASE WHEN :kind = 'EXAM' THEN false ELSE capstone END,
                                           score_scale = CASE WHEN :kind = 'EXAM' THEN score_scale ELSE 'NONE' END,
                                           updated_at = clock_timestamp()
                         WHERE id = :id""")
                .param("title", title).param("kind", kind)
                .param("limit", examMinutes(kind, timeLimitMinutes, current.kind().equals(kind) ? current.timeLimit() : null)).param("id", lessonId).update();
        touch(courseId);
        return load(centerId, courseId);
    }

    @Transactional
    CourseTree deleteLesson(UUID centerId, UUID courseId, UUID lessonId, UUID actorStaffId) {
        lockCourse(centerId, courseId);
        requireLesson(courseId, lessonId);
        jdbc.sql("DELETE FROM activities WHERE lesson_id = :id").param("id", lessonId).update();
        jdbc.sql("DELETE FROM lessons WHERE id = :id").param("id", lessonId).update();
        touch(courseId);
        audit.record(AuditLog.ACTOR_STAFF, actorStaffId, centerId, "content.lesson_delete", "lesson", lessonId.toString(),
                Map.of("courseId", courseId));
        return load(centerId, courseId);
    }

    /** Đổi thứ tự bài trong MỘT module. Chuyển sang module khác: {@link #moveLesson}. */
    @Transactional
    CourseTree reorderLessons(UUID centerId, UUID courseId, UUID moduleId, List<UUID> orderedIds) {
        lockCourse(centerId, courseId);
        requireModule(courseId, moduleId);
        Set<UUID> current = jdbc.sql("SELECT id FROM lessons WHERE module_id = :module")
                .param("module", moduleId).query((rs, i) -> rs.getObject("id", UUID.class)).set();
        requireSameSet("bài học", current, orderedIds);
        renumber("lessons", orderedIds);
        touch(courseId);
        return load(centerId, courseId);
    }

    /**
     * Chuyển bài sang module khác (hoặc đổi chỗ trong cùng module). {@code orderedIds} là thứ tự MỚI của module đích,
     * đã gồm cả bài được chuyển: phải đúng bằng các bài đang có ở đích cộng bài này (cùng quy tắc với đổi thứ tự, để
     * client giữ danh sách cũ bị từ chối thay vì làm mất bài). Module nguồn được đánh số lại liền mạch.
     *
     * @throws ApiException 404 module hoặc bài học không thuộc khoá, 409 {@code ORDER_STALE}, 409 {@code LESSON_LIMIT}
     */
    @Transactional
    CourseTree moveLesson(UUID centerId, UUID courseId, UUID lessonId, UUID targetModuleId, List<UUID> orderedIds) {
        lockCourse(centerId, courseId);
        requireLesson(courseId, lessonId);
        requireModule(courseId, targetModuleId);
        UUID sourceModuleId = jdbc.sql("SELECT module_id FROM lessons WHERE id = :id")
                .param("id", lessonId).query(UUID.class).single();
        Set<UUID> expected = jdbc.sql("SELECT id FROM lessons WHERE module_id = :module")
                .param("module", targetModuleId).query((rs, i) -> rs.getObject("id", UUID.class)).set();
        boolean sameModule = sourceModuleId.equals(targetModuleId);
        if (!sameModule) {
            int max = settings.getInt("content.max_lessons_per_module");
            if (expected.size() >= max) {
                throw new ApiException(HttpStatus.CONFLICT, "LESSON_LIMIT", "Mỗi module tối đa " + max + " bài học.");
            }
            expected.add(lessonId);
        }
        requireSameSet("bài học", expected, orderedIds);
        if (!sameModule) {
            // UNIQUE (module, position) hoãn tới cuối transaction nên bài vừa chuyển trùng position tạm thời cũng không sao; renumber xếp lại ngay sau.
            jdbc.sql("UPDATE lessons SET module_id = :module, updated_at = clock_timestamp() WHERE id = :id")
                    .param("module", targetModuleId).param("id", lessonId).update();
        }
        renumber("lessons", orderedIds);
        if (!sameModule) {
            List<UUID> remaining = jdbc.sql("SELECT id FROM lessons WHERE module_id = :module ORDER BY position")
                    .param("module", sourceModuleId).query((rs, i) -> rs.getObject("id", UUID.class)).list();
            renumber("lessons", remaining);
        }
        touch(courseId);
        return load(centerId, courseId);
    }

    // ── Dùng chung ────────────────────────────────────────────────────────────

    /**
     * Mở đầu mọi thao tác ghi: trung tâm phải ACTIVE (plan mục 4.10), rồi khoá dòng khoá học của đúng trung tâm này.
     * Thứ tự cố định (trung tâm trước, khoá sau) để không có hai transaction khoá ngược nhau.
     */
    void lockCourse(UUID centerId, UUID courseId) {
        centerStatus.lockEditable(centerId);
        boolean archived = jdbc.sql("SELECT archived_at IS NOT NULL FROM courses WHERE id = :id AND center_id = :center AND removed_at IS NULL FOR UPDATE")
                .param("id", courseId).param("center", centerId)
                .query(Boolean.class).optional()
                .orElseThrow(CourseTreeService::courseNotFound);
        if (archived) {
            throw new ApiException(HttpStatus.CONFLICT, "COURSE_ARCHIVED", "Khoá đã lưu trữ: khôi phục khoá trước khi sửa.");
        }
    }

    /**
     * Đánh dấu cây nháp đã đổi. {@code clock_timestamp()} chứ không phải {@code now()}: now() là giờ BẮT ĐẦU
     * transaction, nên một lần sửa đã chờ khoá trong lúc người khác xuất bản sẽ có giờ cũ hơn {@code published_at}
     * và bị coi là đã nằm trong bản xuất bản dù chưa có.
     */
    void touch(UUID courseId) {
        jdbc.sql("UPDATE courses SET updated_at = clock_timestamp() WHERE id = :id").param("id", courseId).update();
    }

    private void requireModule(UUID courseId, UUID moduleId) {
        boolean found = jdbc.sql("SELECT EXISTS (SELECT 1 FROM course_modules WHERE id = :id AND course_id = :course)")
                .param("id", moduleId).param("course", courseId).query(Boolean.class).single();
        if (!found) {
            throw new ApiException(HttpStatus.NOT_FOUND, "MODULE_NOT_FOUND", "Không tìm thấy module.");
        }
    }

    void requireLesson(UUID courseId, UUID lessonId) {
        boolean found = jdbc.sql("SELECT EXISTS (SELECT 1 FROM lessons WHERE id = :id AND course_id = :course)")
                .param("id", lessonId).param("course", courseId).query(Boolean.class).single();
        if (!found) {
            throw new ApiException(HttpStatus.NOT_FOUND, "LESSON_NOT_FOUND", "Không tìm thấy bài học.");
        }
    }

    /**
     * Thứ tự mới phải chứa ĐÚNG các phần tử đang có, không thêm, không bớt, không trùng. Client gửi danh sách cũ
     * (một người khác vừa thêm bài) thì bị từ chối thay vì lặng lẽ làm mất bài đó khỏi thứ tự.
     */
    static void requireSameSet(String what, Set<UUID> current, List<UUID> ordered) {
        if (ordered.size() != current.size() || !new HashSet<>(ordered).equals(current)) {
            throw new ApiException(HttpStatus.CONFLICT, "ORDER_STALE",
                    "Danh sách " + what + " đã thay đổi. Tải lại trang rồi sắp xếp lại.");
        }
    }

    /**
     * Gán position 1..n theo thứ tự trong danh sách bằng MỘT câu UPDATE. UNIQUE (cha, position) hoãn tới cuối
     * transaction nên hai dòng đổi chỗ cho nhau không đụng nhau giữa chừng. {@code table} là hằng của code, không
     * bao giờ lấy từ request.
     */
    void renumber(String table, List<UUID> orderedIds) {
        String csv = orderedIds.stream().map(UUID::toString).collect(Collectors.joining(","));
        jdbc.sql("UPDATE " + table + " t SET position = o.ord, updated_at = clock_timestamp() "
                        + "FROM unnest(string_to_array(:ids, ',')::uuid[]) WITH ORDINALITY AS o(id, ord) WHERE t.id = o.id")
                .param("ids", csv).update();
    }

    private static LessonNode lesson(ResultSet rs) throws SQLException {
        return new LessonNode(rs.getObject("id", UUID.class), rs.getString("title"), rs.getString("kind"), (Integer) rs.getObject("time_limit_minutes"), rs.getInt("position"),
                plan(rs.getString("plan")), new ArrayList<>());
    }

    private static final com.fasterxml.jackson.databind.ObjectMapper PLAN_JSON = new com.fasterxml.jackson.databind.ObjectMapper();

    /** Cột {@code lessons.plan} (null nếu không có): do server ghi từ mẫu đã kiểm nên đọc lỗi là dữ liệu hỏng, trả rỗng thay vì làm hỏng cả sườn khoá. */
    private static List<PlanEntry> plan(String text) {
        if (text == null) {
            return List.of();
        }
        try {
            return PLAN_JSON.readValue(text, new com.fasterxml.jackson.core.type.TypeReference<List<PlanEntry>>() { });
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            return List.of();
        }
    }

    static ApiException courseNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Không tìm thấy khoá học.");
    }
}
