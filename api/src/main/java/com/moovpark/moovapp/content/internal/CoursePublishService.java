package com.moovpark.moovapp.content.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.content.ListeningScripts;
import com.moovpark.moovapp.content.CoursePublished;
import com.moovpark.moovapp.content.PracticeSet;
import com.moovpark.moovapp.content.WritingRubrics;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Xuất bản: chụp cả cây nháp thành một dòng {@code course_versions} bất biến (plan mục 4.8). Học sinh (tuần 4) chỉ đọc
 * bản này, nên bản đang sửa dở không bao giờ lộ ra ngoài.
 */
@Service
class CoursePublishService {

    /** Phiên bản của chính định dạng snapshot, để player sau này đọc được cả bản cũ khi định dạng đổi. */
    // 2: mỗi bài học có danh sách `activities` kèm nội dung đầy đủ (có đáp án). Bản 1 chưa có bài tập.
    /** 11: khoá nhiều ngôn ngữ (V83): {@code languages} (ngôn ngữ gốc trước) ở gốc, và {@code texts: {<ngôn ngữ>: {...}}} ở khoá, chương, bài học (tên) và bài tập (tên, nội dung đầy đủ cùng khung bài gốc, không bản stale); bản cũ coi như chỉ có ngôn ngữ gốc. 10: loại bài {@code APP_BUILDER} (Xưởng App, B28: dự án mẫu, rubric, ảnh và âm thanh của bài). 9: loại bài {@code CODE_TEXT} (lập trình bằng chữ, B27: ngôn ngữ, mã khởi đầu, bộ test, lời giải mẫu). 8: loại bài {@code PASSAGE} và cấu hình đề thi của bài học EXAM ({@code sectionMinutes}, {@code scoreScale}, {@code scoreTable}, B25). 7: loại bài {@code CODE_GRID} (lập trình Robot, B24: lưới, khối cho phép, lời giải mẫu). 6: bài tập có {@code hintEnabled} (Auto-Hint, B18; bài lưu trước đó coi là tắt). 5: thẻ từ vựng có {@code id}, {@code phonetic}, {@code example} (B14; bài lưu trước B14 chưa có id thì id suy từ mặt trước lúc đọc). 4: thêm {@code world} (V27). 3: giờ làm bài và phần của đề thi. */
    // 19: loại bài {@code LISTENING} (V177: lời băng, {@code audioMediaId}, {@code maxPlays}, câu con như PASSAGE); bản cũ không có bài loại này.
    // 18: bài học có {@code practiceSet} ({@code {skill, system, variant}}, Nhóm 15, V170) khi giáo viên đặt; bản cũ không có: hệ suy từ rubric của bài viết lúc đọc.
    /** 17: hành trình của bé (Nhóm 13, V120): ở gốc {@code ageMin}, {@code ageMax}, {@code durationWeeks}, {@code intro} (mảng 1 đến 4 khung {@code {say, imageMediaId?, mood}}) khi khoá có, và {@code texts.<ngôn ngữ>.intro} (mảng {@code {say}}) ở bản dịch; nội dung bài có thêm khối CONTENT {@code SAY}, {@code STEP}, {@code phase} của trang CONTENT và {@code guide} (Bí kíp) của bài thực hành ({@code BLOCK_JR}, {@code BLOCK_STAGE}, {@code APP_BUILDER}, {@code CODE_GRID}); {@code readAloud} cũng bật cho khoá có dẫn chuyện (SAY, Bí kíp, lời mở đầu). {@code examRole} và {@code capstone} của bài học đã có từ 15 và 10: bản cũ (16 trở xuống) đọc ra rỗng cho mọi trường mới. 16: khoá đọc to (Nhóm 11, K8): {@code readAloud: true} ở gốc khi khoá có bài Sân khấu Bé ({@code BLOCK_JR}). Snapshot bất biến nên KHÔNG chứa id audio (xuất bản đi trước, audio TTS dựng sau): audio tra lúc phát theo chữ ({@code ReadAloudText}); bản cũ không có cờ: phát y như trước. 15: đề thi có {@code examRole} (CHECKPOINT, MOCK, CERT) và {@code examRules} (điểm đạt, số lần, giờ chờ, điều kiện mở; K5a, V100) và {@code examDraw} (thẻ nhóm và luật bốc câu; K5b, V101); bản cũ không có: đề thường, không giới hạn. 14: loại bài {@code BLOCK_JR} (Sân khấu Bé, J1: đề, dự án mẫu {@code starterMediaId}, rubric; snapshot không đổi hình dạng). 13: loại bài {@code BLOCK_STAGE} (Sân khấu Khối, S1: đề, dự án mẫu {@code starterMediaId}, rubric; snapshot không đổi hình dạng). 12: thế giới riêng của trung tâm (V87): {@code customWorldId} ở gốc (chỉ id: học sinh luôn thấy bản xuất bản MỚI NHẤT của thế giới; cảnh không nằm trong snapshot). */
    private static final int SNAPSHOT_SCHEMA = 19;

    /** Loại bài làm một khoá thành khoá "đọc to" (em nhỏ, phần lớn chưa biết đọc). */
    private static final String READ_ALOUD_TYPE = "BLOCK_JR";

    record PublishResult(int version, Instant publishedAt) {
    }

    private final JdbcClient jdbc;
    private final CourseTreeService tree;
    private final AuditLog audit;
    private final ObjectMapper json;
    private final CourseTextService texts;
    private final ApplicationEventPublisher events;
    private final PracticeSetService practiceSets;

