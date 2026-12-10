package com.moovpark.moovapp.workshop.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.content.PublishedCourses;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.crypto.TokenCodec;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.storage.FileStorage;
import com.moovpark.moovapp.workshop.ProjectShares;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.InputStream;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Link chạy thử dự án cho phụ huynh (Nhóm 11, K7b, V105). Link do hệ thống tạo ({@link #create}) và phát dự án ĐANG lưu của em; mở không cần đăng nhập nhưng CHỈ ở host của trung tâm chủ dự án,
 * trung tâm còn hoạt động, chưa hết hạn hay thu hồi. Mọi lý do không mở được là cùng một 404 {@code SHARE_NOT_FOUND}. Phản hồi không có tên hay liên hệ của em (chỉ tên bài).
 */
@Service
class ProjectShareService implements ProjectShares {

    /** Token ngẫu nhiên 32 byte base64 url (43 ký tự); sai dạng thì không bao giờ tới DB. */
    static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9_-]{43}");
    private static final String APP = "APP";
    private static final String STAGE = "STAGE";
    private static final String JR = "JR";

    record ShareMeta(String kind, String title, Instant expiresAt) {
    }

    record ShareMedia(InputStream stream, String contentType, long sizeBytes) {
    }

    private record Row(UUID id, UUID studentId, UUID centerId, UUID courseId, UUID activityId, String kind, String title, Instant expiresAt) {
    }

    private final JdbcClient jdbc;
    private final PlatformSettings settings;
    private final RateLimiter limiter;
    private final PublishedCourses published;
    private final CenterLookup centers;
    private final WorkshopStore apps;
    private final StageProjectStore stages;
    private final JrProjectStore jrs;
    private final FileStorage storage;

    ProjectShareService(JdbcClient jdbc, PlatformSettings settings, RateLimiter limiter, PublishedCourses published, CenterLookup centers, WorkshopStore apps, StageProjectStore stages, JrProjectStore jrs,
                        FileStorage storage) {
        this.jdbc = jdbc;
        this.settings = settings;
        this.limiter = limiter;
        this.published = published;
        this.centers = centers;
        this.apps = apps;
        this.stages = stages;
        this.jrs = jrs;
        this.storage = storage;
    }

    @Override
    @Transactional
    public Optional<Share> create(UUID studentId, UUID centerId, UUID courseId, UUID activityId) {
        Optional<PublishedCourses.Outline> outline = published.outline(centerId, courseId);
        PublishedCourses.ActivityOutline activity = outline.flatMap(o -> o.modules().stream().flatMap(m -> m.lessons().stream()).filter(l -> !"EXAM".equals(l.kind()))
                .flatMap(l -> l.activities().stream()).filter(a -> a.id().equals(activityId)).findFirst()).orElse(null);
        if (activity == null) {
            return Optional.empty();
        }
        String kind = switch (activity.type()) {
            case "APP_BUILDER" -> APP;
            case "BLOCK_STAGE" -> STAGE;
            case "BLOCK_JR" -> JR;
            default -> null;
        };
        if (kind == null || !hasSavedProject(kind, studentId, centerId, activityId) || (APP.equals(kind) && !appIsShareable(studentId, centerId, courseId, activityId))) {
            return Optional.empty();
        }
        // Dọn link đã hết hạn quá 7 ngày; đủ trần link còn sống thì thu hồi link cũ nhất (không bao giờ chặn việc báo phụ huynh).
        jdbc.sql("DELETE FROM project_shares WHERE student_id = :student AND center_id = :center AND expires_at < now() - interval '7 days'").param("student", studentId).param("center", centerId).update();
        jdbc.sql("""
                        UPDATE project_shares SET revoked_at = now() WHERE id IN (
                            SELECT id FROM project_shares WHERE student_id = :student AND center_id = :center AND revoked_at IS NULL AND expires_at > now()
                             ORDER BY created_at DESC OFFSET :keep)""")
                .param("student", studentId).param("center", centerId).param("keep", Math.max(0, settings.getInt("workshop.shares_per_student") - 1)).update();
        String token = TokenCodec.newRawToken();
        String title = activity.title() == null || activity.title().isBlank() ? "" : activity.title().strip();
        jdbc.sql("""
                        INSERT INTO project_shares (token_hash, student_id, center_id, course_id, activity_id, kind, title, expires_at)
                        VALUES (:hash, :student, :center, :course, :activity, :kind, :title, now() + make_interval(days => :days))""")
                .param("hash", TokenCodec.hash(token)).param("student", studentId).param("center", centerId).param("course", courseId).param("activity", activityId).param("kind", kind)
                .param("title", title.length() > 200 ? title.substring(0, 200) : title).param("days", settings.getInt("workshop.share_days")).update();
        return Optional.of(new Share(token, kind, title));
    }

    @Override
    @Transactional
    public void revokeAll(UUID studentId, UUID centerId) {
        jdbc.sql("UPDATE project_shares SET revoked_at = now() WHERE student_id = :student AND center_id = :center AND revoked_at IS NULL").param("student", studentId).param("center", centerId).update();
    }

    private boolean hasSavedProject(String kind, UUID studentId, UUID centerId, UUID activityId) {
        return switch (kind) {
            case APP -> apps.find(studentId, centerId, activityId).isPresent();
            case STAGE -> stages.find(studentId, centerId, activityId).isPresent();
            default -> jrs.find(studentId, centerId, activityId).isPresent();
        };
    }

    /** Chữ trong dự án Xưởng App ra ngoài app nên cũng không được mang liên hệ (cùng luật khi cài app và gửi lên phòng trưng bày). */
    private boolean appIsShareable(UUID studentId, UUID centerId, UUID courseId, UUID activityId) {
        Optional<PublishedCourses.AppBuilderContext> context = published.appBuilderContext(centerId, courseId, activityId);
        Optional<WorkshopStore.Project> project = apps.find(studentId, centerId, activityId);
        if (context.isEmpty() || project.isEmpty()) {
            return false;
        }
        try {
            PublishedCourses.AppProject checked = context.get().check(project.get().design(), project.get().blocks());
            return AppTexts.firstViolation(checked.design(), checked.blocks()) == null;
        } catch (ApiException e) {
            return false;
        }
    }

    // ── Mở link (công khai) ───────────────────────────────────────────────────

    /** KHÔNG {@code readOnly}: bộ đếm hạn mức ghi vào DB. */
    ShareMeta meta(UUID hostCenterId, String token, String clientKey) {
        Row row = open(hostCenterId, token, clientKey);
        return new ShareMeta(row.kind(), row.title(), row.expiresAt());
    }

    AppPublicationService.AppRunView run(UUID hostCenterId, String token, String clientKey) {
        Row row = open(hostCenterId, token, clientKey);
        if (!APP.equals(row.kind())) {
            throw notFound();
        }
        PublishedCourses.AppBuilderContext context = published.appBuilderContext(row.centerId(), row.courseId(), row.activityId()).orElseThrow(ProjectShareService::notFound);
        WorkshopStore.Project project = apps.find(row.studentId(), row.centerId(), row.activityId()).orElseThrow(ProjectShareService::notFound);
        PublishedCourses.AppProject checked = context.check(project.design(), project.blocks());
        // Em có thể đã sửa chữ sau lúc tạo link: kiểm lại mỗi lần mở, như app đã cài.
        if (AppTexts.firstViolation(checked.design(), checked.blocks()) != null) {
            throw notFound();
        }
        List<UUID> used = AppPublicationService.usedAssets(checked.design(), checked.blocks(), context);
        java.util.Map<UUID, PublishedCourses.MediaRef> refs = published.mediaRefs(row.courseId(), used);
        List<AppPublicationService.AppRunAsset> assets = new ArrayList<>();
        for (UUID id : used) {
            PublishedCourses.MediaRef ref = refs.get(id);
            if (ref != null) {
                assets.add(new AppPublicationService.AppRunAsset(id.toString(), ref.contentType().startsWith("audio/") ? "AUDIO" : "IMAGE", "/api/public/project-shares/" + token + "/media/" + id));
            }
        }
        return new AppPublicationService.AppRunView("SHARE", row.title().isBlank() ? "App" : row.title(), "star", project.version(), checked.design(), checked.blocks(), assets, false);
    }

    /** File STAGE hay JR đang lưu. Người gọi PHẢI đóng luồng. */
    StageProjectService.ProjectFile file(UUID hostCenterId, String token, String clientKey) {
        Row row = open(hostCenterId, token, clientKey);
        if (STAGE.equals(row.kind())) {
            StageProjectStore.Project p = stages.find(row.studentId(), row.centerId(), row.activityId()).orElseThrow(ProjectShareService::notFound);
            return new StageProjectService.ProjectFile(storage.openPrivate(p.storageKey()).orElseThrow(ProjectShareService::notFound), p.sizeBytes(), p.version(), true);
        }
        if (JR.equals(row.kind())) {
            JrProjectStore.Project p = jrs.find(row.studentId(), row.centerId(), row.activityId()).orElseThrow(ProjectShareService::notFound);
            return new StageProjectService.ProjectFile(storage.openPrivate(p.storageKey()).orElseThrow(ProjectShareService::notFound), p.sizeBytes(), p.version(), true);
        }
        throw notFound();
    }

    /** Ảnh, âm thanh của app: chỉ id mà dự án THỰC SỰ dùng. Người gọi PHẢI đóng luồng. */
    ShareMedia media(UUID hostCenterId, String token, UUID mediaId, String clientKey) {
        Row row = open(hostCenterId, token, clientKey);
        if (!APP.equals(row.kind())) {
            throw notFound();
        }
        PublishedCourses.AppBuilderContext context = published.appBuilderContext(row.centerId(), row.courseId(), row.activityId()).orElseThrow(ProjectShareService::notFound);
        WorkshopStore.Project project = apps.find(row.studentId(), row.centerId(), row.activityId()).orElseThrow(ProjectShareService::notFound);
        PublishedCourses.AppProject checked = context.check(project.design(), project.blocks());
        if (!AppPublicationService.usedAssets(checked.design(), checked.blocks(), context).contains(mediaId)) {
            throw notFound();
        }
        PublishedCourses.MediaRef ref = published.mediaRefs(row.courseId(), List.of(mediaId)).get(mediaId);
        if (ref == null) {
            throw notFound();
        }
        return new ShareMedia(storage.openPrivate(ref.storageKey()).orElseThrow(ProjectShareService::notFound), ref.contentType(), ref.sizeBytes());
    }

    private Row open(UUID hostCenterId, String token, String clientKey) {
        limiter.check(RateLimiter.key("project-share:ip", clientKey), settings.getInt("workshop.share_reads_per_minute"), Duration.ofMinutes(1));
        if (token == null || !TOKEN.matcher(token).matches()) {
            throw notFound();
        }
        Row row = jdbc.sql("""
                        SELECT id, student_id, center_id, course_id, activity_id, kind, title, expires_at FROM project_shares
                         WHERE token_hash = :hash AND revoked_at IS NULL AND expires_at > now()
                           AND EXISTS (SELECT 1 FROM students s WHERE s.id = project_shares.student_id AND s.disabled_at IS NULL)""").param("hash", TokenCodec.hash(token))
                .query((rs, i) -> new Row(rs.getObject("id", UUID.class), rs.getObject("student_id", UUID.class), rs.getObject("center_id", UUID.class), rs.getObject("course_id", UUID.class),
                        rs.getObject("activity_id", UUID.class), rs.getString("kind"), rs.getString("title"), rs.getObject("expires_at", OffsetDateTime.class).toInstant())).optional()
                .filter(r -> r.centerId().equals(hostCenterId)).orElseThrow(ProjectShareService::notFound);
        if (!centers.findById(row.centerId()).map(CenterLookup.CenterRef::active).orElse(false)) {
            throw notFound();
        }
        return row;
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "SHARE_NOT_FOUND", "Link này không còn dùng được.");
    }
}
