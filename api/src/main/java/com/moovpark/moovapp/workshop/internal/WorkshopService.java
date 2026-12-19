package com.moovpark.moovapp.workshop.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.code.StudentEnrollments;
import com.moovpark.moovapp.content.PublishedCourses;
import com.moovpark.moovapp.learning.StudentLanguages;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.realtime.SseHub;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Xưởng App (B28): dự án của học sinh (tự lưu có kiểm version) và chạy thử trên máy thứ hai. Server KHÔNG chạy dự án: chỉ kiểm chặt JSON ({@code AppProjects}, qua
 * {@link PublishedCourses.AppBuilderContext#check}) và giữ nó. Học sinh từ token, trung tâm từ host. Dự án chỉ của chính em: không có id học sinh nào trong URL phía học sinh.
 */
@Service
class WorkshopService {

    /** Số mã chạy thử còn sống tối đa của một em, và thời gian sống của một mã. */
    static final int MAX_ACTIVE_CODES = 5;
    static final Duration CODE_TTL = Duration.ofMinutes(10);
    /** Bảng chữ cái của mã: bỏ chữ dễ nhầm (0 O, 1 I L). */
    private static final String ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ";
    private static final SecureRandom RANDOM = new SecureRandom();

    record AppProjectView(int version, boolean saved, JsonNode design, JsonNode blocks) {
    }

    record AppPreviewCodeView(String code, Instant expiresAt) {
    }

    /** Ảnh chụp gửi cho máy chạy thử: dự án hiện tại và bài nó thuộc về (để máy đó tải ảnh, âm thanh của bài). */
    /** Ảnh hay âm thanh của bài kèm URL ký: máy chạy thử không cần gọi API bài học (API đó đi qua cổng "máy đang học" và giờ học, chạy thử thì không). */
    record PreviewAsset(String id, String kind, String url) {
    }

    record PreviewSnapshot(UUID courseId, UUID lessonId, UUID activityId, int version, JsonNode design, JsonNode blocks, java.util.List<PreviewAsset> assets) {
    }

    private final WorkshopStore store;
    private final PublishedCourses published;
    private final com.moovpark.moovapp.learning.ExamPractical practical;
    private final StudentEnrollments enrollments;
    private final StudentLanguages languages;
    private final RateLimiter limiter;
    private final SseHub hub;
    private final ObjectMapper json;
    private final PlatformSettings settings;
    /** Kênh sang các kết nối đang xem (mỗi kết nối một mã người đăng ký ngẫu nhiên: cùng một em mở được nhiều máy chạy thử). */
    private final ConcurrentHashMap<String, Set<UUID>> viewers = new ConcurrentHashMap<>();

    WorkshopService(com.moovpark.moovapp.learning.ExamPractical practical, WorkshopStore store, PublishedCourses published, StudentEnrollments enrollments, RateLimiter limiter, SseHub hub, ObjectMapper json, StudentLanguages languages, PlatformSettings settings) {
        this.settings = settings;
        this.practical = practical;
        this.languages = languages;
        this.store = store;
        this.published = published;
        this.enrollments = enrollments;
        this.limiter = limiter;
        this.hub = hub;
        this.json = json;
    }

    static String channel(UUID studentId, UUID activityId) {
        return "app:" + studentId + ":" + activityId;
    }

    PublishedCourses.AppBuilderContext context(UUID studentId, UUID centerId, UUID courseId, UUID activityId) {
        StudentEnrollments.Entitlement entitlement = enrollments.find(studentId, centerId, courseId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Không tìm thấy khoá học."));
        if (!entitlement.activeAt(Instant.now())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ENROLLMENT_EXPIRED", "Khoá học đã hết hạn. Nhập mã mới để học tiếp.");
        }
        return published.appBuilderContext(centerId, courseId, activityId, languages.of(centerId, studentId, courseId, entitlement.language())).filter(c -> !"EXAM".equals(c.lessonKind()) || practical.open(studentId, centerId, courseId, c.lessonId(), activityId))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ACTIVITY_NOT_FOUND", "Không tìm thấy bài Xưởng App."));
    }

    /** Dự án đang lưu; chưa có thì trả dự án mẫu của bài ({@code version 0}, {@code saved = false}) để màn hình mở ra có sẵn thứ để sửa. */
    @Transactional(readOnly = true)
    AppProjectView get(UUID studentId, UUID centerId, UUID courseId, UUID activityId) {
        PublishedCourses.AppBuilderContext context = context(studentId, centerId, courseId, activityId);
        return store.find(studentId, centerId, activityId).map(p -> new AppProjectView(p.version(), true, p.design(), p.blocks()))
                .orElseGet(() -> new AppProjectView(0, false, context.design(), context.blocks()));
    }

    /**
     * Tự lưu. {@code version} là version em đang sửa (0 khi chưa lưu lần nào): lệch version là 409 {@code PROJECT_VERSION_CONFLICT}, em tải lại bản mới nhất.
     *
     * @return version mới
     * @throws ApiException 400 {@code PROJECT_INVALID}, 409 {@code PROJECT_VERSION_CONFLICT}, và lỗi khoá học
     */
    int save(UUID studentId, UUID centerId, UUID courseId, UUID activityId, int version, JsonNode design, JsonNode blocks) {
        limiter.check(RateLimiter.key("app-save:student", studentId.toString()), settings.getInt("workshop.app_saves_per_minute"), Duration.ofMinutes(1));
        PublishedCourses.AppBuilderContext context = context(studentId, centerId, courseId, activityId);
        PublishedCourses.AppProject project = context.check(design, blocks);
        int saved = store.save(studentId, centerId, activityId, version, project.design(), project.blocks())
                .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "PROJECT_VERSION_CONFLICT", "Dự án đã được lưu ở nơi khác. Tải lại để lấy bản mới nhất."));
        Set<UUID> watching = viewers.get(channel(studentId, activityId));
        if (watching != null && !watching.isEmpty()) {
            // Ký URL media chỉ khi có máy đang xem.
            PreviewSnapshot snapshot = new PreviewSnapshot(courseId, context.lessonId(), activityId, saved, project.design(), project.blocks(), assets(courseId, context));
            watching.forEach(subscriber -> hub.publish(channel(studentId, activityId), subscriber, snapshot));
        }
        return saved;
    }

    /** Cấp mã chạy thử {@code MV-XXXX} (sống 10 phút). Tối đa {@link #MAX_ACTIVE_CODES} mã còn sống mỗi em. */
    AppPreviewCodeView createCode(UUID studentId, UUID centerId, UUID courseId, UUID activityId) {
        context(studentId, centerId, courseId, activityId);
        limiter.check(RateLimiter.key("app-code:student", studentId.toString()), settings.getInt("workshop.preview_codes_per_hour"), Duration.ofHours(1));
        store.purgeExpired();
        if (store.activeCodes(studentId, centerId) >= MAX_ACTIVE_CODES) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "PREVIEW_CODE_LIMIT", "Em đang có quá nhiều mã chạy thử. Đợi mã cũ hết hạn nhé.");
        }
        Instant expires = Instant.now().plus(CODE_TTL);
        for (int attempt = 0; attempt < 10; attempt++) {
            StringBuilder code = new StringBuilder("MV-");
            for (int i = 0; i < 4; i++) {
                code.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
            }
            if (store.insertCode(code.toString(), studentId, centerId, courseId, activityId, expires)) {
                return new AppPreviewCodeView(code.toString(), expires);
            }
        }
        throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "PREVIEW_CODE_BUSY", "Chưa tạo được mã. Thử lại sau nhé.");
    }

    /**
     * Máy thứ hai nhập mã: mở luồng SSE nhận dự án (ảnh chụp đầy đủ mỗi lần em bên máy kia lưu). Máy này phải đăng nhập CÙNG tài khoản ở CÙNG trung tâm; mã sai, hết hạn hay
     * của em khác đều là 404 như nhau (không lộ mã nào tồn tại). Không đi qua cổng "máy đang học": chạy thử không giành chỗ.
     */
    SseEmitter subscribe(UUID studentId, UUID centerId, String rawCode) {
        String code = rawCode == null ? "" : rawCode.trim().toUpperCase(java.util.Locale.ROOT);
        limiter.check(RateLimiter.key("app-preview:student", studentId.toString()), settings.getInt("workshop.preview_opens_per_10_minutes"), Duration.ofMinutes(10));
        WorkshopStore.PreviewCode row = store.findCode(code).filter(c -> c.studentId().equals(studentId) && c.centerId().equals(centerId))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "PREVIEW_CODE_INVALID", "Mã chạy thử không đúng hoặc đã hết hạn."));
        PublishedCourses.AppBuilderContext context = context(studentId, centerId, row.courseId(), row.activityId());
        Optional<WorkshopStore.Project> project = store.find(studentId, centerId, row.activityId());
        PreviewSnapshot first = new PreviewSnapshot(row.courseId(), context.lessonId(), row.activityId(), project.map(WorkshopStore.Project::version).orElse(0),
                project.map(WorkshopStore.Project::design).orElse(context.design()), project.map(WorkshopStore.Project::blocks).orElse(context.blocks()), assets(row.courseId(), context));
        String channel = channel(studentId, row.activityId());
        UUID subscriber = UUID.randomUUID();
        viewers.computeIfAbsent(channel, k -> ConcurrentHashMap.newKeySet()).add(subscriber);
        Duration timeout = Duration.between(Instant.now(), row.expiresAt());
        SseEmitter emitter = hub.open(channel, subscriber, first, timeout.compareTo(Duration.ofSeconds(30)) < 0 ? Duration.ofSeconds(30) : timeout);
        emitter.onCompletion(() -> forget(channel, subscriber));
        emitter.onTimeout(() -> forget(channel, subscriber));
        emitter.onError(e -> forget(channel, subscriber));
        return emitter;
    }

    private java.util.List<PreviewAsset> assets(UUID courseId, PublishedCourses.AppBuilderContext context) {
        java.util.List<UUID> ids = java.util.stream.Stream.concat(context.imageIds().stream(), context.audioIds().stream()).map(UUID::fromString).toList();
        java.util.Map<UUID, String> urls = published.mediaUrls(java.util.List.of(courseId), ids);
        java.util.List<PreviewAsset> out = new java.util.ArrayList<>();
        context.imageIds().forEach(id -> out.add(new PreviewAsset(id, "IMAGE", urls.get(UUID.fromString(id)))));
        context.audioIds().forEach(id -> out.add(new PreviewAsset(id, "AUDIO", urls.get(UUID.fromString(id)))));
        return out;
    }

    private void forget(String channel, UUID subscriber) {
        viewers.computeIfPresent(channel, (k, set) -> {
            set.remove(subscriber);
            return set.isEmpty() ? null : set;
        });
    }

    /** Giáo viên xem dự án của một học sinh (chỉ đọc): null nếu em chưa lưu. */
    @Transactional(readOnly = true)
    ObjectNode teacherView(UUID centerId, UUID studentId, UUID activityId) {
        return store.find(studentId, centerId, activityId).map(p -> {
            ObjectNode node = json.createObjectNode();
            node.put("version", p.version());
            node.put("updatedAt", p.updatedAt().toString());
            node.set("design", p.design());
            node.set("blocks", p.blocks());
            return node;
        }).orElse(null);
    }

    java.util.List<UUID> studentsWithProject(UUID centerId, UUID activityId) {
        return store.studentsWithProject(centerId, activityId);
    }
}
