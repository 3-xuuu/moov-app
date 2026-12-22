package com.moovpark.moovapp.workshop.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.content.PublishedCourses;
import com.moovpark.moovapp.learning.Capstones;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.storage.FileStorage;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.InputStream;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Phần dự án của bài nộp tốt nghiệp: đọc bản em đang lưu, kiểm yêu cầu tối thiểu của đề, giữ riêng một bản lúc nộp (bảng {@code capstone_snapshots}) và mở bản đó cho giáo viên. Em sửa tiếp sau khi
 * nộp không làm bài đang chấm đổi theo.
 */
@Service
class CapstoneProjects {

    private static final int REPLACED_GRACE_MINUTES = 10;

    /** Một bản dự án đọc MỘT lần: kiểm yêu cầu, chép file và ghi dấu vân tay đều dùng đúng bản này. {@code storageKey} null với Xưởng App (nội dung nằm ở {@code design}, {@code blocks}). */
    private record Saved(int version, String storageKey, Long sizeBytes, String design, String blocks, JsonNode answer, String fingerprint) {
    }

    record CapstoneReadiness(int lessonsNeeded, boolean saved, List<PublishedCourses.ProjectCheck> checks) {
    }

    /** @param snapshot false: bài nộp từ trước khi giữ bản chụp, đây là bản em ĐANG lưu */
    record CapstoneProject(String activityType, boolean snapshot, int projectVersion, JsonNode design, JsonNode blocks) {
    }

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final PublishedCourses published;
    private final Capstones capstones;
    private final StageProjectStore files;
    private final FileStorage storage;
    private final TransactionTemplate transaction;

    CapstoneProjects(JdbcClient jdbc, ObjectMapper json, PublishedCourses published, Capstones capstones, StageProjectStore files, FileStorage storage, PlatformTransactionManager transactions) {
        this.jdbc = jdbc;
        this.json = json;
        this.published = published;
        this.capstones = capstones;
        this.files = files;
        this.storage = storage;
        this.transaction = new TransactionTemplate(transactions);
    }

    CapstoneReadiness readiness(UUID studentId, UUID centerId, UUID courseId, PublishedCourses.CapstoneRef ref) {
        Optional<Saved> project = saved(studentId, centerId, ref.activityType(), ref.activityId());
        return new CapstoneReadiness(capstones.lessonsNeeded(studentId, centerId, courseId), project.isPresent(),
                project.map(p -> published.projectChecks(centerId, courseId, ref.activityId(), p.answer())).orElse(List.of()));
    }