    CoursePublishService(JdbcClient jdbc, CourseTreeService tree, AuditLog audit, ObjectMapper json, CourseTextService texts, ApplicationEventPublisher events, PracticeSetService practiceSets) {
        this.practiceSets = practiceSets;
        this.events = events;
        this.texts = texts;
        this.jdbc = jdbc;
        this.tree = tree;
        this.audit = audit;
        this.json = json;
    }

    /**
     * Cùng khoá với mọi thao tác sửa cây ({@link CourseTreeService#lockCourse}): đang xuất bản thì không ai sửa được, và
     * hai lần xuất bản song song đi lần lượt (lần hai thấy "không có gì mới").
     *
     * @throws ApiException 409 {@code COURSE_EMPTY} (chưa có module), 409 {@code MODULE_EMPTY} (module chưa có bài),
     *                      409 {@code LESSON_EMPTY} (bài học chưa có bài tập), 409 {@code NOTHING_TO_PUBLISH} (cây nháp
     *                      giống hệt bản đã xuất bản), 409 {@code PRACTICE_INCOMPLETE} (đề luyện còn chỗ chưa soạn), 409 {@code TALK_INCOMPLETE} (bài nói thiếu ảnh, mô tả tranh hay thông tin)
     */
    @Transactional
    PublishResult publish(UUID centerId, UUID courseId, UUID actorStaffId) {
        tree.lockCourse(centerId, courseId);
        CourseTreeService.CourseTree draft = tree.load(centerId, courseId);

        if (draft.modules().isEmpty()) {
            throw new ApiException(HttpStatus.CONFLICT, "COURSE_EMPTY", "Khoá chưa có module nào để xuất bản.");
        }
        for (CourseTreeService.ModuleNode module : draft.modules()) {
            if (module.lessons().isEmpty()) {
                throw new ApiException(HttpStatus.CONFLICT, "MODULE_EMPTY", "Module \"" + module.title() + "\" chưa có bài học. Thêm bài hoặc xoá module.");
            }
            for (CourseTreeService.LessonNode lesson : module.lessons()) {
                // Bài học không có bài tập thì học sinh mở ra một trang trống.
                if (lesson.activities().isEmpty()) {
                    throw new ApiException(HttpStatus.CONFLICT, "LESSON_EMPTY", "Bài học \"" + lesson.title() + "\" chưa có bài tập. Thêm bài tập hoặc xoá bài học.");
                }
                // Phần (kỹ năng) chỉ có trong đề thi. ActivityService và updateLesson đã giữ luật này lúc ghi; kiểm tra lại ở đây
                // vì CHECK của DB không đọc được bảng khác, và một bản xuất bản sai thì không sửa được (course_versions bất biến).
                if (!"EXAM".equals(lesson.kind()) && lesson.activities().stream().anyMatch(a -> a.section() != null)) {
                    throw new ApiException(HttpStatus.CONFLICT, "LESSON_INVALID", "Bài học \"" + lesson.title() + "\" có phần của đề thi nhưng không phải đề thi.");
                }
            }
        }
        Map<UUID, ExamConfigService.Config> examConfigs = loadExamConfigs(courseId);
        checkExamConfigs(draft, examConfigs);
        checkWritingScales(courseId, draft, examConfigs);
        java.util.Set<UUID> capstones = loadCapstones(draft);
        checkCertLast(draft, examConfigs, capstones);
        checkCertProject(draft, examConfigs, capstones);
        checkCustomWorld(centerId, draft);
        if (!draft.hasUnpublishedChanges()) {
            throw new ApiException(HttpStatus.CONFLICT, "NOTHING_TO_PUBLISH", "Không có thay đổi nào chưa xuất bản.");
        }

        int version = jdbc.sql("SELECT COALESCE(max(version), 0) + 1 FROM course_versions WHERE course_id = :course")
                .param("course", courseId).query(Integer.class).single();
        Map<UUID, List<Map<String, Object>>> activities = loadActivities(courseId);
        Map<UUID, PracticeSet> practice = practiceSets.ofCourse(courseId);
        checkPracticeComplete(draft, activities, practice);
        checkListeningAudio(draft, activities);
        boolean readAloud = activities.values().stream().flatMap(List::stream).anyMatch(a -> READ_ALOUD_TYPE.equals(a.get("type")) || narrated(a)) || (draft.intro() != null && !draft.intro().isEmpty());
        UUID versionId = jdbc.sql("""
                        INSERT INTO course_versions (center_id, course_id, version, snapshot, published_by)
                        VALUES (:center, :course, :version, CAST(:snapshot AS jsonb), :actor)
                        RETURNING id""")
                .param("center", centerId).param("course", courseId).param("version", version)
                .param("snapshot", snapshotJson(draft, activities, examConfigs, capstones, practice, texts.snapshotTexts(courseId), readAloud)).param("actor", actorStaffId).query(UUID.class).single();
        // Media của bản này: xoá media đang nằm trong bản MỚI NHẤT bị chặn (MEDIA_IN_USE), media chỉ còn ở bản cũ thì xoá được.
        jdbc.sql("""
                        INSERT INTO course_version_media (version_id, media_id)
                        SELECT DISTINCT :version, am.media_id FROM activity_media am JOIN activities a ON a.id = am.activity_id
                         WHERE a.course_id = :course""")
                .param("version", versionId).param("course", courseId).update();
        // Ảnh của lời mở đầu khoá cũng nằm trong bản này (không có activity_media): cùng luật MEDIA_IN_USE.
        jdbc.sql("""
                        INSERT INTO course_version_media (version_id, media_id)
                        SELECT DISTINCT :version, CAST(f.frame ->> 'imageMediaId' AS uuid)
                          FROM courses c, jsonb_array_elements(c.intro) AS f(frame)
                         WHERE c.id = :course AND c.intro IS NOT NULL AND f.frame ->> 'imageMediaId' IS NOT NULL
                        ON CONFLICT DO NOTHING""")
                .param("version", versionId).param("course", courseId).update();
        // clock_timestamp(): xem CourseTreeService.touch. Lần sửa nào sau đây cũng có updated_at lớn hơn published_at.
        Instant publishedAt = jdbc.sql("UPDATE courses SET published_at = clock_timestamp() WHERE id = :id RETURNING published_at")
                .param("id", courseId).query((rs, i) -> rs.getObject("published_at", OffsetDateTime.class).toInstant()).single();

        audit.record(AuditLog.ACTOR_STAFF, actorStaffId, centerId, "content.course_publish", "course", courseId.toString(),
                Map.of("version", version, "modules", draft.modules().size(),
                        "lessons", draft.modules().stream().mapToInt(m -> m.lessons().size()).sum(),
                        "activities", draft.modules().stream().flatMap(m -> m.lessons().stream()).mapToInt(l -> l.activities().size()).sum()));
        // Người nghe (ai: dựng audio đọc to) chỉ chạy SAU commit và tự bắt lỗi của mình: xuất bản không bao giờ chờ hay hỏng vì nó.
        events.publishEvent(new CoursePublished(centerId, courseId, versionId, actorStaffId));
        return new PublishResult(version, publishedAt);
    }

