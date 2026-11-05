package com.moovpark.moovapp.content.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Xuất bản: chụp cả cây nháp thành một dòng {@code course_versions} bất biến (plan mục 4.8). Học sinh (tuần 4) chỉ đọc
 * bản này, nên bản đang sửa dở không bao giờ lộ ra ngoài.
 */
@Service
class CoursePublishService {

    /** Phiên bản của chính định dạng snapshot, để player sau này đọc được cả bản cũ khi định dạng đổi. */
    private static final int SNAPSHOT_SCHEMA = 1;

    record PublishResult(int version, Instant publishedAt) {
    }

    private final JdbcClient jdbc;
    private final CourseTreeService tree;
    private final AuditLog audit;
    private final ObjectMapper json;

    CoursePublishService(JdbcClient jdbc, CourseTreeService tree, AuditLog audit, ObjectMapper json) {
        this.jdbc = jdbc;
        this.tree = tree;
        this.audit = audit;
        this.json = json;
    }

    /**
     * Cùng khoá với mọi thao tác sửa cây ({@link CourseTreeService#lockCourse}): đang xuất bản thì không ai sửa được, và
     * hai lần xuất bản song song đi lần lượt (lần hai thấy "không có gì mới").
     *
     * @throws ApiException 409 {@code COURSE_EMPTY} (chưa có module), 409 {@code MODULE_EMPTY} (module chưa có bài),
     *                      409 {@code NOTHING_TO_PUBLISH} (cây nháp giống hệt bản đã xuất bản)
     */
    @Transactional
    PublishResult publish(UUID centerId, UUID courseId, UUID actorStaffId) {
        tree.lockCourse(centerId, courseId);
        CourseTreeService.CourseTree draft = tree.load(centerId, courseId);

        if (draft.modules().isEmpty()) {
            throw new ApiException(HttpStatus.CONFLICT, "COURSE_EMPTY", "Khoá chưa có module nào để xuất bản.");
        }
        for (CourseTreeService.ModuleNode module : draft.modules()) {
            if (module.lessons().isEmpty()) {
                throw new ApiException(HttpStatus.CONFLICT, "MODULE_EMPTY", "Module \"" + module.title() + "\" chưa có bài học. Thêm bài hoặc xoá module.");
            }
        }
        if (!draft.hasUnpublishedChanges()) {
            throw new ApiException(HttpStatus.CONFLICT, "NOTHING_TO_PUBLISH", "Không có thay đổi nào chưa xuất bản.");
        }

        int version = jdbc.sql("SELECT COALESCE(max(version), 0) + 1 FROM course_versions WHERE course_id = :course")
                .param("course", courseId).query(Integer.class).single();
        jdbc.sql("""
                        INSERT INTO course_versions (center_id, course_id, version, snapshot, published_by)
                        VALUES (:center, :course, :version, CAST(:snapshot AS jsonb), :actor)""")
                .param("center", centerId).param("course", courseId).param("version", version)
                .param("snapshot", snapshotJson(draft)).param("actor", actorStaffId).update();
        // clock_timestamp(): xem CourseTreeService.touch. Lần sửa nào sau đây cũng có updated_at lớn hơn published_at.
        Instant publishedAt = jdbc.sql("UPDATE courses SET published_at = clock_timestamp() WHERE id = :id RETURNING published_at")
                .param("id", courseId).query((rs, i) -> rs.getObject("published_at", OffsetDateTime.class).toInstant()).single();

        audit.record(AuditLog.ACTOR_STAFF, actorStaffId, centerId, "content.course_publish", "course", courseId.toString(),
                Map.of("version", version, "modules", draft.modules().size(),
                        "lessons", draft.modules().stream().mapToInt(m -> m.lessons().size()).sum()));
        return new PublishResult(version, publishedAt);
    }

    private String snapshotJson(CourseTreeService.CourseTree draft) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("schema", SNAPSHOT_SCHEMA);
        snapshot.put("courseId", draft.id());
        snapshot.put("title", draft.title());
        snapshot.put("description", draft.description());
        snapshot.put("modules", draft.modules().stream().map(CoursePublishService::module).toList());
        try {
            return json.writeValueAsString(snapshot);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Không dựng được snapshot khoá " + draft.id(), e);
        }
    }

    private static Map<String, Object> module(CourseTreeService.ModuleNode module) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", module.id());
        out.put("title", module.title());
        List<Map<String, Object>> lessons = module.lessons().stream().map(lesson -> {
            Map<String, Object> l = new LinkedHashMap<>();
            l.put("id", lesson.id());
            l.put("title", lesson.title());
            l.put("kind", lesson.kind());
            return l;
        }).toList();
        out.put("lessons", lessons);
        return out;
    }
}