    Capstones.CapstoneSubmission submit(UUID studentId, UUID centerId, UUID courseId, PublishedCourses.CapstoneRef ref, String description) {
        Saved project = saved(studentId, centerId, ref.activityType(), ref.activityId())
                .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "PROJECT_NOT_SAVED", "Hãy làm và lưu dự án trước khi nộp."));
        if (published.projectChecks(centerId, courseId, ref.activityId(), project.answer()).stream().anyMatch(check -> !check.ok())) {
            throw new ApiException(HttpStatus.CONFLICT, "PROJECT_REQUIREMENTS", "Dự án còn thiếu yêu cầu của đề. Bổ sung, lưu lại rồi nộp.");
        }
        // Trước khi chép: nộp bị từ chối (đã duyệt, chưa mở, quá hạn mức) không được để lại bản chép nào trong bucket.
        capstones.checkSubmit(studentId, centerId, courseId, description);
        String copy = null;
        if (project.storageKey() != null) {
            copy = "centers/" + centerId + "/capstone/" + studentId + "/" + UUID.randomUUID() + ("BLOCK_JR".equals(ref.activityType()) ? ".json" : ".sb3");
            // Dấu ghi trước khi chép: giao dịch bên dưới hỏng thì janitor xoá bản chép không ai giữ.
            files.expectFile(copy);
            storage.copyPrivate(project.storageKey(), copy);
        }
        String key = copy;
        return transaction.execute(status -> {
            Capstones.CapstoneSubmission submission = capstones.submit(studentId, centerId, courseId, ref.lessonId(), ref.activityId(), ref.activityType(), description, project.version(),
                    project.fingerprint());
            Optional<String> replaced = jdbc.sql("SELECT storage_key FROM capstone_snapshots WHERE submission_id = :id").param("id", submission.id())
                    .query((rs, i) -> rs.getString(1)).list().stream().filter(Objects::nonNull).findFirst();
            jdbc.sql("""
                            INSERT INTO capstone_snapshots (submission_id, center_id, activity_type, project_version, storage_key, size_bytes, design, blocks)
                            VALUES (:id, :center, :type, :version, :key, :size, CAST(:design AS jsonb), CAST(:blocks AS jsonb))
                            ON CONFLICT (submission_id) DO UPDATE SET activity_type = EXCLUDED.activity_type, project_version = EXCLUDED.project_version, storage_key = EXCLUDED.storage_key,
                                size_bytes = EXCLUDED.size_bytes, design = EXCLUDED.design, blocks = EXCLUDED.blocks, taken_at = now()""")
                    .param("id", submission.id()).param("center", centerId).param("type", ref.activityType()).param("version", project.version()).param("key", key)
                    .param("size", project.sizeBytes()).param("design", project.design()).param("blocks", project.blocks()).update();
            if (key != null) {
                files.forget(key);
            }
            replaced.ifPresent(old -> files.discard(old, REPLACED_GRACE_MINUTES));
            return submission;
        });
    }

    /** Dự án của một bài nộp, cho giáo viên. Bài của trung tâm khác là 404. */
    CapstoneProject submitted(UUID centerId, UUID submissionId) {
        Capstones.SubmittedProject submission = submission(centerId, submissionId);
        return jdbc.sql("SELECT activity_type, project_version, design::text AS design, blocks::text AS blocks FROM capstone_snapshots WHERE submission_id = :id AND center_id = :center")
                .param("id", submissionId).param("center", centerId)
                .query((rs, i) -> new CapstoneProject(rs.getString("activity_type"), true, rs.getInt("project_version"), read(rs.getString("design")), read(rs.getString("blocks"))))
                .optional()
                .orElseGet(() -> {
                    Saved current = current(centerId, submission);
                    return new CapstoneProject(submission.activityType(), false, current.version(), read(current.design()), read(current.blocks()));
                });
    }

    /** File dự án của Sân khấu Khối hay Sân khấu Bé: bản chụp lúc nộp, không có thì bản đang lưu. */
    StageProjectService.ProjectFile submittedFile(UUID centerId, UUID submissionId) {
        Capstones.SubmittedProject submission = submission(centerId, submissionId);
        record File(String key, long size, int version) {
        }
        File file = jdbc.sql("SELECT storage_key, size_bytes, project_version FROM capstone_snapshots WHERE submission_id = :id AND center_id = :center AND storage_key IS NOT NULL")
                .param("id", submissionId).param("center", centerId)
                .query((rs, i) -> new File(rs.getString("storage_key"), rs.getLong("size_bytes"), rs.getInt("project_version"))).optional()
                .orElseGet(() -> {
                    Saved current = current(centerId, submission);
                    if (current.storageKey() == null) {
                        throw notFound();
                    }
                    return new File(current.storageKey(), current.sizeBytes(), current.version());
                });
        InputStream stream = storage.openPrivate(file.key()).orElseThrow(CapstoneProjects::notFound);
        return new StageProjectService.ProjectFile(stream, file.size(), file.version(), true);
    }

    private Capstones.SubmittedProject submission(UUID centerId, UUID submissionId) {
        return capstones.submittedProject(centerId, submissionId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CAPSTONE_NOT_FOUND", "Không tìm thấy bài dự án tốt nghiệp."));
    }

    private Saved current(UUID centerId, Capstones.SubmittedProject submission) {
        return saved(submission.studentId(), centerId, submission.activityType(), submission.activityId()).orElseThrow(CapstoneProjects::notFound);
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "PROJECT_NOT_FOUND", "Không mở được dự án của bài nộp này.");
    }

    private Optional<Saved> saved(UUID studentId, UUID centerId, String activityType, UUID activityId) {
        boolean app = "APP_BUILDER".equals(activityType);
        String sql = app
                ? "SELECT version, design::text AS design, blocks::text AS blocks, md5(design::text || blocks::text) AS fingerprint FROM app_projects"
                : "SELECT version, storage_key, size_bytes, facts::text AS facts, md5(facts::text) AS fingerprint FROM " + ("BLOCK_JR".equals(activityType) ? "jr_projects" : "stage_projects");
        return jdbc.sql(sql + " WHERE student_id = :student AND center_id = :center AND activity_id = :activity")
                .param("student", studentId).param("center", centerId).param("activity", activityId)
                .query((rs, i) -> {
                    if (!app) {
                        return new Saved(rs.getInt("version"), rs.getString("storage_key"), rs.getLong("size_bytes"), null, null, read(rs.getString("facts")), rs.getString("fingerprint"));
                    }
                    ObjectNode answer = json.createObjectNode();
                    answer.set("design", read(rs.getString("design")));
                    answer.set("blocks", read(rs.getString("blocks")));
                    return new Saved(rs.getInt("version"), null, null, rs.getString("design"), rs.getString("blocks"), answer, rs.getString("fingerprint"));
                }).optional();
    }

    private JsonNode read(String value) {
        if (value == null) {
            return null;
        }
        try {
            return json.readTree(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Dự án đã lưu không đọc được", e);
        }
    }
}
