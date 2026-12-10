package com.moovpark.moovapp.workshop.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.code.StudentEnrollments;
import com.moovpark.moovapp.content.JrInspector;
import com.moovpark.moovapp.content.PublishedCourses;
import com.moovpark.moovapp.content.Sb3Inspector;
import com.moovpark.moovapp.learning.StudentCards;
import com.moovpark.moovapp.learning.StudentLanguages;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.text.FreeTextPolicy;
import com.moovpark.moovapp.storage.FileStorage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Phòng trưng bày (G1, Nhóm 10): em gửi MỘT dự án đã lưu (Xưởng App, Sân khấu Khối, Sân khấu Bé) của một bài lên phòng trưng bày của trung tâm mình, giáo viên duyệt thì các bạn cùng trung tâm mới thấy
 * và chạy thử được; bạn chỉ thả cảm xúc (khoá trong {@link #EMOJIS}) hay báo cáo. Mục là BẢN CHỤP lúc gửi: APP chụp thiết kế và khối (cùng luật {@code AppBuilderContext.check} và cùng quét chữ
 * {@link AppTexts} với việc cài app), STAGE và JR kiểm lại file ({@link Sb3Inspector}, {@link JrInspector}) rồi sao sang một key MỚI ở bucket riêng tư.
 *
 * <p>Dữ liệu của trẻ em: người xem chỉ thấy BIỆT DANH (em chưa đặt hay đã ẩn khỏi bảng xếp hạng thì nhãn trung tính), không bao giờ tên thật, id, hay liên hệ. Mọi lý do không xem được một mục (trung tâm
 * khác, chờ duyệt của bạn, đã ẩn, đã xoá, id lạ) đều là cùng một 404 {@code SHOWCASE_NOT_FOUND}. Công tắc {@code showcase.enabled} (mặc định tắt) là NÚT DỪNG KHẨN: tắt thì mọi endpoint của em trả 403
 * {@code SHOWCASE_OFF} (trừ xoá mục của chính em) và mục đã duyệt không còn được phát; giáo viên vẫn xem hàng chờ, ẩn và xoá được.</p>
 *
 * <p>{@code RateLimiter} GHI vào DB: không gọi nó trong phương thức {@code @Transactional(readOnly = true)}; lớp này không có phương thức chỉ đọc.</p>
 */
@Service
class ShowcaseService {

    private static final Logger log = LoggerFactory.getLogger(ShowcaseService.class);

    /** Khoá cảm xúc cho phép (lưu khoá, không lưu emoji: web chọn hình). */
    static final Set<String> EMOJIS = Set.of("LIKE", "LOVE", "WOW", "CLAP", "STAR");
    static final Set<String> REASONS = Set.of("OTHER", "CONTACT", "UNKIND", "COPY");
    static final Set<String> KINDS = Set.of("STAGE", "APP", "JR");
    static final String APPROVED = "APPROVED";
    static final String ADMIN_STATUSES = "PENDING, APPROVED, HIDDEN hay ALL";
    /** Nhãn cho em chưa có biệt danh (hay ẩn khỏi bảng xếp hạng): không bao giờ rơi về tên thật. */
    static final String NEUTRAL_AUTHOR = "Bạn nhỏ";
    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final int MAX_PAGE = 10_000;
    /** File cũ giữ thêm chừng này phút sau khi bị thay (gửi lại), để lượt tải đang chạy xong. */
    private static final int REPLACED_GRACE_MINUTES = 10;
    /** Giá trị `visibility` của {@code AppRunView} khi phát một mục trưng bày (app đã cài là SELF hay LINK). */
    private static final String PUBLIC_VIEW = "SHOWCASE";

    /** Một mục cho bạn xem: KHÔNG có bản chụp, id học sinh hay tên thật. {@code mine}: mục của chính người hỏi. {@code status} luôn APPROVED với mục của bạn. */
    record ShowcaseItem(UUID id, String kind, String title, String author, int likeCount, int remixCount, String myReaction, boolean mine, String status, Instant createdAt) {
    }

    record ShowcaseItemPage(List<ShowcaseItem> items, int page, int size, long total) {
    }

    /** Mục của chính em, mọi trạng thái. {@code hidden}: đang bị ẩn (em không được biết ai báo cáo hay vì sao). */
    record ShowcaseMine(UUID id, String kind, String title, String status, boolean hidden, int likeCount, int remixCount, UUID courseId, UUID activityId, Instant createdAt) {
    }

    /** Một dòng cho giáo viên: biệt danh (không tên thật), số báo cáo và cảm xúc, KHÔNG có bản chụp. */
    record ShowcaseAdminEntry(UUID id, String kind, String title, String status, String hiddenReason, String nickname, int reportCount, int likeCount, UUID activityId, Instant createdAt,
                              Instant approvedAt) {
    }

    record ShowcaseAdminPage(List<ShowcaseAdminEntry> items, int page, int size, long total) {
    }

    /** Một bài em có thể gửi lên phòng trưng bày. {@code saved}: em đã lưu dự án của bài (chưa lưu thì gửi sẽ bị 409 {@code PROJECT_NOT_SAVED}). */
    record ShowcaseSubmittable(UUID courseId, String courseTitle, UUID activityId, String title, String kind, boolean saved) {
    }

    /** File STAGE hay JR để phát, kèm tên tải do server đặt. Người gọi PHẢI đóng luồng. */
    record ShowcaseFile(StageProjectService.ProjectFile file, String filename) {
    }

    private final ShowcaseStore store;
    private final WorkshopStore workshopStore;
    private final StageProjectStore stageStore;
    private final JrProjectStore jrStore;
    private final PublishedCourses published;
    private final StudentEnrollments enrollments;
    private final StudentLanguages languages;
    private final StudentCards cards;
    private final PlatformSettings settings;
    private final RateLimiter limiter;
    private final FileStorage storage;
    private final AuditLog audit;
    private final ObjectMapper json;

    ShowcaseService(ShowcaseStore store, WorkshopStore workshopStore, StageProjectStore stageStore, JrProjectStore jrStore, PublishedCourses published, StudentEnrollments enrollments,
                    StudentLanguages languages, StudentCards cards, PlatformSettings settings, RateLimiter limiter, FileStorage storage, AuditLog audit, ObjectMapper json) {
        this.store = store;
        this.workshopStore = workshopStore;
        this.stageStore = stageStore;
        this.jrStore = jrStore;
        this.published = published;
        this.enrollments = enrollments;
        this.languages = languages;
        this.cards = cards;
        this.settings = settings;
        this.limiter = limiter;
        this.storage = storage;
        this.audit = audit;
        this.json = json;
    }

    // ── Cổng chung ───────────────────────────────────────────────────────────

    /** Công tắc nền tảng: tắt là 403 {@code SHOWCASE_OFF}. */
    private void requireOn() {
        if (!settings.getBoolean("showcase.enabled")) {
            throw new ApiException(HttpStatus.FORBIDDEN, "SHOWCASE_OFF", "Phòng trưng bày đang đóng.");
        }
    }

    /** Em phải còn ít nhất một khoá trong hạn ở trung tâm này (như Xưởng App: khoá hết hạn thì không vào phòng trưng bày). */
    private void requireLearner(UUID studentId, UUID centerId) {
        Instant now = Instant.now();
        if (enrollments.list(studentId, centerId).stream().noneMatch(e -> e.activeAt(now))) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ENROLLMENT_EXPIRED", "Khoá học đã hết hạn. Nhập mã mới để vào phòng trưng bày.");
        }
    }

    void studentGate(UUID studentId, UUID centerId) {
        requireOn();
        requireLearner(studentId, centerId);
    }

    /** Mục em được xem: ĐÃ DUYỆT ở trung tâm này, hay của chính em ở mọi trạng thái. Mọi trường hợp khác là cùng một 404. */
    private ShowcaseStore.Meta visible(UUID id, UUID studentId, UUID centerId) {
        return store.meta(id, studentId).filter(m -> m.centerId().equals(centerId) && (APPROVED.equals(m.status()) || m.studentId().equals(studentId))).orElseThrow(NOT_FOUND);
    }

    // ── Em gửi ───────────────────────────────────────────────────────────────

    /**
     * Gửi (hay gửi lại: thay bản chụp, về chờ duyệt, xoá cảm xúc và báo cáo) dự án ĐÃ LƯU của em cho bài này. Loại mục do loại bài quyết định. Dự án chưa lưu lần nào là 409 {@code PROJECT_NOT_SAVED}
     * (mục luôn là thứ em đã tự tay lưu, không phải dự án mẫu của giáo viên). Hạn mức mỗi giờ tính trên MỌI lượt gọi qua công tắc (kể cả lượt lỗi), vì việc kiểm cả dự án và sao file tốn CPU và băng thông.
     *
     * @throws ApiException 400 {@code SHOWCASE_TITLE_INVALID}, {@code APP_TEXT_NOT_ALLOWED}, {@code PROJECT_INVALID}, {@code APP_TOO_MANY_ASSETS}, {@code SHOWCASE_PROJECT_INVALID}; 403 {@code SHOWCASE_OFF},
     *                      {@code ENROLLMENT_EXPIRED}; 404 {@code COURSE_NOT_FOUND}, {@code ACTIVITY_NOT_FOUND}; 409 {@code PROJECT_NOT_SAVED}; 429 {@code SHOWCASE_LIMIT} và hạn mức gửi
     */
    ShowcaseMine submit(UUID studentId, UUID centerId, UUID courseId, UUID activityId, String rawTitle) {
        requireOn();
        // Ngay sau công tắc và TRƯỚC mọi việc tốn công (tra khoá, kiểm tên, đọc dự án): lượt lỗi cũng tính vào hạn mức.
        limiter.check(RateLimiter.key("showcase-submit:student", studentId.toString()), settings.getInt("showcase.submits_per_hour"), Duration.ofHours(1));
        StudentEnrollments.Entitlement entitlement = enrollments.find(studentId, centerId, courseId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Không tìm thấy khoá học."));
        if (!entitlement.activeAt(Instant.now())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ENROLLMENT_EXPIRED", "Khoá học đã hết hạn. Nhập mã mới để vào phòng trưng bày.");
        }
        String title = FreeTextPolicy.accept(rawTitle, 1, 40);
        if (title == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "SHOWCASE_TITLE_INVALID", "Tên tác phẩm dài 1 đến 40 ký tự, không có số điện thoại, email hay đường dẫn.");
        }
        int max = settings.getInt("showcase.max_items_per_student");
        String lang = languages.of(centerId, studentId, courseId, entitlement.language());
        PublishedCourses.AppBuilderContext app = published.appBuilderContext(centerId, courseId, activityId, lang).filter(c -> !"EXAM".equals(c.lessonKind())).orElse(null);
        String kind;
        if (app != null) {
            kind = "APP";
        } else if (published.stageContext(centerId, courseId, activityId).filter(c -> !"EXAM".equals(c.lessonKind())).isPresent()) {
            kind = "STAGE";
        } else if (published.jrContext(centerId, courseId, activityId).filter(c -> !"EXAM".equals(c.lessonKind())).isPresent()) {
            kind = "JR";
        } else {
            throw new ApiException(HttpStatus.NOT_FOUND, "ACTIVITY_NOT_FOUND", "Không tìm thấy bài tập có thể trưng bày.");
        }
        // Kiểm trần SỚM (trước khi kiểm cả dự án và sao file); kiểm lại trong transaction dưới khoá tư vấn của em để hai tab không vượt trần.
        if (store.count(studentId, centerId, activityId) >= max) {
            throw limit();
        }
        ShowcaseStore.Submitted submitted = switch (kind) {
            case "APP" -> submitApp(app, studentId, centerId, courseId, activityId, title, max);
            case "STAGE" -> submitFile("STAGE", studentId, centerId, courseId, activityId, title, max);
            default -> submitFile("JR", studentId, centerId, courseId, activityId, title, max);
        };
        return store.mine(studentId, centerId).stream().filter(r -> r.id().equals(submitted.id())).findFirst().map(ShowcaseService::mine).orElseThrow(NOT_FOUND);
    }

    private ShowcaseStore.Submitted submitApp(PublishedCourses.AppBuilderContext context, UUID studentId, UUID centerId, UUID courseId, UUID activityId, String title, int max) {
        WorkshopStore.Project project = workshopStore.find(studentId, centerId, activityId)
                .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "PROJECT_NOT_SAVED", "Em hãy làm và lưu dự án trước khi gửi lên phòng trưng bày."));
        // Kiểm lại bằng luật hiện tại (bài có thể đã đổi media hay luật kể từ lần em lưu) và quét MỌI chữ như khi cài app: phòng trưng bày cho cả trung tâm xem.
        PublishedCourses.AppProject checked = context.check(project.design(), project.blocks());
        AppTexts.Violation violation = AppTexts.firstViolation(checked.design(), checked.blocks());
        if (violation != null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "APP_TEXT_NOT_ALLOWED",
                    "Chữ trong dự án (" + violation.where() + ") không được có số điện thoại, email hay đường dẫn. Em sửa rồi gửi lại nhé.");
        }
        List<UUID> assets = AppPublicationService.usedAssets(checked.design(), checked.blocks(), context);
        if (assets.size() > AppPublicationService.MAX_ASSETS) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "APP_TOO_MANY_ASSETS", "Dự án dùng nhiều hơn " + AppPublicationService.MAX_ASSETS + " ảnh và âm thanh. Em bớt đi nhé.");
        }
        return store.submit(UUID.randomUUID(), studentId, centerId, "APP", courseId, activityId, title, max, checked.design(), checked.blocks(), assets, null, null, null, REPLACED_GRACE_MINUTES)
                .orElseThrow(ShowcaseService::limit);
    }

    /** Trần cứng của file Sân khấu Khối (cùng số với trần của `stage.max_project_bytes` ở `SettingValidator`). */
    private static final long STAGE_HARD_MAX_BYTES = 10L * 1024 * 1024;

    /** STAGE hay JR: đọc file đã lưu của em, kiểm lại, sao sang key mới (dấu mồ côi TRƯỚC, đưa file lên NGOÀI transaction, rồi MỘT transaction đổi dòng) như {@code StageProjectService.save}. */
    private ShowcaseStore.Submitted submitFile(String kind, UUID studentId, UUID centerId, UUID courseId, UUID activityId, String title, int max) {
        boolean stage = "STAGE".equals(kind);
        String sourceKey;
        if (stage) {
            sourceKey = stageStore.find(studentId, centerId, activityId).map(StageProjectStore.Project::storageKey).orElse(null);
        } else {
            sourceKey = jrStore.find(studentId, centerId, activityId).map(JrProjectStore.Project::storageKey).orElse(null);
        }
        ApiException notSaved = new ApiException(HttpStatus.CONFLICT, "PROJECT_NOT_SAVED", "Em hãy làm và lưu dự án trước khi gửi lên phòng trưng bày.");
        if (sourceKey == null) {
            throw notSaved;
        }
        // Trần CỨNG của loại file, không phải setting hiện tại: dự án đã lưu hợp lệ lúc lưu, Moov admin hạ setting sau đó không được làm nó không gửi được.
        long limit = stage ? STAGE_HARD_MAX_BYTES : JrInspector.MAX_BYTES;
        byte[] bytes;
        try (InputStream in = storage.openPrivate(sourceKey).orElseThrow(() -> notSaved)) {
            bytes = in.readNBytes((int) limit + 1);
        } catch (IOException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "SHOWCASE_PROJECT_INVALID", "Không đọc được dự án.");
        }
        if (bytes.length == 0 || bytes.length > limit) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "SHOWCASE_PROJECT_INVALID", "Dự án không hợp lệ.");
        }
        JsonNode facts;
        try {
            facts = stage ? json.valueToTree(Sb3Inspector.inspect(new ByteArrayInputStream(bytes), bytes.length)) : json.valueToTree(JrInspector.inspect(bytes));
        } catch (Sb3Inspector.Invalid | JrInspector.Invalid e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "SHOWCASE_PROJECT_INVALID", e.getMessage());
        }
        UUID newId = UUID.randomUUID();
        String key = "centers/" + centerId + "/showcase/" + newId + (stage ? ".sb3" : ".json");
        store.expectFile(key);
        storage.putPrivate(key, new ByteArrayInputStream(bytes), bytes.length, "application/octet-stream");
        // Lỗi ném ra từ đây (đứt kết nối lúc commit...): KHÔNG xoá file vì không biết dòng đã commit chưa. Dấu vẫn còn, StageFileJanitor chỉ xoá khi không dòng nào giữ key.
        java.util.Optional<ShowcaseStore.Submitted> submitted = store.submit(newId, studentId, centerId, kind, courseId, activityId, title, max, null, null, List.of(), key, (long) bytes.length, facts,
                REPLACED_GRACE_MINUTES);
        if (submitted.isEmpty()) {
            // Vượt trần (hai tab): file vừa đưa lên không có chủ, xoá ngay; lỗi xoá thì để janitor.
            try {
                storage.deletePrivate(key);
                store.forget(key);
            } catch (RuntimeException e) {
                log.warn("Không xoá được bản sao của lần gửi bị từ chối", e);
            }
            throw limit();
        }
        return submitted.get();
    }

    /**
     * Các bài em gửi được: bài Xưởng App, Sân khấu Khối, Sân khấu Bé (trừ bài thi) ở các khoá CÒN HẠN của em, kèm cờ đã lưu dự án. Cổng như mọi endpoint của phòng (công tắc, khoá còn hạn), KHÔNG qua cổng
     * "máy đang học": màn "Chia sẻ dự án" mở không được giành chỗ học của máy khác (khác với {@code /api/student/courses}). Tên bài và khoá theo ngôn ngữ em đã chọn cho khoá đó.
     */
    List<ShowcaseSubmittable> submittable(UUID studentId, UUID centerId) {
        studentGate(studentId, centerId);
        Instant now = Instant.now();
        Map<UUID, StudentEnrollments.Entitlement> active = new java.util.LinkedHashMap<>();
        for (StudentEnrollments.Entitlement e : enrollments.list(studentId, centerId)) {
            if (e.activeAt(now)) {
                active.putIfAbsent(e.courseId(), e);
            }
        }
        Map<UUID, PublishedCourses.Outline> outlines = published.outlines(centerId, active.keySet(), course -> languages.of(centerId, studentId, course, active.get(course).language()));
        java.util.Set<UUID> savedApps = workshopStore.savedActivities(studentId, centerId);
        java.util.Set<UUID> savedStages = stageStore.savedActivities(studentId, centerId);
        java.util.Set<UUID> savedJrs = jrStore.savedActivities(studentId, centerId);
        List<ShowcaseSubmittable> out = new ArrayList<>();
        for (Map.Entry<UUID, PublishedCourses.Outline> entry : outlines.entrySet()) {
            PublishedCourses.Outline outline = entry.getValue();
            for (PublishedCourses.ModuleOutline module : outline.modules()) {
                for (PublishedCourses.LessonOutline lesson : module.lessons()) {
                    if ("EXAM".equals(lesson.kind())) {
                        continue;
                    }
                    for (PublishedCourses.ActivityOutline activity : lesson.activities()) {
                        String kind = switch (activity.type()) {
                            case "APP_BUILDER" -> "APP";
                            case "BLOCK_STAGE" -> "STAGE";
                            case "BLOCK_JR" -> "JR";
                            default -> null;
                        };
                        if (kind == null) {
                            continue;
                        }
                        boolean saved = switch (kind) {
                            case "APP" -> savedApps.contains(activity.id());
                            case "STAGE" -> savedStages.contains(activity.id());
                            default -> savedJrs.contains(activity.id());
                        };
                        out.add(new ShowcaseSubmittable(entry.getKey(), outline.title(), activity.id(), activity.title(), kind, saved));
                    }
                }
            }
        }
        return out;
    }

    // ── Em xem ───────────────────────────────────────────────────────────────

    /** Mục ĐÃ DUYỆT của trung tâm này, mới nhất trước. KHÔNG có bản chụp. */
    ShowcaseItemPage list(UUID studentId, UUID centerId, String kind, int page, int size) {
        studentGate(studentId, centerId);
        if (kind != null && !KINDS.contains(kind)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "SHOWCASE_KIND_INVALID", "Loại tác phẩm chỉ có STAGE, APP hay JR.");
        }
        int boundedPage = Math.min(Math.max(page, 0), MAX_PAGE);
        int boundedSize = size(size);
        ShowcaseStore.Page rows = store.approved(centerId, studentId, kind, boundedSize, boundedPage * boundedSize);
        Map<UUID, String> authors = authors(centerId, rows.rows().stream().map(ShowcaseStore.Row::studentId).distinct().toList());
        List<ShowcaseItem> items = new ArrayList<>();
        for (ShowcaseStore.Row r : rows.rows()) {
            items.add(new ShowcaseItem(r.id(), r.kind(), r.title(), authors.getOrDefault(r.studentId(), NEUTRAL_AUTHOR), r.likeCount(), r.remixCount(), r.myReaction(), r.studentId().equals(studentId), r.status(), r.createdAt()));
        }
        return new ShowcaseItemPage(items, boundedPage, boundedSize, rows.total());
    }

    /** Mục của chính em ở trung tâm này, mọi trạng thái. */
    List<ShowcaseMine> mine(UUID studentId, UUID centerId) {
        studentGate(studentId, centerId);
        return store.mine(studentId, centerId).stream().map(ShowcaseService::mine).toList();
    }

    ShowcaseItem get(UUID studentId, UUID centerId, UUID id) {
        studentGate(studentId, centerId);
        ShowcaseStore.Meta m = visible(id, studentId, centerId);
        String author = authors(centerId, List.of(m.studentId())).getOrDefault(m.studentId(), NEUTRAL_AUTHOR);
        return new ShowcaseItem(m.id(), m.kind(), m.title(), author, m.likeCount(), m.remixCount(), m.myReaction(), m.studentId().equals(studentId), m.status(), m.createdAt());
    }

    /** Chạy thử mục APP: cùng dạng với app đã cài ({@code AppRunView}, không biệt danh, không id học sinh); media trỏ vào đường media của phòng trưng bày. */
    AppPublicationService.AppRunView run(UUID studentId, UUID centerId, UUID id) {
        studentGate(studentId, centerId);
        return appRun(visible(id, studentId, centerId), "/api/student/showcase/items/");
    }

    AppPublicationService.AppMedia media(UUID studentId, UUID centerId, UUID id, UUID mediaId) {
        studentGate(studentId, centerId);
        return appMedia(visible(id, studentId, centerId), mediaId);
    }

    /** Tải file mục STAGE hay JR. Người gọi PHẢI đóng luồng. */
    ShowcaseFile file(UUID studentId, UUID centerId, UUID id) {
        studentGate(studentId, centerId);
        return openFile(visible(id, studentId, centerId));
    }

    // ── Cảm xúc và báo cáo ───────────────────────────────────────────────────

    /** Thả hay đổi cảm xúc (mỗi em một cảm xúc cho mỗi mục). Mục của chính em thì 403 {@code SHOWCASE_OWN_ITEM}. */
    void react(UUID studentId, UUID centerId, UUID id, String emoji) {
        studentGate(studentId, centerId);
        if (emoji == null || !EMOJIS.contains(emoji)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "SHOWCASE_EMOJI_INVALID", "Cảm xúc không có trong danh sách.");
        }
        limitReactions(studentId);
        ShowcaseStore.Meta m = visible(id, studentId, centerId);
        if (m.studentId().equals(studentId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "SHOWCASE_OWN_ITEM", "Em không thả cảm xúc cho tác phẩm của chính mình.");
        }
        if (!store.react(id, centerId, studentId, emoji)) {
            throw NOT_FOUND.get();
        }
    }

    /** Bỏ cảm xúc của em (không có thì thôi). Chỉ đụng dòng của chính em nên không cần biết mục có hiện hay không. */
    void unreact(UUID studentId, UUID centerId, UUID id) {
        studentGate(studentId, centerId);
        limitReactions(studentId);
        store.unreact(id, studentId);
    }

    /** Báo cáo (mỗi em một lần cho mỗi mục, báo lại là không sao). Đủ {@code showcase.report_hide_threshold} em thì mục tự ẩn. */
    void report(UUID studentId, UUID centerId, UUID id, String reason) {
        studentGate(studentId, centerId);
        if (reason == null || !REASONS.contains(reason)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "SHOWCASE_REASON_INVALID", "Lý do báo cáo không có trong danh sách.");
        }
        limiter.check(RateLimiter.key("showcase-report:student", studentId.toString()), settings.getInt("showcase.reports_per_hour"), Duration.ofHours(1));
        ShowcaseStore.Meta m = visible(id, studentId, centerId);
        if (m.studentId().equals(studentId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "SHOWCASE_OWN_ITEM", "Em không báo cáo tác phẩm của chính mình.");
        }
        if (!store.report(id, centerId, studentId, reason, settings.getInt("showcase.report_hide_threshold"))) {
            throw NOT_FOUND.get();
        }
    }

    /** Em xoá mục của mình: LUÔN được, kể cả khi công tắc tắt hay khoá hết hạn (như gỡ app). Không có hay của bạn thì cũng 204: không lộ mục nào tồn tại. */
    void deleteOwn(UUID studentId, UUID centerId, UUID id) {
        store.deleteOwn(id, centerId, studentId);
    }

    // ── Giáo viên ────────────────────────────────────────────────────────────

    /** Hàng chờ và danh sách của trung tâm (không đòi công tắc: giáo viên vẫn thấy khi phòng đóng). {@code status} null hay rỗng là PENDING, {@code ALL} là mọi trạng thái. */
    ShowcaseAdminPage adminList(UUID centerId, String status, int page, int size) {
        String effective = status == null || status.isBlank() ? "PENDING" : status;
        if (!"ALL".equals(effective) && !Set.of("PENDING", APPROVED, "HIDDEN").contains(effective)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "SHOWCASE_STATUS_INVALID", "Trạng thái chỉ có " + ADMIN_STATUSES + ".");
        }
        int boundedPage = Math.min(Math.max(page, 0), MAX_PAGE);
        int boundedSize = size(size);
        ShowcaseStore.Page rows = store.ofCenter(centerId, "ALL".equals(effective) ? null : effective, boundedSize, boundedPage * boundedSize);
        Map<UUID, StudentCards.Card> names = cards.cards(centerId, rows.rows().stream().map(ShowcaseStore.Row::studentId).distinct().toList());
        List<ShowcaseAdminEntry> items = rows.rows().stream().map(r -> new ShowcaseAdminEntry(r.id(), r.kind(), r.title(), r.status(), r.hiddenReason(),
                names.get(r.studentId()) == null ? null : names.get(r.studentId()).nickname(), r.reportCount(), r.likeCount(), r.activityId(), r.createdAt(), r.approvedAt())).toList();
        return new ShowcaseAdminPage(items, boundedPage, boundedSize, rows.total());
    }

    /** Xem trước để duyệt (mọi trạng thái). Đòi công tắc bật như mọi nơi phát dự án của em. */
    AppPublicationService.AppRunView adminRun(UUID centerId, UUID id) {
        requireOn();
        return appRun(adminMeta(centerId, id), "/api/admin/showcase/");
    }

    AppPublicationService.AppMedia adminMedia(UUID centerId, UUID id, UUID mediaId) {
        requireOn();
        return appMedia(adminMeta(centerId, id), mediaId);
    }

    ShowcaseFile adminFile(UUID centerId, UUID id) {
        requireOn();
        return openFile(adminMeta(centerId, id));
    }

    /** Duyệt (PENDING hay HIDDEN sang APPROVED), ghi nhật ký. Duyệt rồi thì không làm gì và không ghi lại. */
    @Transactional
    void approve(UUID centerId, UUID staffId, UUID id) {
        requireOn();
        ShowcaseStore.Meta m = adminMeta(centerId, id);
        if (store.approve(id, centerId, staffId) > 0) {
            audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "workshop.showcase_approve", "showcase_item", id.toString(), Map.of("kind", m.kind(), "activityId", m.activityId().toString(), "from", m.status()));
        }
    }

    /** Ẩn (không phải xoá: em vẫn thấy mục của mình ở trạng thái ẩn), ghi nhật ký. Ẩn rồi do giáo viên thì không làm gì. Không đòi công tắc. */
    @Transactional
    void hide(UUID centerId, UUID staffId, UUID id) {
        ShowcaseStore.Meta m = adminMeta(centerId, id);
        if (store.hide(id, centerId) > 0) {
            audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "workshop.showcase_hide", "showcase_item", id.toString(), Map.of("kind", m.kind(), "activityId", m.activityId().toString(), "from", m.status()));
        }
    }

    /** Xoá hẳn một mục (file STAGE, JR đi vào bảng dọn nhờ trigger), ghi nhật ký. Không đòi công tắc. */
    @Transactional
    void adminDelete(UUID centerId, UUID staffId, UUID id) {
        ShowcaseStore.Meta m = adminMeta(centerId, id);
        if (!store.deleteOfCenter(id, centerId)) {
            throw NOT_FOUND.get();
        }
        audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "workshop.showcase_delete", "showcase_item", id.toString(), Map.of("kind", m.kind(), "activityId", m.activityId().toString(), "status", m.status()));
    }

    // ── Chi tiết ─────────────────────────────────────────────────────────────

    private ShowcaseStore.Meta adminMeta(UUID centerId, UUID id) {
        return store.meta(id, null).filter(m -> m.centerId().equals(centerId)).orElseThrow(NOT_FOUND);
    }

    private int size(int requested) {
        int max = Math.max(1, settings.getInt("showcase.page_size_max"));
        return Math.min(requested <= 0 ? DEFAULT_PAGE_SIZE : requested, max);
    }

    private void limitReactions(UUID studentId) {
        limiter.check(RateLimiter.key("showcase-react:student", studentId.toString()), settings.getInt("showcase.reactions_per_minute"), Duration.ofMinutes(1));
    }

    /** Biệt danh của các em (một câu SELECT). Em chưa đặt biệt danh hay đã ẩn khỏi bảng xếp hạng thì vắng: người gọi dùng nhãn trung tính. */
    Map<UUID, String> authors(UUID centerId, List<UUID> studentIds) {
        Map<UUID, String> out = new java.util.HashMap<>();
        cards.cards(centerId, studentIds).forEach((id, card) -> {
            if (card.nickname() != null && !card.hidden()) {
                out.put(id, card.nickname());
            }
        });
        return out;
    }

    private AppPublicationService.AppRunView appRun(ShowcaseStore.Meta meta, String base) {
        if (!"APP".equals(meta.kind())) {
            throw NOT_FOUND.get();
        }
        ShowcaseStore.AppSnapshot snapshot = store.appSnapshot(meta.id()).orElseThrow(NOT_FOUND);
        Map<UUID, PublishedCourses.MediaRef> refs = published.mediaRefs(snapshot.courseId(), snapshot.assetIds());
        List<AppPublicationService.AppRunAsset> assets = new ArrayList<>();
        for (UUID assetId : snapshot.assetIds()) {
            PublishedCourses.MediaRef ref = refs.get(assetId);
            if (ref != null) {
                assets.add(new AppPublicationService.AppRunAsset(assetId.toString(), ref.contentType().startsWith("audio/") ? "AUDIO" : "IMAGE", base + meta.id() + "/media/" + assetId));
            }
        }
        // Cùng dạng AppRunView với app đã cài: visibility là "SHOWCASE" (không phải SELF hay LINK), icon cố định (mục trưng bày không có icon riêng).
        return new AppPublicationService.AppRunView(PUBLIC_VIEW, snapshot.title(), "star", snapshot.sourceVersion(), snapshot.design(), snapshot.blocks(), assets, false);
    }

    /** Chỉ media đã chụp lúc gửi: id khác (kể cả media khác của cùng bài) là 404. Key tra bằng {@code PublishedCourses.mediaRefs}, không bao giờ nhận key từ người dùng. */
    private AppPublicationService.AppMedia appMedia(ShowcaseStore.Meta meta, UUID mediaId) {
        if (!"APP".equals(meta.kind())) {
            throw NOT_FOUND.get();
        }
        ShowcaseStore.AppSnapshot snapshot = store.appSnapshot(meta.id()).orElseThrow(NOT_FOUND);
        if (!snapshot.assetIds().contains(mediaId)) {
            throw NOT_FOUND.get();
        }
        PublishedCourses.MediaRef ref = published.mediaRefs(snapshot.courseId(), List.of(mediaId)).get(mediaId);
        if (ref == null) {
            throw NOT_FOUND.get();
        }
        InputStream stream = storage.openPrivate(ref.storageKey()).orElseThrow(NOT_FOUND);
        // shareable = true chọn bộ cache ngắn (5 phút, riêng): công tắc khẩn và việc ẩn mục có hiệu lực trong vài phút.
        return new AppPublicationService.AppMedia(stream, ref.contentType(), ref.sizeBytes(), true);
    }

    private ShowcaseFile openFile(ShowcaseStore.Meta meta) {
        if ("APP".equals(meta.kind()) || meta.fileKey() == null) {
            throw NOT_FOUND.get();
        }
        InputStream stream = storage.openPrivate(meta.fileKey()).orElseThrow(NOT_FOUND);
        return new ShowcaseFile(new StageProjectService.ProjectFile(stream, meta.sizeBytes(), meta.sourceVersion(), true), "STAGE".equals(meta.kind()) ? "project.sb3" : "project.json");
    }

    private static ShowcaseMine mine(ShowcaseStore.Row r) {
        return new ShowcaseMine(r.id(), r.kind(), r.title(), r.status(), "HIDDEN".equals(r.status()), r.likeCount(), r.remixCount(), r.courseId(), r.activityId(), r.createdAt());
    }

    private static ApiException limit() {
        return new ApiException(HttpStatus.TOO_MANY_REQUESTS, "SHOWCASE_LIMIT", "Em đã gửi nhiều tác phẩm rồi. Xoá bớt một tác phẩm cũ trước nhé.");
    }

    static final Supplier<ApiException> NOT_FOUND = () -> new ApiException(HttpStatus.NOT_FOUND, "SHOWCASE_NOT_FOUND", "Không tìm thấy tác phẩm này.");
}
