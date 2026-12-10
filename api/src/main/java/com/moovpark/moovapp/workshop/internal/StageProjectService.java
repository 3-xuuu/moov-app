package com.moovpark.moovapp.workshop.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.code.StudentEnrollments;
import com.moovpark.moovapp.content.PublishedCourses;
import com.moovpark.moovapp.content.Sb3Inspector;
import com.moovpark.moovapp.learning.ProjectAttempts;
import com.moovpark.moovapp.learning.StudentLanguages;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.storage.FileStorage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Sân khấu Khối (S1): dự án {@code .sb3} của học sinh. Server KHÔNG chạy dự án: chỉ kiểm file ({@link Sb3Inspector}), giữ nó ở bucket riêng tư và chấm rubric từ {@code facts} đã đọc lúc lưu.
 * Học sinh từ token, trung tâm từ host: không có id học sinh nào trong URL phía học sinh.
 *
 * <p>Lưu: file mới có key MỚI mỗi lần; ghi dấu mồ côi, đưa file lên NGOÀI transaction, rồi một transaction đổi dòng (kiểm version). Bên thua tự xoá file của mình; file cũ vào danh sách dọn
 * sau vài phút ({@link StageFileJanitor}).</p>
 */
@Service
class StageProjectService {

    private static final Logger log = LoggerFactory.getLogger(StageProjectService.class);
    /** File cũ giữ thêm chừng này phút sau khi bị thay, để lượt tải đang chạy xong. */
    private static final int REPLACED_GRACE_MINUTES = 10;

    /** @param checks từng tiêu chí của dự án ĐÃ LƯU (gợi ý tất định, H1); rỗng khi chưa lưu */
    record ProjectMeta(int version, boolean saved, boolean hasStarter, long sizeBytes, Instant updatedAt, List<PublishedCourses.ProjectCheck> checks) {
    }

    /** @param checks từng tiêu chí của bản vừa lưu (gợi ý tất định, H1: em thấy còn thiếu gì mà không phải nộp) */
    record ProjectSaved(int version, List<PublishedCourses.ProjectCheck> checks) {
    }

    /** Bài nộp: kết quả chấm. Không có {@code facts}: em không cần thấy số liệu thô. */
    record StageSubmitResult(double fraction, boolean correct, int pointsPossible, int pointsEarned, boolean counted, JsonNode feedback, int xpGained) {
    }

    /** File để phát: dự án em đã lưu, hay dự án mẫu của bài ({@code saved = false}, {@code version 0}). Người gọi PHẢI đóng {@code stream}. */
    record ProjectFile(InputStream stream, long sizeBytes, int version, boolean saved) {
    }

    private final StageProjectStore store;
    private final PublishedCourses published;
    private final com.moovpark.moovapp.learning.ExamPractical practical;
    private final StudentEnrollments enrollments;
    private final StudentLanguages languages;
    private final ProjectAttempts attempts;
    private final FileStorage storage;
    private final RateLimiter limiter;
    private final PlatformSettings settings;
    private final ObjectMapper json;

    StageProjectService(com.moovpark.moovapp.learning.ExamPractical practical, StageProjectStore store, PublishedCourses published, StudentEnrollments enrollments, StudentLanguages languages, ProjectAttempts attempts, FileStorage storage,
                        RateLimiter limiter, PlatformSettings settings, ObjectMapper json) {
        this.practical = practical;
        this.store = store;
        this.published = published;
        this.enrollments = enrollments;
        this.languages = languages;
        this.attempts = attempts;
        this.storage = storage;
        this.limiter = limiter;
        this.settings = settings;
        this.json = json;
    }

