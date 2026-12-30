package com.moovpark.moovapp.content.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.content.internal.activity.ActivityCodec;
import com.moovpark.moovapp.content.internal.activity.ActivityContent;
import com.moovpark.moovapp.content.internal.activity.ActivityType;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Bài tập (cấp 4) trong Studio. Cùng khuôn với {@link CourseTreeService}: mọi thao tác ghi bắt đầu bằng
 * {@code lockCourse} (trung tâm phải ACTIVE, khoá dòng khoá học) nên sửa song song và xuất bản đi lần lượt, mọi câu SQL lọc
 * theo {@code center_id} lấy từ host, và mọi thao tác ghi trả về cả cây mới.
 */
@Service
class ActivityService {

    /** Bản đầy đủ của một bài, CÓ ĐÁP ÁN: chỉ giáo viên của trung tâm (Studio) được xem. */
    record ActivityView(UUID id, UUID lessonId, String type, String title, int points, String section, int position, JsonNode content, boolean hintEnabled) {
    }

    private final JdbcClient jdbc;
    private final CourseTreeService tree;
    private final ActivityCodec codec;
    private final PlatformSettings settings;
    private final AuditLog audit;
    private final ObjectMapper json;
    private final ActivityDelivery delivery;
    private final CourseTextService texts;

    ActivityService(JdbcClient jdbc, CourseTreeService tree, ActivityCodec codec, PlatformSettings settings, AuditLog audit, ObjectMapper json,
                    ActivityDelivery delivery, CourseTextService texts) {
        this.texts = texts;
        this.jdbc = jdbc;
        this.tree = tree;
        this.codec = codec;
        this.settings = settings;
        this.audit = audit;
        this.json = json;
        this.delivery = delivery;
    }

    @Transactional(readOnly = true)
    ActivityView get(UUID centerId, UUID courseId, UUID activityId) {
        return jdbc.sql("""
                        SELECT id, lesson_id, type, title, points, section, position, content::text AS content, hint_enabled
                          FROM activities WHERE id = :id AND course_id = :course AND center_id = :center""")
                .param("id", activityId).param("course", courseId).param("center", centerId)
                .query((rs, i) -> new ActivityView(rs.getObject("id", UUID.class), rs.getObject("lesson_id", UUID.class), rs.getString("type"),
                        rs.getString("title"), rs.getInt("points"), rs.getString("section"), rs.getInt("position"), readJson(rs.getString("content")),
                        rs.getBoolean("hint_enabled")))
                .optional()
                .orElseThrow(ActivityService::notFound);
    }

    /**
     * Bài tập ĐÃ LƯU của bản nháp, dựng đúng như học sinh sẽ thấy (bỏ đáp án, xáo ORDER và MATCH, URL ký cho ảnh và audio): khung xem
     * trước ở trình soạn bài. Cố ý KHÔNG {@code @Transactional}: ký URL của bản GCS có thể là lời gọi mạng (AGENTS.md, mục Transaction).
     * Token của MATCH và ORDER gắn với id nil thay vì bản xuất bản, vì bản nháp chưa có bản nào và xem trước không nộp bài.
     */
    ActivityDelivery.Delivered preview(UUID centerId, UUID courseId, UUID activityId) {
        ActivityView view = get(centerId, courseId, activityId);
        ActivityCodec.Parsed parsed = codec.parse(parseType(view.type()), view.content());
        return delivery.deliver(centerId, List.of(new ActivityDelivery.Source(new UUID(0, 0), view.id(), view.type(), view.title(), view.points(), parsed.content())))
                .getFirst();
    }

