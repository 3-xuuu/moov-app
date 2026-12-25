package com.moovpark.moovapp.content.internal;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.content.TalkTasks;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** "Tạo đề từ mẫu": dựng bài học, hệ thi, cấu hình đề và các câu trống qua ĐÚNG các dịch vụ Studio (khoá bản nháp, hạn mức, {@code ActivityCodec}), trong MỘT transaction. */
@Service
class PracticeTemplateService {

    private final CourseTreeService tree;
    private final ActivityService activities;
    private final ExamConfigService examConfigs;
    private final PracticeSetService practiceSets;
    private final ObjectMapper json;

    PracticeTemplateService(CourseTreeService tree, ActivityService activities, ExamConfigService examConfigs, PracticeSetService practiceSets, ObjectMapper json) {
        this.tree = tree;
        this.activities = activities;
        this.examConfigs = examConfigs;
        this.practiceSets = practiceSets;
        this.json = json;
    }

    /**
     * @throws ApiException 400 {@code VALIDATION_FAILED} (mẫu không có), 404 {@code COURSE_NOT_FOUND}, {@code MODULE_NOT_FOUND}, 409 {@code LESSON_LIMIT}, {@code ACTIVITY_LIMIT}
     */
    @Transactional
    CourseTreeService.LessonNode create(UUID centerId, UUID courseId, UUID moduleId, String key, String title) {
        PracticeTemplates.Template template = PracticeTemplates.find(key)
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Không có mẫu đề này."));
        tree.lockCourse(centerId, courseId);
        UUID lessonId = tree.insertLesson(centerId, courseId, moduleId, title, template.lessonKind(), template.totalMinutes());
        tree.placeByCert(moduleId, lessonId);
        practiceSets.write(lessonId, template.practiceSet());
        List<ActivityService.NewActivity> items = new ArrayList<>();
        for (PracticeTemplates.Section section : template.sections()) {
            for (PracticeTemplates.Question question : section.questions()) {
                items.add(new ActivityService.NewActivity(question.type().name(), question.title(), null, template.exam() ? section.name() : null, content(question), false));
            }
        }
        activities.insertAll(centerId, courseId, lessonId, items);
        if (template.exam()) {
            examConfigs.put(centerId, courseId, lessonId, new ExamConfigService.Config(
                    template.sections().stream().map(s -> new ExamConfigService.SectionTime(s.name(), s.minutes())).toList(), template.scoreScale(), Map.of()));
        }
        tree.touch(courseId);
        return tree.load(centerId, courseId).modules().stream().flatMap(module -> module.lessons().stream()).filter(lesson -> lesson.id().equals(lessonId)).findFirst().orElseThrow();
    }

    private ObjectNode content(PracticeTemplates.Question question) {
        return switch (question.type()) {
            case TALK -> talk(question);
            case SPEAKING -> readAloud(question);
            default -> writing(question);
        };
    }

    /** {@code maxWords} để trống: nó là trần gợi ý, số chữ tối thiểu nằm ở câu dẫn. */
    private ObjectNode writing(PracticeTemplates.Question question) {
        ObjectNode content = json.createObjectNode();
        prompt(content, question.lead(), PracticeTemplates.PLACEHOLDER);
        ObjectNode guide = content.putObject("aiGuide").put("rubric", question.rubric()).put("taskType", question.taskType());
        // ActivityCodec đòi mô tả tranh với đề có hình: để chữ "chưa soạn" để xuất bản bị chặn tới khi giáo viên mô tả thật.
        if (question.picture()) {
            guide.put("visualFacts", PracticeTemplates.PLACEHOLDER);
        }
        return content;
    }

    private ObjectNode talk(PracticeTemplates.Question question) {
        ObjectNode content = json.createObjectNode().put("rubric", question.rubric()).put("taskType", question.taskType());
        prompt(content, question.lead(), PracticeTemplates.PLACEHOLDER);
        content.put("prepSeconds", question.prepSeconds()).put("talkSeconds", question.talkSeconds());
        if (TalkTasks.IELTS_PART_2.equals(question.taskType())) {
            ArrayNode cues = content.putArray("cues");
            for (int i = 0; i < 4; i++) {
                cues.add(PracticeTemplates.PLACEHOLDER);
            }
        }
        if (TalkTasks.TOEIC_RESPOND_WITH_INFO.equals(question.taskType())) {
            content.putArray("info").addObject().put("type", "TEXT").put("markdown", PracticeTemplates.PLACEHOLDER);
        }
        if (question.picture()) {
            content.put("visualFacts", PracticeTemplates.PLACEHOLDER);
        }
        return content;
    }

    /** {@code ActivityCodec} cấm hai câu trùng chữ và cả bài toàn câu có chữ số, nên số thứ tự viết bằng chữ. */
    private ObjectNode readAloud(PracticeTemplates.Question question) {
        ObjectNode content = json.createObjectNode();
        prompt(content, question.lead());
        ArrayNode sentences = content.putArray("sentences");
        List<String> order = List.of("một", "hai", "ba", "bốn");
        for (int i = 0; i < order.size(); i++) {
            sentences.addObject().put("id", "s" + (i + 1)).put("text", PracticeTemplates.PLACEHOLDER + " (câu " + order.get(i) + ")");
        }
        return content;
    }

    private static void prompt(ObjectNode content, String... texts) {
        ArrayNode prompt = content.putArray("prompt");
        for (String text : texts) {
            prompt.addObject().put("type", "TEXT").put("markdown", text);
        }
    }
}
