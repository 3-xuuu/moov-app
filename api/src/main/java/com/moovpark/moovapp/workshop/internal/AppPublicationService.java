package com.moovpark.moovapp.workshop.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.code.StudentEnrollments;
import com.moovpark.moovapp.content.PublishedCourses;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.text.FreeTextPolicy;
import com.moovpark.moovapp.storage.FileStorage;
import com.moovpark.moovapp.student.ParentSettings;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.InputStream;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Cài app của em lên điện thoại (E1, Nhóm 9). Em xuất bản một dự án Xưởng App thành app có link và QR riêng; app là BẢN CHỤP dự án lúc xuất bản.
 *
 * <p>Dữ liệu của trẻ em: mặc định {@code SELF} (chỉ chính em, đăng nhập cùng tài khoản ở cùng trung tâm). {@code LINK} (ai có link cũng mở) cần phụ huynh mở khoá (cổng ở controller) VÀ setting
 * {@code workshop.link_publish_enabled}. Chữ trong dự án không được mang liên hệ ra ngoài ({@link AppTexts}); app không có biệt danh hay thông tin nào của em. Token chỉ có hash ở DB ({@link AppTokens}).
 * Link công khai chỉ mở ở đúng HOST của trung tâm chủ app (trung tâm khác thấy 404 như chưa có), và mọi lý do không mở được (sai token, đã gỡ, SELF, trung tâm bị khoá) đều là cùng một 404.</p>
 */
@Service
class AppPublicationService {

    static final String SELF = "SELF";
    static final String LINK = "LINK";
    /** Số media tối đa một app tham chiếu: hằng của schema (cột có CHECK cùng số, `V86`), không phải setting. */
    static final int MAX_ASSETS = 20;
    /** Cỡ trang cố định của danh sách cho giáo viên (như các danh sách quản trị khác), không phải hạn mức nghiệp vụ. */
    private static final int ADMIN_LIST_LIMIT = 200;

    /** App của em, cho màn xuất bản. {@code token} chỉ có khi đã xuất bản: link của chính em, em cần nó để hiện QR. */
    record AppPublicationView(boolean published, String visibility, String name, String icon, Integer version, String token, Instant updatedAt) {
    }

    record AppRunAsset(String id, String kind, String url) {
    }

    /**
     * Dự án để chạy: không có biệt danh, không có id học sinh. {@code sensors}: cảm biến thật của máy có được dùng không (K9a). Chỉ app đã xuất bản của em mới có thể true, và là công tắc
     * HIỆN TẠI của phụ huynh em đó (tắt công tắc thì app đã xuất bản ngừng dùng cảm biến ngay); mọi nơi khác (trưng bày, dự án tự do, link chạy thử) luôn false.
     */
    record AppRunView(String visibility, String name, String icon, int version, JsonNode design, JsonNode blocks, List<AppRunAsset> assets, boolean sensors) {
    }

    /** Chỉ cái manifest cần: tên và icon. Manifest không gửi cookie nên đây là chỗ DUY NHẤT trả dữ liệu mà không cần đăng nhập với app SELF; token không đoán được nên đủ. */
    record AppMeta(String name, String icon) {
    }

    record AppMedia(InputStream stream, String contentType, long sizeBytes, boolean shareable) {
    }

    private final WorkshopStore store;
    private final WorkshopService workshop;
    private final AppTokens tokens;
    private final PublishedCourses published;
    private final StudentEnrollments enrollments;
    private final CenterLookup centers;
    private final PlatformSettings settings;
    private final RateLimiter limiter;
    private final FileStorage storage;
    private final AuditLog audit;
    private final ParentSettings parentSettings;

    AppPublicationService(WorkshopStore store, WorkshopService workshop, AppTokens tokens, PublishedCourses published, StudentEnrollments enrollments, CenterLookup centers,
                          PlatformSettings settings, RateLimiter limiter, FileStorage storage, AuditLog audit, ParentSettings parentSettings) {
        this.store = store;
        this.workshop = workshop;
        this.parentSettings = parentSettings;
        this.tokens = tokens;
        this.published = published;
        this.enrollments = enrollments;
        this.centers = centers;
        this.settings = settings;
        this.limiter = limiter;
        this.storage = storage;
        this.audit = audit;
    }