    /**
     * Luật xuất bản về đề thi và dự án tốt nghiệp, trên bản nháp ĐÃ LƯU, không ghi gì. Bộ dựng khoá nhập ({@code CourseImportBuilder}) gọi nó ở cuối để
     * {@code EXAM_CONFIG_MISMATCH} và {@code CAPSTONE_INVALID} lộ ra lúc nhập, không đợi giáo viên bấm xuất bản. Các luật "chưa đầy đủ" (chương trống, bài học chưa có
     * bài tập) KHÔNG kiểm ở đây: khoá nhập vào là bản nháp, giáo viên còn bổ sung.
     *
     * @throws ApiException 409 {@code EXAM_CONFIG_MISMATCH}, {@code CAPSTONE_INVALID}
     */
    void checkExamAndCapstoneRules(UUID centerId, UUID courseId) {
        CourseTreeService.CourseTree draft = tree.load(centerId, courseId);
        Map<UUID, ExamConfigService.Config> configs = loadExamConfigs(courseId);
        checkExamConfigs(draft, configs);
        checkCertLast(draft, configs, loadCapstones(draft));
    }

    /**
     * Đề chứng chỉ là bài cuối của khoá: tối đa một đề, sau nó chỉ còn dự án tốt nghiệp.
     *
     * @throws ApiException 409 {@code CERT_NOT_LAST} (kèm {@code chapter}: tên bài đứng sau, để người soạn biết dời bài nào)
     */
    private static void checkCertLast(CourseTreeService.CourseTree draft, Map<UUID, ExamConfigService.Config> configs, java.util.Set<UUID> capstones) {
        long certs = draft.modules().stream().flatMap(m -> m.lessons().stream()).filter(l -> isCert(l, configs)).count();
        if (certs > 1) {
            throw new ApiException(HttpStatus.CONFLICT, "CERT_EXAM_EXISTS", "Mỗi khoá chỉ có một đề chứng chỉ: xoá bớt hoặc bỏ vai trò của đề thừa.");
        }
        boolean cert = false;
        for (CourseTreeService.ModuleNode module : draft.modules()) {
            for (CourseTreeService.LessonNode lesson : module.lessons()) {
                if (cert && !capstones.contains(lesson.id())) {
                    throw new ApiException(HttpStatus.CONFLICT, "CERT_NOT_LAST",
                            "Đề chứng chỉ phải là bài cuối của khoá (chỉ dự án tốt nghiệp được đứng sau): còn bài \"" + lesson.title() + "\" ở sau.", Map.of("chapter", lesson.title()));
                }
                cert |= isCert(lesson, configs);
            }
        }
    }

    /**
     * Khoá có đề chứng chỉ phải nói rõ điều kiện cấp: có bài dự án tốt nghiệp, hoặc chủ khoá chọn "chỉ cần thi đạt" (V153). Chỉ kiểm lúc xuất bản: bản nháp (nhập, AI dựng) còn đánh dấu sau được.
     *
     * @throws ApiException 409 {@code CERT_PROJECT_MISSING}
     */
    private void checkCertProject(CourseTreeService.CourseTree draft, Map<UUID, ExamConfigService.Config> configs, java.util.Set<UUID> capstones) {
        boolean cert = draft.modules().stream().flatMap(m -> m.lessons().stream()).anyMatch(l -> isCert(l, configs));
        if (cert && capstones.isEmpty() && !jdbc.sql("SELECT cert_exam_only FROM courses WHERE id = :id").param("id", draft.id()).query(Boolean.class).single()) {
            throw new ApiException(HttpStatus.CONFLICT, "CERT_PROJECT_MISSING",
                    "Khoá có đề chứng chỉ nhưng chưa có dự án tốt nghiệp: đánh dấu một bài dự án, hoặc chọn \"Chỉ cần thi đạt\" ở đề chứng chỉ.");
        }
    }