    /**
     * @param points null là điểm mặc định của loại bài; loại không chấm điểm luôn là 0
     * @throws ApiException 400 {@code ACTIVITY_INVALID}, 404 {@code LESSON_NOT_FOUND}, 409 {@code ACTIVITY_LIMIT}
     */
    @Transactional
    CourseTreeService.CourseTree create(UUID centerId, UUID courseId, UUID lessonId, String typeName, String title, Integer points, String section, JsonNode content,
                                        Boolean hintEnabled) {
        tree.lockCourse(centerId, courseId);
        insert(centerId, courseId, lessonId, typeName, title, points, section, content, hintEnabled);
        tree.touch(courseId);
        return tree.load(centerId, courseId);
    }

    /** Một mục của {@link #createBatch}: cùng các trường với {@link #create}. */
    record NewActivity(String type, String title, Integer points, String section, JsonNode content, Boolean hintEnabled) {
    }

    /**
     * Lưu nhiều bài một lần (B19: giáo viên chọn bản nháp AI). Cùng đường với {@link #create} (luật đề thi, hạn mức, kiểm tra media, Auto-Hint) và CÙNG MỘT
     * transaction: một bài sai thì không bài nào được lưu.
     *
     * @throws ApiException 400 {@code ACTIVITY_INVALID} (thông báo kèm số thứ tự bài), 404 {@code LESSON_NOT_FOUND}, 409 {@code ACTIVITY_LIMIT}
     */
    @Transactional
    CourseTreeService.CourseTree createBatch(UUID centerId, UUID courseId, UUID lessonId, List<NewActivity> items) {
        tree.lockCourse(centerId, courseId);
        insertAll(centerId, courseId, lessonId, items);
        tree.touch(courseId);
        return tree.load(centerId, courseId);
    }

