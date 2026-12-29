package com.moovpark.moovapp.content;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;
import java.util.Map;

/**
 * Hình dạng bản nháp một khoá do AI dựng sẵn để NHẬP vào Studio (plan {@code docs/MOOV_APP_NHAP_KHOA_AI_PLAN.md}, T1): siêu tập của {@link StudioDrafts.CourseDraft}, mọi trường cũ giữ nguyên tên
 * và nghĩa, trường mới đều tuỳ chọn. Lớp này chỉ giữ KIỂU và hằng; việc kiểm là của {@code content.internal.ImportValidator}, việc dựng là của lát I4.
 *
 * <p>{@code content} của bài tập giữ NGUYÊN như bản nháp gửi lên: id media tạm {@code frame:<id>} chưa được thay bằng UUID (bước thay ở lúc dựng, sau khi media đã được kéo về).</p>
 */
public final class CourseImports {

    /** Phiên bản schema bản nháp; thiếu trường {@code schemaVersion} là 1 (bản nháp cũ của {@code fromCourseJob}). */
    public static final int SCHEMA_VERSION = 1;

    /** Khoá idempotency của một lần nhập ({@code course_imports.draft_id}); trùng {@code ck_course_imports_draft_id}. */
    /**
     * {@code <jobId>[:v<n>]}, {@code jobId} chỉ chữ, số, {@code _} và {@code -} (không có dấu chấm: {@code jobId} đi vào đường dẫn tới ai-service, {@code ..} sẽ đổi địa chỉ). Chặt hơn
     * {@code ck_course_imports_draft_id} của DB (V142) có chủ đích.
     */
    public static final String DRAFT_ID_PATTERN = "[A-Za-z0-9_-]{1,56}(:v[0-9]{1,6})?";

    /** Tối đa mỗi lần báo: bản nháp hỏng nặng không được làm phình phản hồi. */
    public static final int MAX_ERRORS = 200;

    /**
     * Một lỗi của bản nháp. {@code path} là vị trí trong JSON ({@code modules[1].lessons[0].activities[3].content}); {@code code} là mã máy đọc được (mã của Studio khi cùng một luật:
     * {@code ACTIVITY_INVALID}, {@code EXAM_CONFIG_INVALID}, {@code EXAM_CONFIG_MISMATCH}...).
     */
    public record DraftError(String path, String code, String message) {
    }

    /**
     * Một file media của bản nháp ({@code kind} {@code IMAGE}, {@code PROJECT} hay {@code JR_PROJECT}). {@code locale} null là ảnh không có chữ, dùng cho mọi ngôn ngữ; {@code source} là bản mô
     * tả để dựng lại ảnh (lưu nguyên vào {@code media_assets.render_spec}).
     */
    public record MediaDraft(String id, String kind, String locale, String alt, boolean hasText, String sha256, long bytes, String contentType, JsonNode source) {
    }

    /** Giờ của một phần trong đề; thứ tự trong danh sách là thứ tự làm bài. */
    public record ExamSection(String name, int minutes) {
    }

    /** Luật bốc "lấy {@code count} câu từ nhóm {@code tag}". */
    public record DrawRule(String tag, int count) {
    }

    /**
     * Cấu hình của một đề: phần có giờ, luật thi, luật bốc. Thẻ nhóm của từng câu nằm ở {@link ActivityImport#tag}, không ở đây (id bài tập chưa có lúc viết bản nháp).
     *
     * @param drawAll bốc n câu từ cả đề, loại trừ với {@code drawRules}; null nếu không dùng
     */
    /** @param scoreScale thang điểm của đề ({@code IELTS_BAND}, {@code TOEIC_RAW}); null là không có thang (giáo viên đặt sau ở cấu hình đề). */
    public record ExamSpec(List<ExamSection> sections, StudioDrafts.ExamRulesDraft rules, List<DrawRule> drawRules, Integer drawAll, String scoreScale) {
        public ExamSpec(List<ExamSection> sections, StudioDrafts.ExamRulesDraft rules, List<DrawRule> drawRules, Integer drawAll) {
            this(sections, rules, drawRules, drawAll, null);
        }
    }

    /** @param tag thẻ bốc, chỉ trong bài học EXAM; @param meta ghi chú máy đọc cho giáo viên ({@code activities.meta}), KHÔNG phát cho học sinh */
    public record ActivityImport(StudioDrafts.ActivityDraft activity, String tag, JsonNode meta) {
    }

    /**
     * @param teacherNote markdown cho giáo viên ({@code lessons.teacher_note}), KHÔNG phát cho học sinh; @param exam null: đề không có cấu hình riêng
     * @param practiceSet hệ thi của bài (Nhóm 15), tuỳ chọn
     */
    public record LessonImport(String title, String kind, Integer timeLimitMinutes, JsonNode plan, String examRole, boolean capstone, String teacherNote, ExamSpec exam,
                               List<ActivityImport> activities, PracticeSet practiceSet) {

        public LessonImport(String title, String kind, Integer timeLimitMinutes, JsonNode plan, String examRole, boolean capstone, String teacherNote, ExamSpec exam,
                            List<ActivityImport> activities) {
            this(title, kind, timeLimitMinutes, plan, examRole, capstone, teacherNote, exam, activities, null);
        }
    }

    public record ModuleImport(String title, List<LessonImport> lessons) {
    }

    /**
     * @param draftId khoá idempotency; null nếu bản nháp không có (chỉ kiểm {@code dryRun} của bản nháp cũ)
     * @param strings {@code {"<lang>": {"<key>": "<chữ>"}}}: chữ nằm trong ảnh, theo ngôn ngữ
     */
    public record Draft(String draftId, String title, String description, String teachingLanguage, String subject, List<String> levels, String world, List<ModuleImport> modules,
                        List<MediaDraft> media, Map<String, Map<String, String>> strings) {
    }

    /** @param draft bản nháp đã đọc; CHỈ có khi {@code errors} rỗng. @param truncated còn lỗi nữa không được liệt kê (quá {@link #MAX_ERRORS}) */
    public record Validation(List<DraftError> errors, boolean truncated, Draft draft) {

        public boolean ok() {
            return errors.isEmpty();
        }
    }

    private CourseImports() {
    }
}