    private PublishedCourses.StageContext context(UUID studentId, UUID centerId, UUID courseId, UUID activityId) {
        StudentEnrollments.Entitlement entitlement = enrollments.find(studentId, centerId, courseId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Không tìm thấy khoá học."));
        if (!entitlement.activeAt(Instant.now())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ENROLLMENT_EXPIRED", "Khoá học đã hết hạn. Nhập mã mới để học tiếp.");
        }
        return published.stageContext(centerId, courseId, activityId).filter(c -> !"EXAM".equals(c.lessonKind()) || practical.open(studentId, centerId, courseId, c.lessonId(), activityId))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ACTIVITY_NOT_FOUND", "Không tìm thấy bài Sân khấu Khối."));
    }

    ProjectMeta meta(UUID studentId, UUID centerId, UUID courseId, UUID activityId) {
        PublishedCourses.StageContext context = context(studentId, centerId, courseId, activityId);
        return store.find(studentId, centerId, activityId).map(p -> new ProjectMeta(p.version(), true, context.starterMediaId() != null, p.sizeBytes(), p.updatedAt(),
                        published.projectChecks(centerId, courseId, activityId, p.facts())))
                .orElseGet(() -> new ProjectMeta(0, false, context.starterMediaId() != null, 0, null, List.of()));
    }

    /**
     * Phát file: dự án đã lưu, không thì dự án mẫu. Cả hai đều rỗng là 404 {@code STAGE_PROJECT_EMPTY} (app mở sân khấu trống). Key của dự án mẫu tra bằng
     * {@link PublishedCourses#mediaRefs} theo trung tâm CHỦ khoá, không bao giờ nhận key từ người dùng.
     */
    ProjectFile file(UUID studentId, UUID centerId, UUID courseId, UUID activityId) {
        PublishedCourses.StageContext context = context(studentId, centerId, courseId, activityId);
        Optional<StageProjectStore.Project> saved = store.find(studentId, centerId, activityId);
        if (saved.isPresent()) {
            StageProjectStore.Project p = saved.get();
            InputStream stream = storage.openPrivate(p.storageKey()).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "STAGE_PROJECT_EMPTY", "Không có dự án."));
            return new ProjectFile(stream, p.sizeBytes(), p.version(), true);
        }
        UUID starter = context.starterMediaId();
        PublishedCourses.MediaRef ref = starter == null ? null : published.mediaRefs(courseId, List.of(starter)).get(starter);
        if (ref == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "STAGE_PROJECT_EMPTY", "Chưa có dự án nào. Em bắt đầu từ sân khấu trống nhé.");
        }
        InputStream stream = storage.openPrivate(ref.storageKey()).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "STAGE_PROJECT_EMPTY", "Không có dự án."));
        return new ProjectFile(stream, ref.sizeBytes(), 0, false);
    }

    /**
     * Lưu một dự án. Thứ tự: hạn mức, quyền học, kích thước khai ở header (từ chối trước khi đọc thân), đọc có chặn, kiểm file, ghi.
     *
     * @param expected version em đang sửa (0 khi chưa lưu lần nào)
     * @param declared {@code Content-Length}; -1 nếu không có (411)
     * @throws ApiException 400 {@code STAGE_PROJECT_EMPTY}, {@code STAGE_PROJECT_INVALID}, 411 {@code LENGTH_REQUIRED}, 413 {@code STAGE_PROJECT_TOO_LARGE},
     *                      409 {@code PROJECT_VERSION_CONFLICT}, 429 {@code RATE_LIMITED}, và lỗi khoá học
     */
    ProjectSaved save(UUID studentId, UUID centerId, UUID courseId, UUID activityId, int expected, long declared, InputStream body) {
        limiter.check(RateLimiter.key("stage-save:student", studentId.toString()), settings.getInt("stage.saves_per_minute"), Duration.ofMinutes(1));
        context(studentId, centerId, courseId, activityId);
        long max = settings.get("stage.max_project_bytes").asLong();
        if (declared < 0) {
            throw new ApiException(HttpStatus.LENGTH_REQUIRED, "LENGTH_REQUIRED", "Thiếu Content-Length.");
        }
        if (declared == 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "STAGE_PROJECT_EMPTY", "Dự án rỗng.");
        }
        if (declared > max) {
            throw tooLarge(max);
        }
        byte[] bytes;
        try {
            // Không tin Content-Length: đọc tối đa max + 1 byte thật.
            bytes = body.readNBytes((int) max + 1);
        } catch (IOException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "STAGE_PROJECT_UNREADABLE", "Không đọc được dự án.");
        }
        if (bytes.length > max) {
            throw tooLarge(max);
        }
        if (bytes.length == 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "STAGE_PROJECT_EMPTY", "Dự án rỗng.");
        }
        Sb3Inspector.Facts facts;
        try {
            facts = Sb3Inspector.inspect(new ByteArrayInputStream(bytes), bytes.length);
        } catch (Sb3Inspector.Invalid e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "STAGE_PROJECT_INVALID", e.getMessage());
        }
        String key = "centers/" + centerId + "/stage/" + studentId + "/" + activityId + "-" + UUID.randomUUID() + ".sb3";
        store.expectFile(key);
        storage.putPrivate(key, new ByteArrayInputStream(bytes), bytes.length, "application/octet-stream");
        // Lỗi ném ra từ đây (đứt kết nối lúc commit...): KHÔNG xoá file vì không biết dòng đã commit chưa. Dấu vẫn còn, StageFileJanitor chỉ xoá khi không dòng nào giữ key.
        Optional<StageProjectStore.Saved> saved = store.save(studentId, centerId, activityId, expected, key, bytes.length, json.valueToTree(facts), REPLACED_GRACE_MINUTES);
        if (saved.isEmpty()) {
            // Version lệch (hai tab, hai máy): file vừa đưa lên không có chủ, xoá ngay; lỗi xoá thì để janitor.
            try {
                storage.deletePrivate(key);
                store.forget(key);
            } catch (RuntimeException e) {
                log.warn("Không xoá được file của lần lưu thua", e);
            }
            throw new ApiException(HttpStatus.CONFLICT, "PROJECT_VERSION_CONFLICT", "Dự án đã được lưu ở nơi khác. Tải lại để lấy bản mới nhất.");
        }
        return new ProjectSaved(saved.get().version(), published.projectChecks(centerId, courseId, activityId, json.valueToTree(facts)));
    }

    /**
     * Nộp bài: server đọc {@code facts} đã lưu cùng file (không nhận gì từ client) rồi nhờ {@link ProjectAttempts} chấm. Chưa lưu dự án là 409 {@code PROJECT_NOT_SAVED}.
     * Nộp lặp lại cùng một file là hợp lệ (chấm lại), chỉ lần nộp đầu tính điểm và XP.
     */
    StageSubmitResult submit(UUID studentId, UUID centerId, UUID courseId, UUID activityId) {
        limiter.check(RateLimiter.key("stage-submit:student", studentId.toString()), settings.getInt("stage.submits_per_hour"), Duration.ofHours(1));
        StudentEnrollments.Entitlement entitlement = enrollments.find(studentId, centerId, courseId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Không tìm thấy khoá học."));
        context(studentId, centerId, courseId, activityId);
        StageProjectStore.Project project = store.find(studentId, centerId, activityId)
                .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "PROJECT_NOT_SAVED", "Em hãy lưu dự án trước khi nộp nhé."));
        ProjectAttempts.Outcome out = attempts.submit(studentId, centerId, courseId, activityId, "BLOCK_STAGE", project.facts(), languages.of(centerId, studentId, courseId, entitlement.language()));
        return new StageSubmitResult(out.fraction(), out.correct(), out.pointsPossible(), out.pointsEarned(), out.counted(), out.feedback(), out.xpGained());
    }

    // ── Giáo viên (chỉ đọc) ───────────────────────────────────────────────────

    List<StageProjectStore.Entry> entries(UUID centerId, UUID activityId) {
        return store.entries(centerId, activityId);
    }

    /** File dự án của một học sinh ở trung tâm của giáo viên; chưa lưu là rỗng (404). */
    Optional<ProjectFile> teacherFile(UUID centerId, UUID studentId, UUID activityId) {
        return store.find(studentId, centerId, activityId).flatMap(p -> storage.openPrivate(p.storageKey()).map(stream -> new ProjectFile(stream, p.sizeBytes(), p.version(), true)));
    }

    private static ApiException tooLarge(long max) {
        return new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "STAGE_PROJECT_TOO_LARGE", "Dự án tối đa " + Math.max(1, max / (1024 * 1024)) + " MB.");
    }
}
