package com.moovpark.moovapp.workshop.internal;

import com.moovpark.moovapp.content.PublishedCourses;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.storage.FileStorage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Remix và dự án tự do (G3, Nhóm 10): em sao một mục ĐÃ DUYỆT của phòng trưng bày (cùng trung tâm) thành dự án của riêng mình. Dự án tự do KHÔNG thuộc bài nào: không chấm điểm, không có lượt làm bài, không
 * tính vào huy hiệu hay điểm (không đụng bảng nào của việc học). Em chỉ xem và chạy thử được (trình sửa còn gắn với bài tập, xem V92). Chỉ em chủ đọc được: id của bạn là cùng một 404
 * {@code FREE_PROJECT_NOT_FOUND} như id lạ. Kiểm duyệt đi theo bản sao: giáo viên ẩn mục (hay đủ báo cáo) thì bản remix của phiên bản đó không phát nội dung (403 {@code FREE_PROJECT_UNAVAILABLE}, em vẫn xoá
 * được) tới khi mục được duyệt lại; giáo viên xoá mục thì xoá luôn bản remix; em tự xoá mục của mình thì bản remix của bạn còn (nó là bản sao của một tác phẩm đã được duyệt). Dự án APP tự chứa: ảnh và âm thanh
 * được sao sang key của em lúc remix. Remix được cả ba loại (APP, STAGE, JR; JR từ J2, khi Sân khấu Bé có trình chạy trên web).
 *
 * <p>Dữ liệu của trẻ em: chỉ tiêu đề 1 đến 40 ký tự (chép từ mục đã qua kiểm duyệt), nhãn tác giả của mục nguồn là BIỆT DANH hay nhãn trung tính, tra lại lúc đọc (không lưu). Cổng như phòng trưng bày:
 * công tắc {@code showcase.enabled} (tắt thì 403 {@code SHOWCASE_OFF}) và khoá còn hạn; riêng việc xoá dự án của chính em luôn được. {@code RateLimiter} GHI vào DB: lớp này không có phương thức chỉ đọc.</p>
 */
@Service
class FreeProjectService {

    private static final Logger log = LoggerFactory.getLogger(FreeProjectService.class);
    /** Giá trị `visibility` của {@code AppRunView} khi chạy một dự án tự do. */
    private static final String FREE_VIEW = "FREE";

    /**
     * Dự án tự do cho người chủ. {@code sourceAuthor}: biệt danh (hay nhãn trung tâm "Bạn nhỏ") của tác giả mục nguồn; {@code sourceItemId} chỉ có khi mục nguồn còn ĐÃ DUYỆT; {@code unavailable}: mục nguồn
     * đang bị ẩn, nội dung không phát (em vẫn xoá được).
     */
    record FreeProjectView(UUID id, String kind, String title, String sourceAuthor, UUID sourceItemId, boolean unavailable, Instant createdAt) {
    }

    private final FreeProjectStore store;
    private final ShowcaseStore showcaseStore;
    private final ShowcaseService showcase;
    private final PublishedCourses published;
    private final PlatformSettings settings;
    private final RateLimiter limiter;
    private final FileStorage storage;

    FreeProjectService(FreeProjectStore store, ShowcaseStore showcaseStore, ShowcaseService showcase, PublishedCourses published, PlatformSettings settings, RateLimiter limiter, FileStorage storage) {
        this.store = store;
        this.showcaseStore = showcaseStore;
        this.showcase = showcase;
        this.published = published;
        this.settings = settings;
        this.limiter = limiter;
        this.storage = storage;
    }

