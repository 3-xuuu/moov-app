package com.moovpark.moovapp.workshop.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.content.Sb3Inspector;
import com.moovpark.moovapp.storage.FileStorage;
import com.moovpark.moovapp.workshop.SavedProjects;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.util.Optional;
import java.util.UUID;

/** Đọc bản đã lưu của ba loại dự án cho module {@code ai} (K12). Chỉ đọc dòng của đúng (em, trung tâm, bài). */
@Service
class SavedProjectsService implements SavedProjects {

    private final StageProjectStore stages;
    private final JrProjectStore jrs;
    private final WorkshopStore apps;
    private final FileStorage storage;
    private final ObjectMapper json;

    SavedProjectsService(StageProjectStore stages, JrProjectStore jrs, WorkshopStore apps, FileStorage storage, ObjectMapper json) {
        this.stages = stages;
        this.jrs = jrs;
        this.apps = apps;
        this.storage = storage;
        this.json = json;
    }

    @Override
    public Optional<JsonNode> answer(UUID studentId, UUID centerId, UUID activityId, String type) {
        return switch (type) {
            case "BLOCK_STAGE" -> stages.find(studentId, centerId, activityId).map(this::stageFactsWithTree);
            case "BLOCK_JR" -> jrs.find(studentId, centerId, activityId).map(JrProjectStore.Project::facts);
            case "APP_BUILDER" -> apps.find(studentId, centerId, activityId).map(p -> {
                ObjectNode out = json.createObjectNode();
                out.set("design", p.design());
                out.set("blocks", p.blocks());
                return (JsonNode) out;
            });
            default -> Optional.empty();
        };
    }

    /**
     * Facts của Sân khấu Khối: bản lưu mới đã có {@code block_tree}; bản cũ đọc lại file .sb3 trong bucket để tạo cây khối cho Buddy. Không có
     * cây hay file hỏng thì vẫn trả facts cũ (không làm hỏng lượt hỏi Buddy).
     */
    private JsonNode stageFactsWithTree(StageProjectStore.Project project) {
        if (project.facts().path("block_tree").isObject() && !project.facts().path("block_tree").isEmpty()) {
            return project.facts();
        }
        Optional<InputStream> opened = storage.openPrivate(project.storageKey());
        if (opened.isEmpty()) {
            return project.facts();
        }
        try (InputStream in = opened.get()) {
            Sb3Inspector.Facts fresh = Sb3Inspector.inspect(in, project.sizeBytes());
            ObjectNode merged = (ObjectNode) project.facts().deepCopy();
            merged.set("block_tree", json.valueToTree(fresh.blockTree()));
            return merged;
        } catch (IOException | Sb3Inspector.Invalid e) {
            return project.facts();
        }
    }
}
