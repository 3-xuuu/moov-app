package com.moovpark.moovapp.workshop.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.storage.FileStorage;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Dòng thời gian bản lưu của một dự án học sinh cho giáo viên (Nhóm 10, H2): bản đang lưu (ở bảng dự án của loại đó) và các bản cũ ({@link ProjectHistoryStore}), mới nhất trước; mở
 * lại một bản bất kỳ CHỈ ĐỌC. Trung tâm luôn là trung tâm của host (người gọi lấy từ {@code CenterAccess}); học sinh hay bài của trung tâm khác không có dòng nào nên là 404.
 */
@Service
class ProjectHistoryService {

    /** @param facts STAGE, JR: facts đọc lúc lưu (số khối...); APP: null */
    record Entry(int version, Instant savedAt, long sizeBytes, JsonNode facts, boolean current) {
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "PROJECT_NOT_FOUND", "Không có bản lưu này.");
    }

    private final ProjectHistoryStore history;
    private final StageProjectStore stage;
    private final JrProjectStore jr;
    private final WorkshopStore app;
    private final FileStorage storage;
    private final ObjectMapper json;

    ProjectHistoryService(ProjectHistoryStore history, StageProjectStore stage, JrProjectStore jr, WorkshopStore app, FileStorage storage, ObjectMapper json) {
        this.history = history;
        this.stage = stage;
        this.jr = jr;
        this.app = app;
        this.storage = storage;
        this.json = json;
    }

    /** @throws ApiException 404 {@code PROJECT_NOT_FOUND} nếu học sinh chưa lưu dự án cho bài này ở trung tâm này */
    @Transactional(readOnly = true)
    List<Entry> timeline(ProjectHistoryStore.Kind kind, UUID centerId, UUID activityId, UUID studentId) {
        Entry current = switch (kind) {
            case STAGE -> stage.find(studentId, centerId, activityId).map(p -> new Entry(p.version(), p.updatedAt(), p.sizeBytes(), p.facts(), true)).orElse(null);
            case JR -> jr.find(studentId, centerId, activityId).map(p -> new Entry(p.version(), p.updatedAt(), p.sizeBytes(), p.facts(), true)).orElse(null);
            case APP -> app.find(studentId, centerId, activityId).map(p -> new Entry(p.version(), p.updatedAt(), size(p.design(), p.blocks()), null, true)).orElse(null);
        };
        if (current == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "PROJECT_NOT_FOUND", "Học sinh chưa lưu dự án cho bài này.");
        }
        List<Entry> out = new ArrayList<>();
        out.add(current);
        // Học sinh tự lưu giữa hai lần đọc thì bản vừa thành bản cũ có mặt ở cả hai nơi: giữ dòng "đang lưu".
        history.list(kind, centerId, activityId, studentId).stream().filter(v -> v.version() != current.version())
                .forEach(v -> out.add(new Entry(v.version(), v.savedAt(), v.sizeBytes(), v.facts(), false)));
        return out;
    }

    /** File của một bản (STAGE, JR): bản đang lưu hay một bản cũ. @throws ApiException 404 {@code PROJECT_NOT_FOUND} */
    StageProjectService.ProjectFile file(ProjectHistoryStore.Kind kind, UUID centerId, UUID activityId, UUID studentId, int version) {
        Optional<StageProjectService.ProjectFile> current = (kind == ProjectHistoryStore.Kind.STAGE
                ? stage.find(studentId, centerId, activityId).filter(p -> p.version() == version).map(p -> new Located(p.storageKey(), p.sizeBytes()))
                : jr.find(studentId, centerId, activityId).filter(p -> p.version() == version).map(p -> new Located(p.storageKey(), p.sizeBytes())))
                .flatMap(l -> storage.openPrivate(l.key()).map(stream -> new StageProjectService.ProjectFile(stream, l.size(), version, true)));
        if (current.isPresent()) {
            return current.get();
        }
        ProjectHistoryStore.Version old = history.find(kind, centerId, activityId, studentId, version).orElseThrow(ProjectHistoryService::notFound);
        return storage.openPrivate(old.storageKey()).map(stream -> new StageProjectService.ProjectFile(stream, old.sizeBytes(), version, true)).orElseThrow(ProjectHistoryService::notFound);
    }

    /** Một bản của dự án Xưởng App ({@code version}, {@code updatedAt}, {@code design}, {@code blocks}, như bản đang lưu ở {@code WorkshopService.teacherView}). @throws ApiException 404 */
    @Transactional(readOnly = true)
    ObjectNode app(UUID centerId, UUID activityId, UUID studentId, int version) {
        Optional<WorkshopStore.Project> current = app.find(studentId, centerId, activityId).filter(p -> p.version() == version);
        ObjectNode node = json.createObjectNode();
        if (current.isPresent()) {
            node.put("version", version);
            node.put("updatedAt", current.get().updatedAt().toString());
            node.set("design", current.get().design());
            node.set("blocks", current.get().blocks());
            return node;
        }
        ProjectHistoryStore.Version old = history.find(ProjectHistoryStore.Kind.APP, centerId, activityId, studentId, version).orElseThrow(ProjectHistoryService::notFound);
        node.put("version", version);
        node.put("updatedAt", old.savedAt().toString());
        node.set("design", old.design());
        node.set("blocks", old.blocks());
        return node;
    }

    private record Located(String key, long size) {
    }

    private long size(JsonNode design, JsonNode blocks) {
        return design.toString().getBytes(StandardCharsets.UTF_8).length + (long) blocks.toString().getBytes(StandardCharsets.UTF_8).length;
    }
}