    /**
     * Remix một mục ĐÃ DUYỆT của trung tâm này. Mục của chính em, đang chờ duyệt, đã ẩn, của trung tâm khác hay không có: 403 {@code SHOWCASE_OWN_ITEM} cho mục của mình, còn lại cùng một 404
     * {@code SHOWCASE_NOT_FOUND}. Đã sao mục này rồi thì trả bản đã có (không tốn chỗ). Đủ {@code showcase.free_projects_max} dự án là 409 {@code FREE_PROJECT_LIMIT}. Hạn mức mỗi giờ tính trên mọi lượt
     * qua công tắc (kể cả lượt lỗi) vì việc sao file tốn băng thông.
     */
    FreeProjectView remix(UUID studentId, UUID centerId, UUID itemId) {
        showcase.studentGate(studentId, centerId);
        limiter.check(RateLimiter.key("showcase-remix:student", studentId.toString()), settings.getInt("showcase.remixes_per_hour"), Duration.ofHours(1));
        ShowcaseStore.Meta item = showcaseStore.meta(itemId, null).filter(m -> m.centerId().equals(centerId) && ShowcaseService.APPROVED.equals(m.status())).orElseThrow(ShowcaseService.NOT_FOUND);
        if (item.studentId().equals(studentId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "SHOWCASE_OWN_ITEM", "Em không remix tác phẩm của chính mình.");
        }
        // Loại lạ (dữ liệu cũ hay loại mới thêm sau mà chưa có trình chạy): mã rõ ràng, không sao gì.
        if (!"APP".equals(item.kind()) && !"STAGE".equals(item.kind()) && !"JR".equals(item.kind())) {
            throw new ApiException(HttpStatus.CONFLICT, "REMIX_KIND_UNSUPPORTED", "Loại tác phẩm này chưa remix được.");
        }
        int max = settings.getInt("showcase.free_projects_max");
        FreeProjectStore.Existing existing = store.findRemix(studentId, centerId, itemId).orElse(null);
        if (existing != null && !existing.takenDown()) {
            return view(studentId, centerId, existing.id());
        }
        // Kiểm trần SỚM (trước khi sao file); kiểm lại trong transaction dưới khoá tư vấn của em để hai tab không vượt trần. Bản remix cũ đang bị ẩn sẽ được thay nên không tốn chỗ.
        if (existing == null && store.count(studentId, centerId) >= max) {
            throw limit();
        }
        FreeProjectStore.Remixed done = "APP".equals(item.kind()) ? remixApp(item, studentId, centerId, max) : remixFile(item, studentId, centerId, max);
        return switch (done.outcome()) {
            case CREATED, EXISTS -> view(studentId, centerId, done.id());
            case LIMIT -> throw limit();
            case GONE -> throw ShowcaseService.NOT_FOUND.get();
        };
    }

    /**
     * APP: sao từng media của bản chụp sang key của em (dấu mồ côi TRƯỚC, sao phía storage NGOÀI transaction), rồi MỘT transaction thêm dòng. Media đã bị gỡ khỏi khoá nguồn thì bỏ qua (như khi phát mục
     * trưng bày): dự án vẫn chạy, chỉ thiếu hình hay tiếng đó. Thua thì xoá ngay các bản sao vừa tạo.
     */
    private FreeProjectStore.Remixed remixApp(ShowcaseStore.Meta item, UUID studentId, UUID centerId, int max) {
        ShowcaseStore.AppSnapshot snapshot = showcaseStore.appSnapshot(item.id()).orElseThrow(ShowcaseService.NOT_FOUND);
        UUID newId = UUID.randomUUID();
        Map<UUID, PublishedCourses.MediaRef> refs = published.mediaRefs(snapshot.courseId(), snapshot.assetIds());
        List<FreeProjectStore.MediaCopy> copies = new ArrayList<>();
        for (UUID assetId : snapshot.assetIds()) {
            PublishedCourses.MediaRef ref = refs.get(assetId);
            if (ref == null) {
                continue;
            }
            String key = "centers/" + centerId + "/free/" + newId + "/" + assetId;
            store.expectFile(key);
            try {
                storage.copyPrivate(ref.storageKey(), key);
            } catch (IllegalArgumentException e) {
                store.forget(key);
                continue;
            }
            copies.add(new FreeProjectStore.MediaCopy(assetId, key, ref.contentType(), ref.sizeBytes()));
        }
        // Lỗi ném ra từ đây (đứt kết nối lúc commit...): KHÔNG xoá file vì không biết dòng đã commit chưa. Dấu vẫn còn, StageFileJanitor chỉ xoá khi không dòng nào giữ key.
        FreeProjectStore.Remixed done = store.remix(newId, studentId, centerId, item.id(), "APP", snapshot.sourceVersion(), max, null, null, copies);
        if (done.outcome() != FreeProjectStore.Outcome.CREATED) {
            discard(copies.stream().map(FreeProjectStore.MediaCopy::storageKey).toList());
        }
        return done;
    }

