package com.moovpark.moovapp.content;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.content.internal.ActivityDelivery;
import com.moovpark.moovapp.content.internal.activity.ActivityCodec;
import com.moovpark.moovapp.content.internal.activity.ActivityContent;
import com.moovpark.moovapp.content.internal.activity.ActivityScorer;
import com.moovpark.moovapp.content.internal.activity.ActivityTokens;
import com.moovpark.moovapp.content.internal.activity.ActivityType;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Bản ĐÃ XUẤT BẢN của khoá, cho module phục vụ học sinh (plan mục 4.8). Học sinh chỉ đọc bản mới nhất của
 * {@code course_versions}, không bao giờ thấy bản nháp đang sửa dở. Module {@code learning} không đọc bảng của {@code content}.
 *
 * <p>Mọi dữ liệu trả ra ĐÃ BỎ ĐÁP ÁN ({@link #deliver}); đáp án chỉ ở trong {@link #score}, tức trong server. Snapshot
 * không đổi sau khi xuất bản nên cache trong RAM theo id bản (AGENTS.md, mục Hiệu năng): mỗi request chỉ tốn một câu SELECT
 * nhỏ để biết bản mới nhất là bản nào.</p>
 *
 * <p>Cố ý KHÔNG {@code @Transactional}: {@link ActivityDelivery} gọi {@code FileStorage.signedUrl}, mà ở bản GCS đó có thể là lời gọi
 * mạng, và không được giữ kết nối DB lúc đó (AGENTS.md, mục Transaction). Mỗi câu SELECT ở đây đứng độc lập.</p>
 */
@Service
public class PublishedCourses {

    public record ActivityOutline(UUID id, String type, String title, int points) {
    }

    /** @param timeLimitMinutes giờ làm bài của đề thi (kind EXAM); null với bài học thường */
    public record LessonOutline(UUID id, String title, String kind, Integer timeLimitMinutes, List<ActivityOutline> activities) {
    }

    public record ModuleOutline(UUID id, String title, List<LessonOutline> lessons) {
    }

    /** Sườn khoá: không có nội dung bài tập nên không có đáp án. */
    public record Outline(UUID courseId, int version, String title, String description, List<ModuleOutline> modules) {
    }

    /** @param content đã bỏ đáp án, đã xáo (ORDER, MATCH), ảnh và audio đã có URL ký */
    public record DeliveredActivity(UUID id, String type, String title, int points, JsonNode content) {
    }

    public record DeliveredLesson(UUID id, String title, String kind, List<DeliveredActivity> activities) {
    }

    /**
     * Kết quả chấm. {@code feedback} có đáp án đúng và lời giải: chỉ đưa cho học sinh SAU khi đã lưu lần nộp.
     *
     * @param fraction từ 0 đến 1
     */
    public record Scored(UUID lessonId, int version, String type, int pointsPossible, double fraction, JsonNode feedback) {
    }

    private record PublishedActivity(UUID id, UUID lessonId, String lessonKind, ActivityType type, String title, int points, ActivityContent content) {
    }

    /** @param ownerCenterId trung tâm soạn khoá (với khoá kho là trung tâm MOOV): media của bài thuộc trung tâm này */
    private record Snapshot(UUID versionId, UUID ownerCenterId, int version, Outline outline, Map<UUID, PublishedActivity> activities) {
    }

    // Mỗi snapshot parse xong có thể nặng vài MB (khoá lớn): giữ ít bản. Hầu hết request chỉ chạm vài khoá đang học.
    private static final int CACHE_SIZE = 32;

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final ActivityCodec codec;
    private final ActivityScorer scorer;
    private final ActivityDelivery delivery;
    private final ActivityTokens tokens;
    // LRU theo lần dùng. Snapshot bất biến nên không bao giờ cần xoá vì "cũ"; chỉ cần chặn kích thước.
    private final Map<UUID, Snapshot> cache = Collections.synchronizedMap(new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<UUID, Snapshot> eldest) {
            return size() > CACHE_SIZE;
        }
    });
    // Khoá theo id bản để nhiều request cùng trượt cache (ngay sau khi xuất bản) chỉ có MỘT request đi parse, các request
    // còn lại chờ rồi dùng kết quả. Không có thì mỗi request tự parse cả snapshot: đúng lúc cả lớp vừa mở bài mới.
    private final Map<UUID, Object> loading = new java.util.concurrent.ConcurrentHashMap<>();

    PublishedCourses(JdbcClient jdbc, ObjectMapper json, ActivityCodec codec, ActivityScorer scorer, ActivityDelivery delivery, ActivityTokens tokens) {
        this.jdbc = jdbc;
        this.json = json;
        this.codec = codec;
        this.scorer = scorer;
        this.delivery = delivery;
        this.tokens = tokens;
    }

    /**
     * Rỗng nếu khoá chưa xuất bản lần nào, hoặc trung tâm này không dạy khoá đó. Trung tâm dạy khoá của chính nó và khoá kho
     * Moov đã "Thêm vào app" (plan mục 4.8), kể cả khoá đã gỡ khỏi app: học sinh đã kích hoạt mã vẫn học tới hết hạn.
     */
    public Optional<Outline> outline(UUID centerId, UUID courseId) {
        return latest(centerId, courseId).map(Snapshot::outline);
    }

    /**
     * Như {@link #outline} cho nhiều khoá, cùng quy tắc quyền: MỘT câu SELECT lấy bản mới nhất của mọi khoá thay vì mỗi khoá
     * một câu (trang chủ học sinh có thể có hàng chục khoá). Khoá chưa xuất bản hoặc không thuộc trung tâm này vắng trong kết quả.
     */
    public Map<UUID, Outline> outlines(UUID centerId, Collection<UUID> courseIds) {
        Map<UUID, Outline> outlines = new HashMap<>();
        if (courseIds.isEmpty()) {
            return outlines;
        }
        jdbc.sql("""
                        SELECT DISTINCT ON (v.course_id) v.course_id, v.id FROM course_versions v
                         WHERE v.course_id IN (:courses)
                           AND (v.center_id = :center
                                OR EXISTS (SELECT 1 FROM center_courses cc WHERE cc.center_id = :center AND cc.course_id = v.course_id))
                         ORDER BY v.course_id, v.version DESC""")
                .param("courses", courseIds).param("center", centerId)
                .query((rs, i) -> outlines.put(rs.getObject("course_id", UUID.class), snapshot(rs.getObject("id", UUID.class), rs.getObject("course_id", UUID.class)).outline()))
                .list();
        return outlines;
    }

    /** @return rỗng nếu bài học không có trong bản xuất bản mới nhất */
    public Optional<DeliveredLesson> deliver(UUID centerId, UUID courseId, UUID lessonId) {
        Optional<Snapshot> snapshot = latest(centerId, courseId);
        if (snapshot.isEmpty()) {
            return Optional.empty();
        }
        for (ModuleOutline module : snapshot.get().outline().modules()) {
            for (LessonOutline lesson : module.lessons()) {
                if (lesson.id().equals(lessonId)) {
                    requireNotExam(lesson.kind());
                    List<ActivityDelivery.Source> sources = lesson.activities().stream().map(a -> snapshot.get().activities().get(a.id()))
                            .map(a -> new ActivityDelivery.Source(snapshot.get().versionId(), a.id(), a.type().name(), a.title(), a.points(), a.content())).toList();
                    List<DeliveredActivity> delivered = delivery.deliver(snapshot.get().ownerCenterId(), sources).stream()
                            .map(d -> new DeliveredActivity(d.id(), d.type(), d.title(), d.points(), d.content())).toList();
                    return Optional.of(new DeliveredLesson(lesson.id(), lesson.title(), lesson.kind(), delivered));
                }
            }
        }
        return Optional.empty();
    }

    /**
     * Chấm một câu trả lời với bản xuất bản mới nhất.
     *
     * @return rỗng nếu bài tập không có trong bản xuất bản mới nhất của khoá (giáo viên vừa xoá, hoặc id của khoá khác)
     * @throws com.moovpark.moovapp.shared.error.ApiException 400 {@code ANSWER_INVALID}
     */
    public Optional<Scored> score(UUID centerId, UUID courseId, UUID activityId, JsonNode answer) {
        Optional<Snapshot> snapshot = latest(centerId, courseId);
        PublishedActivity activity = snapshot.map(s -> s.activities().get(activityId)).orElse(null);
        if (activity == null) {
            return Optional.empty();
        }
        requireNotExam(activity.lessonKind());
        UUID versionId = snapshot.get().versionId();
        ActivityScorer.Result result = scorer.score(activity.content(), answer, (purpose, itemId) -> tokens.token(purpose, versionId, activityId, itemId));
        return Optional.of(new Scored(activity.lessonId(), snapshot.get().version(), activity.type().name(), activity.points(), result.fraction(), result.feedback()));
    }

    /**
     * Bài học của đề thi (EXAM) KHÔNG phát và không chấm từng bài ở đây: phát từng bài không có giờ đếm ngược, và chấm từng
     * bài trả đáp án ngay giữa lúc đang thi. Đề thi đi qua luồng thi riêng (một lần làm có giờ, nộp cả đề).
     */
    private static void requireNotExam(String lessonKind) {
        if ("EXAM".equals(lessonKind)) {
            throw new ApiException(HttpStatus.CONFLICT, "EXAM_ONLY", "Đây là đề thi: bắt đầu bài thi để làm, không mở từng bài.");
        }
    }

    // ── Đọc snapshot ──────────────────────────────────────────────────────────

    private Optional<Snapshot> latest(UUID centerId, UUID courseId) {
        Optional<UUID> versionId = jdbc.sql("""
                        SELECT v.id FROM course_versions v
                         WHERE v.course_id = :course
                           AND (v.center_id = :center
                                OR EXISTS (SELECT 1 FROM center_courses cc WHERE cc.center_id = :center AND cc.course_id = :course))
                         ORDER BY v.version DESC LIMIT 1""")
                .param("course", courseId).param("center", centerId).query(UUID.class).optional();
        return versionId.map(id -> snapshot(id, courseId));
    }

    /** Snapshot của một bản đã biết id: từ cache, hoặc parse một lần (khoá theo id bản, xem {@code loading}). */
    private Snapshot snapshot(UUID id, UUID courseId) {
        Snapshot cached = cache.get(id);
        if (cached != null) {
            return cached;
        }
        synchronized (loading.computeIfAbsent(id, key -> new Object())) {
            Snapshot again = cache.get(id);
            if (again != null) {
                return again;
            }
            Snapshot loaded = load(id, courseId);
            cache.put(id, loaded);
            return loaded;
        }
    }

    private Snapshot load(UUID versionId, UUID courseId) {
        record Row(UUID centerId, int version, String snapshot) {
        }
        Row row = jdbc.sql("SELECT center_id, version, snapshot::text AS snapshot FROM course_versions WHERE id = :id").param("id", versionId)
                .query((rs, i) -> new Row(rs.getObject("center_id", UUID.class), rs.getInt("version"), rs.getString("snapshot"))).single();
        JsonNode root;
        try {
            root = json.readTree(row.snapshot());
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Snapshot của bản " + versionId + " không phải JSON", e);
        }
        Map<UUID, PublishedActivity> activities = new HashMap<>();
        List<ModuleOutline> modules = new ArrayList<>();
        for (JsonNode module : root.path("modules")) {
            List<LessonOutline> lessons = new ArrayList<>();
            for (JsonNode lesson : module.path("lessons")) {
                UUID lessonId = UUID.fromString(lesson.path("id").asText());
                String lessonKind = lesson.path("kind").asText();
                List<ActivityOutline> outlines = new ArrayList<>();
                // Bản schema 1 (trước khi có bài tập) không có "activities": coi là rỗng.
                for (JsonNode node : lesson.path("activities")) {
                    ActivityType type = ActivityType.valueOf(node.path("type").asText());
                    UUID id = UUID.fromString(node.path("id").asText());
                    int points = node.path("points").asInt();
                    String title = node.path("title").asText();
                    // Nội dung đã qua ActivityCodec lúc lưu; đọc lỗi ở đây là dữ liệu hỏng, không phải lỗi người dùng.
                    activities.put(id, new PublishedActivity(id, lessonId, lessonKind, type, title, points, codec.read(type, node.path("content"))));
                    outlines.add(new ActivityOutline(id, type.name(), title, points));
                }
                lessons.add(new LessonOutline(lessonId, lesson.path("title").asText(), lessonKind,
                        lesson.path("timeLimitMinutes").isNumber() ? lesson.path("timeLimitMinutes").asInt() : null, List.copyOf(outlines)));
            }
            modules.add(new ModuleOutline(UUID.fromString(module.path("id").asText()), module.path("title").asText(), List.copyOf(lessons)));
        }
        Outline outline = new Outline(courseId, row.version(), root.path("title").asText(),
                root.path("description").isNull() ? null : root.path("description").asText(null), List.copyOf(modules));
        return new Snapshot(versionId, row.centerId(), row.version(), outline, Map.copyOf(activities));
    }
}
