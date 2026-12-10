package com.moovpark.moovapp.workshop.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.workshop.SavedProjects;
import org.springframework.stereotype.Service;

import java.util.Optional;
import java.util.UUID;

/** Đọc bản đã lưu của ba loại dự án cho module {@code ai} (K12). Chỉ đọc dòng của đúng (em, trung tâm, bài). */
@Service
class SavedProjectsService implements SavedProjects {

    private final StageProjectStore stages;
    private final JrProjectStore jrs;
    private final WorkshopStore apps;
    private final ObjectMapper json;

    SavedProjectsService(StageProjectStore stages, JrProjectStore jrs, WorkshopStore apps, ObjectMapper json) {
        this.stages = stages;
        this.jrs = jrs;
        this.apps = apps;
        this.json = json;
    }

    @Override
    public Optional<JsonNode> answer(UUID studentId, UUID centerId, UUID activityId, String type) {
        return switch (type) {
            case "BLOCK_STAGE" -> stages.find(studentId, centerId, activityId).map(StageProjectStore.Project::facts);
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
}
