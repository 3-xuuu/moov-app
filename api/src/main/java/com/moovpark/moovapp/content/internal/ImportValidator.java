package com.moovpark.moovapp.content.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.content.CourseImports;
import com.moovpark.moovapp.content.CourseImports.ActivityImport;
import com.moovpark.moovapp.content.CourseImports.DraftError;
import com.moovpark.moovapp.content.CourseImports.ExamSection;
import com.moovpark.moovapp.content.CourseImports.ExamSpec;
import com.moovpark.moovapp.content.CourseImports.LessonImport;
import com.moovpark.moovapp.content.CourseImports.MediaDraft;
import com.moovpark.moovapp.content.CourseImports.ModuleImport;
import com.moovpark.moovapp.content.CourseSubjects;
import com.moovpark.moovapp.content.PracticeSet;
import com.moovpark.moovapp.content.PublishedCourses;
import com.moovpark.moovapp.content.StudioDrafts;
import com.moovpark.moovapp.content.internal.activity.ActivityCodec;
import com.moovpark.moovapp.content.internal.activity.ActivityContent;
import com.moovpark.moovapp.content.internal.activity.ActivityType;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Kiểm bản nháp khoá do AI dựng sẵn ({@link CourseImports}) và đọc nó thành {@link CourseImports.Draft}, KHÔNG ghi gì (lát I2; {@code dryRun} của lát I5 chỉ gọi lớp này).
 *
 * <p>Khác các service của Studio (dừng ở lỗi đầu tiên), bộ kiểm này GOM MỌI lỗi theo {@code path} để dev AI sửa một lượt. Không có luật nào viết lại ở đây: mỗi luật gọi ĐÚNG bộ kiểm mà
 * thao tác tay hay lúc xuất bản dùng ({@link ActivityCodec}, {@link ExamConfigService#validate}, {@link CoursePublishService#checkExamConfigs}), nên bản nháp qua
 * được đây thì qua được lúc dựng. Mỗi lỗi mang mã của Studio khi cùng một luật; lỗi riêng của định dạng bản nháp (trường lạ, thiếu trường, id media tạm) có mã riêng.</p>
 *
 * <p>Id media tạm {@code frame:<id>} trong {@code content} được thay bằng một UUID giả tất định TRƯỚC khi qua codec (codec đọc strict, không nhận chuỗi lạ ở trường UUID): lúc đó codec mới
 * lộ ra media nào được tham chiếu và loại gì, để đối chiếu với {@code media[]}.</p>
 *
 * <p>Trường lạ là LỖI, không bị bỏ qua lặng lẽ: bản nháp mang thông tin mà bộ nhập không giữ thì mất thông tin mà không ai biết.</p>
 */
@Component
class ImportValidator {

    private static final Pattern DRAFT_ID = Pattern.compile(CourseImports.DRAFT_ID_PATTERN);
    private static final Pattern FRAME = Pattern.compile("frame:([A-Za-z0-9._-]{1,64})");
    private static final Pattern MEDIA_ID = Pattern.compile("[A-Za-z0-9._-]{1,64}");
    private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");
    private static final Pattern TAG = Pattern.compile("[A-Za-z0-9_-]{1,30}");
    private static final Pattern STRING_KEY = Pattern.compile("[A-Za-z0-9._:-]{1,100}");
    private static final Set<String> LOCALES = Set.of("vi", "en");
    private static final Set<String> MEDIA_KINDS = Set.of("IMAGE", "PROJECT", "JR_PROJECT");
    private static final Set<String> IMAGE_TYPES = Set.of("image/png", "image/jpeg", "image/webp");

    private static final int MAX_MEDIA = 2000;
    private static final long MAX_MEDIA_BYTES = 32L * 1024 * 1024;
    /** Trùng {@code ck_media_assets_render_spec} (V142). */
    private static final int MAX_SOURCE_BYTES = 65536;
    /** Trùng {@code ck_activities_meta} (V142). */
    private static final int MAX_META_BYTES = 8192;
    /** Trùng {@code ck_lessons_teacher_note} (V142), đếm theo code point như {@code char_length}. */
    private static final int MAX_TEACHER_NOTE = 8000;
    private static final int MAX_STRINGS = 5000;
    private static final int MAX_STRING_LENGTH = 2000;

    private final ActivityCodec codec;
    private final PlatformSettings settings;
    private final JdbcClient jdbc;

    ImportValidator(ActivityCodec codec, PlatformSettings settings, JdbcClient jdbc) {
        this.codec = codec;
        this.settings = settings;
        this.jdbc = jdbc;
    }

    /**
     * @param centerId trung tâm nhận khoá (để kiểm media thật có trong thư viện của chính nó)
     * @param requireDraftId {@code true} cho đường nhập (khoá idempotency bắt buộc); {@code false} cho bản nháp cũ của {@code fromCourseJob} không có {@code draftId}
     */
    CourseImports.Validation validate(UUID centerId, JsonNode root, boolean requireDraftId) {
        return new Run(centerId).run(root, requireDraftId);
    }

    /** Một lần kiểm: giữ danh sách lỗi và những gì các phần của bản nháp cần biết về nhau (media, số bài tập, dự án tốt nghiệp). */
    private final class Run {

        private final UUID centerId;
        private final List<DraftError> errors = new ArrayList<>();
        private boolean truncated;
        /** Loại của từng id media khai ở {@code media[]}. */
        private final Map<String, String> mediaKinds = new HashMap<>();
        /** UUID giả thay cho {@code frame:<id>} (xem lớp) và loại của media nó đại diện. */
        private final Map<UUID, String> dummyKinds = new HashMap<>();
        /** Media tham chiếu bằng UUID thật (không phải {@code frame:}): phải có sẵn trong thư viện của trung tâm. */
        private final Map<UUID, String[]> literalRefs = new LinkedHashMap<>();
        /** Ngôn ngữ của từng id media khai ở {@code media[]} ({@code ""} là bản không locale), để chọn ảnh theo ngôn ngữ khoá lúc dựng. */
        private final Map<String, Set<String>> mediaLocales = new HashMap<>();
        private String language;
        private int capstones;
        private int activityTotal;

        Run(UUID centerId) {
            this.centerId = centerId;
        }

        CourseImports.Validation run(JsonNode root, boolean requireDraftId) {
            if (root == null || !root.isObject()) {
                err("", "DRAFT_INVALID", "Bản nháp phải là một đối tượng JSON.");
                return result(null);
            }
            keys(root, "", Set.of("schemaVersion", "draftId", "title", "description", "teachingLanguage", "subject", "levels", "world", "modules", "media", "strings", "targetCenterId"));
            JsonNode version = root.get("schemaVersion");
            if (version != null && !version.isNull() && !(version.isIntegralNumber() && version.asInt() == CourseImports.SCHEMA_VERSION)) {
                err("schemaVersion", "SCHEMA_VERSION_UNSUPPORTED", "Chỉ hỗ trợ schemaVersion " + CourseImports.SCHEMA_VERSION + ".");
            }
            String draftId = str(root, "", "draftId", requireDraftId, 64);
            if (draftId != null && !DRAFT_ID.matcher(draftId).matches()) {
                err("draftId", "DRAFT_ID_INVALID", "draftId dạng <jobId> hoặc <jobId>:v<n>; jobId gồm chữ, số, _ và -, từ 1 đến 56 ký tự.");
            }
            // Trung tâm đích do ai-service ghi lúc dựng bản nháp (bản kéo bằng /from-ai BẮT BUỘC có, xem CourseImportService.fetchDraft); có thì phải đúng trung tâm đang nhập.
            JsonNode target = root.get("targetCenterId");
            if (target != null && !target.isNull() && !(target.isTextual() && target.asText().equalsIgnoreCase(centerId.toString()))) {
                err("targetCenterId", "TARGET_CENTER_MISMATCH", "Bản nháp dành cho một trung tâm khác.");
            }
            String title = str(root, "", "title", true, 200);
            String description = str(root, "", "description", false, 2000);
            String language = str(root, "", "teachingLanguage", true, 8);
            if (language != null && !LOCALES.contains(language)) {
                err("teachingLanguage", "LANGUAGE_UNSUPPORTED", "Ngôn ngữ giảng dạy chỉ là vi hoặc en.");
                language = null;
            }
            this.language = language;
            String subject = str(root, "", "subject", false, 20);
            if (subject != null && !CourseSubjects.ALL.contains(subject)) {
                err("subject", "SUBJECT_INVALID", "Môn phải là một trong " + String.join(", ", CourseSubjects.ALL) + ".");
                subject = null;
            }
            List<String> levels = levels(root);
            String world = str(root, "", "world", false, 40);
            if (world != null && jdbc.sql("SELECT count(*) FROM worlds WHERE slug = :slug AND active").param("slug", world).query(Integer.class).single() == 0) {
                err("world", "WORLD_INVALID", "Thế giới \"" + world + "\" không có hoặc đã tắt.");
            }
            List<MediaDraft> media = media(root);
            Map<String, Map<String, String>> strings = strings(root);
            List<ModuleImport> modules = modules(root);
            if (activityTotal > settings.getInt("content.max_activities_per_course")) {
                err("modules", "ACTIVITY_LIMIT", "Mỗi khoá tối đa " + settings.getInt("content.max_activities_per_course") + " bài tập (bản nháp có " + activityTotal + ").");
            }
            checkExamPrerequisites(modules);
            checkLiteralMedia();
            return result(new CourseImports.Draft(draftId, title, description, language, subject, levels, world, modules, media, strings));
        }

        /**
         * Luật thi đòi điều kiện mà khoá không thể đáp ứng thì không ai thi được, và {@code publish} không bắt: đòi thi thử khi khoá không có đề MOCK, hay đòi xong nhiều bài học hơn số bài
         * học thường có bài tập ({@code LearningService.lessonsDone} chỉ đếm loại này).
         */
        private void checkExamPrerequisites(List<ModuleImport> modules) {
            long mocks = 0;
            long lessonsWithActivities = 0;
            for (ModuleImport m : modules) {
                for (LessonImport l : m == null ? List.<LessonImport>of() : m.lessons()) {
                    if (l == null) {
                        continue;
                    }
                    mocks += "MOCK".equals(l.examRole()) ? 1 : 0;
                    lessonsWithActivities += "STANDARD".equals(l.kind()) && !l.activities().isEmpty() ? 1 : 0;
                }
            }
            boolean cert = false;
            for (int i = 0; i < modules.size(); i++) {
                ModuleImport m = modules.get(i);
                for (int j = 0; j < (m == null ? 0 : m.lessons().size()); j++) {
                    LessonImport l = m.lessons().get(j);
                    if (l != null && cert && !l.capstone()) {
                        err("modules[" + i + "].lessons[" + j + "]", "CERT_NOT_LAST", "Đề chứng chỉ phải là bài cuối của khoá: sau nó chỉ được có dự án tốt nghiệp.");
                    }
                    boolean isCert = l != null && "CERT".equals(l.examRole());
                    if (isCert && cert) {
                        err("modules[" + i + "].lessons[" + j + "].examRole", "CERT_EXAM_EXISTS", "Mỗi khoá chỉ có một đề chứng chỉ.");
                    }
                    cert |= isCert;
                    StudioDrafts.ExamRulesDraft rules = l == null || l.exam() == null ? null : l.exam().rules();
                    if (rules == null) {
                        continue;
                    }
                    String at = "modules[" + i + "].lessons[" + j + "].exam.rules.";
                    if (rules.requiresMock() && mocks == 0) {
                        err(at + "requiresMock", "EXAM_CONFIG_MISMATCH", "Đề đòi đã nộp một đề thi thử (requiresMock) nhưng khoá không có đề nào có examRole = MOCK.");
                    }
                    if (rules.minLessonsDone() != null && rules.minLessonsDone() > lessonsWithActivities) {
                        err(at + "minLessonsDone", "EXAM_CONFIG_MISMATCH", "Đề đòi xong " + rules.minLessonsDone() + " bài học nhưng khoá chỉ có " + lessonsWithActivities + " bài học thường có bài tập.");
                    }
                }
            }
        }

        private CourseImports.Validation result(CourseImports.Draft draft) {
            return new CourseImports.Validation(List.copyOf(errors), truncated, errors.isEmpty() ? draft : null);
        }

        // ── Khoá ────────────────────────────────────────────────────────────────

        private List<String> levels(JsonNode root) {
            List<String> out = new ArrayList<>();
            JsonNode node = root.get("levels");
            if (node == null || node.isNull()) {
                return out;
            }
            if (!node.isArray()) {
                err("levels", "WRONG_TYPE", "levels phải là mảng chuỗi.");
                return out;
            }
            if (node.size() > 6) {
                err("levels", "TOO_MANY", "Tối đa 6 cấp độ.");
            }
            for (int i = 0; i < node.size(); i++) {
                JsonNode level = node.get(i);
                if (!level.isTextual() || level.asText().isBlank() || level.asText().length() > 20) {
                    err("levels[" + i + "]", "LEVEL_INVALID", "Mỗi cấp độ là chuỗi không trống, tối đa 20 ký tự.");
                } else {
                    out.add(level.asText());
                }
            }
            return out;
        }

        private List<ModuleImport> modules(JsonNode root) {
            List<ModuleImport> out = new ArrayList<>();
            JsonNode node = root.get("modules");
            if (node == null || node.isNull()) {
                err("modules", "REQUIRED", "Thiếu modules.");
                return out;
            }
            if (!node.isArray() || node.isEmpty()) {
                err("modules", "REQUIRED", "modules phải là mảng có ít nhất một chương.");
                return out;
            }
            int max = settings.getInt("content.max_modules_per_course");
            if (node.size() > max) {
                err("modules", "MODULE_LIMIT", "Mỗi khoá tối đa " + max + " chương (bản nháp có " + node.size() + ").");
            }
            int lessons = 0;
            for (JsonNode module : node) {
                lessons += module.path("lessons").size();
            }
            int perCourse = settings.getInt("content.max_lessons_per_course");
            if (lessons > perCourse) {
                err("modules", "COURSE_LESSON_LIMIT", "Mỗi khoá tối đa " + perCourse + " bài học (bản nháp có " + lessons + ").");
            }
            for (int i = 0; i < node.size(); i++) {
                out.add(module(node.get(i), "modules[" + i + "]"));
            }
            return out;
        }

        private ModuleImport module(JsonNode m, String path) {
            if (!m.isObject()) {
                err(path, "WRONG_TYPE", "Chương phải là một đối tượng.");
                return null;
            }
            keys(m, path, Set.of("title", "lessons"));
            String title = str(m, path, "title", true, 200);
            List<LessonImport> lessons = new ArrayList<>();
            JsonNode node = m.get("lessons");
            if (node == null || !node.isArray()) {
                err(path + ".lessons", "REQUIRED", "lessons phải là mảng.");
            } else {
                int max = settings.getInt("content.max_lessons_per_module");
                if (node.size() > max) {
                    err(path + ".lessons", "LESSON_LIMIT", "Mỗi chương tối đa " + max + " bài học (có " + node.size() + ").");
                }
                for (int i = 0; i < node.size(); i++) {
                    lessons.add(lesson(node.get(i), path + ".lessons[" + i + "]"));
                }
            }
            return new ModuleImport(title, lessons);
        }

        // ── Bài học và đề thi ───────────────────────────────────────────────────

        private LessonImport lesson(JsonNode l, String path) {
            if (!l.isObject()) {
                err(path, "WRONG_TYPE", "Bài học phải là một đối tượng.");
                return null;
            }
            keys(l, path, Set.of("title", "kind", "timeLimitMinutes", "plan", "examRole", "capstone", "teacherNote", "exam", "activities", "practiceSet"));
            String title = str(l, path, "title", true, 200);
            String kind = str(l, path, "kind", true, 10);
            if (kind != null && !kind.equals("STANDARD") && !kind.equals("EXAM")) {
                err(path + ".kind", "LESSON_KIND_INVALID", "kind phải là STANDARD hoặc EXAM.");
                kind = null;
            }
            boolean exam = "EXAM".equals(kind);
            Integer minutes = integer(l, path, "timeLimitMinutes", 1, 300);
            if (minutes != null && kind != null && !exam) {
                err(path + ".timeLimitMinutes", "LESSON_INVALID", "Chỉ đề thi (EXAM) mới có giờ làm bài.");
            }
            JsonNode plan = l.get("plan");
            if (plan != null && !plan.isNull() && !plan.isArray()) {
                err(path + ".plan", "WRONG_TYPE", "plan phải là mảng hoặc null.");
                plan = null;
            }
            String role = str(l, path, "examRole", false, 12);
            if (role != null) {
                if (!ExamConfigService.ROLES.contains(role)) {
                    err(path + ".examRole", "EXAM_ROLE_INVALID", "Vai trò của đề phải là CHECKPOINT, MOCK hoặc CERT.");
                    role = null;
                } else if (kind != null && !exam) {
                    err(path + ".examRole", "LESSON_INVALID", "Chỉ đề thi (EXAM) mới có vai trò.");
                }
            }
            String note = teacherNote(l, path);
            boolean capstone = Boolean.TRUE.equals(bool(l, path, "capstone"));
            JsonNode examNode = l.get("exam");
            boolean hasExam = examNode != null && !examNode.isNull();
            if (hasExam && kind != null && !exam) {
                err(path + ".exam", "EXAM_NOT_ALLOWED", "Chỉ bài học EXAM mới có cấu hình đề (exam).");
            }
            int before = errors.size();
            ExamSpec spec = hasExam && exam ? examSpec(examNode, path + ".exam") : null;
            boolean specOk = errors.size() == before;

            List<ActivityImport> activities = new ArrayList<>();
            JsonNode list = l.get("activities");
            if (list == null || !list.isArray()) {
                err(path + ".activities", "REQUIRED", "activities phải là mảng.");
            } else {
                int max = settings.getInt("content.max_activities_per_lesson");
                if (list.size() > max) {
                    err(path + ".activities", "ACTIVITY_LIMIT", "Mỗi bài học tối đa " + max + " bài tập (có " + list.size() + ").");
                }
                activityTotal += list.size();
                for (int i = 0; i < list.size(); i++) {
                    activities.add(activity(list.get(i), path + ".activities[" + i + "]", kind == null ? null : exam, role));
                }
            }
            if (capstone) {
                capstone(path, kind, exam, activities);
            }
            if (exam && specOk) {
                checkExam(path, title, role, spec, activities);
            }
            return new LessonImport(title, kind, minutes, plan, role, capstone, note, spec, activities, practiceSet(l, path));
        }

        /** Tuỳ chọn: vắng hay null là không đặt. */
        private PracticeSet practiceSet(JsonNode l, String path) {
            JsonNode node = l.get("practiceSet");
            if (node == null || node.isNull()) {
                return null;
            }
            String at = path + ".practiceSet";
            if (!node.isObject()) {
                err(at, "WRONG_TYPE", "practiceSet phải là một đối tượng hoặc null.");
                return null;
            }
            keys(node, at, Set.of("skill", "system", "variant"));
            PracticeSet set = new PracticeSet(node.path("skill").asText(null), node.path("system").asText(null), node.path("variant").asText(null));
            if (set.problem() != null) {
                err(at, "PRACTICE_SET_INVALID", set.problem());
                return null;
            }
            return set;
        }

        /** Dự án tốt nghiệp: bài học thường, tối đa một mỗi khoá (V102), có ít nhất một bài dự án (như lúc xuất bản). */
        private void capstone(String path, String kind, boolean exam, List<ActivityImport> activities) {
            if (kind == null) {
                return;
            }
            if (exam) {
                err(path + ".capstone", "CAPSTONE_INVALID", "Dự án tốt nghiệp phải là bài học thường (STANDARD), không phải đề thi.");
                return;
            }
            if (++capstones > 1) {
                err(path + ".capstone", "CAPSTONE_INVALID", "Mỗi khoá chỉ có một dự án tốt nghiệp.");
            }
            boolean project = activities.stream().anyMatch(a -> a != null && a.activity() != null && PublishedCourses.CAPSTONE_TYPES.contains(a.activity().type()));
            if (!project) {
                err(path + ".capstone", "CAPSTONE_INVALID", "Dự án tốt nghiệp cần ít nhất một bài dự án (Sân khấu Bé, Sân khấu Khối hoặc Xưởng App).");
            }
        }

        private String teacherNote(JsonNode l, String path) {
            JsonNode node = l.get("teacherNote");
            if (node == null || node.isNull()) {
                return null;
            }
            String at = path + ".teacherNote";
            if (!node.isTextual()) {
                err(at, "WRONG_TYPE", "teacherNote phải là chuỗi.");
                return null;
            }
            String text = node.asText();
            if (text.isBlank()) {
                err(at, "TEACHER_NOTE_BLANK", "teacherNote không được chỉ có khoảng trắng: bỏ trường này nếu không có ghi chú.");
                return null;
            }
            if (text.codePointCount(0, text.length()) > MAX_TEACHER_NOTE) {
                err(at, "TEACHER_NOTE_TOO_LONG", "teacherNote tối đa " + MAX_TEACHER_NOTE + " ký tự.");
                return null;
            }
            return text;
        }

        private ExamSpec examSpec(JsonNode e, String path) {
            if (!e.isObject()) {
                err(path, "WRONG_TYPE", "exam phải là một đối tượng.");
                return null;
            }
            keys(e, path, Set.of("sections", "rules", "draw"));
            List<ExamSection> sections = new ArrayList<>();
            JsonNode sectionList = e.get("sections");
            if (sectionList != null && !sectionList.isNull()) {
                if (!sectionList.isArray()) {
                    err(path + ".sections", "WRONG_TYPE", "sections phải là mảng.");
                } else {
                    for (int i = 0; i < sectionList.size(); i++) {
                        String at = path + ".sections[" + i + "]";
                        JsonNode s = sectionList.get(i);
                        if (!s.isObject()) {
                            err(at, "WRONG_TYPE", "Phần phải là một đối tượng {name, minutes}.");
                            continue;
                        }
                        keys(s, at, Set.of("name", "minutes"));
                        String name = str(s, at, "name", true, 60);
                        Integer minutes = integer(s, at, "minutes", 1, ExamConfigService.MAX_MINUTES);
                        if (minutes == null && s.get("minutes") == null) {
                            err(at + ".minutes", "REQUIRED", "Thiếu minutes.");
                        }
                        if (name != null && minutes != null) {
                            sections.add(new ExamSection(name, minutes));
                        }
                    }
                }
            }
            StudioDrafts.ExamRulesDraft rules = null;
            JsonNode ruleNode = e.get("rules");
            if (ruleNode != null && !ruleNode.isNull()) {
                rules = rules(ruleNode, path + ".rules");
            }
            List<CourseImports.DrawRule> drawRules = new ArrayList<>();
            Integer all = null;
            JsonNode draw = e.get("draw");
            if (draw != null && !draw.isNull()) {
                String at = path + ".draw";
                if (!draw.isObject()) {
                    err(at, "WRONG_TYPE", "draw phải là một đối tượng.");
                } else {
                    keys(draw, at, Set.of("rules", "all"));
                    all = integer(draw, at, "all", 1, ExamConfigService.MAX_DRAW_ALL);
                    JsonNode list = draw.get("rules");
                    if (list != null && !list.isNull()) {
                        if (!list.isArray()) {
                            err(at + ".rules", "WRONG_TYPE", "rules phải là mảng {tag, count}.");
                        } else {
                            for (int i = 0; i < list.size(); i++) {
                                String ruleAt = at + ".rules[" + i + "]";
                                JsonNode r = list.get(i);
                                if (!r.isObject()) {
                                    err(ruleAt, "WRONG_TYPE", "Luật bốc phải là một đối tượng {tag, count}.");
                                    continue;
                                }
                                keys(r, ruleAt, Set.of("tag", "count"));
                                String tag = str(r, ruleAt, "tag", true, 30);
                                Integer count = integer(r, ruleAt, "count", 1, 100);
                                if (count == null && r.get("count") == null) {
                                    err(ruleAt + ".count", "REQUIRED", "Thiếu count.");
                                }
                                if (tag != null && count != null) {
                                    drawRules.add(new CourseImports.DrawRule(tag, count));
                                }
                            }
                        }
                    }
                }
            }
            return new ExamSpec(sections, rules, drawRules, all);
        }

        private StudioDrafts.ExamRulesDraft rules(JsonNode r, String path) {
            if (!r.isObject()) {
                err(path, "WRONG_TYPE", "rules phải là một đối tượng.");
                return null;
            }
            keys(r, path, Set.of("passScore", "maxAttempts", "waitHours", "minLessonsDone", "requiresMock", "passMode", "passCount", "shuffleQuestions", "shuffleOptions", "showAnswers",
                    "scoreCounts"));
            Integer passScore = integer(r, path, "passScore", Integer.MIN_VALUE, Integer.MAX_VALUE);
            if (r.get("passScore") == null || r.get("passScore").isNull()) {
                err(path + ".passScore", "REQUIRED", "Thiếu passScore (phần trăm điểm đạt).");
            }
            Integer maxAttempts = integer(r, path, "maxAttempts", Integer.MIN_VALUE, Integer.MAX_VALUE);
            Integer waitHours = integer(r, path, "waitHours", Integer.MIN_VALUE, Integer.MAX_VALUE);
            Integer minLessonsDone = integer(r, path, "minLessonsDone", Integer.MIN_VALUE, Integer.MAX_VALUE);
            Integer passCount = integer(r, path, "passCount", Integer.MIN_VALUE, Integer.MAX_VALUE);
            Boolean requiresMock = bool(r, path, "requiresMock");
            Boolean shuffleQuestions = bool(r, path, "shuffleQuestions");
            Boolean shuffleOptions = bool(r, path, "shuffleOptions");
            String passMode = str(r, path, "passMode", false, 20);
            String showAnswers = str(r, path, "showAnswers", false, 30);
            String scoreCounts = str(r, path, "scoreCounts", false, 10);
            if (passScore == null) {
                return null;
            }
            // Giá trị ngoài khoảng và giá trị liệt kê lạ do ExamConfigService.validate báo (cùng câu chữ với lúc lưu tay), nên ở đây chỉ gom lại.
            return new StudioDrafts.ExamRulesDraft(passScore, maxAttempts, waitHours == null ? 0 : waitHours, passMode, passCount, Boolean.TRUE.equals(shuffleQuestions),
                    Boolean.TRUE.equals(shuffleOptions), showAnswers, scoreCounts, minLessonsDone, Boolean.TRUE.equals(requiresMock));
        }

        /**
         * Luật của đề bằng đúng bộ kiểm của Studio: cấu hình ({@link ExamConfigService#validate}: phần, luật thi, luật bốc) rồi luật lúc xuất bản
         * ({@link CoursePublishService#checkExamConfigs}: phần khớp bài tập, bốc đủ câu, bài dự án chỉ trong đề CERT). Mỗi đề tối đa hai lỗi (các bộ kiểm dừng ở lỗi đầu của chúng).
         */
        private void checkExam(String path, String title, String role, ExamSpec spec, List<ActivityImport> activities) {
            List<ExamConfigService.SectionTime> sections = new ArrayList<>();
            ExamConfigService.ExamRuleSet rules = null;
            ExamConfigService.ExamDrawConfig draw = null;
            if (spec != null) {
                spec.sections().forEach(s -> sections.add(new ExamConfigService.SectionTime(s.name(), s.minutes())));
                StudioDrafts.ExamRulesDraft r = spec.rules();
                if (r != null) {
                    rules = new ExamConfigService.ExamRuleSet(r.passScore(), r.maxAttempts(), r.waitHours(), r.minLessonsDone(), r.requiresMock(), r.passMode(), r.passCount(),
                            r.shuffleQuestions(), r.shuffleOptions(), r.showAnswers(), r.scoreCounts());
                }
            }
            // Id bài tập tạm (cần để gắn thẻ bốc với bài): suy từ vị trí nên cùng bản nháp ra cùng id.
            List<CourseTreeService.ActivityNode> nodes = new ArrayList<>();
            Map<UUID, String> tags = new LinkedHashMap<>();
            for (int i = 0; i < activities.size(); i++) {
                ActivityImport a = activities.get(i);
                if (a == null || a.activity() == null) {
                    continue;
                }
                UUID id = UUID.nameUUIDFromBytes((path + "#" + i).getBytes(StandardCharsets.UTF_8));
                nodes.add(new CourseTreeService.ActivityNode(id, a.activity().type(), a.activity().title(), a.activity().points() == null ? 0 : a.activity().points(), a.activity().section(), i,
                        a.activity().hintEnabled()));
                if (a.tag() != null) {
                    tags.put(id, a.tag());
                }
            }
            if (spec != null && (spec.drawAll() != null || !spec.drawRules().isEmpty()) || !tags.isEmpty()) {
                List<ExamConfigService.ExamDrawRule> drawRules = new ArrayList<>();
                if (spec != null) {
                    spec.drawRules().forEach(d -> drawRules.add(new ExamConfigService.ExamDrawRule(d.tag(), d.count())));
                }
                draw = new ExamConfigService.ExamDrawConfig(tags, drawRules, spec == null ? null : spec.drawAll());
            }
            ExamConfigService.Config config;
            try {
                config = ExamConfigService.validate(new ExamConfigService.Config(sections, "NONE", Map.of(), role, rules, draw));
            } catch (ApiException e) {
                err(path + ".exam", e.code(), e.getMessage());
                return;
            }
            UUID lessonId = UUID.nameUUIDFromBytes(path.getBytes(StandardCharsets.UTF_8));
            CourseTreeService.LessonNode lesson = new CourseTreeService.LessonNode(lessonId, title == null ? "" : title, "EXAM", null, 0, List.of(), nodes);
            try {
                CoursePublishService.checkExamConfigs(List.of(new CourseTreeService.ModuleNode(UUID.randomUUID(), "", 0, List.of(lesson))), Map.of(lessonId, config));
            } catch (ApiException e) {
                err(path, e.code(), e.getMessage());
            }
        }

        // ── Bài tập ─────────────────────────────────────────────────────────────

        /** @param exam null khi loại bài học chưa rõ (đã báo lỗi ở bài học): bỏ các luật phụ thuộc loại bài học, để không báo thêm lỗi giả. */
        private ActivityImport activity(JsonNode a, String path, Boolean exam, String examRole) {
            if (!a.isObject()) {
                err(path, "WRONG_TYPE", "Bài tập phải là một đối tượng.");
                return null;
            }
            keys(a, path, Set.of("type", "title", "points", "section", "hintEnabled", "content", "tag", "meta"));
            String typeName = str(a, path, "type", true, 16);
            ActivityType type = null;
            if (typeName != null) {
                try {
                    type = ActivityType.valueOf(typeName);
                } catch (IllegalArgumentException e) {
                    err(path + ".type", "ACTIVITY_INVALID", "Loại bài không hợp lệ: " + typeName + ".");
                }
            }
            // Môn chỉ GỢI Ý dạng bài (CourseSubjects), như soạn tay: khoá lập trình vẫn có MATCH, NUMERIC.
            String title = str(a, path, "title", true, 200);
            Integer points = integer(a, path, "points", 0, 1000);
            String section = str(a, path, "section", false, 60);
            boolean hint = Boolean.TRUE.equals(bool(a, path, "hintEnabled"));
            String tag = str(a, path, "tag", false, 30);
            if (tag != null) {
                if (!TAG.matcher(tag).matches()) {
                    err(path + ".tag", "TAG_INVALID", "Thẻ nhóm gồm chữ, số, gạch ngang hoặc gạch dưới, 1 đến 30 ký tự.");
                } else if (Boolean.FALSE.equals(exam)) {
                    err(path + ".tag", "TAG_NOT_ALLOWED", "Thẻ bốc chỉ dùng trong đề thi (EXAM).");
                }
            }
            JsonNode meta = a.get("meta");
            if (meta != null && !meta.isNull()) {
                if (!meta.isObject()) {
                    err(path + ".meta", "WRONG_TYPE", "meta phải là một đối tượng.");
                    meta = null;
                } else if (jsonbBytes(meta) > MAX_META_BYTES) {
                    err(path + ".meta", "META_TOO_LARGE", "meta tối đa " + MAX_META_BYTES + " byte.");
                    meta = null;
                }
            } else {
                meta = null;
            }
            if (type != null && exam != null) {
                typeRules(path, type, exam, examRole, section, hint);
            }
            JsonNode content = a.get("content");
            if (content == null || content.isNull()) {
                err(path + ".content", "REQUIRED", "Thiếu content.");
            } else if (type != null) {
                content(type, content, path + ".content");
            }
            if (typeName == null || title == null) {
                return null;
            }
            return new ActivityImport(new StudioDrafts.ActivityDraft(typeName, title, points, section, hint, content), tag, meta);
        }

        /** Luật loại bài theo bài học: các câu và mã lỗi của {@code ActivityService.checkExamRules} và {@code checkHint}, để dev AI thấy đúng lỗi của Studio. */
        private void typeRules(String path, ActivityType type, boolean exam, String examRole, String section, boolean hint) {
            if (exam && type == ActivityType.CODE_GRID) {
                err(path + ".type", "ACTIVITY_INVALID", "Bài lập trình Robot không dùng trong đề thi.");
            }
            if (exam && type == ActivityType.CODE_TEXT) {
                err(path + ".type", "ACTIVITY_INVALID", "Bài lập trình bằng chữ không dùng trong đề thi.");
            }
            if (exam && type == ActivityType.TALK) {
                err(path + ".type", "ACTIVITY_INVALID", "Bài nói tự do không dùng trong đề thi.");
            }
            if (exam && type.project() && !"CERT".equals(examRole)) {
                err(path + ".type", "ACTIVITY_INVALID", "Bài dự án (Xưởng App, Sân khấu Khối, Sân khấu Bé) chỉ dùng trong đề thi chứng chỉ. Đặt examRole = CERT cho đề.");
            }
            if (!exam && section != null) {
                err(path + ".section", "ACTIVITY_INVALID", "Phần (kỹ năng) chỉ có trong đề thi.");
            }
            if (hint && !type.hintable()) {
                err(path + ".hintEnabled", "ACTIVITY_INVALID", "Loại bài này không có gợi ý AI.");
            } else if (hint && exam) {
                err(path + ".hintEnabled", "ACTIVITY_INVALID", "Đề thi không có gợi ý AI.");
            }
        }

        /** Thay id media tạm rồi qua {@link ActivityCodec} (cùng bộ kiểm lúc lưu), cỡ JSON và loại media tham chiếu. Bản nháp giữ nội dung NGUYÊN BẢN (còn {@code frame:}). */
        private void content(ActivityType type, JsonNode content, String path) {
            int before = errors.size();
            JsonNode replaced = replaceFrames(content, path);
            if (errors.size() > before) {
                return;
            }
            ActivityCodec.Parsed parsed;
            try {
                parsed = codec.parse(type, replaced);
            } catch (ApiException e) {
                err(path, e.code(), e.getMessage());
                return;
            }
            int max = parsed.content() instanceof ActivityContent.CodeText ? Math.max(settings.getInt("content.max_activity_bytes"), ActivityContent.CodeText.MAX_TOTAL)
                    : settings.getInt("content.max_activity_bytes");
            if (parsed.json().toString().length() > max) {
                err(path, "ACTIVITY_INVALID", "Nội dung bài không hợp lệ: quá dài (tối đa " + max + " ký tự).");
            }
            for (ActivityContent.MediaRef ref : parsed.content().mediaRefs()) {
                String declared = dummyKinds.get(ref.id());
                if (declared == null) {
                    literalRefs.putIfAbsent(ref.id(), new String[] {ref.kind(), path});
                } else if (!declared.equals(ref.kind())) {
                    err(path, "MEDIA_KIND_MISMATCH", "Chỗ này cần media loại " + ref.kind() + " nhưng bản nháp khai " + declared + ".");
                }
            }
        }

        /**
         * Bản sao của {@code node} với mọi chuỗi ĐÚNG dạng {@code frame:<id>} (cả chuỗi, không thêm chữ) thành UUID giả của id đó; id không có ở {@code media[]} là lỗi. Đây là dạng được giữ
         * riêng làm id media tạm: chuỗi khác dù bắt đầu bằng "frame:" vẫn là chữ thường.
         */
        private JsonNode replaceFrames(JsonNode node, String path) {
            if (node.isTextual()) {
                String text = node.asText();
                if (!text.startsWith("frame:")) {
                    return node;
                }
                Matcher m = FRAME.matcher(text);
                if (!m.matches()) {
                    // Chữ thường bắt đầu bằng "frame:" (câu hỏi về "khung hình"...) không phải id tạm: để codec xử như mọi chuỗi (ở chỗ cần UUID nó báo lỗi).
                    return node;
                }
                String kind = mediaKinds.get(m.group(1));
                if (kind == null) {
                    err(path, "FRAME_MEDIA_MISSING", "\"" + text + "\" không có trong media[].");
                    return node;
                }
                // Lúc dựng, ảnh của khoá lấy bản cùng ngôn ngữ, không có thì bản không locale: không có cả hai thì không còn ảnh nào để dùng.
                Set<String> locales = mediaLocales.getOrDefault(m.group(1), Set.of());
                if (language != null && !locales.contains(language) && !locales.contains("")) {
                    err(path, "FRAME_MEDIA_LOCALE", "\"" + text + "\" không có bản " + language + " (ngôn ngữ của khoá) cũng không có bản không locale.");
                }
                return JsonNodeFactory.instance.textNode(dummy(m.group(1)).toString());
            }
            if (node.isObject()) {
                ObjectNode copy = JsonNodeFactory.instance.objectNode();
                node.fields().forEachRemaining(e -> copy.set(e.getKey(), replaceFrames(e.getValue(), path + "." + e.getKey())));
                return copy;
            }
            if (node.isArray()) {
                ArrayNode copy = JsonNodeFactory.instance.arrayNode();
                for (int i = 0; i < node.size(); i++) {
                    copy.add(replaceFrames(node.get(i), path + "[" + i + "]"));
                }
                return copy;
            }
            return node;
        }

        private UUID dummy(String mediaId) {
            UUID id = UUID.nameUUIDFromBytes(("frame:" + mediaId).getBytes(StandardCharsets.UTF_8));
            dummyKinds.put(id, mediaKinds.get(mediaId));
            return id;
        }

        /** Media tham chiếu bằng UUID thật: phải có trong thư viện của trung tâm, đúng loại (cùng câu hỏi của {@code ActivityService.checkMedia}). Một câu SELECT cho cả bản nháp. */
        private void checkLiteralMedia() {
            if (literalRefs.isEmpty()) {
                return;
            }
            Map<UUID, String> found = new HashMap<>();
            jdbc.sql("SELECT id, kind FROM media_assets WHERE center_id = :center AND id IN (:ids)").param("center", centerId).param("ids", literalRefs.keySet())
                    .query((rs, i) -> found.put(rs.getObject("id", UUID.class), rs.getString("kind"))).list();
            literalRefs.forEach((id, ref) -> {
                if (!ref[0].equals(found.get(id))) {
                    err(ref[1], "MEDIA_NOT_FOUND", "Media " + id + " (" + ref[0] + ") không có trong thư viện của trung tâm. Dùng frame:<id> cho media khai ở media[].");
                }
            });
        }

        // ── Media và chữ trong ảnh ──────────────────────────────────────────────

        private List<MediaDraft> media(JsonNode root) {
            List<MediaDraft> out = new ArrayList<>();
            JsonNode node = root.get("media");
            if (node == null || node.isNull()) {
                return out;
            }
            if (!node.isArray()) {
                err("media", "WRONG_TYPE", "media phải là mảng.");
                return out;
            }
            if (node.size() > MAX_MEDIA) {
                // Vẫn đọc MAX_MEDIA mục đầu để id của chúng còn đó: không thì mọi frame: bị báo "không có ở media[]" và che mất lỗi thật.
                err("media", "MEDIA_LIMIT", "Tối đa " + MAX_MEDIA + " file media mỗi bản nháp (có " + node.size() + ").");
            }
            Set<String> idLocale = new HashSet<>();
            Map<String, MediaDraft> bySha = new HashMap<>();
            for (int i = 0; i < Math.min(node.size(), MAX_MEDIA); i++) {
                MediaDraft m = mediaItem(node.get(i), "media[" + i + "]");
                if (m == null) {
                    continue;
                }
                out.add(m);
                if (!idLocale.add(m.id() + "|" + m.locale())) {
                    err("media[" + i + "].id", "MEDIA_DUPLICATE", "Hai media cùng id \"" + m.id() + "\" và locale " + m.locale() + ".");
                }
                mediaLocales.computeIfAbsent(m.id(), k -> new HashSet<>()).add(m.locale() == null ? "" : m.locale());
                String known = mediaKinds.putIfAbsent(m.id(), m.kind());
                if (known != null && !known.equals(m.kind())) {
                    err("media[" + i + "].kind", "MEDIA_KIND_CONFLICT", "Id \"" + m.id() + "\" đã khai loại " + known + ".");
                }
                // Cùng sha256 chỉ là MỘT dòng media ở trung tâm (V142): hai bản khai khác locale, loại hay spec thì dòng nhập sau sẽ không đúng ý (lát I3 cũng báo ở đây).
                MediaDraft first = bySha.putIfAbsent(m.sha256(), m);
                if (first != null && !(java.util.Objects.equals(first.locale(), m.locale()) && first.kind().equals(m.kind()) && java.util.Objects.equals(first.source(), m.source())
                        && java.util.Objects.equals(first.alt(), m.alt()) && first.hasText() == m.hasText())) {
                    err("media[" + i + "].sha256", "MEDIA_SHA_CONFLICT", "Cùng sha256 với media \"" + first.id() + "\" nhưng khác locale, loại, source, alt hoặc hasText: một file chỉ có một bản mô tả.");
                }
            }
            return out;
        }

        private MediaDraft mediaItem(JsonNode m, String path) {
            if (!m.isObject()) {
                err(path, "WRONG_TYPE", "Media phải là một đối tượng.");
                return null;
            }
            keys(m, path, Set.of("id", "kind", "locale", "alt", "hasText", "sha256", "bytes", "contentType", "source"));
            int before = errors.size();
            String id = str(m, path, "id", true, 64);
            if (id != null && !MEDIA_ID.matcher(id).matches()) {
                err(path + ".id", "MEDIA_ID_INVALID", "Id media gồm chữ, số và . _ - (tối đa 64 ký tự).");
            }
            String kind = str(m, path, "kind", true, 12);
            if (kind != null && !MEDIA_KINDS.contains(kind)) {
                err(path + ".kind", "MEDIA_KIND_INVALID", "kind phải là IMAGE, PROJECT hoặc JR_PROJECT.");
            }
            String locale = str(m, path, "locale", false, 8);
            if (locale != null && !LOCALES.contains(locale)) {
                err(path + ".locale", "LOCALE_INVALID", "locale chỉ là vi hoặc en (hoặc null: ảnh không có chữ).");
            }
            String alt = str(m, path, "alt", false, 200);
            boolean hasText = Boolean.TRUE.equals(bool(m, path, "hasText"));
            if ("IMAGE".equals(kind)) {
                if (hasText && locale == null) {
                    err(path + ".locale", "MEDIA_LOCALE_REQUIRED", "Ảnh có chữ (hasText) cần locale: mỗi ngôn ngữ một bản.");
                }
            } else if (kind != null && locale != null) {
                err(path + ".locale", "LOCALE_INVALID", "Dự án mẫu không có locale.");
            }
            String sha = str(m, path, "sha256", true, 64);
            if (sha != null && !SHA256.matcher(sha).matches()) {
                err(path + ".sha256", "SHA256_INVALID", "sha256 là 64 chữ số thập lục phân viết thường.");
            }
            JsonNode bytesNode = m.get("bytes");
            long bytes = 0;
            if (bytesNode == null || !bytesNode.isIntegralNumber() || bytesNode.asLong() < 1 || bytesNode.asLong() > MAX_MEDIA_BYTES) {
                err(path + ".bytes", "BYTES_INVALID", "bytes là số nguyên từ 1 đến " + MAX_MEDIA_BYTES + ".");
            } else {
                bytes = bytesNode.asLong();
            }
            String contentType = str(m, path, "contentType", true, 100);
            if (contentType != null && "IMAGE".equals(kind) && !IMAGE_TYPES.contains(contentType)) {
                err(path + ".contentType", "CONTENT_TYPE_INVALID", "Ảnh chỉ nhận " + String.join(", ", IMAGE_TYPES) + ".");
            }
            JsonNode source = m.get("source");
            if (source != null && !source.isNull()) {
                if (!source.isObject()) {
                    err(path + ".source", "WRONG_TYPE", "source phải là một đối tượng.");
                    source = null;
                } else if (jsonbBytes(source) > MAX_SOURCE_BYTES) {
                    err(path + ".source", "SOURCE_TOO_LARGE", "source tối đa " + MAX_SOURCE_BYTES + " byte.");
                    source = null;
                }
            } else {
                source = null;
            }
            return errors.size() > before || id == null || kind == null || sha == null || contentType == null ? null : new MediaDraft(id, kind, locale, alt, hasText, sha, bytes, contentType, source);
        }

        private Map<String, Map<String, String>> strings(JsonNode root) {
            Map<String, Map<String, String>> out = new LinkedHashMap<>();
            JsonNode node = root.get("strings");
            if (node == null || node.isNull()) {
                return out;
            }
            if (!node.isObject()) {
                err("strings", "WRONG_TYPE", "strings phải là đối tượng {\"<lang>\": {\"<key>\": \"<chữ>\"}}.");
                return out;
            }
            int[] count = {0};
            node.fieldNames().forEachRemaining(lang -> {
                String at = "strings." + lang;
                JsonNode table = node.get(lang);
                if (!LOCALES.contains(lang)) {
                    err(at, "LOCALE_INVALID", "Ngôn ngữ chỉ là vi hoặc en.");
                } else if (!table.isObject()) {
                    err(at, "WRONG_TYPE", "Mỗi ngôn ngữ là một đối tượng {\"<key>\": \"<chữ>\"}.");
                } else {
                    Map<String, String> entries = new LinkedHashMap<>();
                    table.fieldNames().forEachRemaining(key -> {
                        JsonNode text = table.get(key);
                        if (!STRING_KEY.matcher(key).matches()) {
                            err(at + "." + key, "STRING_KEY_INVALID", "Khoá chữ gồm chữ, số và . _ : - (tối đa 100 ký tự).");
                        } else if (!text.isTextual() || text.asText().length() > MAX_STRING_LENGTH) {
                            err(at + "." + key, "STRING_INVALID", "Chữ phải là chuỗi tối đa " + MAX_STRING_LENGTH + " ký tự.");
                        } else if (++count[0] > MAX_STRINGS) {
                            if (count[0] == MAX_STRINGS + 1) {
                                err("strings", "STRINGS_LIMIT", "Tối đa " + MAX_STRINGS + " chữ mỗi bản nháp.");
                            }
                        } else {
                            entries.put(key, text.asText());
                        }
                    });
                    out.put(lang, entries);
                }
            });
            return out;
        }

        // ── Đọc trường ──────────────────────────────────────────────────────────

        private void keys(JsonNode object, String path, Set<String> allowed) {
            Set<String> unknown = new LinkedHashSet<>();
            object.fieldNames().forEachRemaining(k -> {
                if (!allowed.contains(k)) {
                    unknown.add(k);
                }
            });
            unknown.forEach(k -> err(at(path, k), "UNKNOWN_FIELD", "Trường \"" + k + "\" không có trong hợp đồng bản nháp (sai chính tả, hay thông tin sẽ bị mất khi nhập)."));
        }

        private String str(JsonNode o, String path, String field, boolean required, int max) {
            JsonNode n = o.get(field);
            String where = at(path, field);
            if (n == null || n.isNull()) {
                if (required) {
                    err(where, "REQUIRED", "Thiếu " + field + ".");
                }
                return null;
            }
            if (!n.isTextual()) {
                err(where, "WRONG_TYPE", field + " phải là chuỗi.");
                return null;
            }
            String v = n.asText();
            if (required && v.isBlank()) {
                err(where, "REQUIRED", field + " không được để trống.");
                return null;
            }
            if (v.length() > max) {
                err(where, "TOO_LONG", field + " tối đa " + max + " ký tự.");
                return null;
            }
            return v;
        }

        private Integer integer(JsonNode o, String path, String field, long min, long max) {
            JsonNode n = o.get(field);
            if (n == null || n.isNull()) {
                return null;
            }
            String where = at(path, field);
            if (!n.isIntegralNumber() || !n.canConvertToInt()) {
                err(where, "WRONG_TYPE", field + " phải là số nguyên.");
                return null;
            }
            if (n.asLong() < min || n.asLong() > max) {
                err(where, "OUT_OF_RANGE", field + " phải từ " + min + " đến " + max + ".");
                return null;
            }
            return n.asInt();
        }

        private Boolean bool(JsonNode o, String path, String field) {
            JsonNode n = o.get(field);
            if (n == null || n.isNull()) {
                return null;
            }
            if (!n.isBoolean()) {
                err(at(path, field), "WRONG_TYPE", field + " phải là true hoặc false.");
                return null;
            }
            return n.asBoolean();
        }

        /**
         * Cỡ của {@code jsonb::text}, thứ các CHECK của V142 đo ({@code octet_length}): Postgres in một dấu cách sau mỗi {@code :} và {@code ,} nên dài hơn dạng gọn của Jackson;
         * đo dạng gọn thì bản nháp sát trần qua {@code dryRun} rồi nổ CHECK lúc ghi.
         */
        private int jsonbBytes(JsonNode node) {
            StringBuilder out = new StringBuilder();
            jsonbText(node, out);
            return out.toString().getBytes(StandardCharsets.UTF_8).length;
        }

        private void jsonbText(JsonNode node, StringBuilder out) {
            if (node.isObject()) {
                out.append('{');
                boolean first = true;
                for (java.util.Iterator<Map.Entry<String, JsonNode>> it = node.fields(); it.hasNext(); ) {
                    Map.Entry<String, JsonNode> e = it.next();
                    out.append(first ? "" : ", ").append(JsonNodeFactory.instance.textNode(e.getKey())).append(": ");
                    jsonbText(e.getValue(), out);
                    first = false;
                }
                out.append('}');
            } else if (node.isArray()) {
                out.append('[');
                for (int i = 0; i < node.size(); i++) {
                    out.append(i == 0 ? "" : ", ");
                    jsonbText(node.get(i), out);
                }
                out.append(']');
            } else {
                out.append(node);
            }
        }

        private String at(String path, String field) {
            return path.isEmpty() ? field : path + "." + field;
        }

        private void err(String path, String code, String message) {
            if (errors.size() >= CourseImports.MAX_ERRORS) {
                truncated = true;
                return;
            }
            errors.add(new DraftError(path, code, message));
        }
    }
}