    /** STAGE và JR: sao file của mục sang key MỚI của em (dấu mồ côi TRƯỚC, sao NGOÀI transaction, rồi MỘT transaction thêm dòng), như {@code ShowcaseService.submitFile}. */
    private FreeProjectStore.Remixed remixFile(ShowcaseStore.Meta item, UUID studentId, UUID centerId, int max) {
        if (item.fileKey() == null || item.sizeBytes() <= 0) {
            throw ShowcaseService.NOT_FOUND.get();
        }
        UUID newId = UUID.randomUUID();
        String key = "centers/" + centerId + "/free/" + newId + ("JR".equals(item.kind()) ? ".json" : ".sb3");
        store.expectFile(key);
        try {
            storage.copyPrivate(item.fileKey(), key);
        } catch (IllegalArgumentException e) {
            // Mục vừa bị xoá giữa chừng (file nguồn đã dọn): như mục không còn.
            store.forget(key);
            throw ShowcaseService.NOT_FOUND.get();
        }
        // Lỗi ném ra từ đây (đứt kết nối lúc commit...): KHÔNG xoá file vì không biết dòng đã commit chưa. Dấu vẫn còn, StageFileJanitor chỉ xoá khi không dòng nào giữ key.
        FreeProjectStore.Remixed done = store.remix(newId, studentId, centerId, item.id(), item.kind(), item.sourceVersion(), max, key, item.sizeBytes(), List.of());
        if (done.outcome() != FreeProjectStore.Outcome.CREATED) {
            discard(List.of(key));
        }
        return done;
    }

    /** Thua (trần, hai tab đã sao trước, mục không còn): file vừa sao không có chủ, xoá ngay; lỗi xoá thì để janitor. */
    private void discard(List<String> keys) {
        for (String key : keys) {
            try {
                storage.deletePrivate(key);
                store.forget(key);
            } catch (RuntimeException e) {
                log.warn("Không xoá được bản sao của lần remix bị từ chối", e);
            }
        }
    }

    /** Dự án tự do của em ở trung tâm này, mới nhất trước. */
    List<FreeProjectView> list(UUID studentId, UUID centerId) {
        showcase.studentGate(studentId, centerId);
        List<FreeProjectStore.Project> projects = store.list(studentId, centerId);
        Map<UUID, String> authors = showcase.authors(centerId, projects.stream().map(FreeProjectStore.Project::sourceStudentId).filter(java.util.Objects::nonNull).distinct().toList());
        return projects.stream().map(p -> view(p, authors)).toList();
    }

    FreeProjectView get(UUID studentId, UUID centerId, UUID id) {
        showcase.studentGate(studentId, centerId);
        return view(studentId, centerId, id);
    }

    /** Chạy thử dự án APP: cùng dạng với app đã cài ({@code AppRunView}); media là bản sao của em, trỏ vào đường media của dự án tự do. 403 {@code FREE_PROJECT_UNAVAILABLE} khi mục nguồn đang bị ẩn. */
    AppPublicationService.AppRunView run(UUID studentId, UUID centerId, UUID id) {
        showcase.studentGate(studentId, centerId);
        FreeProjectStore.AppSnapshot snapshot = store.appSnapshot(id, studentId, centerId).orElseThrow(NOT_FOUND);
        if (snapshot.takenDown()) {
            throw UNAVAILABLE.get();
        }
        List<AppPublicationService.AppRunAsset> assets = new ArrayList<>();
        for (FreeProjectStore.MediaCopy copy : store.media(id, studentId, centerId)) {
            assets.add(new AppPublicationService.AppRunAsset(copy.assetId().toString(), copy.contentType().startsWith("audio/") ? "AUDIO" : "IMAGE", "/api/student/free-projects/" + id + "/media/" + copy.assetId()));
        }
        return new AppPublicationService.AppRunView(FREE_VIEW, snapshot.title(), "star", 1, snapshot.design(), snapshot.blocks(), assets, false);
    }

