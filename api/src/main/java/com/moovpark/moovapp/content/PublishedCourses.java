package com.moovpark.moovapp.content;

import java.util.Arrays;
import com.moovpark.moovapp.shared.text.UiLanguages;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.content.internal.ActivityDelivery;
import com.moovpark.moovapp.content.internal.activity.ActivityCodec;
import com.moovpark.moovapp.content.internal.activity.ActivityContent;
import com.moovpark.moovapp.content.internal.activity.Block;
import com.moovpark.moovapp.content.internal.activity.CodeLeaks;
import com.moovpark.moovapp.content.internal.activity.HintContexts;
import com.moovpark.moovapp.content.internal.activity.ActivityScorer;
import com.moovpark.moovapp.content.internal.activity.ActivityTokens;
import com.moovpark.moovapp.content.internal.activity.ActivityType;
import com.moovpark.moovapp.content.internal.activity.AppProjects;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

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

    public record ActivityOutline(UUID id, String type, String title, int points, String skill) {
        public ActivityOutline(UUID id, String type, String title, int points) {
            this(id, type, title, points, PracticeSkills.of(type, com.fasterxml.jackson.databind.node.MissingNode.getInstance()));
        }

    }

    /**
     * @param timeLimitMinutes giờ làm bài của đề thi (kind EXAM); null với bài học thường
     * @param practiceSet hệ thi của bài (snapshot schema 18); bài chưa đặt thì suy từ rubric của bài viết, không suy được thì null
     * @param sections số phần của đề; bài không chia phần là 1
     * @param writingTasks {@code taskType} của các bài viết có cài AI, theo thứ tự soạn. Chỉ tên dạng đề: phần còn lại của {@code aiGuide} không ra ngoài
     */
    public record LessonOutline(UUID id, String title, String kind, Integer timeLimitMinutes, List<ActivityOutline> activities, ExamConfig examConfig, boolean capstone,
                                PracticeSet practiceSet, int sections, List<String> writingTasks) {

        public LessonOutline(UUID id, String title, String kind, Integer timeLimitMinutes, List<ActivityOutline> activities, ExamConfig examConfig, boolean capstone) {
            this(id, title, kind, timeLimitMinutes, activities, examConfig, capstone, null, 1, List.of());
        }
    }

    public record ModuleOutline(UUID id, String title, List<LessonOutline> lessons) {
    }

    /**
     * Sườn khoá: không có nội dung bài tập nên không có đáp án.
     *
     * @param world thế giới hiển thị (snapshot schema 4); null với bản cũ hoặc khi trung tâm chưa chọn
     * @param customWorldId thế giới riêng của trung tâm (snapshot schema 12); null với bản cũ hoặc khi khoá dùng cảnh mẫu
     * @param languages ngôn ngữ của khoá, ngôn ngữ gốc trước (snapshot schema 11; bản cũ chỉ có một, rỗng nếu không rõ). Chữ trong sườn này đã theo ngôn ngữ yêu cầu (thiếu bản thì chữ gốc)
     * @param language ngôn ngữ của chữ trong sườn này (ngôn ngữ gốc nếu phát chữ gốc); null nếu bản cũ không ghi ngôn ngữ
     * @param ageMin độ tuổi, thời lượng và lời mở đầu của khoá (snapshot schema 17; Nhóm 13); null ({@code intro} rỗng) với bản cũ hay khoá không ghi. {@code ageMin} đi cùng {@code ageMax}
     */
    public record Outline(UUID courseId, int version, String title, String description, String world, UUID customWorldId, List<ModuleOutline> modules, List<String> languages, String language,
                          Integer ageMin, Integer ageMax, Integer durationWeeks, List<IntroFrame> intro) {
    }

    /**
     * Một khung lời mở đầu của khoá (snapshot schema 17); {@code say} đã theo ngôn ngữ của sườn khi có bản dịch cùng số khung.
     *
     * @param imageMediaId ảnh của thư viện media của trung tâm soạn khoá; null là không có ảnh. @param mood {@code Block.Mood} dạng chữ
     */
    public record IntroFrame(String say, UUID imageMediaId, String mood) {
    }

    /** @param content đã bỏ đáp án, đã xáo (ORDER, MATCH), ảnh và audio đã có URL ký */
    public record DeliveredActivity(UUID id, String type, String title, int points, JsonNode content, boolean hintAvailable) {
    }

    public record DeliveredLesson(UUID id, String title, String kind, List<DeliveredActivity> activities) {
    }

    /**
     * Kết quả chấm. {@code feedback} có đáp án đúng và lời giải: chỉ đưa cho học sinh SAU khi đã lưu lần nộp.
     *
     * @param fraction từ 0 đến 1
     */
    public record Scored(UUID lessonId, int version, String type, int pointsPossible, double fraction, JsonNode feedback, List<VocabTerm> vocab,
                         List<String> speakingItems) {

        public Scored(UUID lessonId, int version, String type, int pointsPossible, double fraction, JsonNode feedback) {
            this(lessonId, version, type, pointsPossible, fraction, feedback, List.of(), List.of());
        }

        public Scored(UUID lessonId, int version, String type, int pointsPossible, double fraction, JsonNode feedback, List<VocabTerm> vocab) {
            this(lessonId, version, type, pointsPossible, fraction, feedback, vocab, List.of());
        }

        /** Bản có điểm khác (luyện nói: điểm đọc từ {@code speaking_scores}, không phải từ bộ chấm). */
        public Scored withResult(double newFraction, JsonNode newFeedback) {
            return new Scored(lessonId, version, type, pointsPossible, newFraction, newFeedback, vocab, speakingItems);
        }
    }

    /**
     * Một từ của bài thẻ vừa nộp (B14), cho sổ tay từ vựng của học sinh. {@code key} là từ đã chuẩn hoá (cùng từ ở nhiều bài của một khoá
     * thì gộp một mục); {@code again}: em bấm "Ôn lại" thẻ này. Chỉ có ở {@link #score} (nộp từng bài), không có ở đề thi.
     */
    public record VocabTerm(String key, String term, String meaning, String phonetic, String example, UUID imageMediaId, UUID audioMediaId, boolean again) {
    }

    /** @param fallbackLanguage ngôn ngữ thật của chữ khi bài chưa có bản dịch sang tiếng em chọn (tiếng Anh, không có thì ngôn ngữ gốc); null là đúng tiếng đang phát */
    private record PublishedActivity(UUID id, UUID lessonId, String lessonKind, ActivityType type, String title, int points, String section, ActivityContent content,
                                     boolean hintEnabled, String fallbackLanguage) {
    }

    /** @param ownerCenterId trung tâm soạn khoá (với khoá kho là trung tâm MOOV): media của bài thuộc trung tâm này */
    /** @param readAloud khoá đọc to (snapshot schema 16 có {@code readAloud: true}; bản cũ là false: phát y như trước) */
    /** @param introLanguage ngôn ngữ của chữ trong {@code outline.intro()}: ngôn ngữ em chọn khi có bản dịch lời mở đầu, không thì ngôn ngữ gốc */
    private record Snapshot(UUID versionId, UUID ownerCenterId, int version, Outline outline, Map<UUID, PublishedActivity> activities, boolean readAloud, String introLanguage) {
    }

    /** Khoá cache: bản xuất bản và ngôn ngữ ({@code ""} là ngôn ngữ gốc; mỗi ngôn ngữ thêm là một bản parse riêng, chữ đã thay). */
    private record Key(UUID versionId, String lang) {
    }

    // Mỗi snapshot parse xong có thể nặng vài MB (khoá lớn): giữ ít bản. Hầu hết request chỉ chạm vài khoá đang học.
    private static final int CACHE_SIZE = 32;

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final ActivityCodec codec;
    private final ActivityScorer scorer;
    private final ActivityDelivery delivery;
    private final ActivityTokens tokens;
    private final PlatformSettings settings;
    private final com.moovpark.moovapp.content.internal.ReadAloudService readAloudCourses;
    // LRU theo lần dùng. Snapshot bất biến nên không bao giờ cần xoá vì "cũ"; chỉ cần chặn kích thước.
    private final Map<Key, Snapshot> cache = Collections.synchronizedMap(new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Key, Snapshot> eldest) {
            return size() > CACHE_SIZE;
        }
    });
    // Khoá theo id bản để nhiều request cùng trượt cache (ngay sau khi xuất bản) chỉ có MỘT request đi parse, các request
    // còn lại chờ rồi dùng kết quả. Không có thì mỗi request tự parse cả snapshot: đúng lúc cả lớp vừa mở bài mới.
    private final Map<Key, Object> loading = new java.util.concurrent.ConcurrentHashMap<>();

    PublishedCourses(JdbcClient jdbc, ObjectMapper json, ActivityCodec codec, ActivityScorer scorer, ActivityDelivery delivery, ActivityTokens tokens,
                     PlatformSettings settings, com.moovpark.moovapp.content.internal.ReadAloudService readAloudCourses) {
        this.settings = settings;
        this.readAloudCourses = readAloudCourses;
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
        return outline(centerId, courseId, null);
    }

    /** Các ngôn ngữ của khoá ở bản xuất bản mới nhất, ngôn ngữ gốc đầu tiên; rỗng nếu chưa xuất bản hay bản cũ (trước V83) chỉ có ngôn ngữ gốc. */
    public List<String> languagesOf(UUID centerId, UUID courseId) {
        return latest(centerId, courseId, null).map(s -> s.outline().languages()).orElse(List.of());
    }

    /**
     * Ngôn ngữ phát cho một người đọc: ngôn ngữ đầu tiên trong {@code preferred} mà khoá CÓ (bỏ qua null); ngôn ngữ gốc của khoá, hay không ngôn ngữ nào khớp, là null (chữ gốc).
     *
     * @param languages ngôn ngữ của khoá, ngôn ngữ gốc đầu tiên ({@link #languagesOf})
     */
    public static String choose(List<String> languages, List<String> preferred) {
        for (String candidate : preferred) {
            int at = candidate == null ? -1 : languages.indexOf(candidate);
            if (at >= 0) {
                return at == 0 ? null : candidate;
            }
        }
        return null;
    }

    /**
     * Thứ tự ngôn ngữ chữ khoá cho một ngôn ngữ giao diện. Người dùng tiếng ngoài vi, en đọc bản tiếng mình nếu khoá có, rồi tới bản en, không thì gốc.
     * Null hay mã lạ giữ nguyên, để không thành tiếng Việt ngoài ý muốn.
     */
    public static List<String> preferredFor(String uiLocale) {
        return UiLanguages.isSupported(uiLocale) && !UiLanguages.viOrEn(uiLocale).equals(uiLocale)
                ? List.of(uiLocale, UiLanguages.EN)
                : Arrays.asList(uiLocale);
    }

    /** Như {@link #outline} với chữ ở ngôn ngữ {@code lang} (null hay ngôn ngữ khoá chưa có thì chữ gốc). */
    public Optional<Outline> outline(UUID centerId, UUID courseId, String lang) {
        return latest(centerId, courseId, lang).map(Snapshot::outline);
    }

    /**
     * Như {@link #outline} cho nhiều khoá, cùng quy tắc quyền: MỘT câu SELECT lấy bản mới nhất của mọi khoá thay vì mỗi khoá
     * một câu (trang chủ học sinh có thể có hàng chục khoá). Khoá chưa xuất bản hoặc không thuộc trung tâm này vắng trong kết quả.
     */
    public Map<UUID, Outline> outlines(UUID centerId, Collection<UUID> courseIds) {
        return outlines(centerId, courseIds, course -> null);
    }

    /** Như {@link #outlines(UUID, Collection)}, mỗi khoá theo ngôn ngữ {@code langOf} trả (null là gốc): học sinh chọn ngôn ngữ riêng cho từng khoá. */
    public Map<UUID, Outline> outlines(UUID centerId, Collection<UUID> courseIds, java.util.function.Function<UUID, String> langOf) {
        Map<UUID, Outline> outlines = new HashMap<>();
        if (courseIds.isEmpty()) {
            return outlines;
        }
        jdbc.sql("""
                        SELECT DISTINCT ON (v.course_id) v.course_id, v.id
                          FROM course_versions v JOIN courses c ON c.id = v.course_id AND c.removed_at IS NULL
                         WHERE v.course_id IN (:courses)
                           AND (v.center_id = :center
                                OR EXISTS (SELECT 1 FROM center_courses cc WHERE cc.center_id = :center AND cc.course_id = v.course_id))
                         ORDER BY v.course_id, v.version DESC""")
                .param("courses", courseIds).param("center", centerId)
                .query((rs, i) -> outlines.put(rs.getObject("course_id", UUID.class), snapshot(rs.getObject("id", UUID.class), rs.getObject("course_id", UUID.class), langOf.apply(rs.getObject("course_id", UUID.class))).outline()))
                .list();
        return outlines;
    }

    /**
     * Đọc to của bản này: null nếu khoá không đọc to. Ngôn ngữ chữ đang phát là của {@code outline}.
     *
     * <p>Khoá có cờ trong snapshot (K8: Sân khấu Bé, có dẫn chuyện) đọc cả đề thi và tự đọc theo setting. Khoá khác chỉ đọc khi trung tâm bật Giọng đọc AI (V147, hỏi dòng khoá vì snapshot bất
     * biến; khoá kho Moov theo trung tâm soạn khoá), chỉ khi em bấm loa, và KHÔNG ở đề thi ({@code exam}): đọc to đề làm lộ phần cần đọc hiểu.</p>
     */
    private ActivityDelivery.ReadAloud readAloud(Snapshot snapshot, boolean exam) {
        if (!snapshot.readAloud() && (exam || !readAloudCourses.enabled(snapshot.outline().courseId()))) {
            return null;
        }
        // Bài chưa dịch sang ngôn ngữ em chọn phát bản tiếng Anh hay chữ gốc: khối của bài đó phải mang ngôn ngữ của chữ em thấy (giọng và audio đúng với chữ).
        Map<UUID, String> fallback = new HashMap<>();
        snapshot.activities().forEach((id, activity) -> {
            if (activity.fallbackLanguage() != null) {
                fallback.put(id, activity.fallbackLanguage());
            }
        });
        return new ActivityDelivery.ReadAloud(snapshot.outline().language(), snapshot.readAloud() && settings.getBoolean("read_aloud.autoplay_enabled"), Map.copyOf(fallback));
    }

    /** Chỉ phát bài thường thuộc đúng bản xuất bản và đúng bài học đang được phép học. */
    public Map<UUID, DeliveredActivity> deliverPractice(UUID centerId, Map<UUID, UUID> coursesByLesson,
                                                         Map<UUID, UUID> lessonsByActivity, Map<UUID, String> languages) {
        Map<UUID, DeliveredActivity> result = new HashMap<>();
        if (coursesByLesson.isEmpty()) return result;
        jdbc.sql("""
                SELECT DISTINCT ON (v.course_id) v.course_id, v.id
                  FROM course_versions v JOIN courses c ON c.id = v.course_id AND c.removed_at IS NULL
                 WHERE v.course_id IN (:courses) AND (v.center_id = :center OR EXISTS (
                    SELECT 1 FROM center_courses cc WHERE cc.center_id = :center AND cc.course_id = v.course_id))
                 ORDER BY v.course_id, v.version DESC
                """).param("center", centerId).param("courses", new HashSet<>(coursesByLesson.values()))
                .query((rs, i) -> {
                    UUID courseId = rs.getObject("course_id", UUID.class);
                    Snapshot current = snapshot(rs.getObject("id", UUID.class), courseId, languages.get(courseId));
                    List<ActivityDelivery.Source> sources = new ArrayList<>();
                    lessonsByActivity.forEach((id, lessonId) -> {
                        PublishedActivity a = current.activities().get(id);
                        if (courseId.equals(coursesByLesson.get(lessonId)) && a != null && lessonId.equals(a.lessonId()) && !"EXAM".equals(a.lessonKind())) {
                            sources.add(new ActivityDelivery.Source(current.versionId(), id, a.type().name(), a.title(), a.points(), a.content()));
                        }
                    });
                    if (!sources.isEmpty()) {
                        for (var d : delivery.deliver(current.ownerCenterId(), sources, readAloud(current, false))) {
                            result.put(d.id(), new DeliveredActivity(d.id(), d.type(), d.title(), d.points(), d.content(), hintAvailable(current.activities().get(d.id()))));
                        }
                    }
                    return null;
                }).list();
        return result;
    }

    /** @return rỗng nếu bài học không có trong bản xuất bản mới nhất */
    public Optional<DeliveredLesson> deliver(UUID centerId, UUID courseId, UUID lessonId) {
        return deliver(centerId, courseId, lessonId, null);
    }

    public Optional<DeliveredLesson> deliver(UUID centerId, UUID courseId, UUID lessonId, String lang) {
        Optional<Snapshot> snapshot = latest(centerId, courseId, lang);
        if (snapshot.isEmpty()) {
            return Optional.empty();
        }
        for (ModuleOutline module : snapshot.get().outline().modules()) {
            for (LessonOutline lesson : module.lessons()) {
                if (lesson.id().equals(lessonId)) {
                    requireNotExam(lesson.kind());
                    List<ActivityDelivery.Source> sources = lesson.activities().stream().map(a -> snapshot.get().activities().get(a.id()))
                            .map(a -> new ActivityDelivery.Source(snapshot.get().versionId(), a.id(), a.type().name(), a.title(), a.points(), a.content())).toList();
                    List<DeliveredActivity> delivered = delivery.deliver(snapshot.get().ownerCenterId(), sources, readAloud(snapshot.get(), false)).stream()
                            .map(d -> new DeliveredActivity(d.id(), d.type(), d.title(), d.points(), d.content(), hintAvailable(snapshot.get().activities().get(d.id())))).toList();
                    return Optional.of(new DeliveredLesson(lesson.id(), lesson.title(), lesson.kind(), delivered));
                }
            }
        }
        return Optional.empty();
    }

    /**
     * Lời mở đầu của khoá cho học sinh (Nhóm 13): mảng khung {@code {say, mood, imageUrl?, speak?, lang?, audioUrl?, autoplay?}} theo ngôn ngữ {@code lang} (chữ gốc nếu chưa dịch), ảnh là URL ký, cờ đọc to
     * như khối chữ của bài (khoá có bật đọc to). Rỗng nếu khoá không có lời mở đầu: app dùng lời mở đầu chung của thế giới.
     */
    public Optional<JsonNode> intro(UUID centerId, UUID courseId, String lang) {
        Snapshot snapshot = latest(centerId, courseId, lang).orElse(null);
        if (snapshot == null || snapshot.outline().intro().isEmpty()) {
            return Optional.empty();
        }
        Set<UUID> imageIds = snapshot.outline().intro().stream().map(IntroFrame::imageMediaId).filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        Map<UUID, String> urls = imageIds.isEmpty() ? Map.of() : delivery.signedUrls(snapshot.ownerCenterId(), imageIds);
        com.fasterxml.jackson.databind.node.ArrayNode frames = json.createArrayNode();
        List<com.fasterxml.jackson.databind.node.ObjectNode> nodes = new ArrayList<>();
        for (IntroFrame frame : snapshot.outline().intro()) {
            com.fasterxml.jackson.databind.node.ObjectNode node = frames.addObject();
            node.put("say", frame.say());
            node.put("mood", frame.mood());
            if (frame.imageMediaId() != null && urls.get(frame.imageMediaId()) != null) {
                node.put("imageUrl", urls.get(frame.imageMediaId()));
            }
            nodes.add(node);
        }
        if (snapshot.readAloud()) {
            delivery.attachIntroReadAloud(snapshot.ownerCenterId(), nodes, new ActivityDelivery.ReadAloud(snapshot.introLanguage(), settings.getBoolean("read_aloud.autoplay_enabled")));
        }
        return Optional.of(frames);
    }

    /**
     * Chấm một câu trả lời với bản xuất bản mới nhất.
     *
     * @return rỗng nếu bài tập không có trong bản xuất bản mới nhất của khoá (giáo viên vừa xoá, hoặc id của khoá khác)
     * @throws com.moovpark.moovapp.shared.error.ApiException 400 {@code ANSWER_INVALID}
     */
    public Optional<Scored> score(UUID centerId, UUID courseId, UUID activityId, JsonNode answer) {
        return score(centerId, courseId, activityId, answer, null);
    }

    /** Như {@link #score}, theo bản ngôn ngữ {@code lang} em đang học: đáp án điền từ đổi theo ngôn ngữ, nên chấm đúng bản đã phát. */
    public Optional<Scored> score(UUID centerId, UUID courseId, UUID activityId, JsonNode answer, String lang) {
        Optional<Snapshot> snapshot = latest(centerId, courseId, lang);
        PublishedActivity activity = snapshot.map(s -> s.activities().get(activityId)).orElse(null);
        if (activity == null) {
            return Optional.empty();
        }
        requireNotExam(activity.lessonKind());
        UUID versionId = snapshot.get().versionId();
        ActivityScorer.Result result = scorer.score(activity.content(), answer, (purpose, itemId) -> tokens.token(purpose, versionId, activityId, itemId));
        List<VocabTerm> vocab = activity.content() instanceof ActivityContent.Flashcards cards ? vocab(cards, scorer.flashcardAgain(cards, answer)) : List.of();
        return Optional.of(new Scored(activity.lessonId(), snapshot.get().version(), activity.type().name(), activity.points(), result.fraction(), result.feedback(), vocab,
                speakingIds(activity.content())));
    }

    /**
     * URL ký (sống {@code MediaService.URL_TTL}) của media trong sổ tay từ vựng (B14). Media của khoá kho thuộc trung tâm MOOV, không phải
     * trung tâm của host, nên ký theo trung tâm soạn của từng khoá (tối đa vài trung tâm, không theo số mục). Id không có hay đã bị gỡ vắng
     * trong kết quả.
     */
    public Map<UUID, String> mediaUrls(Collection<UUID> courseIds, Collection<UUID> mediaIds) {
        if (courseIds.isEmpty() || mediaIds.isEmpty()) {
            return Map.of();
        }
        List<UUID> owners = jdbc.sql("SELECT DISTINCT center_id FROM courses WHERE id IN (:ids)").param("ids", courseIds).query(UUID.class).list();
        Map<UUID, String> urls = new HashMap<>();
        for (UUID owner : owners) {
            urls.putAll(delivery.signedUrls(owner, mediaIds));
        }
        return urls;
    }

    /**
     * Phản hồi bài nghe được LƯU với id file ({@code audioMediaId}); gọi trước mỗi lần trả cho học sinh để đổi thành {@code audioUrl} ký mới. Sửa thẳng trên các node; phần tử null hay phản hồi loại
     * khác giữ nguyên. Một câu SELECT cho cả danh sách.
     */
    public void signListeningAudio(UUID courseId, List<JsonNode> feedbacks) {
        List<com.fasterxml.jackson.databind.node.ObjectNode> listening = feedbacks.stream()
                .filter(f -> f instanceof com.fasterxml.jackson.databind.node.ObjectNode && f.path("audioMediaId").isTextual())
                .map(f -> (com.fasterxml.jackson.databind.node.ObjectNode) f).toList();
        if (listening.isEmpty()) {
            return;
        }
        Map<UUID, String> urls = mediaUrls(List.of(courseId), listening.stream().map(f -> UUID.fromString(f.path("audioMediaId").asText())).collect(java.util.stream.Collectors.toSet()));
        listening.forEach(feedback -> {
            String url = urls.get(UUID.fromString(feedback.remove("audioMediaId").asText()));
            if (url != null) {
                feedback.put("audioUrl", url);
            }
        });
    }

    /** Chỗ lưu của một media (key ở bucket riêng tư), cho module muốn tự phát lại file thay vì URL ký. */
    public record MediaRef(String storageKey, String contentType, long sizeBytes) {
    }

    /**
     * Chỗ lưu của các media {@code mediaIds} thuộc trung tâm CHỦ khoá {@code courseId} (media của khoá kho thuộc trung tâm MOOV, như {@link #mediaUrls}), một câu SELECT. Id không có hay không thuộc
     * trung tâm đó vắng trong kết quả: người gọi không bao giờ tự đưa key. Người gọi tự kiểm id có nằm trong danh sách media của bài.
     */
    public Map<UUID, MediaRef> mediaRefs(UUID courseId, Collection<UUID> mediaIds) {
        if (mediaIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, MediaRef> refs = new HashMap<>();
        jdbc.sql("""
                        SELECT m.id, m.storage_key, m.content_type, m.size_bytes FROM media_assets m JOIN courses c ON c.center_id = m.center_id
                         WHERE c.id = :course AND m.id IN (:ids)""")
                .param("course", courseId).param("ids", mediaIds)
                .query((rs, i) -> refs.put(rs.getObject("id", UUID.class), new MediaRef(rs.getString("storage_key"), rs.getString("content_type"), rs.getLong("size_bytes")))).list();
        return refs;
    }

    /**
     * Các câu tính vào điểm bài luyện nói. Câu có chữ số thì máy chấm luôn từ chối (API 12), em đọc đúng cũng không bao giờ có điểm: bỏ khỏi mẫu số, đừng tính 0.
     * Cả bài đều là câu như vậy thì giữ nguyên: {@code ActivityCodec} đã chặn lúc lưu, nên chỉ còn ở bài lưu trước khi có luật đó.
     */
    private static List<String> speakingIds(ActivityContent content) {
        if (!(content instanceof ActivityContent.Speaking speaking)) {
            return List.of();
        }
        List<String> scorable = speaking.sentences().stream().filter(s -> s.text().chars().noneMatch(Character::isDigit)).map(ActivityContent.Speaking.Sentence::id).toList();
        return scorable.isEmpty() ? speaking.sentences().stream().map(ActivityContent.Speaking.Sentence::id).toList() : scorable;
    }

    // ── Ngữ cảnh cho module ai (B18) ──────────────────────────────────────────

    /**
     * Ngữ cảnh gợi ý AI của một bài tập (bản xuất bản mới nhất): đề bài chữ thuần, đáp án đúng, các chuỗi gợi ý không được chứa và câu trả lời sai của em dạng
     * chữ. CHỈ cho server gửi tới dịch vụ AI: học sinh không bao giờ nhận đáp án từ đây (quy tắc 6).
     *
     * @param hintAvailable giáo viên đã bật Auto-Hint, loại bài có gợi ý và không phải bài học thi
     * @param leakTerms chuỗi mà gợi ý không được chứa; {@code numeric}: so như đáp số; {@code exactTerms}: so cả chữ hoa (có lựa chọn sai đọc gần như đáp án)
     * @param content nội dung đầy đủ của bài (có đáp án) dạng JSON {@code ActivityContent}: ai-service tự chấm câu trả lời của em từ đây. Bài dự án (H1) chỉ có đề và rubric
     * @param project bài dự án (H1): {@code content} chỉ có đề và rubric; tóm tắt khối gửi AI thay câu trả lời lấy bằng {@link #projectHintSummary}
     */
    public record HintContext(UUID lessonId, String lessonKind, String type, String title, boolean hintAvailable, String question, String correctAnswer,
                              List<String> leakTerms, boolean numeric, String studentAnswer, JsonNode content, boolean project, JsonNode answer, List<String> exactTerms) {

        /** Gợi ý có chứa đáp án không (quy tắc 6: không lộ đáp án, kể cả qua AI). So theo từ nguyên vẹn; đáp án dưới 3 ký tự không so được. */
        public boolean leaks(String hint) {
            return HintContexts.leaks(numeric, hint, leakTerms) || HintContexts.leaksExactly(hint, exactTerms);
        }
    }

    /** @return rỗng nếu bài tập không có trong bản xuất bản mới nhất của khoá */
    public Optional<HintContext> hintContext(UUID centerId, UUID courseId, UUID activityId, JsonNode studentAnswer) {
        return hintContext(centerId, courseId, activityId, studentAnswer, null);
    }

    public Optional<HintContext> hintContext(UUID centerId, UUID courseId, UUID activityId, JsonNode studentAnswer, String lang) {
        Optional<Snapshot> snapshot = latest(centerId, courseId, lang);
        PublishedActivity activity = snapshot.map(s -> s.activities().get(activityId)).orElse(null);
        if (activity == null) {
            return Optional.empty();
        }
        JsonNode answer = hintAnswer(activity.content(), snapshot.get().versionId(), activityId, studentAnswer);
        HintContexts.Built built = HintContexts.build(activity.content(), answer);
        boolean available = hintAvailable(activity) && !"EXAM".equals(activity.lessonKind());
        JsonNode project = HintContexts.projectContent(activity.content());
        String question = project == null ? built.question() : project.path("prompt").asText();
        return Optional.of(new HintContext(activity.lessonId(), activity.lessonKind(), activity.type().name(), activity.title(), available, question, built.correctAnswer(),
                built.leakTerms(), activity.type() == ActivityType.NUMERIC, built.studentAnswer(), project == null ? json.valueToTree(activity.content()) : project, project != null, answer, built.exactTerms()));
    }

    /**
     * Câu trả lời của em ở dạng id gốc của bài để AI chấm lại: MATCH và ORDER phát cho em token mờ (đổi theo bản xuất bản + bài + id), nên đổi ngược token
     * về id gốc trước khi gửi. Các loại khác dùng nguyên câu trả lời đã nộp.
     */
    private JsonNode hintAnswer(ActivityContent content, UUID versionId, UUID activityId, JsonNode answer) {
        if (answer == null || answer.isNull()) {
            return answer;
        }
        if (content instanceof ActivityContent.Match match) {
            Map<String, String> lefts = new HashMap<>();
            Map<String, String> rights = new HashMap<>();
            for (ActivityContent.Match.Pair pair : match.pairs()) {
                lefts.put(tokens.token(ActivityTokens.MATCH_LEFT, versionId, activityId, pair.id()), pair.id());
                rights.put(tokens.token(ActivityTokens.MATCH_RIGHT, versionId, activityId, pair.id()), pair.id());
            }
            ObjectNode out = json.createObjectNode();
            ObjectNode pairs = out.putObject("pairs");
            answer.path("pairs").fields().forEachRemaining(entry -> {
                String left = lefts.get(entry.getKey());
                String right = entry.getValue().isTextual() ? rights.get(entry.getValue().asText()) : null;
                if (left != null && right != null) {
                    pairs.put(left, right);
                }
            });
            return out;
        }
        if (content instanceof ActivityContent.Order order) {
            Map<String, String> items = new HashMap<>();
            for (ActivityContent.Order.Item item : order.items()) {
                items.put(tokens.token(ActivityTokens.ORDER_ITEM, versionId, activityId, item.id()), item.id());
            }
            ObjectNode out = json.createObjectNode();
            ArrayNode ids = out.putArray("itemIds");
            for (JsonNode token : answer.path("itemIds")) {
                String id = token.isTextual() ? items.get(token.asText()) : null;
                if (id == null) {
                    return answer;
                }
                ids.add(id);
            }
            return out;
        }
        return answer;
    }

    /**
     * Tóm tắt khối của một lần nộp bài dự án và từng tiêu chí đạt hay chưa (H1, {@code HintContexts.Project.summary}): gửi AI THAY cho câu trả lời (file dự án, tên nhân vật, chữ em gõ
     * không đi). Đọc và kiểm câu trả lời nên chỉ gọi ngay trước khi gửi AI (một lần mỗi lượt).
     *
     * @return rỗng nếu bài không có trong bản mới nhất hay không phải bài dự án
     */
    public Optional<JsonNode> projectHintSummary(UUID centerId, UUID courseId, UUID activityId, JsonNode answer, String lang) {
        PublishedActivity activity = latest(centerId, courseId, lang).map(s -> s.activities().get(activityId)).orElse(null);
        if (activity == null || !activity.type().project()) {
            return Optional.empty();
        }
        // Xưởng App tự chấm tiêu chí từ lần kiểm dự án của chính nó (không chấm hai lần); hai loại sân khấu chấm facts (rẻ).
        com.fasterxml.jackson.databind.node.ArrayNode checks = activity.type() == ActivityType.APP_BUILDER ? null : checks(activity, answer);
        return Optional.ofNullable(HintContexts.project(activity.content(), answer, checks)).map(HintContexts.Project::summary);
    }

    /**
     * Ngữ cảnh "Hỏi Buddy" (Nhóm 11, K12) của một bài dự án: {@code content} chỉ có đề và rubric (công khai với em), {@code explanation} là lời giải thích của giáo viên: KHÔNG gửi AI, chỉ để
     * chặn câu trả lời của Buddy lặp lại nó (quy tắc 6 của AGENTS.md).
     */
    public record BuddyContext(UUID lessonId, String lessonKind, String type, String title, JsonNode content, String explanation) {

        /** Câu trả lời của Buddy có lặp lại lời giải thích của giáo viên không ({@link CodeLeaks}: nguyên văn hay phần lớn các dòng đáng kể). */
        public boolean leaks(String answer) {
            return CodeLeaks.leaks(answer, explanation, "", "");
        }
    }

    /** @return rỗng nếu bài không có trong bản xuất bản mới nhất hay không phải bài dự án (Xưởng App, Sân khấu Khối, Sân khấu Bé) */
    public Optional<BuddyContext> buddyContext(UUID centerId, UUID courseId, UUID activityId, String lang) {
        PublishedActivity activity = latest(centerId, courseId, lang).map(s -> s.activities().get(activityId)).orElse(null);
        if (activity == null || !activity.type().project()) {
            return Optional.empty();
        }
        String explanation = switch (activity.content()) {
            case ActivityContent.Stage stage -> stage.explanation();
            case ActivityContent.Jr jr -> jr.explanation();
            case ActivityContent.AppBuilder app -> app.explanation();
            default -> null;
        };
        return Optional.of(new BuddyContext(activity.lessonId(), activity.lessonKind(), activity.type().name(), activity.title(), HintContexts.projectContent(activity.content()),
                explanation == null ? "" : explanation));
    }

    /**
     * Giáo viên bật Auto-Hint và loại bài có gợi ý. Bài dự án (H1) còn cần công tắc {@code ai.project_hint_enabled} (mặc định tắt: ai-service chưa có loại prompt cho dự án;
     * tắt thì app ẩn khung gợi ý như khi giáo viên chưa bật).
     */
    private boolean hintAvailable(PublishedActivity activity) {
        return activity.hintEnabled() && activity.type().hintable() && (!activity.type().project() || settings.getBoolean("ai.project_hint_enabled"));
    }

    /** Một tiêu chí của bài dự án (H1, gợi ý tất định): {@code kind} như {@code feedback.checks} lúc chấm ({@code SPRITE}, {@code BLOCK}, {@code EVENT}, {@code MIN_BLOCKS}...). */
    public record ProjectCheck(String kind, String name, boolean ok) {
    }

    /**
     * Gợi ý tất định, miễn phí, không cần AI (Nhóm 10, H1): chấm dự án ĐÃ LƯU theo rubric của bản xuất bản mới nhất mà KHÔNG ghi lần nộp, chỉ trả từng tiêu chí (không có lời
     * giải thích của giáo viên: em chỉ thấy nó sau khi nộp). {@code answer} là {@code facts} server đọc từ file (Sân khấu Khối, Sân khấu Bé) hay {@code {design, blocks}} (Xưởng App).
     *
     * @return rỗng nếu bài không có trong bản mới nhất, không phải bài dự án, hay dự án không chấm được
     */
    public List<ProjectCheck> projectChecks(UUID centerId, UUID courseId, UUID activityId, JsonNode answer) {
        PublishedActivity activity = latest(centerId, courseId, null).map(s -> s.activities().get(activityId)).orElse(null);
        if (activity == null || !activity.type().project()) {
            return List.of();
        }
        List<ProjectCheck> out = new ArrayList<>();
        checks(activity, answer).forEach(c -> out.add(new ProjectCheck(c.path("kind").asText(), c.path("name").asText(), c.path("ok").asBoolean())));
        return out;
    }

    /** {@code feedback.checks} của lần chấm thử (hàm thuần); câu trả lời không chấm được (null, sai luật) là mảng rỗng. */
    private com.fasterxml.jackson.databind.node.ArrayNode checks(PublishedActivity activity, JsonNode answer) {
        if (answer == null || !activity.type().project()) {
            return json.createArrayNode();
        }
        try {
            JsonNode checks = scorer.score(activity.content(), answer, (purpose, itemId) -> "").feedback().path("checks");
            return checks.isArray() ? (com.fasterxml.jackson.databind.node.ArrayNode) checks : json.createArrayNode();
        } catch (ApiException e) {
            return json.createArrayNode();
        }
    }

    /**
     * Ngữ cảnh cho AI Code Debugger (B27) của một bài CODE_TEXT: {@code task} là đề bài (chữ của các khối TEXT), {@code sampleSolution} là ĐÁP ÁN chỉ đi tới AI ở server và
     * dùng để chặn câu trả lời lộ lời giải ({@link #leaks}). Học sinh không bao giờ nhận lời giải mẫu.
     */
    public record CodeDebugContext(UUID lessonId, String lessonKind, String title, String language, String task, String starterCode, String sampleSolution, List<VisibleTest> tests) {

        public boolean leaks(String answer, String studentCode) {
            return CodeLeaks.leaks(answer, sampleSolution, studentCode, starterCode);
        }
    }

    /** Test KHÔNG ẨN của bài lập trình bằng chữ: đầu vào và đầu ra mong đợi mà học sinh vốn đã thấy. Test ẩn không bao giờ nằm trong {@link CodeDebugContext#tests}. */
    public record VisibleTest(String id, String input, String expected) {
    }

    /** @return rỗng nếu bài tập không có trong bản xuất bản mới nhất, hoặc không phải bài CODE_TEXT */
    public Optional<CodeDebugContext> codeDebugContext(UUID centerId, UUID courseId, UUID activityId) {
        return codeDebugContext(centerId, courseId, activityId, null);
    }

    public Optional<CodeDebugContext> codeDebugContext(UUID centerId, UUID courseId, UUID activityId, String lang) {
        PublishedActivity activity = latest(centerId, courseId, lang).map(s -> s.activities().get(activityId)).orElse(null);
        if (activity == null || !(activity.content() instanceof ActivityContent.CodeText code)) {
            return Optional.empty();
        }
        String task = code.prompt().stream().filter(b -> b instanceof Block.Text).map(b -> ((Block.Text) b).markdown()).collect(Collectors.joining("\n\n"));
        return Optional.of(new CodeDebugContext(activity.lessonId(), activity.lessonKind(), activity.title(), code.language().name(), task, code.starterCode(), code.sampleSolution(),
                code.tests().stream().filter(test -> !test.hidden()).map(test -> new VisibleTest(test.id(), test.input() == null ? "" : test.input(), test.expected())).toList()));
    }

    /** @param prompt chữ của đề (bỏ ảnh và audio); @param guide cài đặt AI chấm của giáo viên, null nếu chưa cài. Chỉ server dùng: {@code guide} là gợi ý đáp án. */
    public record WritingPracticeContext(String lessonKind, String title, String prompt, WritingGuide guide) {
    }

    /** Bài viết ({@code WRITING}) của bản đang xuất bản, ngôn ngữ gốc: đề tiếng Anh giáo viên soạn là thứ AI chấm theo. */
    public Optional<WritingPracticeContext> writingPracticeContext(UUID centerId, UUID courseId, UUID activityId) {
        PublishedActivity activity = latest(centerId, courseId, null).map(s -> s.activities().get(activityId)).orElse(null);
        if (activity == null || !(activity.content() instanceof ActivityContent.Writing writing)) {
            return Optional.empty();
        }
        String prompt = writing.prompt().stream().filter(b -> b instanceof Block.Text).map(b -> ((Block.Text) b).markdown()).collect(Collectors.joining("\n\n")).strip();
        return Optional.of(new WritingPracticeContext(activity.lessonKind(), activity.title(), prompt, writing.aiGuide()));
    }

    /**
     * @param prompt chữ của đề kèm ý gợi, @param info chữ của thông tin cho sẵn (cả hai bỏ ảnh và audio, rỗng nếu không có chữ); @param visualFacts mô tả tranh của giáo viên, null nếu chưa ghi. Chỉ server dùng: {@code visualFacts}
     *               không bao giờ phát cho học sinh.
     */
    public record SpeakingPracticeContext(String lessonKind, String title, String prompt, String info, String rubric, String taskType, int talkSeconds, String visualFacts) {
    }

    /** Câu nói tự do ({@code TALK}) của bản đang xuất bản, ngôn ngữ gốc như {@link #writingPracticeContext}. */
    public Optional<SpeakingPracticeContext> speakingPracticeContext(UUID centerId, UUID courseId, UUID activityId) {
        PublishedActivity activity = latest(centerId, courseId, null).map(s -> s.activities().get(activityId)).orElse(null);
        if (activity == null || !(activity.content() instanceof ActivityContent.Talk talk)) {
            return Optional.empty();
        }
        List<String> parts = new ArrayList<>();
        talk.prompt().stream().filter(b -> b instanceof Block.Text).forEach(b -> parts.add(((Block.Text) b).markdown()));
        if (talk.cues() != null) {
            talk.cues().forEach(cue -> parts.add("- " + cue));
        }
        String info = talk.info() == null ? "" : talk.info().stream().filter(b -> b instanceof Block.Text).map(b -> ((Block.Text) b).markdown()).collect(Collectors.joining("\n\n")).strip();
        return Optional.of(new SpeakingPracticeContext(activity.lessonKind(), activity.title(), String.join("\n\n", parts).strip(), info, talk.rubric(), talk.taskType(), talk.talkSeconds(),
                talk.visualFacts()));
    }

    /** Dự án đã kiểm và chuẩn hoá của Xưởng App (B28). */
    public record AppProject(JsonNode design, JsonNode blocks, int blockCount) {
    }

    /**
     * Ngữ cảnh Xưởng App (B28) của một bài APP_BUILDER: {@code design} và {@code blocks} là dự án mẫu (điểm xuất phát của em); {@code imageIds} và {@code audioIds} là media của bài, thứ
     * duy nhất dự án của em được tham chiếu.
     */
    public record AppBuilderContext(UUID lessonId, String lessonKind, String title, Set<String> imageIds, Set<String> audioIds, JsonNode design, JsonNode blocks) {

        /** @throws ApiException 400 {@code PROJECT_INVALID} dự án sai luật (câu tiếng Việt chỉ đúng chỗ sai) */
        public AppProject check(JsonNode design, JsonNode blocks) {
            try {
                AppProjects.Checked checked = AppProjects.check(design, blocks, imageIds, audioIds);
                return new AppProject(checked.design(), checked.blocks(), checked.blockCount());
            } catch (AppProjects.Invalid e) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "PROJECT_INVALID", "Dự án không hợp lệ: " + e.getMessage());
            }
        }
    }

    /** @return rỗng nếu bài tập không có trong bản xuất bản mới nhất, hoặc không phải bài APP_BUILDER */
    public Optional<AppBuilderContext> appBuilderContext(UUID centerId, UUID courseId, UUID activityId) {
        return appBuilderContext(centerId, courseId, activityId, null);
    }

    public Optional<AppBuilderContext> appBuilderContext(UUID centerId, UUID courseId, UUID activityId, String lang) {
        PublishedActivity activity = latest(centerId, courseId, lang).map(s -> s.activities().get(activityId)).orElse(null);
        if (activity == null || !(activity.content() instanceof ActivityContent.AppBuilder app)) {
            return Optional.empty();
        }
        return Optional.of(new AppBuilderContext(activity.lessonId(), activity.lessonKind(), activity.title(),
                app.imageMediaIds().stream().map(UUID::toString).collect(Collectors.toSet()), app.audioMediaIds().stream().map(UUID::toString).collect(Collectors.toSet()),
                app.design(), app.blocks()));
    }

    /** Ngữ cảnh Sân khấu Khối (S1) của một bài BLOCK_STAGE: {@code starterMediaId} là dự án mẫu (media PROJECT của trung tâm chủ khoá), null nếu em bắt đầu từ dự án trống. */
    public record StageContext(UUID lessonId, String lessonKind, String title, UUID starterMediaId) {
    }

    /** @return rỗng nếu bài tập không có trong bản xuất bản mới nhất, hoặc không phải bài BLOCK_STAGE */
    public Optional<StageContext> stageContext(UUID centerId, UUID courseId, UUID activityId) {
        PublishedActivity activity = latest(centerId, courseId, null).map(s -> s.activities().get(activityId)).orElse(null);
        if (activity == null || !(activity.content() instanceof ActivityContent.Stage stage)) {
            return Optional.empty();
        }
        return Optional.of(new StageContext(activity.lessonId(), activity.lessonKind(), activity.title(), stage.starterMediaId()));
    }

    /** Ngữ cảnh Sân khấu Bé (J1) của một bài BLOCK_JR: {@code starterMediaId} là dự án mẫu (media JR_PROJECT của trung tâm chủ khoá), null nếu em bắt đầu từ dự án trống. */
    public record JrContext(UUID lessonId, String lessonKind, String title, UUID starterMediaId) {
    }

    /** @return rỗng nếu bài tập không có trong bản xuất bản mới nhất, hoặc không phải bài BLOCK_JR */
    public Optional<JrContext> jrContext(UUID centerId, UUID courseId, UUID activityId) {
        PublishedActivity activity = latest(centerId, courseId, null).map(s -> s.activities().get(activityId)).orElse(null);
        if (activity == null || !(activity.content() instanceof ActivityContent.Jr jr)) {
            return Optional.empty();
        }
        return Optional.of(new JrContext(activity.lessonId(), activity.lessonKind(), activity.title(), jr.starterMediaId()));
    }

    /** Một câu luyện nói: {@code text} là câu em phải đọc (công khai với em, không phải đáp án). */
    public record SpeakingItem(String id, String text) {
    }

    public record SpeakingContext(UUID lessonId, String lessonKind, String title, List<SpeakingItem> items) {
    }

    /** Các câu của bài luyện nói theo bản xuất bản MỚI NHẤT (bài học thường). Rỗng nếu không có bài, hoặc không phải bài SPEAKING. */
    public Optional<SpeakingContext> speakingContext(UUID centerId, UUID courseId, UUID activityId) {
        return speakingContext(centerId, courseId, activityId, null);
    }

    public Optional<SpeakingContext> speakingContext(UUID centerId, UUID courseId, UUID activityId, String lang) {
        return latest(centerId, courseId, lang).flatMap(s -> speaking(s, activityId));
    }

    /** Như {@link #speakingContext} theo một bản đã biết (lần thi giữ {@code version_id}: câu hỏi của đề không đổi giữa lúc thi). */
    public Optional<SpeakingContext> speakingContextAt(UUID versionId, UUID courseId, UUID activityId) {
        return speakingContextAt(versionId, courseId, activityId, null);
    }

    public Optional<SpeakingContext> speakingContextAt(UUID versionId, UUID courseId, UUID activityId, String lang) {
        return speaking(snapshot(versionId, courseId, lang), activityId);
    }

    private static Optional<SpeakingContext> speaking(Snapshot snapshot, UUID activityId) {
        PublishedActivity activity = snapshot.activities().get(activityId);
        if (activity == null || !(activity.content() instanceof ActivityContent.Speaking speaking)) {
            return Optional.empty();
        }
        return Optional.of(new SpeakingContext(activity.lessonId(), activity.lessonKind(), activity.title(),
                speaking.sentences().stream().map(s -> new SpeakingItem(s.id(), s.text())).toList()));
    }

    /** Mỗi từ một mục: hai thẻ cùng từ (bài cũ trước B14 chưa bị chặn trùng) gộp lại, "Ôn lại" nếu thẻ nào cũng vậy. */
    private static List<VocabTerm> vocab(ActivityContent.Flashcards cards, Set<String> again) {
        Map<String, VocabTerm> byKey = new LinkedHashMap<>();
        for (ActivityContent.Flashcards.Card card : cards.cards()) {
            String key = ActivityCodec.termKey(card.front());
            if (key.isEmpty() || key.length() > ActivityCodec.MAX_TERM_KEY) {
                continue; // bài lưu trước B14 có thể có từ rỗng hay dài bất thường: không ghi vào sổ thay vì làm hỏng lần nộp
            }
            boolean wrong = again.contains(card.id()) || byKey.containsKey(key) && byKey.get(key).again();
            byKey.put(key, new VocabTerm(key, card.front(), card.back(), card.phonetic(), card.example(), card.imageMediaId(), card.audioMediaId(), wrong));
        }
        return List.copyOf(byKey.values());
    }

    // ── Đề thi (plan mục 4.9, B4b) ────────────────────────────────────────────

    /** Giờ làm của một phần (theo thứ tự làm bài). */
    public record SectionTime(String name, int minutes) {
    }

    /** Một dòng của bảng quy đổi: điểm thô từ {@code min} trở lên (tới dòng kế tiếp) nhận {@code score}. */
    public record ScoreRow(int min, double score) {
    }

    /**
     * Cấu hình đề thi (B25), chụp trong bản xuất bản. {@code sections} là các phần theo thứ tự làm bài kèm giờ (rỗng: đề một đồng hồ chung); {@code scoreScale} là
     * {@code IELTS_BAND}, {@code TOEIC_SCALED}, {@code TOEIC_RAW} hoặc {@code NONE}; {@code scoreTable} theo tên phần (tăng dần theo {@code min}, dòng đầu {@code min = 0}).
     */
    public record ExamConfig(List<SectionTime> sections, String scoreScale, Map<String, List<ScoreRow>> scoreTable, String role, ExamRules rules, ExamDraw draw) {

        public static final ExamConfig NONE = new ExamConfig(List.of(), "NONE", Map.of());

        public ExamConfig(List<SectionTime> sections, String scoreScale, Map<String, List<ScoreRow>> scoreTable) {
            this(sections, scoreScale, scoreTable, null, null, null);
        }

        public ExamConfig(List<SectionTime> sections, String scoreScale, Map<String, List<ScoreRow>> scoreTable, String role, ExamRules rules) {
            this(sections, scoreScale, scoreTable, role, rules, null);
        }

        public boolean sectioned() {
            return !sections.isEmpty();
        }

        public List<String> sectionNames() {
            return sections.stream().map(SectionTime::name).toList();
        }
    }

    /**
     * Luật thi của đề trong khung khoá bán lẻ (K5a, snapshot schema 15). {@code maxAttempts} và {@code minLessonsDone} null là không giới hạn; {@code waitHours} là giờ chờ giữa hai lần nộp;
     * {@code requiresMock}: phải đã nộp ít nhất một thi thử của khoá; {@code passScore} là phần trăm điểm đạt.
     */
    public record ExamRules(int passScore, Integer maxAttempts, int waitHours, Integer minLessonsDone, boolean requiresMock, String passMode, Integer passCount, boolean shuffleQuestions,
                            boolean shuffleOptions, String showAnswers, String scoreCounts) {

        public ExamRules {
            passMode = passMode == null ? "PERCENT" : passMode;
            showAnswers = showAnswers == null ? "AFTER_SUBMIT" : showAnswers;
            scoreCounts = scoreCounts == null ? "BEST" : scoreCounts;
        }

        public ExamRules(int passScore, Integer maxAttempts, int waitHours, Integer minLessonsDone, boolean requiresMock) {
            this(passScore, maxAttempts, waitHours, minLessonsDone, requiresMock, null, null, false, false, null, null);
        }

        /** Đạt theo số câu đúng (Nhóm 12, E1) thay vì phần trăm điểm. */
        public boolean byCorrectCount() {
            return "CORRECT_COUNT".equals(passMode);
        }
    }

    /** Luật bốc đề (K5b): thẻ nhóm của từng bài tập và các luật "lấy {@code count} câu từ nhóm {@code tag}". Bài không có thẻ luôn có mặt; thẻ không có luật thì lấy hết. {@code all} (Nhóm 12): bốc ngẫu nhiên từng đó câu từ cả đề, thay cho thẻ. */
    public record ExamDraw(Map<UUID, String> tags, List<DrawRule> rules, Integer all) {

        public ExamDraw(Map<UUID, String> tags, List<DrawRule> rules) {
            this(tags, rules, null);
        }
    }

    public record DrawRule(String tag, int count) {
    }

    /** Dự án tốt nghiệp của khoá (K5c): bài học đánh dấu và bài dự án đầu tiên trong đó, theo bản xuất bản mới nhất. */
    public record CapstoneRef(UUID courseId, UUID lessonId, String lessonTitle, UUID activityId, String activityType) {
    }

    /** Rỗng nếu khoá chưa xuất bản, không thuộc trung tâm này, hay không có dự án tốt nghiệp (hay bài dự án đã bị gỡ). */
    public Optional<CapstoneRef> capstone(UUID centerId, UUID courseId) {
        return latest(centerId, courseId, null).flatMap(snapshot -> snapshot.outline().modules().stream().flatMap(m -> m.lessons().stream()).filter(LessonOutline::capstone).findFirst()
                .flatMap(lesson -> lesson.activities().stream().filter(a -> CAPSTONE_TYPES.contains(snapshot.activities().get(a.id()).type().name())).findFirst()
                        .map(a -> new CapstoneRef(courseId, lesson.id(), lesson.title(), a.id(), snapshot.activities().get(a.id()).type().name()))));
    }

    /** Chủ khoá đã chọn cấp chứng chỉ chỉ bằng thi đạt (V153). Chỉ có nghĩa khi khoá không có dự án tốt nghiệp; khoá lạ hay chưa thêm vào trung tâm là false. */
    public boolean certificateExamOnly(UUID centerId, UUID courseId) {
        return jdbc.sql("""
                        SELECT c.cert_exam_only FROM courses c
                         WHERE c.id = :course
                           AND (c.center_id = :center OR EXISTS (SELECT 1 FROM center_courses cc WHERE cc.center_id = :center AND cc.course_id = c.id))""")
                .param("course", courseId).param("center", centerId).query(Boolean.class).optional().orElse(false);
    }

    /** Loại bài làm được dự án tốt nghiệp: ba trình soạn dự án của học sinh. */
    public static final java.util.Set<String> CAPSTONE_TYPES = java.util.Set.of("BLOCK_STAGE", "BLOCK_JR", "APP_BUILDER");

    /** Bản đề thi mới nhất: học sinh bắt đầu thi trên bản này và giữ nó tới hết lần thi. */
    public record ExamHead(UUID versionId, String title, int timeLimitMinutes, ExamConfig config) {
    }

    /** @param section phần (kỹ năng) trong đề; null là phần chung */
    public record ExamActivity(UUID id, String type, String title, int points, String section, JsonNode content) {
    }

    public record DeliveredExam(String title, int timeLimitMinutes, ExamConfig config, List<ExamActivity> activities) {
    }

    /** Đề thi của một khoá cho danh sách đề của học sinh (U16): tên, giờ, phần và thang điểm. */
    public record ExamListing(UUID courseId, String courseTitle, UUID lessonId, String title, int timeLimitMinutes, ExamConfig config, List<String> sections) {
    }

    /**
     * @param answered đã có câu trả lời lúc chấm; false là bỏ trống
     * @param graded bài chấm điểm được (WRITING, CONTENT, FLASHCARD thì không: lưu cho giáo viên xem, không tính điểm)
     */
    public record ExamScore(UUID activityId, String section, boolean answered, boolean graded, Scored scored) {
    }

    /** Rỗng nếu khoá chưa xuất bản, không thuộc trung tâm này, hoặc bài học không phải đề thi. */
    public Optional<ExamHead> latestExam(UUID centerId, UUID courseId, UUID lessonId) {
        return latestExam(centerId, courseId, lessonId, null);
    }

    public Optional<ExamHead> latestExam(UUID centerId, UUID courseId, UUID lessonId, String lang) {
        return latest(centerId, courseId, lang).flatMap(snapshot -> examLesson(snapshot, lessonId)
                .map(lesson -> new ExamHead(snapshot.versionId(), lesson.title(), lesson.timeLimitMinutes(), lesson.examConfig() == null ? ExamConfig.NONE : lesson.examConfig())));
    }

    /**
     * Đề thi của đúng bản {@code versionId} (đã lưu lúc bắt đầu thi), đã bỏ đáp án, URL media ký. Người gọi đã kiểm tra lần thi
     * thuộc học sinh và trung tâm: {@code versionId} đến từ dòng {@code exam_attempts}, không từ client.
     */
    public Optional<DeliveredExam> deliverExam(UUID versionId, UUID courseId, UUID lessonId) {
        return deliverExam(versionId, courseId, lessonId, null);
    }

    /** Như {@link #deliverExam}, chữ ở ngôn ngữ {@code lang} (chốt vào lần thi lúc bắt đầu). */
    public Optional<DeliveredExam> deliverExam(UUID versionId, UUID courseId, UUID lessonId, String lang) {
        return deliverExam(versionId, courseId, lessonId, lang, null);
    }

    /** Như {@link #deliverExam(UUID, UUID, UUID, String)} nhưng chỉ các bài trong {@code only} (đề có luật bốc, K5b); null là mọi bài của đề. Giữ thứ tự của đề. */
    public Optional<DeliveredExam> deliverExam(UUID versionId, UUID courseId, UUID lessonId, String lang, java.util.Set<UUID> only) {
        return deliverExam(versionId, courseId, lessonId, lang, only, null);
    }

    /** Lần thi đang làm: {@code timeLeft} là giờ còn lại, để URL file bài nghe sống hết lần thi ({@code ActivityDelivery}). */
    public Optional<DeliveredExam> deliverExam(UUID versionId, UUID courseId, UUID lessonId, String lang, java.util.Set<UUID> only, java.time.Duration timeLeft) {
        Snapshot snapshot = snapshot(versionId, courseId, lang);
        return examLesson(snapshot, lessonId).map(lesson -> {
            List<ActivityDelivery.Source> sources = lesson.activities().stream().filter(a -> only == null || only.contains(a.id())).map(a -> snapshot.activities().get(a.id()))
                    .map(a -> new ActivityDelivery.Source(snapshot.versionId(), a.id(), a.type().name(), a.title(), a.points(), a.content())).toList();
            List<ExamActivity> delivered = delivery.deliver(snapshot.ownerCenterId(), sources, readAloud(snapshot, true), timeLeft).stream()
                    .map(d -> new ExamActivity(d.id(), d.type(), d.title(), d.points(), snapshot.activities().get(d.id()).section(), d.content())).toList();
            return new DeliveredExam(lesson.title(), lesson.timeLimitMinutes(), lesson.examConfig() == null ? ExamConfig.NONE : lesson.examConfig(), delivered);
        });
    }

    /**
     * Kiểm tra câu trả lời lưu nháp: bài tập phải thuộc đề, câu trả lời đúng định dạng (chấm thử và bỏ kết quả, không trả gì về).
     *
     * @throws ApiException 404 {@code ACTIVITY_NOT_FOUND}, 400 {@code ANSWER_INVALID}
     */
    public void checkExamAnswer(UUID versionId, UUID courseId, UUID lessonId, UUID activityId, JsonNode answer) {
        checkExamAnswer(versionId, courseId, lessonId, activityId, answer, null);
    }

    public void checkExamAnswer(UUID versionId, UUID courseId, UUID lessonId, UUID activityId, JsonNode answer, String lang) {
        Snapshot snapshot = snapshot(versionId, courseId, lang);
        PublishedActivity activity = examLesson(snapshot, lessonId).flatMap(lesson -> lesson.activities().stream().filter(a -> a.id().equals(activityId)).findFirst())
                .map(a -> snapshot.activities().get(a.id()))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ACTIVITY_NOT_FOUND", "Không tìm thấy bài tập trong đề thi."));
        scorer.score(activity.content(), answer, (purpose, itemId) -> tokens.token(purpose, versionId, activityId, itemId));
    }

    /**
     * Chấm cả đề theo bản {@code versionId}, theo thứ tự đề. Bài bỏ trống (hoặc câu trả lời đã lưu mà bộ chấm giờ không nhận, chỉ
     * xảy ra khi code chấm đổi giữa lúc lưu và lúc nộp) được tính như chưa làm, không làm hỏng cả lần nộp.
     */
    public List<ExamScore> scoreExam(UUID versionId, UUID courseId, UUID lessonId, Map<UUID, JsonNode> answers) {
        return scoreExam(versionId, courseId, lessonId, answers, null);
    }

    public List<ExamScore> scoreExam(UUID versionId, UUID courseId, UUID lessonId, Map<UUID, JsonNode> answers, String lang) {
        return scoreExam(versionId, courseId, lessonId, answers, lang, null);
    }

    /** Như {@link #scoreExam(UUID, UUID, UUID, Map, String)} nhưng chỉ chấm các bài trong {@code only} (đề có luật bốc, K5b); null là mọi bài của đề. */
    public List<ExamScore> scoreExam(UUID versionId, UUID courseId, UUID lessonId, Map<UUID, JsonNode> answers, String lang, java.util.Set<UUID> only) {
        Snapshot snapshot = snapshot(versionId, courseId, lang);
        LessonOutline lesson = examLesson(snapshot, lessonId).orElseThrow(() -> new IllegalStateException("Bản " + versionId + " không có đề thi " + lessonId));
        List<ExamScore> scores = new ArrayList<>();
        for (ActivityOutline outline : lesson.activities()) {
            if (only != null && !only.contains(outline.id())) {
                continue;
            }
            PublishedActivity activity = snapshot.activities().get(outline.id());
            JsonNode answer = answers.get(outline.id());
            ActivityScorer.Result result = null;
            if (answer != null) {
                try {
                    result = scorer.score(activity.content(), answer, (purpose, itemId) -> tokens.token(purpose, versionId, activity.id(), itemId));
                } catch (ApiException e) {
                    result = null;
                }
            }
            boolean answered = result != null;
            if (!answered) {
                result = activity.content() instanceof ActivityContent.Listening listening ? scorer.unansweredListening(listening) : scorer.unanswered(activity.type());
            }
            scores.add(new ExamScore(activity.id(), activity.section(), answered, activity.type().scored(),
                    new Scored(lessonId, snapshot.version(), activity.type().name(), activity.points(), result.fraction(), result.feedback(), List.of(), speakingIds(activity.content()))));
        }
        return scores;
    }

    /** Đề thi (bản xuất bản mới nhất) của một khoá trung tâm này: danh sách đề của học sinh (U16). Rỗng nếu khoá chưa xuất bản hay không có đề. */
    public List<ExamListing> examListings(UUID centerId, UUID courseId) {
        return examListings(centerId, courseId, null);
    }

    public List<ExamListing> examListings(UUID centerId, UUID courseId, String lang) {
        return latest(centerId, courseId, lang).map(snapshot -> snapshot.outline().modules().stream().flatMap(m -> m.lessons().stream())
                .filter(l -> "EXAM".equals(l.kind()) && l.timeLimitMinutes() != null)
                .map(l -> new ExamListing(courseId, snapshot.outline().title(), l.id(), l.title(), l.timeLimitMinutes(), l.examConfig() == null ? ExamConfig.NONE : l.examConfig(),
                        l.activities().stream().map(a -> snapshot.activities().get(a.id()).section()).filter(java.util.Objects::nonNull).distinct().toList())).toList()).orElse(List.of());
    }

    /** Số lượt nghe của từng bài nghe trong đề của bản {@code versionId} (0 là không giới hạn). */
    public Map<UUID, Integer> examListeningLimits(UUID versionId, UUID courseId, UUID lessonId) {
        Snapshot snapshot = snapshot(versionId, courseId, null);
        Map<UUID, Integer> limits = new LinkedHashMap<>();
        examLesson(snapshot, lessonId).ifPresent(lesson -> lesson.activities().forEach(outline -> {
            if (snapshot.activities().get(outline.id()).content() instanceof ActivityContent.Listening listening) {
                limits.put(outline.id(), listening.maxPlays());
            }
        }));
        return limits;
    }

    /** Cấu hình của đúng bản {@code versionId} (đã lưu lúc bắt đầu thi): thang điểm không đổi giữa chừng khi giáo viên xuất bản lại. */
    public ExamConfig examConfig(UUID versionId, UUID courseId, UUID lessonId) {
        return examLesson(snapshot(versionId, courseId, null), lessonId).map(l -> l.examConfig() == null ? ExamConfig.NONE : l.examConfig()).orElse(ExamConfig.NONE);
    }

    /** Cài đặt AI chấm nháp của một bài viết, theo đúng bản {@code versionId} em đã thi (đọc bản gốc, không theo ngôn ngữ em chọn). Rỗng nếu giáo viên chưa cài. */
    public Optional<WritingGuide> writingGuide(UUID versionId, UUID courseId, UUID activityId) {
        PublishedActivity activity = snapshot(versionId, courseId, null).activities().get(activityId);
        return activity != null && activity.content() instanceof ActivityContent.Writing writing ? Optional.ofNullable(writing.aiGuide()) : Optional.empty();
    }

    /** Bộ chấm của một bài viết trong một bản xuất bản (chỉ bài có cài đặt AI chấm). */
    public record VersionWriting(UUID versionId, UUID activityId, String rubric, String taskType) {
    }

    /**
     * Bộ chấm của mọi bài viết trong các bản {@code versionIds}, MỘT câu SELECT đọc thẳng snapshot: danh sách chờ chấm lọc và đếm theo hệ thi trên nhiều bản cùng lúc, đọc từng bản qua cache thì số
     * câu tăng theo số bản.
     */
    public List<VersionWriting> writingRubrics(java.util.Collection<UUID> versionIds) {
        if (versionIds.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("""
                        SELECT v.id AS version_id, a ->> 'id' AS activity_id, a #>> '{content,aiGuide,rubric}' AS rubric, a #>> '{content,aiGuide,taskType}' AS task_type
                          FROM course_versions v, jsonb_array_elements(v.snapshot -> 'modules') m, jsonb_array_elements(m -> 'lessons') l, jsonb_array_elements(l -> 'activities') a
                         WHERE v.id IN (:versions) AND a ->> 'type' = 'WRITING' AND a #>> '{content,aiGuide,rubric}' IS NOT NULL""")
                .param("versions", versionIds)
                .query((rs, i) -> new VersionWriting(rs.getObject("version_id", UUID.class), UUID.fromString(rs.getString("activity_id")), rs.getString("rubric"), rs.getString("task_type"))).list();
    }

    /** Id mọi bài tập của đề theo thứ tự đề, trong bản {@code versionId}: nguồn để bốc câu cho một lần thi (K5b). */
    public List<UUID> examActivityIds(UUID versionId, UUID courseId, UUID lessonId) {
        return examLesson(snapshot(versionId, courseId, null), lessonId).map(l -> l.activities().stream().map(ActivityOutline::id).toList()).orElse(List.of());
    }

    /** Bài dự án (làm trong phòng thi) của đề chứng chỉ: loại và id. Phần thực hành của đề (Nhóm 11, K5c phần B). */
    public record ProjectActivity(UUID id, String type) {
    }

    public static final java.util.Set<String> PROJECT_TYPES = java.util.Set.of("APP_BUILDER", "BLOCK_STAGE", "BLOCK_JR");

    /** Các bài dự án của đề {@code lessonId} (bản {@code versionId}), theo thứ tự đề. */
    public List<ProjectActivity> examProjectActivities(UUID versionId, UUID courseId, UUID lessonId) {
        Snapshot snapshot = snapshot(versionId, courseId, null);
        return examLesson(snapshot, lessonId).map(l -> l.activities().stream().filter(a -> PROJECT_TYPES.contains(a.type())).map(a -> new ProjectActivity(a.id(), a.type())).toList()).orElse(List.of());
    }

    /** Phần (kỹ năng) của từng bài tập trong đề của bản {@code versionId}; bài không đặt phần vắng trong kết quả. */
    public Map<UUID, String> examSections(UUID versionId, UUID courseId, UUID lessonId) {
        Snapshot snapshot = snapshot(versionId, courseId, null);
        Map<UUID, String> sections = new LinkedHashMap<>();
        examLesson(snapshot, lessonId).ifPresent(l -> l.activities().forEach(a -> {
            String section = snapshot.activities().get(a.id()).section();
            if (section != null) {
                sections.put(a.id(), section);
            }
        }));
        return sections;
    }

    /** Đề bài của một bài tập trong đề (đã bỏ đáp án), để giáo viên đọc cạnh bài viết của học sinh khi chấm (B25). */
    public Optional<ExamActivity> examActivity(UUID versionId, UUID courseId, UUID lessonId, UUID activityId) {
        return examActivity(versionId, courseId, lessonId, activityId, null);
    }

    public Optional<ExamActivity> examActivity(UUID versionId, UUID courseId, UUID lessonId, UUID activityId, String lang) {
        return deliverExam(versionId, courseId, lessonId, lang).flatMap(exam -> exam.activities().stream().filter(a -> a.id().equals(activityId)).findFirst());
    }

    private static Optional<LessonOutline> examLesson(Snapshot snapshot, UUID lessonId) {
        return snapshot.outline().modules().stream().flatMap(m -> m.lessons().stream())
                .filter(l -> l.id().equals(lessonId) && "EXAM".equals(l.kind()) && l.timeLimitMinutes() != null).findFirst();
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

    private Optional<Snapshot> latest(UUID centerId, UUID courseId, String lang) {
        Optional<UUID> versionId = jdbc.sql("""
                        SELECT v.id FROM course_versions v JOIN courses c ON c.id = v.course_id AND c.removed_at IS NULL
                         WHERE v.course_id = :course
                           AND (v.center_id = :center
                                OR EXISTS (SELECT 1 FROM center_courses cc WHERE cc.center_id = :center AND cc.course_id = :course))
                         ORDER BY v.version DESC LIMIT 1""")
                .param("course", courseId).param("center", centerId).query(UUID.class).optional();
        return versionId.map(id -> snapshot(id, courseId, lang));
    }

    /** Snapshot của một bản đã biết id và ngôn ngữ: từ cache, hoặc parse một lần (khoá theo (bản, ngôn ngữ), xem {@code loading}). {@code lang} null là ngôn ngữ gốc. */
    private Snapshot snapshot(UUID id, UUID courseId, String lang) {
        Key key = new Key(id, lang == null ? "" : lang);
        Snapshot cached = cache.get(key);
        if (cached != null) {
            return cached;
        }
        synchronized (loading.computeIfAbsent(key, k -> new Object())) {
            Snapshot again = cache.get(key);
            if (again != null) {
                return again;
            }
            Snapshot loaded = load(id, courseId, key.lang());
            cache.put(key, loaded);
            return loaded;
        }
    }

    private Snapshot load(UUID versionId, UUID courseId, String requested) {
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
        // Khoá nhiều ngôn ngữ (schema 11): `languages` có ngôn ngữ gốc đầu tiên; chữ ở `texts.<ngôn ngữ>` của từng đối tượng thay chữ gốc khi có. Ngôn ngữ yêu cầu mà khoá
        // không có (hay là ngôn ngữ gốc) thì dùng chữ gốc.
        List<String> languages = new ArrayList<>();
        root.path("languages").forEach(node -> languages.add(node.asText()));
        String lang = !requested.isEmpty() && languages.indexOf(requested) > 0 ? requested : null;
        Map<UUID, PublishedActivity> activities = new HashMap<>();
        List<ModuleOutline> modules = new ArrayList<>();
        for (JsonNode module : root.path("modules")) {
            List<LessonOutline> lessons = new ArrayList<>();
            for (JsonNode lesson : module.path("lessons")) {
                UUID lessonId = UUID.fromString(lesson.path("id").asText());
                String lessonKind = lesson.path("kind").asText();
                List<ActivityOutline> outlines = new ArrayList<>();
                Set<String> sections = new HashSet<>();
                List<String> rubrics = new ArrayList<>();
                List<String> talkRubrics = new ArrayList<>();
                List<String> writingTasks = new ArrayList<>();
                // Bản schema 1 (trước khi có bài tập) không có "activities": coi là rỗng.
                for (JsonNode node : lesson.path("activities")) {
                    ActivityType type = ActivityType.valueOf(node.path("type").asText());
                    UUID id = UUID.fromString(node.path("id").asText());
                    int points = node.path("points").asInt();
                    // Bản dịch (nếu có) thay cả tên lẫn nội dung: cùng khung với bài gốc nên điểm, loại, đáp án đúng không đổi. Bài chưa dịch lấy trọn bản tiếng Anh, rồi mới tới chữ gốc.
                    String textLang = fallbacks(lang).stream().filter(l -> texts(node, l).path("content").isObject()).findFirst().orElse(null);
                    JsonNode translated = texts(node, textLang);
                    boolean useText = textLang != null;
                    String title = useText && translated.path("title").isTextual() ? translated.path("title").asText() : node.path("title").asText();
                    // Nội dung đã qua ActivityCodec lúc lưu; đọc lỗi ở đây là dữ liệu hỏng, không phải lỗi người dùng.
                    activities.put(id, new PublishedActivity(id, lessonId, lessonKind, type, title, points,
                            node.path("section").isTextual() ? node.path("section").asText() : null, codec.read(type, useText ? translated.path("content") : node.path("content")),
                            node.path("hintEnabled").asBoolean(false), Objects.equals(lang, textLang) ? null : useText ? textLang : languages.get(0)));
                    outlines.add(new ActivityOutline(id, type.name(), title, points, PracticeSkills.of(type.name(), node.path("content"))));
                    sections.add(node.path("section").asText(""));
                    // Đọc từ nội dung GỐC: bản dịch không bắt buộc mang theo aiGuide.
                    JsonNode guide = node.path("content").path("aiGuide");
                    if (type == ActivityType.WRITING && guide.isObject()) {
                        rubrics.add(guide.path("rubric").asText());
                        writingTasks.add(guide.path("taskType").asText());
                    }
                    if (type == ActivityType.TALK) {
                        talkRubrics.add(node.path("content").path("rubric").asText());
                    }
                }
                // Bản xuất bản trước V14 (schema 1 và 2) chưa có giờ làm bài: bài EXAM của nó lấy giờ mặc định thay vì bị khoá.
                // Integer tường minh: một ba ngôi trộn int với Integer null sẽ unbox và ném NullPointerException.
                Integer timeLimit = null;
                if (lesson.path("timeLimitMinutes").isNumber()) {
                    timeLimit = lesson.path("timeLimitMinutes").asInt();
                } else if ("EXAM".equals(lessonKind)) {
                    timeLimit = settings.getInt("exam.default_minutes");
                }
                lessons.add(new LessonOutline(lessonId, textOr(lesson, lang, "title", lesson.path("title").asText()), lessonKind, timeLimit, List.copyOf(outlines), "EXAM".equals(lessonKind) ? examConfig(lesson) : null,
                        lesson.path("capstone").asBoolean(false), practiceSet(lesson.path("practiceSet"), rubrics, talkRubrics), Math.max(1, sections.size()), List.copyOf(writingTasks)));
            }
            modules.add(new ModuleOutline(UUID.fromString(module.path("id").asText()), textOr(module, lang, "title", module.path("title").asText()), List.copyOf(lessons)));
        }
        String description = textOr(root, lang, "description", root.path("description").isNull() ? null : root.path("description").asText(null));
        // Lời mở đầu (schema 17): bản dịch chỉ có chữ và chỉ dùng khi cùng số khung với bản gốc; ảnh và cảm xúc luôn của bản gốc.
        JsonNode baseIntro = root.path("intro");
        String introLang = fallbacks(lang).stream().filter(l -> baseIntro.isArray() && texts(root, l).path("intro").isArray() && texts(root, l).path("intro").size() == baseIntro.size())
                .findFirst().orElse(null);
        JsonNode translatedIntro = texts(root, introLang).path("intro");
        List<IntroFrame> intro = new ArrayList<>();
        for (int i = 0; baseIntro.isArray() && i < baseIntro.size(); i++) {
            JsonNode frame = baseIntro.get(i);
            String say = introLang != null && translatedIntro.get(i).path("say").isTextual() ? translatedIntro.get(i).path("say").asText() : frame.path("say").asText();
            intro.add(new IntroFrame(say, uuidOrNull(frame.path("imageMediaId")), frame.path("mood").asText("HAPPY")));
        }
        String baseLanguage = languages.isEmpty() ? null : languages.get(0);
        Outline outline = new Outline(courseId, row.version(), textOr(root, lang, "title", root.path("title").asText()), description,
                root.path("world").isTextual() ? root.path("world").asText() : null, customWorldId(root), List.copyOf(modules), List.copyOf(languages),
                lang != null ? lang : baseLanguage,
                root.path("ageMin").isInt() ? root.path("ageMin").asInt() : null, root.path("ageMax").isInt() ? root.path("ageMax").asInt() : null,
                root.path("durationWeeks").isInt() ? root.path("durationWeeks").asInt() : null, List.copyOf(intro));
        return new Snapshot(versionId, row.centerId(), row.version(), outline, Map.copyOf(activities), root.path("readAloud").asBoolean(false), introLang != null ? introLang : baseLanguage);
    }

    private static UUID uuidOrNull(JsonNode node) {
        try {
            return node.isTextual() ? UUID.fromString(node.asText()) : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Bản chữ của một đối tượng trong snapshot ở ngôn ngữ {@code lang}; rỗng nếu không có (hay {@code lang} null). */
    private static JsonNode texts(JsonNode node, String lang) {
        return lang == null ? com.fasterxml.jackson.databind.node.MissingNode.getInstance() : node.path("texts").path(lang);
    }

    /** Thứ tự ngôn ngữ thêm của một ô chữ: tiếng đang phát, rồi tiếng Anh; {@code lang} null là đang phát chữ gốc. Khoá gốc tiếng Anh không có {@code texts.en} nên tự rơi về chữ gốc. */
    private static List<String> fallbacks(String lang) {
        return lang == null ? List.of() : UiLanguages.EN.equals(lang) ? List.of(lang) : List.of(lang, UiLanguages.EN);
    }

    /** Một ô chữ, cùng luật với {@link CourseCatalog.Localized}: bản dịch dở thì ô thiếu hiện tiếng Anh trước, chữ gốc sau cùng. Bài tập cũng theo thứ tự này nhưng lấy TRỌN một bản (tên và nội dung phải cùng một tiếng). */
    private static String textOr(JsonNode node, String lang, String field, String base) {
        for (String candidate : fallbacks(lang)) {
            JsonNode text = texts(node, candidate).path(field);
            if (text.isTextual() && !text.asText().isBlank()) {
                return text.asText();
            }
        }
        return base;
    }

    private static PracticeSet practiceSet(JsonNode set, List<String> rubrics, List<String> talkRubrics) {
        return set.isObject() ? new PracticeSet(set.path("skill").asText(null), set.path("system").asText(null), set.path("variant").asText(null)) : PracticeSet.fromRubrics(rubrics, talkRubrics);
    }

    /** Một đề trong một bản xuất bản. */
    public record ExamRef(UUID versionId, UUID lessonId) {
    }

    /** Kỹ năng của từng bài tập trong các đề đã thi, một câu cho mọi bản. */
    public Map<UUID, Map<UUID, String>> examSkills(Collection<ExamRef> refs) {
        Map<UUID, Map<UUID, String>> skills = new HashMap<>();
        if (refs.isEmpty()) return skills;
        jdbc.sql("""
                SELECT v.id, a.activity::text AS activity
                FROM course_versions v
                CROSS JOIN LATERAL jsonb_path_query(v.snapshot, '$.modules[*].lessons[*]') l(lesson)
                CROSS JOIN LATERAL jsonb_array_elements(l.lesson -> 'activities') a(activity)
                WHERE v.id IN (:versions) AND l.lesson ->> 'id' IN (:lessons)
                """).param("versions", refs.stream().map(ExamRef::versionId).distinct().toList())
                .param("lessons", refs.stream().map(ref -> ref.lessonId().toString()).distinct().toList())
                .query((rs, i) -> {
                    try {
                        JsonNode node = json.readTree(rs.getString("activity"));
                        String skill = PracticeSkills.of(node.path("type").asText(), node.path("content"));
                        if (skill != null) {
                            skills.computeIfAbsent(rs.getObject("id", UUID.class), key -> new HashMap<>())
                                    .put(UUID.fromString(node.path("id").asText()), skill);
                        }
                    } catch (JsonProcessingException e) {
                        throw new IllegalStateException("Dữ liệu đề thi không hợp lệ", e);
                    }
                    return null;
                }).list();
        return skills;
    }

    /**
     * Cấu hình của nhiều đề, ở nhiều bản, trong MỘT câu (danh sách đề luyện cần thang điểm của mọi lần thi cũ). Chỉ đọc nút bài học trong snapshot: không parse cả bản cũ và không đẩy
     * bài đang học ra khỏi cache. Người gọi lấy {@code versionId} từ lần thi của chính học sinh, không từ client.
     */
    public Map<ExamRef, ExamConfig> examConfigs(Collection<ExamRef> refs) {
        Map<ExamRef, ExamConfig> out = new HashMap<>();
        if (refs.isEmpty()) {
            return out;
        }
        jdbc.sql("""
                        SELECT v.id, (l.lesson - 'activities' - 'texts')::text AS lesson
                          FROM course_versions v CROSS JOIN LATERAL jsonb_path_query(v.snapshot, '$.modules[*].lessons[*]') AS l(lesson)
                         WHERE v.id IN (:versions) AND l.lesson ->> 'id' IN (:lessons)""")
                .param("versions", refs.stream().map(ExamRef::versionId).distinct().toList())
                .param("lessons", refs.stream().map(r -> r.lessonId().toString()).distinct().toList())
                .query((rs, i) -> {
                    try {
                        JsonNode lesson = json.readTree(rs.getString("lesson"));
                        out.put(new ExamRef(rs.getObject("id", UUID.class), UUID.fromString(lesson.path("id").asText())), examConfig(lesson));
                    } catch (JsonProcessingException e) {
                        throw new IllegalStateException("Cấu hình đề trong snapshot không phải JSON", e);
                    }
                    return null;
                }).list();
        return out;
    }

    /** Cấu hình đề thi từ snapshot (schema 8). Bản cũ không có các trường này: đề một đồng hồ chung, không thang điểm. */
    private static ExamConfig examConfig(JsonNode lesson) {
        List<SectionTime> sections = new ArrayList<>();
        lesson.path("sectionMinutes").forEach(node -> sections.add(new SectionTime(node.path("name").asText(), node.path("minutes").asInt())));
        Map<String, List<ScoreRow>> table = new java.util.LinkedHashMap<>();
        JsonNode scoreTable = lesson.path("scoreTable");
        if (scoreTable.isObject()) {
            scoreTable.fields().forEachRemaining(e -> {
                List<ScoreRow> rows = new ArrayList<>();
                e.getValue().forEach(row -> rows.add(new ScoreRow(row.path("min").asInt(), row.path("score").asDouble())));
                table.put(e.getKey(), List.copyOf(rows));
            });
        }
        String scale = lesson.path("scoreScale").isTextual() ? lesson.path("scoreScale").asText() : "NONE";
        String role = lesson.path("examRole").isTextual() ? lesson.path("examRole").asText() : null;
        JsonNode r = lesson.path("examRules");
        ExamRules rules = r.isObject() ? new ExamRules(r.path("passScore").asInt(), r.path("maxAttempts").isInt() ? r.path("maxAttempts").asInt() : null, r.path("waitHours").asInt(),
                r.path("minLessonsDone").isInt() ? r.path("minLessonsDone").asInt() : null, r.path("requiresMock").asBoolean(),
                r.path("passMode").isTextual() ? r.path("passMode").asText() : null, r.path("passCount").isInt() ? r.path("passCount").asInt() : null, r.path("shuffleQuestions").asBoolean(),
                r.path("shuffleOptions").asBoolean(), r.path("showAnswers").isTextual() ? r.path("showAnswers").asText() : null, r.path("scoreCounts").isTextual() ? r.path("scoreCounts").asText() : null) : null;
        JsonNode d = lesson.path("examDraw");
        ExamDraw draw = null;
        if (d.isObject()) {
            Map<UUID, String> tags = new java.util.LinkedHashMap<>();
            d.path("tags").fields().forEachRemaining(e -> tags.put(UUID.fromString(e.getKey()), e.getValue().asText()));
            List<DrawRule> drawRules = new ArrayList<>();
            d.path("rules").forEach(node -> drawRules.add(new DrawRule(node.path("tag").asText(), node.path("count").asInt())));
            draw = new ExamDraw(java.util.Collections.unmodifiableMap(tags), List.copyOf(drawRules), d.path("all").isInt() ? d.path("all").asInt() : null);
        }
        return new ExamConfig(List.copyOf(sections), scale, java.util.Collections.unmodifiableMap(table), role, rules, draw);
    }

    /** Id thế giới riêng trong snapshot (schema 12). Snapshot bất biến và không bao giờ xoá nên giá trị hỏng chỉ làm khoá này dùng cảnh mẫu, không làm khoá không đọc được. */
    private static UUID customWorldId(JsonNode root) {
        JsonNode node = root.path("customWorldId");
        if (!node.isTextual()) {
            return null;
        }
        try {
            return UUID.fromString(node.asText());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