    /**
     * Đề tạo từ mẫu còn trống và bài nói tự do thiếu đề thì không tới tay học sinh ({@link PracticeGaps}); xem trước và lưu nháp vẫn được. Gom cả khoá để giáo viên thấy đủ một lần.
     *
     * @throws ApiException 409 {@code PRACTICE_INCOMPLETE} (kèm {@code lessons}: bài và số câu còn thiếu). 409 {@code TALK_INCOMPLETE} khi không còn chữ "chưa soạn" nào và chỗ thiếu
     *                      chỉ ở bài nói (đề theo tranh cần ảnh và mô tả tranh, đề trả lời theo thông tin cần thông tin); {@code details} thêm {@code activityId}, {@code missing}
     *                      ({@code IMAGE}, {@code VISUAL_FACTS} hay {@code INFO}) của bài đầu tiên
     */
    private static void checkPracticeComplete(CourseTreeService.CourseTree draft, Map<UUID, List<Map<String, Object>>> activities, Map<UUID, PracticeSet> practice) {
        List<Map<String, Object>> incomplete = new java.util.ArrayList<>();
        List<String> parts = new java.util.ArrayList<>();
        List<String> talks = new java.util.ArrayList<>();
        Map<String, Object> firstTalk = new LinkedHashMap<>();
        boolean onlyTalk = true;
        for (CourseTreeService.ModuleNode module : draft.modules()) {
            for (CourseTreeService.LessonNode lesson : module.lessons()) {
                int questions = 0;
                for (Map<String, Object> activity : activities.getOrDefault(lesson.id(), List.of())) {
                    String type = (String) activity.get("type");
                    com.fasterxml.jackson.databind.JsonNode content = (com.fasterxml.jackson.databind.JsonNode) activity.get("content");
                    List<String> missing = PracticeGaps.missing(type, content, practice.containsKey(lesson.id()));
                    if (missing.isEmpty()) {
                        continue;
                    }
                    questions++;
                    if (!"TALK".equals(type) || PracticeGaps.unwritten(content)) {
                        onlyTalk = false;
                        continue;
                    }
                    String code = !missing.contains(PracticeGaps.IMAGE) ? PracticeGaps.INFO : PracticeGaps.hasImage(content.path("prompt")) ? "VISUAL_FACTS" : PracticeGaps.IMAGE;
                    talks.add("bài nói \"" + activity.get("title") + "\": " + switch (code) {
                        case PracticeGaps.IMAGE -> "đề tả tranh phải có ảnh";
                        case "VISUAL_FACTS" -> "đề tả tranh phải có mô tả tranh bằng chữ (học sinh không thấy)";
                        default -> "đề trả lời theo thông tin phải có thông tin cho sẵn";
                    });
                    if (firstTalk.isEmpty()) {
                        firstTalk.put("activityId", activity.get("id").toString());
                        firstTalk.put("missing", code);
                    }
                }
                if (questions > 0) {
                    incomplete.add(Map.of("lessonId", lesson.id(), "title", lesson.title(), "questions", questions));
                    parts.add("bài \"" + lesson.title() + "\" thiếu " + questions + " câu");
                }
            }
        }
        if (incomplete.isEmpty()) {
            return;
        }
        if (onlyTalk) {
            firstTalk.put("lessons", incomplete);
            throw new ApiException(HttpStatus.CONFLICT, "TALK_INCOMPLETE", "Còn bài nói chưa đủ đề: " + String.join("; ", talks) + ".", firstTalk);
        }
        throw new ApiException(HttpStatus.CONFLICT, "PRACTICE_INCOMPLETE", "Còn đề chưa soạn xong: " + String.join(", ", parts) + ".", Map.of("lessons", incomplete));
    }

    private static boolean isCert(CourseTreeService.LessonNode lesson, Map<UUID, ExamConfigService.Config> configs) {
        ExamConfigService.Config config = configs.get(lesson.id());
        return "EXAM".equals(lesson.kind()) && config != null && "CERT".equals(config.role());
    }

    /**
     * Bài học đánh dấu dự án tốt nghiệp (K5c): phải còn là bài học thường và có ít nhất một bài dự án (Sân khấu Bé, Sân khấu Khối hay Xưởng App), không thì học sinh không có gì để nộp.
     * Kiểm lúc xuất bản vì bản xuất bản sai thì không sửa được.
     *
     * @throws ApiException 409 {@code CAPSTONE_INVALID}
     */
    private java.util.Set<UUID> loadCapstones(CourseTreeService.CourseTree draft) {
        java.util.Set<UUID> flagged = new java.util.HashSet<>(jdbc.sql("SELECT id FROM lessons WHERE course_id = :course AND capstone").param("course", draft.id()).query(UUID.class).list());
        for (CourseTreeService.ModuleNode module : draft.modules()) {
            for (CourseTreeService.LessonNode lesson : module.lessons()) {
                if (flagged.contains(lesson.id()) && lesson.activities().stream().noneMatch(a -> com.moovpark.moovapp.content.PublishedCourses.CAPSTONE_TYPES.contains(a.type()))) {
                    throw new ApiException(HttpStatus.CONFLICT, "CAPSTONE_INVALID", "Dự án tốt nghiệp \"" + lesson.title() + "\" cần ít nhất một bài dự án (Sân khấu Bé, Sân khấu Khối hoặc Xưởng App).");
                }
            }
        }
        return flagged;
    }

