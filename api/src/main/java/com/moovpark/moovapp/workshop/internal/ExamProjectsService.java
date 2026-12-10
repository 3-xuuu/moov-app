package com.moovpark.moovapp.workshop.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.learning.ExamProjects;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

/**
 * Cầu nối phần thực hành của đề chứng chỉ (Nhóm 11, K5c phần B): {@code learning} chấm đề và hỏi dự án đã lưu của em qua {@link ExamProjects}; workshop giữ ba bảng dự án. Chạy trong transaction
 * của người gọi (chấm đề khoá dòng lần thi; một lần thi mới xoá dự án cũ cùng transaction với việc tạo lần thi).
 */
@Service
class ExamProjectsService implements ExamProjects {

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final WorkshopStore apps;
    private final StageProjectStore stages;
    private final JrProjectStore jrs;

    ExamProjectsService(JdbcClient jdbc, ObjectMapper json, WorkshopStore apps, StageProjectStore stages, JrProjectStore jrs) {
        this.jdbc = jdbc;
        this.json = json;
        this.apps = apps;
        this.stages = stages;
        this.jrs = jrs;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY, readOnly = true)
    public Optional<JsonNode> answer(UUID studentId, UUID centerId, UUID activityId, String type) {
        return switch (type) {
            case "APP_BUILDER" -> apps.find(studentId, centerId, activityId).map(project -> {
                ObjectNode answer = json.createObjectNode();
                answer.set("design", project.design());
                answer.set("blocks", project.blocks());
                return (JsonNode) answer;
            });
            case "BLOCK_STAGE" -> stages.find(studentId, centerId, activityId).map(StageProjectStore.Project::facts);
            case "BLOCK_JR" -> jrs.find(studentId, centerId, activityId).map(JrProjectStore.Project::facts);
            default -> Optional.empty();
        };
    }

    @Override
    @Transactional
    public void reset(UUID studentId, UUID centerId, UUID activityId, String type) {
        String table = switch (type) {
            case "APP_BUILDER" -> "app_projects";
            case "BLOCK_STAGE" -> "stage_projects";
            case "BLOCK_JR" -> "jr_projects";
            default -> null;
        };
        if (table == null) {
            return;
        }
        // Bản đang lưu VÀ các bản cũ: số version làm lại từ 1 sẽ đụng ux_project_history_version nếu để lại. File của hai loại sân khấu đi vào stage_file_trash nhờ trigger của V88 và V94.
        jdbc.sql("DELETE FROM " + table + " WHERE student_id = :student AND center_id = :center AND activity_id = :activity").param("student", studentId).param("center", centerId).param("activity", activityId).update();
        jdbc.sql("DELETE FROM project_history WHERE student_id = :student AND center_id = :center AND activity_id = :activity").param("student", studentId).param("center", centerId).param("activity", activityId).update();
    }
}