    /**
     * Thân của {@link #createBatch} không đọc lại cây và không {@code touch}: cho bộ dựng cả khoá, nơi đọc lại sau mỗi bài học là O(n²). Người gọi đã khoá khoá học
     * ({@link CourseTreeService#lockCourse}) và tự {@code touch} ở cuối.
     *
     * @return id các bài vừa tạo, đúng thứ tự {@code items}
     */
    List<UUID> insertAll(UUID centerId, UUID courseId, UUID lessonId, List<NewActivity> items) {
        List<UUID> ids = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            NewActivity item = items.get(i);
            try {
                ids.add(insert(centerId, courseId, lessonId, item.type(), item.title(), item.points(), item.section(), item.content(), item.hintEnabled()));
            } catch (ApiException e) {
                if ("ACTIVITY_INVALID".equals(e.code())) {
                    throw new ApiException(e.status(), e.code(), "Bài thứ " + (i + 1) + ": " + e.getMessage());
                }
                throw e;
            }
        }
        return ids;
    }

    /** Thân của {@link #create} sau khi đã khoá khoá học: kiểm tra rồi INSERT, trả id bài mới. */
    private UUID insert(UUID centerId, UUID courseId, UUID lessonId, String typeName, String title, Integer points, String section, JsonNode content,
                        Boolean hintEnabled) {
        ActivityType type = parseType(typeName);
        tree.requireLesson(courseId, lessonId);
        checkExamRules(lessonId, type, section);
        boolean hint = Boolean.TRUE.equals(hintEnabled);
        checkHint(lessonId, type, hint);
        int max = settings.getInt("content.max_activities_per_lesson");
        int count = jdbc.sql("SELECT count(*) FROM activities WHERE lesson_id = :lesson").param("lesson", lessonId).query(Integer.class).single();
        if (count >= max) {
            throw new ApiException(HttpStatus.CONFLICT, "ACTIVITY_LIMIT", "Mỗi bài học tối đa " + max + " bài tập.");
        }
        int maxPerCourse = settings.getInt("content.max_activities_per_course");
        if (jdbc.sql("SELECT count(*) FROM activities WHERE course_id = :course").param("course", courseId).query(Integer.class).single() >= maxPerCourse) {
            throw new ApiException(HttpStatus.CONFLICT, "ACTIVITY_LIMIT", "Mỗi khoá tối đa " + maxPerCourse + " bài tập.");
        }
        ActivityCodec.Parsed parsed = codec.parse(type, content);
        checkSize(parsed);
        checkMedia(centerId, parsed.content());
        UUID id = jdbc.sql("""
                        INSERT INTO activities (center_id, course_id, lesson_id, type, title, points, section, position, content, hint_enabled)
                        VALUES (:center, :course, :lesson, :type, :title, :points, :section,
                                (SELECT COALESCE(max(position), 0) + 1 FROM activities WHERE lesson_id = :lesson), CAST(:content AS jsonb), :hint)
                        RETURNING id""")
                .param("hint", hint).param("center", centerId).param("course", courseId).param("lesson", lessonId).param("type", type.name())
                .param("title", title).param("points", pointsFor(type, points, parsed.json())).param("section", section).param("content", parsed.json().toString())
                .query(UUID.class).single();
        saveMediaRefs(id, parsed.content());
        return id;
    }

    /** Loại bài không đổi được: nội dung của hai loại không dùng lại cho nhau. Muốn đổi loại thì xoá rồi tạo lại. */
    @Transactional
    CourseTreeService.CourseTree update(UUID centerId, UUID courseId, UUID activityId, String typeName, String title, Integer points, String section, JsonNode content,
                                        Boolean hintEnabled) {
        tree.lockCourse(centerId, courseId);
        record Row(String type, UUID lessonId, boolean hint) {
        }
        Row row = jdbc.sql("SELECT type, lesson_id, hint_enabled FROM activities WHERE id = :id AND course_id = :course AND center_id = :center")
                .param("id", activityId).param("course", courseId).param("center", centerId)
                .query((rs, i) -> new Row(rs.getString("type"), rs.getObject("lesson_id", UUID.class), rs.getBoolean("hint_enabled"))).optional().orElseThrow(ActivityService::notFound);
        ActivityType type = ActivityType.valueOf(row.type());
        if (type != parseType(typeName)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "ACTIVITY_INVALID", "Loại bài không đổi được. Xoá bài rồi tạo lại bằng loại khác.");
        }
        checkExamRules(row.lessonId(), type, section);
        boolean hint = hintEnabled == null ? row.hint() : hintEnabled;
        checkHint(row.lessonId(), type, hint);
        ActivityCodec.Parsed parsed = codec.parse(type, content);
        checkSize(parsed);
        checkMedia(centerId, parsed.content());
        String previousContent = jdbc.sql("SELECT content::text FROM activities WHERE id = :id").param("id", activityId).query(String.class).single();
        jdbc.sql("""
                        UPDATE activities SET title = :title, points = :points, section = :section, content = CAST(:content AS jsonb), hint_enabled = :hint,
                               updated_at = clock_timestamp()
                         WHERE id = :id""")
                .param("hint", hint).param("title", title).param("points", pointsFor(type, points, parsed.json())).param("section", section).param("content", parsed.json().toString()).param("id", activityId).update();
        saveMediaRefs(activityId, parsed.content());
        // Bản dịch lệch khung với nội dung vừa lưu thì đánh stale (V83).
        texts.refreshStale(activityId, type.name(), parsed.json(), previousContent);
        tree.touch(courseId);
        return tree.load(centerId, courseId);
    }

    /**
     * Bật hay tắt Auto-Hint (gợi ý AI) cho MỌI bài tập có thể có gợi ý trong khoá, hoặc trong một bài học nếu {@code lessonId} khác null. Chỉ đụng bài thuộc loại có gợi ý
     * ({@link ActivityType#hintable}) và nằm ngoài đề thi (đề thi không có gợi ý); bài đã đúng trạng thái giữ nguyên. Một câu UPDATE trong transaction của khoá nên không bao giờ
     * để lại nửa vời, và chỉ đánh dấu "có thay đổi chưa xuất bản" khi thật sự đổi gì đó.
     */
    @Transactional
    CourseTreeService.CourseTree setHints(UUID centerId, UUID courseId, UUID lessonId, boolean enabled) {
        tree.lockCourse(centerId, courseId);
        if (lessonId != null) {
            tree.requireLesson(courseId, lessonId);
        }
        List<String> types = java.util.Arrays.stream(ActivityType.values()).filter(ActivityType::hintable).map(Enum::name).toList();
        int changed = jdbc.sql("""
                        UPDATE activities a SET hint_enabled = :enabled, updated_at = clock_timestamp()
                          FROM lessons l
                         WHERE l.id = a.lesson_id AND a.course_id = :course AND l.kind <> 'EXAM' AND a.type IN (:types) AND a.hint_enabled <> :enabled
                           AND (CAST(:lesson AS uuid) IS NULL OR a.lesson_id = CAST(:lesson AS uuid))""")
                .param("enabled", enabled).param("course", courseId).param("types", types).param("lesson", lessonId).update();
        if (changed > 0) {
            tree.touch(courseId);
        }
        return tree.load(centerId, courseId);
    }

    @Transactional
    CourseTreeService.CourseTree delete(UUID centerId, UUID courseId, UUID activityId, UUID actorStaffId) {
        tree.lockCourse(centerId, courseId);
        int deleted = jdbc.sql("DELETE FROM activities WHERE id = :id AND course_id = :course AND center_id = :center")
                .param("id", activityId).param("course", courseId).param("center", centerId).update();
        if (deleted == 0) {
            throw notFound();
        }
        tree.touch(courseId);
        audit.record(AuditLog.ACTOR_STAFF, actorStaffId, centerId, "content.activity_delete", "activity", activityId.toString(), Map.of("courseId", courseId));
        return tree.load(centerId, courseId);
    }

    /** Đổi thứ tự bài tập trong MỘT bài học. Cùng luật với module và bài học: danh sách phải đủ và đúng. */
    @Transactional
    CourseTreeService.CourseTree reorder(UUID centerId, UUID courseId, UUID lessonId, List<UUID> orderedIds) {
        tree.lockCourse(centerId, courseId);
        tree.requireLesson(courseId, lessonId);
        Set<UUID> current = jdbc.sql("SELECT id FROM activities WHERE lesson_id = :lesson")
                .param("lesson", lessonId).query((rs, i) -> rs.getObject("id", UUID.class)).set();
        CourseTreeService.requireSameSet("bài tập", current, orderedIds);
        tree.renumber("activities", orderedIds);
        tree.touch(courseId);
        return tree.load(centerId, courseId);
    }

    // ── Dùng chung ────────────────────────────────────────────────────────────

    /**
     * Luật riêng của đề thi: phần (kỹ năng) và bài viết chỉ có trong bài học EXAM. {@code CourseTreeService.updateLesson} không
     * cho đổi loại bài học đã có bài tập, nên luật này giữ đúng cho tới lúc xuất bản.
     *
     * @throws ApiException 400 {@code ACTIVITY_INVALID}
     */
    private static final java.util.Set<ActivityType> PROJECT_TYPES = java.util.Set.of(ActivityType.APP_BUILDER, ActivityType.BLOCK_STAGE, ActivityType.BLOCK_JR);

    private void checkExamRules(UUID lessonId, ActivityType type, String section) {
        boolean exam = "EXAM".equals(jdbc.sql("SELECT kind FROM lessons WHERE id = :id").param("id", lessonId).query(String.class).single());
        // Bài lập trình Robot (B24) chạy từng bước trên lưới và có kỷ lục: không có trong đề thi (đề thi chấm một lần, không có chạy thử).
        if (exam && type == ActivityType.CODE_GRID) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "ACTIVITY_INVALID", "Bài lập trình Robot không dùng trong đề thi.");
        }
        // Bài lập trình bằng chữ (B27) chạy mã ở trình duyệt và chạy thử nhiều lần: không có trong đề thi.
        if (exam && type == ActivityType.CODE_TEXT) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "ACTIVITY_INVALID", "Bài lập trình bằng chữ không dùng trong đề thi.");
        }
        // Nói tự do (Nhóm 15) không chấm được và bản ghi không rời máy em: đề thi không có gì để tính điểm hay để giáo viên chấm.
        if (exam && type == ActivityType.TALK) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "ACTIVITY_INVALID", "Bài nói tự do không dùng trong đề thi.");
        }
        // Phần thực hành của đề chứng chỉ (Nhóm 11, K5c phần B): Xưởng App, Sân khấu Khối và Sân khấu Bé CHỈ có trong đề vai trò CERT. Đặt vai trò của đề trước khi thêm bài dự án.
        if (exam && PROJECT_TYPES.contains(type)
                && !"CERT".equals(jdbc.sql("SELECT exam_role FROM lessons WHERE id = :id").param("id", lessonId).query(String.class).optional().orElse(null))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "ACTIVITY_INVALID", "Bài dự án (Xưởng App, Sân khấu Khối, Sân khấu Bé) chỉ dùng trong đề thi chứng chỉ. Đặt vai trò \"thi chứng chỉ\" cho đề trước.");
        }
        if (!exam && section != null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "ACTIVITY_INVALID", "Phần (kỹ năng) chỉ có trong đề thi.");
        }
    }

    /**
     * Auto-Hint (B18): chỉ loại có đáp án máy chấm được ({@link ActivityType#hintable}) và ngoài đề thi (thi không có gợi ý). Tắt thì luôn được: bài đã bật rồi
     * bị đưa vào đề hay đổi loại (không đổi được) không làm kẹt việc lưu.
     *
     * @throws ApiException 400 {@code ACTIVITY_INVALID}
     */
    private void checkHint(UUID lessonId, ActivityType type, boolean hint) {
        if (!hint) {
            return;
        }
        if (!type.hintable()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "ACTIVITY_INVALID", "Loại bài này không có gợi ý AI.");
        }
        if ("EXAM".equals(jdbc.sql("SELECT kind FROM lessons WHERE id = :id").param("id", lessonId).query(String.class).single())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "ACTIVITY_INVALID", "Đề thi không có gợi ý AI.");
        }
    }

    /**
     * Media tham chiếu phải có thật, thuộc trung tâm này và đúng loại (ảnh chỗ ảnh, audio chỗ audio). Khoá dạng SHARE trên
     * dòng media: xoá media cùng lúc phải chờ lần lưu này xong, nên không có bài nào trỏ vào media vừa bị xoá.
     */
    private void checkMedia(UUID centerId, ActivityContent content) {
        List<ActivityContent.MediaRef> refs = content.mediaRefs();
        if (refs.isEmpty()) {
            return;
        }
        Set<UUID> ids = new LinkedHashSet<>();
        refs.forEach(ref -> ids.add(ref.id()));
        Map<UUID, String> kinds = new HashMap<>();
        jdbc.sql("SELECT id, kind FROM media_assets WHERE center_id = :center AND id IN (:ids) FOR SHARE")
                .param("center", centerId).param("ids", ids)
                .query((rs, i) -> kinds.put(rs.getObject("id", UUID.class), rs.getString("kind"))).list();
        for (ActivityContent.MediaRef ref : refs) {
            // Media của trung tâm khác và media không tồn tại cho cùng một câu: không để dò id của trung tâm khác.
            if (!ref.kind().equals(kinds.get(ref.id()))) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "ACTIVITY_INVALID",
                        "Nội dung bài không hợp lệ: " + ("IMAGE".equals(ref.kind()) ? "ảnh" : "VIDEO".equals(ref.kind()) ? "video" : ("PROJECT".equals(ref.kind()) || "JR_PROJECT".equals(ref.kind())) ? "dự án mẫu" : "audio") + " không có trong thư viện media của trung tâm.");
            }
        }
    }

    private void saveMediaRefs(UUID activityId, ActivityContent content) {
        jdbc.sql("DELETE FROM activity_media WHERE activity_id = :id").param("id", activityId).update();
        Set<UUID> ids = new LinkedHashSet<>();
        content.mediaRefs().forEach(ref -> ids.add(ref.id()));
        // Ảnh của các bản dịch (ảnh có chữ theo ngôn ngữ) cũng là ảnh đang dùng: không để mất liên kết mỗi lần lưu bài gốc.
        jdbc.sql("SELECT content FROM activity_texts WHERE activity_id = :id").param("id", activityId).query(String.class).list()
                .forEach(text -> collectImageIds(text, ids));
        for (UUID mediaId : ids) {
            jdbc.sql("INSERT INTO activity_media (activity_id, media_id) VALUES (:activity, :media)")
                    .param("activity", activityId).param("media", mediaId).update();
        }
    }

    private void collectImageIds(String contentJson, Set<UUID> into) {
        try {
            walkImages(json.readTree(contentJson), into);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void walkImages(JsonNode node, Set<UUID> into) {
        if (node.isObject()) {
            if ("IMAGE".equals(node.path("type").asText()) && node.path("mediaId").isTextual()) {
                into.add(UUID.fromString(node.path("mediaId").asText()));
            }
            // File riêng của bản dịch bài nghe cũng đang được dùng.
            if (node.has("maxPlays") && node.path("audioMediaId").isTextual()) {
                into.add(UUID.fromString(node.path("audioMediaId").asText()));
            }
            node.elements().forEachRemaining(child -> walkImages(child, into));
        } else if (node.isArray()) {
            node.elements().forEachRemaining(child -> walkImages(child, into));
        }
    }

    /** Điểm mặc định là setting {@code content.default_activity_points}, không phải hằng trong code (quy tắc 8). Bài đọc hiểu luôn bằng số câu con. */
    private int pointsFor(ActivityType type, Integer requested, JsonNode content) {
        if (!type.scored()) {
            return 0;
        }
        // Bài đọc hiểu: mỗi câu con 1 điểm, để điểm thô của đề (cộng điểm các bài, đem tra bảng quy đổi IELTS/TOEIC) không bị làm tròn sai khi giáo viên để điểm mặc định.
        if (type == ActivityType.PASSAGE || type == ActivityType.LISTENING) {
            return content.path("questions").size();
        }
        return requested == null ? settings.getInt("content.default_activity_points") : requested;
    }

    /** Cỡ JSON của một bài: chặn một bài phình tới hàng trăm KB (mọi lần xuất bản đọc cả khoá vào RAM). */
    private void checkSize(ActivityCodec.Parsed parsed) {
        // Bài lập trình bằng chữ (B27) có mã khởi đầu và lời giải mẫu tới 20 000 ký tự mỗi cái cộng bộ test: trần riêng, không thấp hơn trần chung.
        int max = parsed.content() instanceof ActivityContent.CodeText ? Math.max(settings.getInt("content.max_activity_bytes"), ActivityContent.CodeText.MAX_TOTAL) : settings.getInt("content.max_activity_bytes");
        if (parsed.json().toString().length() > max) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "ACTIVITY_INVALID", "Nội dung bài không hợp lệ: quá dài (tối đa " + max + " ký tự).");
        }
    }

    private static ActivityType parseType(String name) {
        try {
            return ActivityType.valueOf(name);
        } catch (IllegalArgumentException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "ACTIVITY_INVALID", "Loại bài không hợp lệ.");
        }
    }

    private JsonNode readJson(String text) {
        try {
            return json.readTree(text);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Nội dung bài đã lưu không phải JSON", e);
        }
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "ACTIVITY_NOT_FOUND", "Không tìm thấy bài tập.");
    }
}