    /** Cấu hình của các bài học EXAM của khoá (một câu SELECT). */
    private Map<UUID, ExamConfigService.Config> loadExamConfigs(UUID courseId) {
        Map<UUID, ExamConfigService.Config> out = new LinkedHashMap<>();
        jdbc.sql("SELECT id, section_minutes::text AS minutes, score_scale, score_table::text AS tbl, exam_role, exam_rules::text AS rules, exam_draw::text AS draw FROM lessons WHERE course_id = :course AND kind = 'EXAM'")
                .param("course", courseId)
                .query((rs, i) -> {
                    try {
                        List<ExamConfigService.SectionTime> minutes = rs.getString("minutes") == null ? List.of()
                                : json.readValue(rs.getString("minutes"), new com.fasterxml.jackson.core.type.TypeReference<List<ExamConfigService.SectionTime>>() {
                                });
                        Map<String, List<ExamConfigService.Row>> table = rs.getString("tbl") == null ? Map.of()
                                : json.readValue(rs.getString("tbl"), new com.fasterxml.jackson.core.type.TypeReference<LinkedHashMap<String, List<ExamConfigService.Row>>>() {
                                });
                        out.put(rs.getObject("id", UUID.class), new ExamConfigService.Config(minutes, rs.getString("score_scale"), table, rs.getString("exam_role"),
                                rs.getString("rules") == null ? null : json.readValue(rs.getString("rules"), ExamConfigService.ExamRuleSet.class),
                                rs.getString("draw") == null ? null : json.readValue(rs.getString("draw"), ExamConfigService.ExamDrawConfig.class)));
                    } catch (JsonProcessingException e) {
                        throw new IllegalStateException("Cấu hình đề thi đã lưu không đọc được", e);
                    }
                    return null;
                }).list();
        return out;
    }