    // ── Phía học sinh: quản lý app của em ────────────────────────────────────

    @Transactional(readOnly = true)
    AppPublicationView get(UUID studentId, UUID centerId, UUID courseId, UUID activityId) {
        workshop.context(studentId, centerId, courseId, activityId);
        return store.findPublication(studentId, centerId, activityId).map(this::view).orElse(new AppPublicationView(false, SELF, null, null, null, null, null));
    }

    /**
     * Hạn mức xuất bản mỗi giờ. Người gọi (controller) gọi nó TRƯỚC {@link #publish} và NGOÀI transaction: bộ đếm của {@code RateLimiter} ghi vào DB và sẽ bị rollback cùng {@code publish} mỗi khi một
     * kiểm tra sau đó thất bại (dự án chưa lưu, chữ không hợp lệ...), nên lượt xuất bản lỗi lặp lại không bao giờ chạm hạn mức dù mỗi lần tốn CPU kiểm tra cả dự án.
     */
    void checkPublishRate(UUID studentId) {
        limiter.check(RateLimiter.key("app-publish:student", studentId.toString()), settings.getInt("workshop.publishes_per_hour"), Duration.ofHours(1));
    }

    /**
     * Xuất bản (hay xuất bản lại: link giữ nguyên) dự án ĐÃ LƯU của em. Dự án chưa lưu lần nào thì 409 {@code PROJECT_NOT_SAVED}: app luôn là thứ em đã tự tay lưu, không phải dự án mẫu của giáo viên.
     * Người gọi (controller) đã đòi phụ huynh mở khoá khi {@code visibility = LINK}.
     *
     * @throws ApiException 400 {@code APP_NAME_INVALID}, {@code APP_ICON_INVALID}, {@code APP_TEXT_NOT_ALLOWED}, {@code PROJECT_INVALID}, {@code APP_TOO_MANY_ASSETS}; 403 {@code LINK_PUBLISH_OFF};
     *                      409 {@code PROJECT_NOT_SAVED}; 429 {@code APP_LIMIT} và hạn mức xuất bản; và lỗi khoá học
     */
    @Transactional
    AppPublicationView publish(UUID studentId, UUID centerId, UUID courseId, UUID activityId, String visibility, String rawName, String icon) {
        if (!SELF.equals(visibility) && !LINK.equals(visibility)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "APP_VISIBILITY_INVALID", "Chọn ai được mở app: chỉ mình em hay ai có link.");
        }
        String name = FreeTextPolicy.accept(rawName, 1, 30);
        if (name == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "APP_NAME_INVALID", "Tên app dài 1 đến 30 ký tự, không có số điện thoại, email hay đường dẫn.");
        }
        if (icon == null || !AppIcons.KEYS.contains(icon)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "APP_ICON_INVALID", "Biểu tượng app không có trong danh sách.");
        }
        if (LINK.equals(visibility) && !settings.getBoolean("workshop.link_publish_enabled")) {
            throw new ApiException(HttpStatus.FORBIDDEN, "LINK_PUBLISH_OFF", "Chia sẻ app bằng link chưa được bật. Em vẫn cài được app trên máy của mình.");
        }
        PublishedCourses.AppBuilderContext context = workshop.context(studentId, centerId, courseId, activityId);
        WorkshopStore.Project project = store.find(studentId, centerId, activityId)
                .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "PROJECT_NOT_SAVED", "Em hãy làm và lưu dự án trước khi cài app."));
        // Kiểm lại bằng luật hiện tại: bài có thể đã đổi media hay luật kể từ lần em lưu.
        PublishedCourses.AppProject checked = context.check(project.design(), project.blocks());
        AppTexts.Violation violation = AppTexts.firstViolation(checked.design(), checked.blocks());
        if (violation != null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "APP_TEXT_NOT_ALLOWED",
                    "Chữ trong app (" + violation.where() + ") không được có số điện thoại, email hay đường dẫn. Em sửa rồi cài lại nhé.");
        }
        List<UUID> assets = usedAssets(checked.design(), checked.blocks(), context);
        if (assets.size() > MAX_ASSETS) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "APP_TOO_MANY_ASSETS", "App dùng nhiều hơn " + MAX_ASSETS + " ảnh và âm thanh. Em bớt đi nhé.");
        }
        // Đi lần lượt các lần xuất bản của cùng một em: kiểm trần rồi ghi không bị hai tab vượt qua cùng lúc.
        store.lockPublishing(studentId);
        if (store.countPublications(studentId, centerId, activityId) >= settings.getInt("workshop.max_publications_per_student")) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "APP_LIMIT", "Em đã cài nhiều app rồi. Gỡ bớt một app cũ trước nhé.");
        }
        // Đổi chế độ (cả hai chiều) thì link cũ phải chết. LINK sang SELF: không thì chuyển lại LINK làm sống lại mọi bản sao link bạn bè đã lưu. SELF sang LINK: link SELF có nút sao chép, QR và chia
        // sẻ nên có thể đã tới tay người khác (vô hại khi cần đăng nhập); phụ huynh bật LINK thì chỉ link mới, phụ huynh vừa thấy, mới mở được cho mọi người.
        WorkshopStore.Publication existing = store.findPublication(studentId, centerId, activityId).orElse(null);
        if (existing != null && !existing.visibility().equals(visibility)
                && !store.rotate(existing.id(), existing.generation(), AppTokens.hash(tokens.token(existing.id(), existing.generation() + 1)))) {
            throw new ApiException(HttpStatus.CONFLICT, "APP_CHANGED", "App vừa được đổi ở nơi khác. Tải lại rồi thử nhé.");
        }
        UUID newId = UUID.randomUUID();
        WorkshopStore.Published saved = store.upsertPublication(newId, AppTokens.hash(tokens.token(newId, 1)), studentId, centerId, courseId, activityId, visibility, name, icon,
                checked.design(), checked.blocks(), assets);
        return new AppPublicationView(true, visibility, name, icon, saved.version(), tokens.token(saved.id(), saved.generation()), Instant.now());
    }

    /** Đổi link: link cũ chết ngay. 404 nếu em chưa xuất bản app này. */
    @Transactional
    AppPublicationView rotate(UUID studentId, UUID centerId, UUID courseId, UUID activityId) {
        workshop.context(studentId, centerId, courseId, activityId);
        limiter.check(RateLimiter.key("app-rotate:student", studentId.toString()), settings.getInt("workshop.rotates_per_hour"), Duration.ofHours(1));
        WorkshopStore.Publication current = store.findPublication(studentId, centerId, activityId).orElseThrow(NOT_PUBLISHED);
        String next = tokens.token(current.id(), current.generation() + 1);
        if (!store.rotate(current.id(), current.generation(), AppTokens.hash(next))) {
            throw new ApiException(HttpStatus.CONFLICT, "APP_CHANGED", "App vừa được đổi ở nơi khác. Tải lại rồi thử nhé.");
        }
        return new AppPublicationView(true, current.visibility(), current.name(), current.icon(), current.version(), next, Instant.now());
    }

    /** Gỡ app: link chết, QR và app đã cài trên máy không mở được nữa. Gỡ lần hai là không sao. Không đòi khoá học còn hạn: em luôn gỡ được app của mình. */
    @Transactional
    void unpublish(UUID studentId, UUID centerId, UUID activityId) {
        store.deletePublication(studentId, centerId, activityId);
    }

    // ── Mở app ───────────────────────────────────────────────────────────────

    /** Chính em mở app của mình (SELF hay LINK) ở app học sinh. Khoá học phải còn hạn: app SELF theo quyền học. */
    @Transactional(readOnly = true)
    AppRunView openAsOwner(UUID studentId, UUID centerId, String token) {
        WorkshopStore.Publication publication = byToken(token).filter(p -> p.studentId().equals(studentId) && p.centerId().equals(centerId)).orElseThrow(NOT_FOUND);
        requireEntitled(publication);
        return run(publication, token, "/api/student/apps/");
    }

    /**
     * Ai có link mở (chỉ LINK). Không đòi đăng nhập hay khoá còn hạn: app là thành quả của em. KHÔNG {@code readOnly}: bộ đếm hạn mức ghi vào DB (như mọi chỗ gọi {@code RateLimiter}); các câu đọc còn lại
     * là câu lẻ nên không cần transaction.
     */
    AppRunView openPublic(UUID hostCenterId, String token, String clientKey) {
        limitPublic(clientKey);
        return run(publicPublication(hostCenterId, token), token, "/api/public/apps/");
    }

    AppMeta meta(UUID hostCenterId, String token, String clientKey) {
        // Một lần mở app gọi meta hai lần (trang và manifest, từ máy chủ web) cùng một lần đọc bản chụp: dùng bộ đếm cao của ảnh để cả lớp chung một IP không hết hạn mức.
        limitPublicMedia(clientKey);
        WorkshopStore.Publication publication = byToken(token).filter(p -> p.centerId().equals(hostCenterId)).filter(this::centerActive).filter(this::linkAllowed).orElseThrow(NOT_FOUND);
        return new AppMeta(publication.name(), publication.icon());
    }

    /** Mở file ảnh, âm thanh của app cho chính em (SELF hay LINK). Người gọi PHẢI đóng luồng. */
    AppMedia mediaAsOwner(UUID studentId, UUID centerId, String token, UUID mediaId) {
        WorkshopStore.Publication publication = byToken(token).filter(p -> p.studentId().equals(studentId) && p.centerId().equals(centerId)).orElseThrow(NOT_FOUND);
        requireEntitled(publication);
        return media(publication, mediaId, false);
    }

    AppMedia mediaPublic(UUID hostCenterId, String token, UUID mediaId, String clientKey) {
        limitPublicMedia(clientKey);
        return media(publicPublication(hostCenterId, token), mediaId, true);
    }

    // ── Giáo viên ────────────────────────────────────────────────────────────

    List<WorkshopStore.PublicationEntry> listForCenter(UUID centerId) {
        return store.publicationsOfCenter(centerId, ADMIN_LIST_LIMIT);
    }

    /** Chủ trung tâm gỡ một app (có nhật ký). Id của trung tâm khác là 404 như chưa có. */
    @Transactional
    void takeDown(UUID centerId, UUID staffId, UUID publicationId) {
        UUID activityId = store.deletePublicationOfCenter(centerId, publicationId).orElseThrow(NOT_FOUND);
        audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "workshop.app_takedown", "app_publication", publicationId.toString(), Map.of("activityId", activityId.toString()));
    }

    // ── Chi tiết ─────────────────────────────────────────────────────────────

    private AppPublicationView view(WorkshopStore.Publication p) {
        return new AppPublicationView(true, p.visibility(), p.name(), p.icon(), p.version(), tokens.token(p.id(), p.generation()), p.updatedAt());
    }

    private java.util.Optional<WorkshopStore.Publication> byToken(String token) {
        if (token == null || !AppTokens.TOKEN.matcher(token).matches()) {
            return java.util.Optional.empty();
        }
        return store.findPublicationByHash(AppTokens.hash(token));
    }

    /** Link công khai: chỉ LINK, đúng host của trung tâm chủ, trung tâm còn hoạt động. Mọi lý do khác là cùng 404. */
    private WorkshopStore.Publication publicPublication(UUID hostCenterId, String token) {
        return byToken(token).filter(p -> LINK.equals(p.visibility()) && p.centerId().equals(hostCenterId)).filter(this::centerActive).filter(this::linkAllowed).orElseThrow(NOT_FOUND);
    }

    /** Công tắc nền tảng là nút dừng khẩn: tắt thì mọi app LINK đã xuất bản ngừng mở được ngay (app SELF không bị ảnh hưởng). */
    private boolean linkAllowed(WorkshopStore.Publication p) {
        return !LINK.equals(p.visibility()) || settings.getBoolean("workshop.link_publish_enabled");
    }

    private boolean centerActive(WorkshopStore.Publication p) {
        return centers.findById(p.centerId()).map(CenterLookup.CenterRef::active).orElse(false);
    }

    private void limitPublic(String clientKey) {
        limiter.check(RateLimiter.key("app-public:ip", clientKey), settings.getInt("workshop.public_reads_per_minute"), Duration.ofMinutes(1));
    }

    /** Ảnh và âm thanh có bộ đếm riêng và cao hơn: một lần mở app tải tới 20 file, và cả lớp học thường chung một IP. Ảnh cũng đã được cache immutable. */
    private void limitPublicMedia(String clientKey) {
        limiter.check(RateLimiter.key("app-public-media:ip", clientKey), settings.getInt("workshop.public_media_reads_per_minute"), Duration.ofMinutes(1));
    }

    private void requireEntitled(WorkshopStore.Publication p) {
        StudentEnrollments.Entitlement entitlement = enrollments.find(p.studentId(), p.centerId(), p.courseId()).orElseThrow(NOT_FOUND);
        if (!entitlement.activeAt(Instant.now())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ENROLLMENT_EXPIRED", "Khoá học đã hết hạn. Nhập mã mới để mở app này.");
        }
    }

    private AppRunView run(WorkshopStore.Publication p, String token, String mediaBase) {
        Map<UUID, PublishedCourses.MediaRef> refs = published.mediaRefs(p.courseId(), p.assetIds());
        List<AppRunAsset> assets = new ArrayList<>();
        for (UUID id : p.assetIds()) {
            PublishedCourses.MediaRef ref = refs.get(id);
            if (ref != null) {
                assets.add(new AppRunAsset(id.toString(), ref.contentType().startsWith("audio/") ? "AUDIO" : "IMAGE", mediaBase + token + "/media/" + id));
            }
        }
        return new AppRunView(p.visibility(), p.name(), p.icon(), p.version(), p.design(), p.blocks(), assets, parentSettings.sensorsEnabled(p.studentId()));
    }

    /** Chỉ media đã chụp lúc xuất bản: id khác (kể cả media khác của cùng bài) là 404. */
    private AppMedia media(WorkshopStore.Publication p, UUID mediaId, boolean shareable) {
        if (!p.assetIds().contains(mediaId)) {
            throw NOT_FOUND.get();
        }
        PublishedCourses.MediaRef ref = published.mediaRefs(p.courseId(), List.of(mediaId)).get(mediaId);
        if (ref == null) {
            throw NOT_FOUND.get();
        }
        InputStream stream = storage.openPrivate(ref.storageKey()).orElseThrow(NOT_FOUND);
        return new AppMedia(stream, ref.contentType(), ref.sizeBytes(), shareable);
    }

    /**
     * Media của bài mà dự án THỰC SỰ dùng, theo thứ tự ổn định: id có trong thiết kế (thuộc tính {@code Picture}, {@code Source}) HOẶC trong khối (khối {@code set_prop} đặt ảnh hay âm thanh lúc chạy;
     * {@code AppProjects} chỉ nhận id nằm trong danh sách media của bài).
     */
    static List<UUID> usedAssets(JsonNode design, JsonNode blocks, PublishedCourses.AppBuilderContext context) {
        String text = design.toString() + blocks.toString();
        Set<String> used = new LinkedHashSet<>();
        for (String id : context.imageIds()) {
            if (text.contains(id)) {
                used.add(id);
            }
        }
        for (String id : context.audioIds()) {
            if (text.contains(id)) {
                used.add(id);
            }
        }
        return used.stream().map(UUID::fromString).sorted().toList();
    }

    private static final java.util.function.Supplier<ApiException> NOT_FOUND = () -> new ApiException(HttpStatus.NOT_FOUND, "APP_NOT_FOUND", "Không tìm thấy app này.");
    private static final java.util.function.Supplier<ApiException> NOT_PUBLISHED = () -> new ApiException(HttpStatus.NOT_FOUND, "APP_NOT_PUBLISHED", "Em chưa cài app này.");
}
