-- V161: AI chấm NHÁP bài viết của đề thi (hợp đồng `POST /api/moov-app/writing/grade`, 23/12). Chỉ giáo viên thấy; điểm chính thức vẫn là
-- exam_writing_grades do giáo viên lưu. Mỗi (lần thi, bài viết) giữ một bản nháp, chấm lại thì ghi đè.
CREATE TABLE ai_writing_drafts (
    attempt_id  uuid        NOT NULL,
    activity_id uuid        NOT NULL,
    center_id   uuid        NOT NULL,
    rubric      varchar(40) NOT NULL,
    task_type   varchar(40) NOT NULL,
    result      jsonb       NOT NULL,
    -- Ý bắt buộc và mô tả tranh đã dùng cho đúng bản nháp này, để giáo viên chấm lại không lặng lẽ dùng chữ khác.
    content_points jsonb NOT NULL,
    visual_facts text,
    created_by  uuid        NOT NULL,
    -- Chụp MỘT lần, ở lần chấm nháp đầu tiên ra được điểm, chấm lại hay sửa điểm sau đó không đổi: để đo AI lệch giáo viên bao nhiêu.
    -- blind_score là điểm giáo viên (thang 100) ĐÃ có lúc đó, tức chấm khi chưa thấy điểm AI; NULL là chưa chấm hay đề thang IELTS, TOEIC.
    first_task       varchar(81),
    first_ai_percent smallint,
    blind_score      numeric(5, 2),
    created_at  timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT pk_ai_writing_drafts PRIMARY KEY (attempt_id, activity_id),
    CONSTRAINT fk_ai_writing_drafts_attempt FOREIGN KEY (attempt_id) REFERENCES exam_attempts(id) ON DELETE CASCADE
);
COMMENT ON TABLE ai_writing_drafts IS 'Điểm nháp AI của bài viết trong đề thi, cho giáo viên tham khảo. Học sinh không đọc bảng này.';

INSERT INTO platform_settings (key, value) VALUES
    -- Mặc định TẮT: bật sau khi đọc lại chính sách dữ liệu của Alibaba và đo bộ bài giáo viên.
    ('ai.writing_grade_enabled', 'false'),
    -- Trần lượt chấm nháp mỗi trung tâm mỗi ngày (chưa trừ credit của trung tâm).
    ('ai.writing_grade_daily_cap', '100');