    /**
     * Thế giới riêng gắn vào khoá phải còn đúng lúc xuất bản: đã xuất bản, chưa lưu trữ và chép từ đúng thế giới mẫu của khoá. Gắn (PATCH) và lưu trữ thế giới đã giữ luật này; kiểm lại vì snapshot
     * không sửa được (course_versions bất biến) và vì khoá DB chỉ bảo đảm thế giới là của trung tâm.
     */
    private void checkCustomWorld(UUID centerId, CourseTreeService.CourseTree draft) {
        if (draft.customWorldId() == null) {
            return;
        }
        boolean valid = jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM center_worlds WHERE id = :id AND center_id = :center AND published_scene IS NOT NULL AND archived_at IS NULL AND base_world = :world)""")
                .param("id", draft.customWorldId()).param("center", centerId).param("world", draft.world()).query(Boolean.class).single();
        if (!valid) {
            throw new ApiException(HttpStatus.CONFLICT, "COURSE_WORLD_INVALID", "Thế giới riêng của khoá chưa xuất bản, đã lưu trữ hoặc khác thế giới mẫu của khoá: chọn lại ở Studio.");
        }
    }

    /**
     * Bài nghe chưa có âm thanh thì không tới tay học sinh. Lời băng đã sửa sau khi tạo file KHÔNG chặn (Studio nhắc tạo lại).
     *
     * @throws ApiException 409 {@code LISTENING_AUDIO_MISSING}, {@code details.lessons}: bài và số bài nghe còn thiếu
     */
    private static void checkListeningAudio(CourseTreeService.CourseTree draft, Map<UUID, List<Map<String, Object>>> activities) {
        List<Map<String, Object>> incomplete = new java.util.ArrayList<>();
        List<String> parts = new java.util.ArrayList<>();
        for (CourseTreeService.ModuleNode module : draft.modules()) {
            for (CourseTreeService.LessonNode lesson : module.lessons()) {
                long missing = activities.getOrDefault(lesson.id(), List.of()).stream()
                        .filter(a -> ListeningScripts.TYPE.equals(a.get("type")) && !((com.fasterxml.jackson.databind.JsonNode) a.get("content")).path("audioMediaId").isTextual())
                        .count();
                if (missing > 0) {
                    incomplete.add(Map.of("lessonId", lesson.id(), "title", lesson.title(), "questions", missing));
                    parts.add("bài \"" + lesson.title() + "\" thiếu " + missing + " file");
                }
            }
        }
        if (!incomplete.isEmpty()) {
            throw new ApiException(HttpStatus.CONFLICT, "LISTENING_AUDIO_MISSING", "Còn bài nghe chưa có âm thanh: " + String.join(", ", parts) + ".", Map.of("lessons", incomplete));
        }
    }

    /** Số câu đúng nhiều nhất một lần thi có thể có (PASSAGE tối đa 15 câu con; WRITING, CONTENT, FLASHCARD không chấm), có tính luật bốc. */
    static int upperBoundOfCorrect(List<CourseTreeService.ActivityNode> activities, ExamConfigService.ExamDrawConfig draw) {
        java.util.function.ToIntFunction<CourseTreeService.ActivityNode> weight = a -> "PASSAGE".equals(a.type()) ? 15 : ListeningScripts.TYPE.equals(a.type()) ? 10 : java.util.Set.of("WRITING", "CONTENT", "FLASHCARD", "TALK").contains(a.type()) ? 0 : 1;
        if (draw != null && draw.all() != null) {
            return activities.stream().map(weight::applyAsInt).sorted(java.util.Comparator.reverseOrder()).limit(draw.all()).mapToInt(Integer::intValue).sum();
        }
        if (draw == null || draw.rules().isEmpty()) {
            return activities.stream().mapToInt(weight).sum();
        }
        Map<String, Integer> counts = new LinkedHashMap<>();
        draw.rules().forEach(rule -> counts.put(rule.tag(), rule.count()));
        int total = 0;
        Map<String, List<Integer>> pools = new LinkedHashMap<>();
        for (CourseTreeService.ActivityNode activity : activities) {
            String tag = draw.tags().get(activity.id());
            if (tag == null || !counts.containsKey(tag)) {
                total += weight.applyAsInt(activity);
            } else {
                pools.computeIfAbsent(tag, k -> new java.util.ArrayList<>()).add(weight.applyAsInt(activity));
            }
        }
        for (Map.Entry<String, List<Integer>> pool : pools.entrySet()) {
            total += pool.getValue().stream().sorted(java.util.Comparator.reverseOrder()).limit(counts.get(pool.getKey())).mapToInt(Integer::intValue).sum();
        }
        return total;
    }

    /**
     * Đề có giờ theo phần: mọi bài tập phải thuộc một phần, và các phần phải khớp đúng với tên phần có giờ (thiếu thì có phần không có đồng hồ, thừa thì có giờ của phần
     * không tồn tại). Bảng quy đổi chỉ cho phần có trong đề. Kiểm lúc xuất bản vì bản xuất bản sai thì không sửa được (course_versions bất biến).
     *
     * @throws ApiException 409 {@code EXAM_CONFIG_MISMATCH}
     */
    private static void checkExamConfigs(CourseTreeService.CourseTree draft, Map<UUID, ExamConfigService.Config> configs) {
        checkExamConfigs(draft.modules(), configs);
    }

    /** Cùng luật, trên một danh sách chương: để kiểm bản nháp nhập khoá ({@code ImportValidator}) bằng ĐÚNG bộ kiểm lúc xuất bản. */
    static void checkExamConfigs(List<CourseTreeService.ModuleNode> modules, Map<UUID, ExamConfigService.Config> configs) {
        for (CourseTreeService.ModuleNode module : modules) {
            for (CourseTreeService.LessonNode lesson : module.lessons()) {
                ExamConfigService.Config config = configs.get(lesson.id());
                // Bài dự án chỉ ở đề chứng chỉ (K5c phần B): vai trò có thể bị đổi sau khi đã thêm bài, nên kiểm lại lúc xuất bản (bản xuất bản không sửa được).
                if ("EXAM".equals(lesson.kind()) && (config == null || !"CERT".equals(config.role()))
                        && lesson.activities().stream().anyMatch(a -> com.moovpark.moovapp.content.PublishedCourses.PROJECT_TYPES.contains(a.type()))) {
                    throw mismatch(lesson.title(), "bài dự án (Xưởng App, Sân khấu Khối, Sân khấu Bé) chỉ dùng trong đề thi chứng chỉ");
                }
                if ("EXAM".equals(lesson.kind()) && lesson.activities().stream().anyMatch(a -> "TALK".equals(a.type()))) {
                    throw mismatch(lesson.title(), "bài nói tự do không dùng trong đề thi");
                }
                if (config == null) {
                    continue;
                }
                java.util.Set<String> sections = new java.util.LinkedHashSet<>();
                boolean general = false;
                for (CourseTreeService.ActivityNode activity : lesson.activities()) {
                    if (activity.section() == null) {
                        general = true;
                    } else {
                        sections.add(activity.section());
                    }
                }
                if (!config.sections().isEmpty()) {
                    if (general) {
                        throw mismatch(lesson.title(), "đề có giờ theo phần thì mọi bài tập phải thuộc một phần");
                    }
                    // Đúng cả tên lẫn THỨ TỰ: học sinh làm các phần theo thứ tự của danh sách giờ, còn bài tập hiện theo thứ tự soạn.
                    if (!List.copyOf(sections).equals(config.sections().stream().map(ExamConfigService.SectionTime::name).toList())) {
                        throw mismatch(lesson.title(), "các phần có giờ phải khớp đúng, theo đúng thứ tự, với các phần của bài tập (" + String.join(", ", sections) + ")");
                    }
                }
                if (config.rules() != null && "CORRECT_COUNT".equals(config.rules().passMode())) {
                    // Chặn trần trên: đạt theo số câu mà đề không thể có đủ số câu đúng thì không ai đạt. PASSAGE tính tối đa 15 câu con (trần của loại bài); WRITING, CONTENT, FLASHCARD, TALK không chấm.
                    // Bốc đề làm giảm trần: mỗi lần thi chỉ có các câu được bốc (bốc cả đề: n câu nhiều điểm nhất; bốc theo nhóm: câu không thẻ cộng n câu nhiều nhất của từng nhóm).
                    int upper = upperBoundOfCorrect(lesson.activities(), config.draw());
                    if (config.rules().passCount() > upper) {
                        throw mismatch(lesson.title(), "đạt khi đúng " + config.rules().passCount() + " câu nhưng đề chỉ có tối đa " + upper + " câu chấm được");
                    }
                }
                if (config.draw() != null && config.draw().all() != null) {
                    if (!config.sections().isEmpty()) {
                        throw mismatch(lesson.title(), "bốc ngẫu nhiên cả đề không dùng được với đề có giờ theo phần (một lần bốc có thể rút hết câu của một phần có đồng hồ)");
                    }
                    if (lesson.activities().stream().anyMatch(a -> com.moovpark.moovapp.content.PublishedCourses.PROJECT_TYPES.contains(a.type()))) {
                        throw mismatch(lesson.title(), "đề có bài dự án không bốc ngẫu nhiên cả đề được (phần thực hành sẽ bị bốc mất)");
                    }
                    if (config.draw().all() > lesson.activities().size()) {
                        throw mismatch(lesson.title(), "bốc " + config.draw().all() + " câu nhưng đề chỉ có " + lesson.activities().size() + " câu");
                    }
                } else if (config.draw() != null) {
                    java.util.Set<UUID> present = lesson.activities().stream().map(CourseTreeService.ActivityNode::id).collect(java.util.stream.Collectors.toSet());
                    Map<String, Long> pool = config.draw().tags().entrySet().stream().filter(e -> present.contains(e.getKey()))
                            .collect(java.util.stream.Collectors.groupingBy(Map.Entry::getValue, java.util.stream.Collectors.counting()));
                    // Đề có giờ theo phần: một thẻ bốc không được trải qua nhiều phần, không thì một lần bốc có thể rút hết câu của một phần có đồng hồ.
                    if (!config.sections().isEmpty()) {
                        Map<String, java.util.Set<String>> sectionsOfTag = new LinkedHashMap<>();
                        for (CourseTreeService.ActivityNode activity : lesson.activities()) {
                            String tag = config.draw().tags().get(activity.id());
                            if (tag != null) {
                                sectionsOfTag.computeIfAbsent(tag, k -> new java.util.HashSet<>()).add(String.valueOf(activity.section()));
                            }
                        }
                        for (ExamConfigService.ExamDrawRule rule : config.draw().rules()) {
                            if (sectionsOfTag.getOrDefault(rule.tag(), java.util.Set.of()).size() > 1) {
                                throw mismatch(lesson.title(), "nhóm \"" + rule.tag() + "\" có câu ở nhiều phần của đề có giờ: mỗi nhóm bốc chỉ nên nằm trong một phần");
                            }
                        }
                    }
                    for (ExamConfigService.ExamDrawRule rule : config.draw().rules()) {
                        long size = pool.getOrDefault(rule.tag(), 0L);
                        if (size < rule.count()) {
                            throw mismatch(lesson.title(), "nhóm \"" + rule.tag() + "\" có " + size + " câu nhưng luật bốc lấy " + rule.count());
                        }
                    }
                }
                if (!sections.containsAll(config.scoreTable().keySet())) {
                    throw mismatch(lesson.title(), "bảng quy đổi có phần không tồn tại trong đề");
                }
            }
        }
    }

    /**
     * Bài viết trong đề thi có bộ chấm thì thang của đề phải đúng thang của bộ đó ({@link WritingRubrics#examScale}), không thì giáo viên chấm nhầm thang. Thang TOEIC điểm thô còn đòi MỌI bài viết có dạng TOEIC
     * (bài không có dạng thì không biết điểm tối đa). Chỉ kiểm lúc XUẤT BẢN, không ở {@link #checkExamConfigs}: bản nhập khoá không mang thang điểm, giáo viên đặt thang sau khi nhập.
     */
    private void checkWritingScales(UUID courseId, CourseTreeService.CourseTree draft, Map<UUID, ExamConfigService.Config> configs) {
        Map<UUID, String> rubrics = new java.util.HashMap<>();
        jdbc.sql("SELECT id, content #>> '{aiGuide,rubric}' AS rubric FROM activities WHERE course_id = :course AND type = 'WRITING'")
                .param("course", courseId)
                .query(rs -> {
                    rubrics.put(rs.getObject("id", UUID.class), rs.getString("rubric"));
                });
        for (CourseTreeService.ModuleNode module : draft.modules()) {
            for (CourseTreeService.LessonNode lesson : module.lessons()) {
                ExamConfigService.Config config = configs.get(lesson.id());
                if (!"EXAM".equals(lesson.kind()) || config == null) {
                    continue;
                }
                for (CourseTreeService.ActivityNode activity : lesson.activities()) {
                    if (!"WRITING".equals(activity.type())) {
                        continue;
                    }
                    String rubric = rubrics.get(activity.id());
                    String needed = rubric == null ? null : WritingRubrics.examScale(rubric);
                    if (needed == null) {
                        if ("TOEIC_RAW".equals(config.scoreScale())) {
                            throw mismatch(lesson.title(), "thang TOEIC Viết điểm thô (TOEIC_RAW) cần mọi bài viết chọn dạng đề TOEIC: chọn dạng cho bài \"" + activity.title()
                                    + "\" hoặc đổi thang điểm của đề");
                        }
                    } else if (!needed.equals(config.scoreScale())) {
                        throw mismatch(lesson.title(), "bài viết \"" + activity.title() + "\" " + switch (needed) {
                            case "IELTS_BAND" -> "chấm theo IELTS: mở cấu hình đề và chọn thang band IELTS (IELTS_BAND)";
                            case "TOEIC_RAW" -> "chấm theo TOEIC Viết: mở cấu hình đề và chọn thang TOEIC Viết điểm thô (TOEIC_RAW)";
                            default -> "chấm theo Cambridge: mở cấu hình đề và bỏ thang điểm (NONE)";
                        });
                    }
                }
            }
        }
    }

    static ApiException mismatch(String lessonTitle, String detail) {
        return new ApiException(HttpStatus.CONFLICT, "EXAM_CONFIG_MISMATCH", "Đề thi \"" + lessonTitle + "\": " + detail + ".");
    }

    /** Nội dung đầy đủ (có đáp án) của mọi bài tập của khoá, theo bài học. Một câu SELECT cho cả khoá. */
    private Map<UUID, List<Map<String, Object>>> loadActivities(UUID courseId) {
        Map<UUID, List<Map<String, Object>>> byLesson = new LinkedHashMap<>();
        jdbc.sql("SELECT id, lesson_id, type, title, points, section, hint_enabled, content::text AS content FROM activities WHERE course_id = :course ORDER BY position")
                .param("course", courseId)
                .query((rs, i) -> {
                    Map<String, Object> activity = new LinkedHashMap<>();
                    activity.put("id", rs.getObject("id", UUID.class));
                    activity.put("type", rs.getString("type"));
                    activity.put("title", rs.getString("title"));
                    activity.put("points", rs.getInt("points"));
                    activity.put("section", rs.getString("section"));
                    activity.put("hintEnabled", rs.getBoolean("hint_enabled"));
                    try {
                        activity.put("content", json.readTree(rs.getString("content")));
                    } catch (JsonProcessingException e) {
                        throw new IllegalStateException("Nội dung bài đã lưu không phải JSON", e);
                    }
                    byLesson.computeIfAbsent(rs.getObject("lesson_id", UUID.class), k -> new java.util.ArrayList<>()).add(activity);
                    return null;
                }).list();
        return byLesson;
    }

    /** Bài có dẫn chuyện (Nhóm 13): trang CONTENT có khối SAY, hay bài thực hành có Bí kíp. Khoá có bài như vậy là khoá cho em nhỏ nên được đọc to như khoá Scratch Jr. */
    private static boolean narrated(Map<String, Object> activity) {
        if (!(activity.get("content") instanceof com.fasterxml.jackson.databind.JsonNode content)) {
            return false;
        }
        if (content.path("guide").isObject()) {
            return true;
        }
        for (com.fasterxml.jackson.databind.JsonNode block : "CONTENT".equals(activity.get("type")) ? content.path("blocks") : com.fasterxml.jackson.databind.node.MissingNode.getInstance()) {
            if ("SAY".equals(block.path("type").asText())) {
                return true;
            }
        }
        return false;
    }

    private String snapshotJson(CourseTreeService.CourseTree draft, Map<UUID, List<Map<String, Object>>> activities, Map<UUID, ExamConfigService.Config> examConfigs,
                                java.util.Set<UUID> capstones, Map<UUID, PracticeSet> practice, Map<String, Object> texts, boolean readAloud) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("schema", SNAPSHOT_SCHEMA);
        snapshot.put("courseId", draft.id());
        snapshot.put("title", draft.title());
        snapshot.put("description", draft.description());
        snapshot.put("world", draft.world());
        if (draft.customWorldId() != null) {
            snapshot.put("customWorldId", draft.customWorldId().toString());
        }
        snapshot.put("languages", draft.languages());
        if (draft.ageMin() != null) {
            snapshot.put("ageMin", draft.ageMin());
            snapshot.put("ageMax", draft.ageMax());
        }
        if (draft.durationWeeks() != null) {
            snapshot.put("durationWeeks", draft.durationWeeks());
        }
        if (draft.intro() != null) {
            snapshot.put("intro", draft.intro());
        }
        if (readAloud) {
            snapshot.put("readAloud", true);
        }
        putTexts(snapshot, texts, "course", draft.id());
        snapshot.put("modules", draft.modules().stream().map(m -> module(m, activities, examConfigs, capstones, practice, texts)).toList());
        try {
            return json.writeValueAsString(snapshot);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Không dựng được snapshot khoá " + draft.id(), e);
        }
    }

    private static Map<String, Object> module(CourseTreeService.ModuleNode module, Map<UUID, List<Map<String, Object>>> activities, Map<UUID, ExamConfigService.Config> examConfigs,
                                              java.util.Set<UUID> capstones, Map<UUID, PracticeSet> practice, Map<String, Object> texts) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", module.id());
        out.put("title", module.title());
        putTexts(out, texts, "module", module.id());
        List<Map<String, Object>> lessons = module.lessons().stream().map(lesson -> {
            Map<String, Object> l = new LinkedHashMap<>();
            l.put("id", lesson.id());
            l.put("title", lesson.title());
            l.put("kind", lesson.kind());
            putTexts(l, texts, "lesson", lesson.id());
            l.put("timeLimitMinutes", lesson.timeLimitMinutes());
            if (capstones.contains(lesson.id())) {
                l.put("capstone", true);
            }
            if (practice.containsKey(lesson.id())) {
                l.put("practiceSet", practice.get(lesson.id()));
            }
            ExamConfigService.Config config = examConfigs.get(lesson.id());
            if (config != null) {
                l.put("sectionMinutes", config.sections());
                l.put("scoreScale", config.scoreScale());
                l.put("scoreTable", config.scoreTable());
                if (config.role() != null) {
                    l.put("examRole", config.role());
                }
                if (config.rules() != null) {
                    l.put("examRules", config.rules());
                }
                if (config.draw() != null) {
                    // Chỉ thẻ của bài tập CÒN trong đề: bài đã xoá không để lại thẻ mồ côi trong bản bất biến.
                    java.util.Set<Object> present = lesson.activities().stream().map(a -> (Object) a.id()).collect(java.util.stream.Collectors.toSet());
                    Map<UUID, String> tags = new LinkedHashMap<>();
                    config.draw().tags().forEach((id, tag) -> {
                        if (present.contains(id)) {
                            tags.put(id, tag);
                        }
                    });
                    Map<String, Object> draw = new LinkedHashMap<>();
                    draw.put("tags", tags);
                    draw.put("rules", config.draw().rules());
                    if (config.draw().all() != null) {
                        draw.put("all", config.draw().all());
                    }
                    l.put("examDraw", draw);
                }
            }
            List<Map<String, Object>> lessonActivities = activities.getOrDefault(lesson.id(), List.of());
            lessonActivities.forEach(a -> putTexts(a, texts, "activity", (UUID) a.get("id")));
            l.put("activities", lessonActivities);
            return l;
        }).toList();
        out.put("lessons", lessons);
        return out;
    }

    /** {@code texts} của một đối tượng (loại, id) nếu có bản chữ ở ngôn ngữ thêm nào; không có thì không thêm khoá (snapshot không phình với khoá một ngôn ngữ). */
    @SuppressWarnings("unchecked")
    private static void putTexts(Map<String, Object> target, Map<String, Object> texts, String kind, UUID id) {
        Object ofKind = texts.get(kind);
        if (ofKind instanceof Map<?, ?> byId && byId.get(id) instanceof Map<?, ?> byLang && !byLang.isEmpty()) {
            target.put("texts", (Map<String, Object>) byLang);
        }
    }
}