    /** Chỉ media đã sao lúc remix: id khác là 404. Key lấy từ DB, không bao giờ nhận key từ người dùng. */
    AppPublicationService.AppMedia media(UUID studentId, UUID centerId, UUID id, UUID mediaId) {
        showcase.studentGate(studentId, centerId);
        FreeProjectStore.MediaFile file = store.mediaFile(id, studentId, centerId, mediaId).orElseThrow(NOT_FOUND);
        if (file.takenDown()) {
            throw UNAVAILABLE.get();
        }
        InputStream stream = storage.openPrivate(file.storageKey()).orElseThrow(NOT_FOUND);
        return new AppPublicationService.AppMedia(stream, file.contentType(), file.sizeBytes(), true);
    }

    /** Tải file dự án STAGE hay JR của em. Người gọi PHẢI đóng luồng. */
    ShowcaseService.ShowcaseFile file(UUID studentId, UUID centerId, UUID id) {
        showcase.studentGate(studentId, centerId);
        FreeProjectStore.Project p = store.find(id, studentId, centerId).orElseThrow(NOT_FOUND);
        if (p.fileKey() == null) {
            throw NOT_FOUND.get();
        }
        if (p.takenDown()) {
            throw UNAVAILABLE.get();
        }
        InputStream stream = storage.openPrivate(p.fileKey()).orElseThrow(NOT_FOUND);
        return new ShowcaseService.ShowcaseFile(new StageProjectService.ProjectFile(stream, p.sizeBytes(), 1, true), "STAGE".equals(p.kind()) ? "project.sb3" : "project.json");
    }

    /** Em xoá dự án của mình: LUÔN được, kể cả khi công tắc tắt hay khoá hết hạn. Của bạn hay không có thì cũng 204: không lộ dự án nào tồn tại. */
    void deleteOwn(UUID studentId, UUID centerId, UUID id) {
        store.deleteOwn(id, studentId, centerId);
    }

    private FreeProjectView view(UUID studentId, UUID centerId, UUID id) {
        FreeProjectStore.Project p = store.find(id, studentId, centerId).orElseThrow(NOT_FOUND);
        Map<UUID, String> authors = p.sourceStudentId() == null ? Map.of() : showcase.authors(centerId, List.of(p.sourceStudentId()));
        return view(p, authors);
    }

    private static FreeProjectView view(FreeProjectStore.Project p, Map<UUID, String> authors) {
        String author = p.sourceStudentId() == null ? ShowcaseService.NEUTRAL_AUTHOR : authors.getOrDefault(p.sourceStudentId(), ShowcaseService.NEUTRAL_AUTHOR);
        return new FreeProjectView(p.id(), p.kind(), p.title(), author, p.sourceItemId(), p.takenDown(), p.createdAt());
    }

    private static ApiException limit() {
        return new ApiException(HttpStatus.CONFLICT, "FREE_PROJECT_LIMIT", "Em đã có nhiều dự án tự do rồi. Xoá bớt một dự án cũ trước nhé.");
    }

    private static final Supplier<ApiException> UNAVAILABLE = () -> new ApiException(HttpStatus.FORBIDDEN, "FREE_PROJECT_UNAVAILABLE", "Dự án này đang tạm đóng vì tác phẩm gốc đang được giáo viên xem lại.");
    private static final Supplier<ApiException> NOT_FOUND = () -> new ApiException(HttpStatus.NOT_FOUND, "FREE_PROJECT_NOT_FOUND", "Không tìm thấy dự án này.");
}
